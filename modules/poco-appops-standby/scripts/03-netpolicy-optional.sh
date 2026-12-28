#!/system/bin/sh
# ==============================================================================
# scripts/03-netpolicy-optional.sh - Opt-in Background Data Lock (DORMANT by default)
# Target: Poco X7 Pro (rodin) / HyperOS 2.0 (Android 15)
#
# DEFAULT STATE: OFF. This script does NOTHING unless the flag file
#   /data/adb/modules/poco_appops_standby/netpolicy_enabled
# exists (created/removed by the Doc Optimizer "Background Data Lock" toggle).
#
# When enabled: Android Data Saver (netpolicy restrict-background) cuts
# background network on METERED networks (cellular) for every uid NOT on the
# whitelist. Foregrounded apps get connectivity back instantly (dynamic).
# NOTE: WiFi is unmetered by default - netpolicy alone does not cover it.
# ==============================================================================

DRY_RUN="${DRY_RUN:-0}"
MODDIR="${0%/*}"
FLAG_FILE="/data/adb/modules/poco_appops_standby/netpolicy_enabled"
WL_FILE="/data/adb/modules/poco_appops_standby/whitelist.txt"

if ! command -v log_info >/dev/null 2>&1; then
    log_info() {
        echo "[$(date +%H:%M:%S)] $1"
    }
fi

log_info "--- [03] NetPolicy Optional Lock (flag: $([ -f "$FLAG_FILE" ] && echo ON || echo OFF)) ---"

if [ ! -f "$FLAG_FILE" ]; then
    log_info "[SKIP] NetPolicy lock disabled by user - no changes made"
    return 0 2>/dev/null || exit 0
fi

# Protected system UIDs are never added to the whitelist
# F17 (2026-11-13 audit): one uid-map capture for the whole loop - the old
# helper ran `pm list packages -U` per package (one su-side spawn each).
UID_MAP="$(pm list packages -U 2>/dev/null)"

add_wl_uid() {
    pkg="$1"
    [ -z "$pkg" ] && return 0
    uid="$(echo "$UID_MAP" | grep "package:$pkg " | grep -oE "uid:[0-9]+" | cut -d: -f2)"
    [ -z "$uid" ] && return 0
    if [ "$uid" -lt 10000 ]; then
        log_info "[SAFETY] Skip system uid $uid ($pkg)"
        return 0
    fi
    cmd netpolicy add restrict-background-whitelist "$uid" 2>/dev/null
    log_info "[OK] Whitelisted uid $uid ($pkg) in netpolicy"
}

# Sync whitelist (name-based -> uid mapping refreshed every boot)
if [ "$DRY_RUN" -eq 1 ]; then
    log_info "[DRY-RUN] Would sync whitelist UIDs + set restrict-background true"
else
    if [ -f "$WL_FILE" ]; then
        while IFS= read -r pkg; do
            [ -n "$pkg" ] && add_wl_uid "$pkg"
        done < "$WL_FILE"
    fi
    cmd netpolicy set restrict-background true 2>/dev/null
    log_info "[OK] NetPolicy background data lock ENABLED (metered networks)"
fi
