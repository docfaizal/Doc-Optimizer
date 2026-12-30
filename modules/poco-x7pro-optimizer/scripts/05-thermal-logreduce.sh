#!/system/bin/sh
# ==============================================================================
# scripts/05-thermal-logreduce.sh - CPU thermal headroom cap, input-boost pin,
# GPU idle policy, HyperOS 3 blur/VM re-asserts & logging reduction
# Target: Poco X7 Pro (rodin / mt6899) - HyperOS 3/4 (kernel 6.6.118)
#
# User-ruled parameters:
#   - cpu_cap = 88% via cpufreq (NOT /proc/ppm)
#   - NO WALT tuning (absent on Dimensity)
#   - NO zram rebuild (fstab.enableswap owns stock zram, zramsize=100%)
#   - NO drop_caches, NO wfc_ims_mode=0
#   - VM wakeup tuning: page-cluster=0 (1 page/miss on lz4 zram), swappiness=60
#   - HyperIsland blur re-assert: global support_dynamic_island_blur=0
#     (resets to 1 on every stock HyperOS 3 reboot)
# ==============================================================================

log_info "--- [05] Thermal headroom, input-boost pin, VM/blur & logging reduction ---"

OPT_TMP_DIR="/data/local/tmp/poco_optimizer"
STATE_FILE="$OPT_TMP_DIR/poco_cpu_cap_state"
PROP_STATE_FILE="$OPT_TMP_DIR/poco_opt_prop_state"
VM_STATE_FILE="$OPT_TMP_DIR/poco_vm_state"
CAP_PCT=88

# Capture originals ONCE per boot_id (never overwrite on re-run!)
_CUR_BOOT="unknown"
[ -r /proc/sys/kernel/random/boot_id ] && _CUR_BOOT="$(tr -d ' \t\r\n' < /proc/sys/kernel/random/boot_id 2>/dev/null)"
if [ "$DRY_RUN" -ne 1 ]; then
    mkdir -p "$OPT_TMP_DIR" 2>/dev/null
    _PREV_BOOT="$(sed -n 's/^#boot_id=//p' "$STATE_FILE" 2>/dev/null | head -n 1)"
    if [ ! -f "$STATE_FILE" ] || [ "$_PREV_BOOT" != "$_CUR_BOOT" ]; then
        printf '#boot_id=%s\n' "$_CUR_BOOT" > "$STATE_FILE"
        _CAPTURE_CPU=1
    else
        _CAPTURE_CPU=0
    fi
else
    _CAPTURE_CPU=0
fi

cpu_cap_policy() {
    policy="$1"
    max="$(cat "$policy/cpuinfo_max_freq" 2>/dev/null)"
    avail="$(cat "$policy/scaling_available_frequencies" 2>/dev/null)"
    if [ -z "$max" ] || [ -z "$avail" ]; then
        log_info "[SKIP] $policy: missing cpuinfo_max_freq / available_frequencies"
        return 0
    fi
    tgt=$((max * CAP_PCT / 100))
    sel=0
    for f in $avail; do
        if [ "$f" -le "$tgt" ] && [ "$f" -gt "$sel" ]; then sel="$f"; fi
    done
    if [ "$sel" -eq 0 ]; then sel="$tgt"; fi
    orig="$(cat "$policy/scaling_max_freq" 2>/dev/null)"
    [ -z "$orig" ] && orig="$max"
    if [ "$orig" -lt "$sel" ]; then
        log_info "[SKIP] $policy: existing cap $orig Hz < target $sel Hz (never raise)"
        return 0
    fi
    if [ "$orig" -eq "$sel" ]; then
        log_info "[SKIP] $policy: already capped at $sel Hz"
        return 0
    fi
    log_info "[PLAN] $policy: $max Hz max, $CAP_PCT% -> $sel Hz (boot value $orig Hz)"
    write_val "$policy/scaling_max_freq" "$sel"
    if [ "$DRY_RUN" -ne 1 ] && [ "$_CAPTURE_CPU" -eq 1 ]; then
        echo "$policy/scaling_max_freq|$orig" >> "$STATE_FILE"
    fi
}

for pol in /sys/devices/system/cpu/cpufreq/policy0 \
           /sys/devices/system/cpu/cpufreq/policy4 \
           /sys/devices/system/cpu/cpufreq/policy7; do
    cpu_cap_policy "$pol"
done

# ------------------------------------------------------------------------------
# 2. GPU idle policy - Mali power_policy -> coarse_demand
# ------------------------------------------------------------------------------
for pp in /sys/class/misc/mali0/device/power_policy \
          /sys/devices/platform/*.mali/power_policy; do
    if [ -f "$pp" ] && grep -q coarse_demand "$pp" 2>/dev/null; then
        cur="$(cat "$pp" 2>/dev/null)"
        case "$cur" in
            *"[coarse_demand]"*)
                log_info "[OK] Mali power_policy already [coarse_demand] ($pp)"
                ;;
            *)
                write_val "$pp" "coarse_demand"
                ;;
        esac
        break
    fi
done

# ------------------------------------------------------------------------------
# 3. Input boost pin-off
# ------------------------------------------------------------------------------
write_val /sys/module/pgboost/parameters/allow_event_trigger 0
write_val /sys/module/pgboost/parameters/allow_periodicity 0
if [ -f /proc/perfmgr/tchbst/user/usrtch ]; then
    write_val /proc/perfmgr/tchbst/user/usrtch "enable 0"
else
    log_info "[SKIP] /proc/perfmgr/tchbst/user/usrtch absent"
fi

# ------------------------------------------------------------------------------
# 4. Logging reduction (RAM-only)
# ------------------------------------------------------------------------------
if [ "$DRY_RUN" -ne 1 ]; then
    mkdir -p "$OPT_TMP_DIR" 2>/dev/null
    _PREV_PBOOT="$(sed -n 's/^#boot_id=//p' "$PROP_STATE_FILE" 2>/dev/null | head -n 1)"
    if [ ! -f "$PROP_STATE_FILE" ] || [ "$_PREV_PBOOT" != "$_CUR_BOOT" ]; then
        printf '#boot_id=%s\n' "$_CUR_BOOT" > "$PROP_STATE_FILE"
        for p in log.tag persist.log.tag debug.atrace.tags.enableflags pm.dexopt.bg-dexopt; do
            echo "$p|$(getprop "$p" 2>/dev/null)" >> "$PROP_STATE_FILE"
        done
    fi
fi
set_prop_ram log.tag W
set_prop_ram persist.log.tag W
set_prop_ram debug.atrace.tags.enableflags 0
set_prop_ram pm.dexopt.bg-dexopt speed

write_val /proc/sys/kernel/printk_ratelimit 5
write_val /sys/kernel/tracing/tracing_on 0
write_val /sys/kernel/tracing/events/bpf_trace/bpf_trace_printk/enable 0

# ------------------------------------------------------------------------------
# 5. HyperOS 3 VM wakeup & HyperIsland blur re-asserts (capture originals)
# ------------------------------------------------------------------------------
if [ "$DRY_RUN" -ne 1 ] && [ ! -f "$VM_STATE_FILE" ]; then
    mkdir -p "$OPT_TMP_DIR" 2>/dev/null
    {
        [ -r /proc/sys/vm/page-cluster ] && echo "vm|/proc/sys/vm/page-cluster|$(cat /proc/sys/vm/page-cluster 2>/dev/null)"
        [ -r /proc/sys/vm/swappiness ] && echo "vm|/proc/sys/vm/swappiness|$(cat /proc/sys/vm/swappiness 2>/dev/null)"
        echo "global|support_dynamic_island_blur|$(settings get global support_dynamic_island_blur 2>/dev/null)"
    } > "$VM_STATE_FILE"
fi

write_val /proc/sys/vm/page-cluster 0
write_val /proc/sys/vm/swappiness 60

if [ "$DRY_RUN" -eq 1 ]; then
    log_info "[DRY-RUN] settings put global support_dynamic_island_blur 0"
else
    _was_di="$(settings get global support_dynamic_island_blur 2>/dev/null)"
    if settings put global support_dynamic_island_blur 0 2>/dev/null; then
        log_info "[OK] global support_dynamic_island_blur = 0 (was: '$_was_di')"
    else
        log_info "[DENIED] settings put global support_dynamic_island_blur"
    fi
fi

# ------------------------------------------------------------------------------
# 6. Battery-standby global keys
# ------------------------------------------------------------------------------
for key in app_standby_enabled adaptive_battery_management_enabled \
           forced_app_standby_enabled app_auto_restriction_enabled; do
    if [ "$DRY_RUN" -eq 1 ]; then
        log_info "[DRY-RUN] settings put global $key 1"
    else
        was="$(settings get global "$key" 2>/dev/null)"
        if settings put global "$key" 1 2>/dev/null; then
            log_info "[OK] global $key = 1 (was: '$was')"
        else
            log_info "[DENIED] settings put global $key"
        fi
    fi
done

log_info "[OK] [05] thermal headroom / input-boost / VM / blur / logging tune applied"
