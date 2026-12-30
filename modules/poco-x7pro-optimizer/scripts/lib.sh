#!/system/bin/sh
# ==============================================================================
# scripts/lib.sh - Reusable Defensive Helpers for Poco X7 Pro (Dimensity 8400)
# Target: HyperOS 3/4 (kernel 6.6.118, rodin / mt6899)
# ==============================================================================

# ------------------------------------------------------------------------------
# HELPER 1: write_val <sysfs_or_procfs_path> <value>
# Note: /proc/sys/vm/* nodes reject chmod on GKI 6.6.118, so write directly
#       without chaining behind chmod && (fixed 2026-12-30).
# ------------------------------------------------------------------------------
write_val() {
    target="$1"
    val="$2"
    if [ -e "$target" ]; then
        cur="$(cat "$target" 2>/dev/null | head -n 1)"
        if [ "$DRY_RUN" -eq 1 ]; then
            log_info "[DRY-RUN] Write '$val' -> $target (Current: '$cur')"
        else
            case "$target" in
                /proc/sys/*) ;;
                *) chmod 0644 "$target" 2>/dev/null ;;
            esac
            if echo "$val" > "$target" 2>/dev/null; then
                log_info "[OK] Wrote '$val' -> $target (Was: '$cur')"
            else
                log_info "[DENIED] Could not write '$val' -> $target"
            fi
        fi
    else
        log_info "[SKIP] Node does not exist: $target"
    fi
}

# ------------------------------------------------------------------------------
# HELPER 2: set_prop_ram <property_name> <value>
# ------------------------------------------------------------------------------
set_prop_ram() {
    prop="$1"
    val="$2"
    if command -v resetprop >/dev/null 2>&1; then
        cur="$(getprop "$prop" 2>/dev/null)"
        if [ "$DRY_RUN" -eq 1 ]; then
            log_info "[DRY-RUN] resetprop -n $prop '$val' (Current: '$cur')"
        else
            resetprop -n "$prop" "$val" 2>/dev/null
            log_info "[OK] Prop $prop = '$val' (Was: '$cur')"
        fi
    else
        log_info "[WARN] resetprop not found in PATH"
    fi
}

# ------------------------------------------------------------------------------
# HELPER 3: safe_appops_strip <package_name>
# ------------------------------------------------------------------------------
safe_appops_strip() {
    pkg="$1"
    if pm list packages 2>/dev/null | grep -q "package:$pkg$"; then
        if [ "$DRY_RUN" -eq 1 ]; then
            log_info "[DRY-RUN] Strip AppOps for $pkg"
        else
            cmd appops set "$pkg" WAKE_LOCK ignore 2>/dev/null
            cmd appops set "$pkg" RUN_IN_BACKGROUND ignore 2>/dev/null
            cmd appops set "$pkg" RUN_ANY_IN_BACKGROUND ignore 2>/dev/null
            cmd appops set "$pkg" BOOT_COMPLETED ignore 2>/dev/null
            am set-inactive "$pkg" true 2>/dev/null
            log_info "[OK] Neutralized $pkg (AppOps stripped + inactive)"
        fi
    else
        log_info "[SKIP] Package $pkg not present on this ROM"
    fi
}

# ------------------------------------------------------------------------------
# HELPER 4: network_jail_uid <uid>
# ------------------------------------------------------------------------------
network_jail_uid() {
    target_uid="$1"
    [ -z "$target_uid" ] && return 0
    if [ "$target_uid" -eq 1000 ]; then
        log_info "[SAFETY] Skipped jailing UID 1000 (Android system) to protect core OS networking"
        return 0
    fi
    for ipt in iptables ip6tables; do
        if command -v "$ipt" >/dev/null 2>&1; then
            if [ "$DRY_RUN" -eq 1 ]; then
                log_info "[DRY-RUN] $ipt -I OUTPUT -m owner --uid-owner $target_uid -j DROP"
            else
                if ! "$ipt" -C OUTPUT -m owner --uid-owner "$target_uid" -j DROP 2>/dev/null; then
                    "$ipt" -I OUTPUT -m owner --uid-owner "$target_uid" -j DROP 2>/dev/null
                    log_info "[OK] Jailed UID $target_uid using $ipt"
                else
                    log_info "[SKIP] UID $target_uid already jailed in $ipt"
                fi
            fi
        fi
    done
}
