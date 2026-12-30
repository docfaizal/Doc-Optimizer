#!/system/bin/sh
# ==============================================================================
# scripts/04-display-refresh.sh - Display Refresh Controller (Poco X7 Pro)
# Target: Poco X7 Pro (rodin) LTPS AMOLED panel / HyperOS 2.0 (Android 15)
#
# GROUND TRUTH (docs/PHASE0_GROUND_TRUTH.md, captured 2026-11-03 from the
# HyperOS Display UI on-device):
#   60 Hz    : user_refresh_rate=60, miui_refresh_rate=60, is_smart_fps=0,
#              peak=60, min=60.0
#   Default  : user_refresh_rate=120, miui_refresh_rate=120, is_smart_fps=1,
#              peak=120, min=60.0   (is_smart_fps=1 = adaptive; 120 is only
#              the ceiling - NEVER force flat 120)
#
# `system.is_smart_fps` is the master switch. Without it MIUI's refresh policy
# overrides every other key (the original toggle bug). Both maps below are
# byte-exact copies of what the HyperOS UI writes.
#
# Safety: settings-DB writes only (userspace, RAM-backed, reversible). Zero
# partition writes, zero display pinning via cmd display.
# ==============================================================================

# Defensive helper availability (standalone execution or sourced from service.sh)
if ! command -v log_info >/dev/null 2>&1; then
    if [ -f "${0%/*}/lib.sh" ]; then
        . "${0%/*}/lib.sh"
    fi
fi
if ! command -v log_info >/dev/null 2>&1; then
    log_info() {
        echo "[$(date +%H:%M:%S)] $1"
    }
fi

CFG_FILE="/data/local/tmp/poco_optimizer/state/poco_refresh_mode.cfg"
FAIL_COUNT=0
DRY_RUN="${DRY_RUN:-0}"

# --- Mode selection: explicit arg > saved config > Default (dynamic) ---
TARGET_MODE=""
case "$1" in
    --set-60)      TARGET_MODE="60" ;;
    --set-dynamic) TARGET_MODE="dynamic" ;;
esac
if [ -z "$TARGET_MODE" ]; then
    if [ -f "$CFG_FILE" ]; then
        TARGET_MODE="$(cat "$CFG_FILE" 2>/dev/null)"
    fi
    [ "$TARGET_MODE" = "60" ] || TARGET_MODE="dynamic"
fi

log_info "--- [04] Configuring Display Refresh Rate (Mode: $TARGET_MODE) ---"

# Persist the selection so service.sh re-applies it at every boot
if [ "$DRY_RUN" -eq 1 ]; then
    log_info "[DRY-RUN] Would persist mode '$TARGET_MODE' to $CFG_FILE"
else
    echo "$TARGET_MODE" > "$CFG_FILE" 2>/dev/null
fi

# --- Apply the exact HyperOS key map for the selected mode ---
if [ "$DRY_RUN" -eq 1 ]; then
    if [ "$TARGET_MODE" = "60" ]; then
        log_info "[DRY-RUN] settings put secure user_refresh_rate 60"
        log_info "[DRY-RUN] settings put secure miui_refresh_rate 60"
        log_info "[DRY-RUN] settings put system  is_smart_fps 0"
        log_info "[DRY-RUN] settings put system  peak_refresh_rate 60"
        log_info "[DRY-RUN] settings put system  min_refresh_rate 60.0"
        log_info "[DRY-RUN] settings put secure thermal_limit_refresh_rate 0"
    else
        log_info "[DRY-RUN] settings put secure user_refresh_rate 120"
        log_info "[DRY-RUN] settings put secure miui_refresh_rate 120"
        log_info "[DRY-RUN] settings put system  is_smart_fps 1"
        log_info "[DRY-RUN] settings put system  peak_refresh_rate 120"
        log_info "[DRY-RUN] settings put system  min_refresh_rate 60.0"
        log_info "[DRY-RUN] settings put secure thermal_limit_refresh_rate 0"
    fi
else
    if [ "$TARGET_MODE" = "60" ]; then
        settings put secure user_refresh_rate 60 2>/dev/null
        settings put secure miui_refresh_rate 60 2>/dev/null
        settings put system is_smart_fps 0 2>/dev/null
        settings put system peak_refresh_rate 60 2>/dev/null
        settings put system min_refresh_rate 60.0 2>/dev/null
        settings put secure thermal_limit_refresh_rate 0 2>/dev/null
    else
        settings put secure user_refresh_rate 120 2>/dev/null
        settings put secure miui_refresh_rate 120 2>/dev/null
        settings put system is_smart_fps 1 2>/dev/null
        settings put system peak_refresh_rate 120 2>/dev/null
        settings put system min_refresh_rate 60.0 2>/dev/null
        settings put secure thermal_limit_refresh_rate 0 2>/dev/null
    fi
fi

# --- Readback gate: every key must match the captured ground truth ---
verify_expect() {
    got="$(settings get "$1" "$2" 2>/dev/null)"
    if [ "$got" = "$3" ]; then
        log_info "[OK] $1.$2 = $got"
    else
        log_info "[ERROR] $1.$2 readback = '$got' (expected '$3')"
        FAIL_COUNT=$((FAIL_COUNT + 1))
    fi
}

if [ "$DRY_RUN" -eq 1 ]; then
    log_info "[DRY-RUN] Readback gate skipped"
else
    if [ "$TARGET_MODE" = "60" ]; then
        verify_expect secure user_refresh_rate 60
        verify_expect secure miui_refresh_rate 60
        verify_expect system is_smart_fps 0
        verify_expect system peak_refresh_rate 60
        verify_expect system min_refresh_rate 60.0
        verify_expect secure thermal_limit_refresh_rate 0
    else
        verify_expect secure user_refresh_rate 120
        verify_expect secure miui_refresh_rate 120
        verify_expect system is_smart_fps 1
        verify_expect system peak_refresh_rate 120
        verify_expect system min_refresh_rate 60.0
        verify_expect secure thermal_limit_refresh_rate 0
    fi

    # Panel readback (informational: requires screen on; adaptive mode may
    # legitimately report 60.0 or 120.00001 depending on content)
    PANEL="$(dumpsys display 2>/dev/null | grep -m1 'mActiveRenderFrameRate' | tr -d ' \r')"
    log_info "[INFO] Panel now: ${PANEL:-unknown}"
    if [ "$TARGET_MODE" = "60" ] && [ -n "$PANEL" ]; then
        case "$PANEL" in
            mActiveRenderFrameRate=60.0)
                log_info "[OK] Panel verified at 60Hz"
                ;;
            *)
                if [ "$(dumpsys power 2>/dev/null | grep -c 'mWakefulness=Awake')" -eq 0 ]; then
                    log_info "[WARN] Screen off - panel readback unreliable, settings gate passed"
                else
                    log_info "[WARN] Panel reports $PANEL with 60Hz keys applied - re-check screen-on"
                fi
                ;;
        esac
    fi
fi

# --- RAM properties (unchanged behaviour from v1.1.0) ---
set_prop_ram "ro.vendor.display.tp_idle_fps" "60"
set_prop_ram "ro.vendor.idle_fps" "60"
set_prop_ram "debug.sf.latch_unsignaled" "1"
set_prop_ram "ro.surface_flinger.use_content_detection_for_refresh_rate" "true"

if [ "$DRY_RUN" -eq 1 ]; then
    log_info "[OK] Display refresh configuration complete (DRY-RUN, Mode: $TARGET_MODE)"
elif [ "$FAIL_COUNT" -eq 0 ]; then
    log_info "[OK] Display refresh configuration complete (Mode: $TARGET_MODE, all readbacks verified)"
else
    log_info "[ERROR] Display refresh configuration FAILED ($FAIL_COUNT key(s) mismatched, Mode: $TARGET_MODE)"
fi
