#!/system/bin/sh
# ==============================================================================
# scripts/04-killlist-jail.sh - Per-UID Network Hard Jail (SHIPS EMPTY = no-op)
# Target: Poco X7 Pro (rodin) / HyperOS 2.0 (Android 15)
#
# The kill-list file ships with ZERO entries. This script only acts on
# package names listed by the user in the Doc Optimizer kill-list editor.
#
# Mechanism: kernel-level per-UID OUTPUT drop:
#   iptables  -I OUTPUT -m owner --uid-owner <uid> -j DROP
#   ip6tables -I OUTPUT -m owner --uid-owner <uid> -j DROP
# STATIC by design: blocks the app's data on ALL networks INCLUDING while the
# app is in the foreground. Only ever use this for apps that must never talk
# to the network. Rules are RAM-only: they vanish automatically on reboot and
# are re-applied at boot only from this file. Whitelisted apps are refused.
# ==============================================================================

DRY_RUN="${DRY_RUN:-0}"
MODDIR="${0%/*}"
KILL_FILE="/data/adb/modules/poco_appops_standby/killlist.txt"
WL_FILE="/data/adb/modules/poco_appops_standby/whitelist.txt"

if ! command -v log_info >/dev/null 2>&1; then
    log_info() {
        echo "[$(date +%H:%M:%S)] $1"
    }
fi

log_info "--- [04] Kill-List Network Jail ---"

if [ ! -f "$KILL_FILE" ]; then
    log_info "[SKIP] No kill-list file - jail idle (expected default)"
    return 0 2>/dev/null || exit 0
fi

jail_uid() {
    target_uid="$1"
    label="$2"
    [ -z "$target_uid" ] && return 0
    if [ "$target_uid" -lt 10000 ]; then
        log_info "[SAFETY] Refused to jail system uid $target_uid ($label)"
        return 0
    fi
    for ipt in iptables ip6tables; do
        if command -v "$ipt" >/dev/null 2>&1; then
            if ! "$ipt" -C OUTPUT -m owner --uid-owner "$target_uid" -j DROP 2>/dev/null; then
                "$ipt" -I OUTPUT -m owner --uid-owner "$target_uid" -j DROP 2>/dev/null
                log_info "[OK] Jailed uid $target_uid ($label) via $ipt"
            else
                log_info "[SKIP] uid $target_uid ($label) already jailed in $ipt"
            fi
        fi
    done
}

APPLIED=0
# F17 (2026-11-13 audit): one uid-map capture for the whole loop - the old
# body ran `pm list packages -U` per kill-list entry (one su-side spawn each).
UID_MAP="$(pm list packages -U 2>/dev/null)"

while IFS= read -r pkg; do
    [ -z "$pkg" ] && continue
    case "$pkg" in \#*) continue ;; esac

    # Whitelisted apps can never be jailed (safety interlock)
    if [ -f "$WL_FILE" ] && grep -q -x "$pkg" "$WL_FILE" 2>/dev/null; then
        log_info "[SAFETY] $pkg is whitelisted - jail refused"
        continue
    fi

    if [ "$DRY_RUN" -eq 1 ]; then
        log_info "[DRY-RUN] Would jail $pkg (uid lookup + iptables/ip6tables DROP)"
        APPLIED=$((APPLIED + 1))
        continue
    fi

    uid="$(echo "$UID_MAP" | grep "package:$pkg " | grep -oE "uid:[0-9]+" | cut -d: -f2)"
    if [ -z "$uid" ]; then
        log_info "[SKIP] $pkg not installed (removing from active rules if any)"
        continue
    fi
    jail_uid "$uid" "$pkg"
    APPLIED=$((APPLIED + 1))
done < "$KILL_FILE"

log_info "[OK] Kill-list jail pass complete ($APPLIED entr(y/ies) processed)"
