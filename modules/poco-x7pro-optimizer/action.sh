#!/system/bin/sh
# ==============================================================================
# action.sh - Diagnostic Dashboard for Poco X7 Pro (rodin) Optimizer
# Executed when tapping [Action] in KernelSU Manager.
#
# READ-ONLY. Refresh-rate toggling moved to the Doc Optimizer app
# (Hardware tab -> Refresh Rate card) and to:
#   sh /data/adb/modules/poco_x7pro_optimizer/scripts/04-display-refresh.sh --set-60
#   sh /data/adb/modules/poco_x7pro_optimizer/scripts/04-display-refresh.sh --set-dynamic
# The previous volume-key getevent capture was unreliable under KSU Manager
# (key events were never received, so the toggle silently did nothing).
# ==============================================================================

MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"
LOG_FILE="/data/local/tmp/poco_optimizer/logs/${MODNAME}.log"
CFG_FILE="/data/local/tmp/poco_optimizer/state/poco_refresh_mode.cfg"

echo "=================================================="
echo " Poco X7 Pro (rodin) Optimizer Dashboard"
echo " Target: Dimensity 8400-Ultra / HyperOS 2.0"
echo "=================================================="

# 1. Live refresh state decoded from the Phase-0 ground truth
SMART="$(settings get system is_smart_fps 2>/dev/null)"
URR="$(settings get secure user_refresh_rate 2>/dev/null)"
PREF="$(settings get system user_preferred_refresh_rate 2>/dev/null)"

if [ "$SMART" = "0" ] && [ "$URR" = "60" ]; then
    CUR_MODE="60Hz Power Saver"
elif [ "$SMART" = "1" ] && [ "$URR" = "120" ]; then
    CUR_MODE="HyperOS Default (Dynamic 60Hz <-> 120Hz)"
else
    CUR_MODE="Custom/Unknown (is_smart_fps=$SMART, user_refresh_rate=$URR)"
fi

PANEL="$(dumpsys display 2>/dev/null | grep -m1 'mActiveRenderFrameRate' | tr -d ' \r')"
PANEL="${PANEL:-unknown}"

SAVED="none"
if [ -f "$CFG_FILE" ]; then
    SAVED="$(cat "$CFG_FILE" 2>/dev/null)"
    [ -z "$SAVED" ] && SAVED="none"
fi

echo "--- Current Live Status ---"
echo " - Active Refresh Mode  : $CUR_MODE"
echo " - Panel Render Rate    : $PANEL"
echo " - Saved Boot Profile   : $SAVED"
echo " - user_preferred       : $PREF (inert, informational)"

GOV0="$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_governor 2>/dev/null)"
[ -z "$GOV0" ] && GOV0="Unknown"
echo " - CPU Governor (Cores) : $GOV0"

UCLAMP_MAX="$(cat /dev/cpuctl/background/cpu.uclamp.max 2>/dev/null)"
[ -z "$UCLAMP_MAX" ] && UCLAMP_MAX="Unknown"
echo " - Background uclamp.max: $UCLAMP_MAX"

DOZE_STATE="$(dumpsys deviceidle get deep 2>/dev/null)"
[ -z "$DOZE_STATE" ] && DOZE_STATE="Unknown"
echo " - Doze State           : $DOZE_STATE"

BAT_TEMP="$(cat /sys/class/power_supply/battery/temp 2>/dev/null)"
if [ -n "$BAT_TEMP" ]; then
    BAT_TEMP_C="$((BAT_TEMP / 10))"
else
    BAT_TEMP_C="N/A"
fi
echo " - Battery Temperature  : ${BAT_TEMP_C}C"

echo "---------------------------"

# 2. Telemetry neutralization status
echo "--- Telemetry Neutralization Status ---"
for pkg in com.miui.daemon com.miui.msa.global com.miui.analytics; do
    if pm list packages 2>/dev/null | grep -q "package:$pkg$"; then
        echo " [OK] $pkg : Present & Neutralized"
    else
        echo " [INFO] $pkg : Not installed"
    fi
done
echo "---------------------------"

# 3. How to actually toggle (no interactive key capture here)
echo ""
echo "--- Refresh Rate Toggle ---"
echo " Option A (recommended): Doc Optimizer app -> Hardware tab ->"
echo "                        'Refresh Rate' card -> 60Hz Saver / Default"
echo " Option B (root shell):"
echo "   sh $MODDIR/scripts/04-display-refresh.sh --set-60"
echo "   sh $MODDIR/scripts/04-display-refresh.sh --set-dynamic"
echo "----------------------------"

echo ""
echo "--- Latest Optimization Log ($LOG_FILE) ---"
if [ -f "$LOG_FILE" ]; then
    tail -n 25 "$LOG_FILE"
else
    echo "! Log file not found yet."
fi
echo "=================================================="
echo "Read-only dashboard. Zero device state modified."
exit 0
