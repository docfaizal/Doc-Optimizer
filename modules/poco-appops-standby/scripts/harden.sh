#!/system/bin/sh
# ==============================================================================
# scripts/harden.sh - Idempotent Module-Led Re-Assert Engine (Temp-Root Track)
# Target: Poco X7 Pro (rodin, mt6899) / HyperOS 3-4 + Sesame/GhostLock
#
# Modes:
#   --boot    : WAIT_SETTLE -> APPLY_PASS_1 -> +45s SETTLE_RECHECK -> PERSIST_STATUS
#   --now     : Immediate APPLY_PASS_1 -> read-back verify -> PERSIST_STATUS
#   --delta   : Re-apply only drifted controls -> PERSIST_STATUS
#   --status  : Read-only probe -> PERSIST_STATUS
#   --dry-run : Combine with any mode; logs actions, zero live mutations
#
# Safety: Strictly POSIX sh, LF endings, RAM-only, no sleep > 60s, no block writes
# ==============================================================================

SCRIPT_DIR="${0%/*}"
MODDIR="${SCRIPT_DIR%/*}"
MODNAME="$(basename "$MODDIR")"

MODE="now"
DRY_RUN=0
for arg in "$@"; do
    case "$arg" in
        --boot) MODE="boot" ;;
        --now) MODE="now" ;;
        --delta) MODE="delta" ;;
        --status) MODE="status" ;;
        --dry-run) DRY_RUN=1 ;;
    esac
done

# All logs strictly under /data/local/tmp/poco_optimizer/logs/ (never tmp root)
LOG_DIR="/data/local/tmp/poco_optimizer/logs"
mkdir -p "$LOG_DIR" 2>/dev/null
if [ "$DRY_RUN" -eq 1 ]; then
    LOG_FILE="$LOG_DIR/${MODNAME}_dryrun.log"
else
    LOG_FILE="$LOG_DIR/${MODNAME}.log"
fi

if [ ! -f "$MODDIR/scripts/lib.sh" ] || [ ! -f "$MODDIR/scripts/engine_lib.sh" ]; then
    echo "! [ERROR] Missing scripts/lib.sh or scripts/engine_lib.sh" >> "$LOG_FILE"
    exit 1
fi

. "$MODDIR/scripts/lib.sh"
. "$MODDIR/scripts/engine_lib.sh"

engine_init_dirs
if [ "$DRY_RUN" -eq 0 ]; then
    if ! engine_lock_acquire; then
        exit 0
    fi
    trap 'engine_lock_release' EXIT INT TERM
fi

START_MS="$(get_now_ms)"
printf '=== [%s] harden.sh mode=%s DRY_RUN=%d started=%s ===\n' \
    "$MODNAME" "$MODE" "$DRY_RUN" "$(date 2>/dev/null)" > "$LOG_FILE"
engine_log "=== harden.sh start mode=$MODE dry_run=$DRY_RUN ==="

# ------------------------------------------------------------------------------
# Read-back verification of HyperOS 3 runtime controls (honest status tokens)
# ------------------------------------------------------------------------------
verify_runtime_controls() {
    _do_apply="$1"
    results_reset

    # 1. HyperIsland blur (resets to 1 on every stock HyperOS reboot)
    _obs_di="$(settings get global support_dynamic_island_blur 2>/dev/null | tr -d '\r\n')"
    if [ "$_do_apply" -eq 1 ] && [ "$_obs_di" != "0" ]; then
        _st="$(apply_global_setting_verified support_dynamic_island_blur 0 "$DRY_RUN")"
        _obs_di="$(settings get global support_dynamic_island_blur 2>/dev/null | tr -d '\r\n')"
        [ "$DRY_RUN" -eq 1 ] && _obs_di="dry-run"
        results_add "global.support_dynamic_island_blur" "$_st" "0" "${_obs_di:-unknown}"
    elif [ -z "$_obs_di" ] || [ "$_obs_di" = "null" ]; then
        results_add "global.support_dynamic_island_blur" "UNKNOWN" "0" "null"
    elif [ "$_obs_di" = "0" ]; then
        results_add "global.support_dynamic_island_blur" "APPLIED" "0" "$_obs_di"
    else
        results_add "global.support_dynamic_island_blur" "DRIFTED" "0" "$_obs_di"
    fi

    # 2. Global window blurs master switch
    _obs_wb="$(settings get global disable_window_blurs 2>/dev/null | tr -d '\r\n')"
    if [ -z "$_obs_wb" ] || [ "$_obs_wb" = "null" ]; then
        results_add "global.disable_window_blurs" "UNKNOWN" "1" "null"
    elif [ "$_obs_wb" = "1" ]; then
        results_add "global.disable_window_blurs" "APPLIED" "1" "$_obs_wb"
    else
        results_add "global.disable_window_blurs" "DRIFTED" "1" "$_obs_wb"
    fi

    # 3. VM page-cluster (0 = single-page lz4 zram wakeup; direct write, no chmod)
    if [ -e /proc/sys/vm/page-cluster ]; then
        _obs_pc="$(tr -d ' \t\r\n' < /proc/sys/vm/page-cluster 2>/dev/null)"
        if [ "$_do_apply" -eq 1 ] && [ "$_obs_pc" != "0" ]; then
            _st="$(apply_vm_node_verified /proc/sys/vm/page-cluster 0 "$DRY_RUN")"
            _obs_pc="$(tr -d ' \t\r\n' < /proc/sys/vm/page-cluster 2>/dev/null)"
            [ "$DRY_RUN" -eq 1 ] && _obs_pc="dry-run"
            results_add "vm.page-cluster" "$_st" "0" "${_obs_pc:-unknown}"
        elif [ "$_obs_pc" = "0" ]; then
            results_add "vm.page-cluster" "APPLIED" "0" "$_obs_pc"
        else
            results_add "vm.page-cluster" "DRIFTED" "0" "$_obs_pc"
        fi
    else
        results_add "vm.page-cluster" "UNSUPPORTED" "0" "absent"
    fi

    # 4. VM swappiness (60 = balanced RAM-only zram; HyperOS stock is 100)
    if [ -e /proc/sys/vm/swappiness ]; then
        _obs_sw="$(tr -d ' \t\r\n' < /proc/sys/vm/swappiness 2>/dev/null)"
        if [ "$_do_apply" -eq 1 ] && [ "$_obs_sw" != "60" ]; then
            _st="$(apply_vm_node_verified /proc/sys/vm/swappiness 60 "$DRY_RUN")"
            _obs_sw="$(tr -d ' \t\r\n' < /proc/sys/vm/swappiness 2>/dev/null)"
            [ "$DRY_RUN" -eq 1 ] && _obs_sw="dry-run"
            results_add "vm.swappiness" "$_st" "60" "${_obs_sw:-unknown}"
        elif [ "$_obs_sw" = "60" ]; then
            results_add "vm.swappiness" "APPLIED" "60" "$_obs_sw"
        else
            results_add "vm.swappiness" "DRIFTED" "60" "$_obs_sw"
        fi
    else
        results_add "vm.swappiness" "UNSUPPORTED" "60" "absent"
    fi

    # 5. Battery standby global keys
    for _gk in app_standby_enabled adaptive_battery_management_enabled \
               forced_app_standby_enabled app_auto_restriction_enabled; do
        _ov="$(settings get global "$_gk" 2>/dev/null | tr -d '\r\n')"
        if [ "$_do_apply" -eq 1 ] && [ "$_ov" != "1" ]; then
            _st="$(apply_global_setting_verified "$_gk" 1 "$DRY_RUN")"
            _ov="$(settings get global "$_gk" 2>/dev/null | tr -d '\r\n')"
            [ "$DRY_RUN" -eq 1 ] && _ov="dry-run"
            results_add "global.$_gk" "$_st" "1" "${_ov:-unknown}"
        elif [ -z "$_ov" ] || [ "$_ov" = "null" ]; then
            results_add "global.$_gk" "UNKNOWN" "1" "null"
        elif [ "$_ov" = "1" ]; then
            results_add "global.$_gk" "APPLIED" "1" "$_ov"
        else
            results_add "global.$_gk" "DRIFTED" "1" "$_ov"
        fi
    done

    # 6. Honest HAL ownership check for CPU cpufreq 88% caps (read-only here)
    for _pol in /sys/devices/system/cpu/cpufreq/policy0 \
                /sys/devices/system/cpu/cpufreq/policy4 \
                /sys/devices/system/cpu/cpufreq/policy7; do
        _pname="$(basename "$_pol")"
        if [ ! -r "$_pol/cpuinfo_max_freq" ] || [ ! -r "$_pol/scaling_max_freq" ]; then
            results_add "cpufreq.${_pname}_max" "UNSUPPORTED" "88pct" "absent"
            continue
        fi
        _cmax="$(tr -d ' \t\r\n' < "$_pol/cpuinfo_max_freq" 2>/dev/null)"
        _smax="$(tr -d ' \t\r\n' < "$_pol/scaling_max_freq" 2>/dev/null)"
        _tgt=$((_cmax * 88 / 100))
        if [ "$_smax" -le "$_tgt" ] 2>/dev/null; then
            results_add "cpufreq.${_pname}_max" "APPLIED" "<=${_tgt}" "$_smax"
        else
            # mtkpower HAL resets cpufreq limits aggressively on HyperOS 3
            results_add "cpufreq.${_pname}_max" "HAL_OWNED" "<=${_tgt}" "$_smax"
        fi
    done

    # 7. Spoofed KernelSU-Next manager whitelist presence (read-only check)
    if grep -q '^kqvdie\.zeykvw\.hpbcyd$' "$MODDIR/whitelist.txt" 2>/dev/null; then
        results_add "whitelist.ksu_manager" "APPLIED" "present" "kqvdie.zeykvw.hpbcyd"
    else
        results_add "whitelist.ksu_manager" "DRIFTED" "present" "missing"
    fi
}

run_component_scripts() {
    for _sc in "$MODDIR"/scripts/[0-9][0-9]-*.sh; do
        if [ -f "$_sc" ]; then
            log_info "-> Running: $(basename "$_sc")"
            engine_log "[APPLY_PASS_1] running $(basename "$_sc")"
            # Subshell prevents sourced scripts (03/04) from clobbering MODDIR
            ( . "$_sc" )
        fi
    done
}

# ------------------------------------------------------------------------------
# State Machine Execution
# ------------------------------------------------------------------------------
FINAL_PHASE="COMPLETE"

case "$MODE" in
    status)
        FINAL_PHASE="STATUS_ONLY"
        verify_runtime_controls 0
        ;;
    delta)
        FINAL_PHASE="DELTA_COMPLETE"
        verify_runtime_controls 1
        ;;
    now)
        FINAL_PHASE="NOW_COMPLETE"
        run_component_scripts
        verify_runtime_controls 1
        ;;
    boot)
        if [ "$DRY_RUN" -eq 0 ]; then
            wait_for_ghostlock_settle
        fi
        run_component_scripts
        verify_runtime_controls 1
        if [ "$DRY_RUN" -eq 0 ]; then
            # Bounded +45s settle re-check in 15s ticks (never sleep > 60s)
            engine_log "[SETTLE_RECHECK] Waiting 45s (3x15s) for PowerKeeper/mtkpower settle"
            _k=0
            while [ "$_k" -lt 3 ]; do
                sleep 15
                _k=$((_k + 1))
            done
            # Re-clean Doze whitelist (HyperOS 3 repopulates msa/account/weather2 after soft-reboot)
            if [ -f "$MODDIR/scripts/01-doze-whitelist-cleaner.sh" ]; then
                engine_log "[SETTLE_RECHECK] Re-running 01-doze-whitelist-cleaner.sh"
                ( . "$MODDIR/scripts/01-doze-whitelist-cleaner.sh" )
            fi
            # Fast batched delta AppOps re-assert: single dumpsys appops scan (~0.5s)
            # instead of 300+ cmd forks; logs exact flipped op(s) for forensics.
            _reasserted=0
            _enforced_ok=0
            _wl_file="$MODDIR/whitelist.txt"
            _ops_dump="$(dumpsys appops 2>/dev/null | awk '
                /^    Package /{
                    if (pkg != "") printf "%s|%s|%s|%s\n", pkg, wl, rib, raib
                    pkg = $2; sub(/:$/, "", pkg); wl=""; rib=""; raib=""; next
                }
                pkg != "" && /^      WAKE_LOCK \(/{wl = $2; gsub(/[():]/, "", wl); next}
                pkg != "" && /^      RUN_IN_BACKGROUND \(/{rib = $2; gsub(/[():]/, "", rib); next}
                pkg != "" && /^      RUN_ANY_IN_BACKGROUND \(/{raib = $2; gsub(/[():]/, "", raib); next}
                END { if (pkg != "") printf "%s|%s|%s|%s\n", pkg, wl, rib, raib }
            ')"
            for _p in $(pm list packages -3 2>/dev/null | sed 's/^package://'); do
                [ -z "$_p" ] && continue
                if [ -r "$_wl_file" ] && grep -qx "$_p" "$_wl_file" 2>/dev/null; then
                    continue
                fi
                _row="$(printf '%s\n' "$_ops_dump" | grep "^$_p|" | head -n 1)"
                case "$_row" in
                    *allow*)
                        engine_log "[SETTLE_RECHECK] flipped: $_row"
                        safe_appops_freeze "$_p"
                        _reasserted=$((_reasserted + 1))
                        ;;
                    "")
                        safe_appops_freeze "$_p"
                        _reasserted=$((_reasserted + 1))
                        ;;
                    *)
                        _enforced_ok=$((_enforced_ok + 1))
                        ;;
                esac
            done
            engine_log "[SETTLE_RECHECK] AppOps batched delta: enforced=$_enforced_ok reasserted=$_reasserted"
            verify_runtime_controls 1
            FINAL_PHASE="BOOT_SETTLED"
        else
            FINAL_PHASE="BOOT_DRYRUN"
        fi
        ;;
esac

END_MS="$(get_now_ms)"
ELAPSED_MS=0
[ "$END_MS" -ge "$START_MS" ] && ELAPSED_MS=$((END_MS - START_MS))
write_engine_status_json "$FINAL_PHASE" "$ELAPSED_MS" "$DRY_RUN"
log_info "=== [$MODNAME] harden.sh complete phase=$FINAL_PHASE (${ELAPSED_MS}ms) ==="

# Notify UI apps if installed (engine NEVER depends on either app)
if [ "$DRY_RUN" -eq 0 ] && [ "$MODE" != "status" ]; then
    if pm list packages 2>/dev/null | grep -q '^package:com\.poco\.opthelper$'; then
        pm grant com.poco.opthelper android.permission.POST_NOTIFICATIONS 2>/dev/null
        am broadcast -a com.poco.opthelper.NOTIFY -n com.poco.opthelper/.NotificationReceiver \
            --es title "Doc Optimizer" \
            --es msg "Engine re-assert complete (${FINAL_PHASE})." 2>/dev/null
        am broadcast -a android.intent.action.PACKAGE_REPLACED \
            -d package:com.poco.opthelper -n com.poco.opthelper/.DriftGuard 2>/dev/null
    fi
    if pm list packages 2>/dev/null | grep -q '^package:com\.poco\.opthelper\.next$'; then
        _ap="$(sed -n 's/.*"applied":\([0-9]*\).*/\1/p' "$ENGINE_STATUS_JSON" 2>/dev/null | head -n 1)"
        _dr="$(sed -n 's/.*"drifted":\([0-9]*\).*/\1/p' "$ENGINE_STATUS_JSON" 2>/dev/null | head -n 1)"
        _ho="$(sed -n 's/.*"halOwned":\([0-9]*\).*/\1/p' "$ENGINE_STATUS_JSON" 2>/dev/null | head -n 1)"
        am broadcast -a com.poco.opthelper.next.ENGINE_UPDATED \
            -n com.poco.opthelper.next/.core.receivers.EngineUpdatedReceiver \
            --es phase "$FINAL_PHASE" \
            --es status_file "$ENGINE_STATUS_JSON" \
            --ei applied "${_ap:-0}" \
            --ei drifted "${_dr:-0}" \
            --ei hal_owned "${_ho:-0}" \
            --ei elapsed_sec "$((ELAPSED_MS / 1000))" 2>/dev/null
    fi
fi

exit 0
