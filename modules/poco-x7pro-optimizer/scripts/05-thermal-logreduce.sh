#!/system/bin/sh
# ==============================================================================
# scripts/05-thermal-logreduce.sh - CPU thermal headroom cap, input-boost pin,
# GPU idle policy & logging reduction
# Target: Poco X7 Pro (rodin / mt6899) - HyperOS 2.0 (Android 15)
#
# HyperCool v2.4.2 gap port (GPL-clean re-derivation from its committed zip
# modules-repo/HyperCool_v2.4.2.zip; NO HyperCool code copied).
# User-ruled parameters (2026-11-28):
#   - cpu_cap = 88% via cpufreq (NOT /proc/ppm: the 6.6 GKI kernel exposes only
#     ioctl nodes there - fpsgo_lr_ioctl/perf_ioctl/xgff_ioctl - no writable
#     user limits; cpufreq scaling_max_freq is the reliable cap path)
#   - NO WALT tuning (WALT is absent on Dimensity - HyperCool walt_tune skipped)
#   - NO zram rebuild (fstab.enableswap owns stock zram, zramsize=100%)
#   - NO refresh/bucket/x_cache/charge-keeper keys (Doc Optimizer + stock own them)
#
# ONE-SHOT boot apply: no polling loops, no daemons, no keepers.
# Every write is guarded (write_val / set_prop_ram from scripts/lib.sh).
# Originals recorded for uninstall restore (user rule 2026-11-28: NOTHING is
# dumped directly into /data/local/tmp root - everything lands in the
# poco_optimizer staging dir; only the pre-existing module log contract files
# stay at their established paths):
#   /data/local/tmp/poco_optimizer/poco_cpu_cap_state  (path|orig-scaling_max_freq)
#   /data/local/tmp/poco_optimizer/poco_opt_prop_state (prop|original-value)
# ==============================================================================

log_info "--- [05] Thermal headroom, input-boost pin & logging reduction ---"

OPT_TMP_DIR="/data/local/tmp/poco_optimizer"
STATE_FILE="$OPT_TMP_DIR/poco_cpu_cap_state"
PROP_STATE_FILE="$OPT_TMP_DIR/poco_opt_prop_state"
CAP_PCT=88

# ------------------------------------------------------------------------------
# 1. CPU CAP 88% (per-cluster cpufreq)
#    policy0 = Cortex-A55 efficiency (max 2.10 GHz)
#    policy4 = Cortex-A725 mid    (max 3.00 GHz)
#    policy7 = Cortex-A725 prime  (max 3.25 GHz)
#    Target = nearest-below frequency in scaling_available_frequencies of
#    pct x cpuinfo_max_freq. Never RAISES an existing lower cap. One-shot.
# ------------------------------------------------------------------------------

# Fresh per boot: originals captured at apply time are the boot's stock values
if [ "$DRY_RUN" -ne 1 ]; then
    mkdir -p "$OPT_TMP_DIR" 2>/dev/null
    : > "$STATE_FILE"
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
    if [ "$DRY_RUN" -ne 1 ]; then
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
#    The GED apo_* nodes at /sys/kernel/ged/hal/ were verified 2026-11-28 and
#    are DEBUG/STATUS nodes, not autosuspend tunables: apo_force_hint is a
#    manual hint trigger ("Others: No Operation (APO_INVALID_HINT)"), apo_status
#    is a read-only dump, apo_autosuspend_delay_ms displays a live counter.
#    Writing them has no defined tunable semantics -> NO writes there (readback
#    evidence in docs/ponytail_audit_fix.md lineage). The correct MTK GPU idle
#    control is the Mali devfreq power_policy, as on HyperCool's MTK path.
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
#    pgboost allow_event_trigger/allow_periodicity are already 0 (verified
#    2026-11-28) - pinned to 0 so a ROM update cannot silently re-enable.
#    MediaTek perfmgr touch boost uses HyperCool's guarded MTK node.
# ------------------------------------------------------------------------------
write_val /sys/module/pgboost/parameters/allow_event_trigger 0
write_val /sys/module/pgboost/parameters/allow_periodicity 0
if [ -f /proc/perfmgr/tchbst/user/usrtch ]; then
    write_val /proc/perfmgr/tchbst/user/usrtch "enable 0"
else
    log_info "[SKIP] /proc/perfmgr/tchbst/user/usrtch absent"
fi

# ------------------------------------------------------------------------------
# 4. Logging reduction (RAM-only; user priority: no unnecessary logging,
#    only very important components)
#    Props: log.tag W (current value 'M', origin unknown but harmless),
#    persist.log.tag mirrors it for components reading the persist variant,
#    atrace tag flags off. NO qcom edac/llcc paths - absent on MTK.
#    Kernel: printk ratelimit, block_dump (may be absent on 6.6 - guard), and
#    the two tracing gates.
# ------------------------------------------------------------------------------
if [ "$DRY_RUN" -ne 1 ]; then
    mkdir -p "$OPT_TMP_DIR" 2>/dev/null
    : > "$PROP_STATE_FILE"
    for p in log.tag persist.log.tag debug.atrace.tags.enableflags pm.dexopt.bg-dexopt; do
        echo "$p|$(getprop "$p" 2>/dev/null)" >> "$PROP_STATE_FILE"
    done
fi
set_prop_ram log.tag W
set_prop_ram persist.log.tag W
set_prop_ram debug.atrace.tags.enableflags 0
set_prop_ram pm.dexopt.bg-dexopt speed

write_val /proc/sys/kernel/printk_ratelimit 5
write_val /proc/sys/vm/block_dump 0
write_val /sys/kernel/tracing/tracing_on 0
write_val /sys/kernel/tracing/events/bpf_trace/bpf_trace_printk/enable 0

# ------------------------------------------------------------------------------
# 5. Battery-standby global keys (belt-and-braces re-assert alongside the
#    appops enforcer; its boot reassert self-heals whitelisted apps)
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

log_info "[OK] [05] thermal headroom / input-boost / logging tune applied"
