#!/system/bin/sh
# ==============================================================================
# scripts/01-daemon-neutralizer.sh - Neutralize Xiaomi Daemons & Telemetry in RAM
# ==============================================================================

log_info "--- [01] Neutralizing Xiaomi Daemons & Telemetry ---"

# 1. Defang Xiaomi tracking packages via AppOps & inactive standby
safe_appops_strip "com.miui.daemon"
safe_appops_strip "com.miui.analytics"
safe_appops_strip "com.miui.msa.global"

# 2. In-Memory Network Jail (iptables) for isolated tracking UIDs
# Note: UID 1000 (com.miui.daemon) is safely excluded by network_jail_uid
UID_MSA="$(pm list packages -U 2>/dev/null | grep 'package:com.miui.msa.global ' | sed 's/.*uid://')"
[ -n "$UID_MSA" ] && network_jail_uid "$UID_MSA"

UID_ANA="$(pm list packages -U 2>/dev/null | grep 'package:com.miui.analytics ' | sed 's/.*uid://')"
[ -n "$UID_ANA" ] && network_jail_uid "$UID_ANA"

# 3. Silence HyperOS Telemetry & Debug Properties in RAM
set_prop_ram "persist.sys.miui.cloud.telemetry.enable" "0"
set_prop_ram "persist.sys.offlinelog.bootlog" "false"
set_prop_ram "persist.sys.stability.nativehangII.enable" "false"
set_prop_ram "persist.traced.enable" "0"
set_prop_ram "persist.vendor.camera.mawlog.aiasd" "0"
set_prop_ram "persist.vendor.wifisalog.enable" "false"
set_prop_ram "ro.logd.size" "64K"
set_prop_ram "ro.logd.size.stats" "0"

# 4. Stop high-overhead tracing & debug daemons in RAM
for daemon_svc in traced traced_probes statsd dumpstate misight vendor.mi_misight; do
    if [ "$DRY_RUN" -eq 1 ]; then
        log_info "[DRY-RUN] stop $daemon_svc"
    else
        stop "$daemon_svc" 2>/dev/null
    fi
done

log_info "[OK] Xiaomi daemons & telemetry neutralized"
