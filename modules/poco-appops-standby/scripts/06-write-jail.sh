#!/system/bin/sh
# ==============================================================================
# scripts/06-write-jail.sh - RAM-only analytics write jails (flag-gated)
# Target: Poco X7 Pro (rodin) / HyperOS 2.0 (Android 15)
#
# Mounts a size-capped tmpfs over analytics/data-churn directories so the app
# keeps working but the UFS stops taking the writes. Proven live on-device
# 2026-11-07/08: 0 AVC denials, 0 crashes, ~600MB/day kept off flash, FFLogger
# self-rotates inside the tmpfs (settles ~11MB of a 64MB cap).
#
# Jail list: $MODDIR/jails.list, one entry per line:  <dir>|<sizeMB>|<pkg>
# Currently a single entry: Instagram app_analytics (user-approved).
#
# Lifecycle (user question answered 2026-11-08):
#   full reboot -> root gone, tmpfs gone -> DirtyFrag re-root -> THIS script
#   flushes the interim analytics blob from disk and re-mounts the tmpfs.
#   A soft reboot does NOT unmount tmpfs (kernel state persists).
#   Zero user intervention beyond the normal DirtyFrag re-run.
#
# DORMANT unless the jails.list file exists with at least one entry.
# Idempotent: skips dirs already mounted; safe on every DirtyFrag re-run (C4).
# ==============================================================================

DRY_RUN="${DRY_RUN:-0}"
JAILS_LIST="/data/adb/modules/poco_appops_standby/jails.list"

if ! command -v log_info >/dev/null 2>&1; then
    log_info() {
        echo "[$(date +%H:%M:%S)] $1"
    }
fi

if [ ! -f "$JAILS_LIST" ]; then
    log_info "[SKIP] No jails.list - no write jails configured"
    return 0 2>/dev/null || exit 0
fi

n_applied=0
n_skipped=0

while IFS='|' read -r jail_dir jail_size jail_pkg; do
    # Skip blank lines and comments
    [ -z "$jail_dir" ] && continue
    case "$jail_dir" in \#*) continue ;; esac
    jail_size="${jail_size:-64}"
    jail_dir=$(echo "$jail_dir" | tr -d ' ')

    # Guard: strictly require /data/data/<pkg>/<subdir> (never root app data dir or '..')
    case "$jail_dir" in
        *..*) log_info "[SKIP] Refusing traversal path: $jail_dir"; continue ;;
        /data/data/*/*) ;;
        *) log_info "[SKIP] Refusing non-subdir or non-app dir: $jail_dir"; continue ;;
    esac
    [ -d "$jail_dir" ] || { log_info "[SKIP] Dir missing: $jail_dir"; continue; }

    # Idempotency: already mounted? Read init's mount table (/proc/1/mounts)
    if grep -q " $jail_dir " /proc/1/mounts 2>/dev/null; then
        log_info "[OK] Already mounted: $jail_dir"
        n_skipped=$((n_skipped + 1))
        continue
    fi

    # Owner of the dir (app uid/gid) so the app keeps full access
    jail_uid=$(stat -c %u "$jail_dir" 2>/dev/null)
    jail_gid=$(stat -c %g "$jail_dir" 2>/dev/null)
    if [ -z "$jail_uid" ]; then
        log_info "[SKIP] Cannot resolve owner of $jail_dir"
        continue
    fi

    # Flush the underlying (disposable) blob BEFORE mounting - this removes
    # whatever the app wrote during the no-root window, then the tmpfs hides
    # the dir from further disk writes.
    if [ "$DRY_RUN" -eq 1 ]; then
        log_info "[DRY-RUN] Would flush $jail_dir/* and mount tmpfs size=${jail_size}m uid=$jail_uid gid=$jail_gid"
    else
        # Force-stop the owning app first so no open fd bypasses the mount
        if [ -n "$jail_pkg" ]; then
            am force-stop "$jail_pkg" 2>/dev/null
            sleep 2
        fi
        rm -rf "$jail_dir"/* 2>/dev/null
        if mount -t tmpfs -o "size=${jail_size}m,mode=700,uid=$jail_uid,gid=$jail_gid" tmpfs "$jail_dir" 2>/dev/null; then
            log_info "[OK] Jailed: $jail_dir (${jail_size}m RAM, owner $jail_uid:$jail_gid)"
            n_applied=$((n_applied + 1))
        else
            log_info "[ERROR] Mount failed for $jail_dir - leaving unchanged"
        fi
    fi
done < "$JAILS_LIST"

log_info "[DONE] Write jails: applied=$n_applied already-mounted=$n_skipped"
return 0 2>/dev/null || exit 0
