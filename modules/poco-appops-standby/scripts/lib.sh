#!/system/bin/sh
# ==============================================================================
# scripts/lib.sh - Defensive Helpers for AppOps Standby & Doze Optimization
# Target: Poco X7 Pro (rodin) / HyperOS 2.0 (Android 15)
# Safety: Strictly userspace / RAM-only (Zero physical partition writes)
# ==============================================================================

# ------------------------------------------------------------------------------
# HELPER 1: log_info <message>
# ------------------------------------------------------------------------------
log_info() {
    ts="$(date +%H:%M:%S 2>/dev/null)"
    [ -z "$ts" ] && ts="00:00:00"
    if [ -n "$LOG_FILE" ]; then
        echo "[$ts] $1" >> "$LOG_FILE"
    fi
}

# ------------------------------------------------------------------------------
# HELPER 2: safe_whitelist_remove <package_name>
# Removes non-essential app from Doze battery optimization whitelist
# ------------------------------------------------------------------------------
safe_whitelist_remove() {
    pkg="$1"
    [ -z "$pkg" ] && return 0

    wl_dump="$WL_DUMP"
    [ -z "$wl_dump" ] && wl_dump="$(dumpsys deviceidle whitelist 2>/dev/null)"
    if echo "$wl_dump" | grep -q ",$pkg,"; then
        if [ "$DRY_RUN" -eq 1 ]; then
            log_info "[DRY-RUN] cmd deviceidle whitelist -$pkg"
        else
            cmd deviceidle whitelist "-$pkg" 2>/dev/null
            log_info "[OK] Removed $pkg from Doze whitelist"
        fi
    else
        log_info "[SKIP] $pkg not on Doze whitelist"
    fi
}

# ------------------------------------------------------------------------------
# HELPER 3: safe_appops_freeze <package_name>
# Strips wake-lock and background execution, marks inactive in RAM
# ------------------------------------------------------------------------------
safe_appops_freeze() {
    pkg="$1"
    [ -z "$pkg" ] && return 0

    if pm list packages 2>/dev/null | grep -q "package:$pkg$"; then
        if [ "$DRY_RUN" -eq 1 ]; then
            log_info "[DRY-RUN] Freeze AppOps for $pkg"
        else
            cmd appops set "$pkg" WAKE_LOCK ignore 2>/dev/null
            cmd appops set "$pkg" RUN_IN_BACKGROUND ignore 2>/dev/null
            cmd appops set "$pkg" RUN_ANY_IN_BACKGROUND ignore 2>/dev/null
            cmd appops set "$pkg" BOOT_COMPLETED ignore 2>/dev/null
            am set-standby-bucket "$pkg" restricted 2>/dev/null
            am set-inactive "$pkg" true 2>/dev/null
            log_info "[OK] AppOps frozen (Bucket: Restricted): $pkg"
        fi
    else
        log_info "[SKIP] Package $pkg not installed"
    fi
}

# F15 (2026-11-13 audit): HELPER 4 safe_appops_restore deleted - zero
# callers anywhere (uninstall.sh restores dynamically instead), and it
# carried a duplicated command block.
# ------------------------------------------------------------------------------
# HELPER 2 (safe_whitelist_remove) notes:
# F11-portability: the ",$pkg," grep works because THIS build prints doze
# whitelist lines as "user,<pkg>,<uid>" - the trailing uid guarantees the
# comma-after exists. If a future build prints "user,<pkg>" (no uid), this
# grep silently no-ops - re-check the format before blaming the loop.
# F17: callers that remove many packages can pre-set WL_DUMP once
# (WL_DUMP="$(dumpsys deviceidle whitelist 2>/dev/null)") to avoid one
# dumpsys spawn per call; unset = live dumpsys per call (previous behavior).
