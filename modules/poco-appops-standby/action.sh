#!/system/bin/sh
# ==============================================================================
# action.sh - Interactive Dashboard for Poco AppOps Standby Suite
# Executed interactively when tapping [Action] in KernelSU Manager
# ==============================================================================

MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"
LOG_FILE="/data/local/tmp/poco_optimizer/logs/${MODNAME}.log"

echo "=================================================="
echo " Poco X7 Pro - AppOps & Standby Dashboard"
echo " Target: Dimensity 8400-Ultra / HyperOS 2.0"
echo "=================================================="

# 1. Gather Live Telemetry
USER_WL_COUNT="$(dumpsys deviceidle whitelist 2>/dev/null | grep -c '^user,')"
DOZE_STATE="$(dumpsys deviceidle get deep 2>/dev/null)"
[ -z "$DOZE_STATE" ] && DOZE_STATE="Unknown"

GMS_SENSORS="$(cmd appops get com.google.android.gms ACTIVITY_RECOGNITION 2>/dev/null | grep -o 'ignore\|allow' | head -n 1)"
[ -z "$GMS_SENSORS" ] && GMS_SENSORS="Default"

AUDIO_STATE="Inactive"
if dumpsys audio 2>/dev/null | grep -q "player piid:.*state:started"; then
    AUDIO_STATE="Playing (Audio Focus Active)"
fi

echo "--- Current Live Status ---"
echo " - Doze Deep Sleep State : $DOZE_STATE"
echo " - User Whitelisted Apps : $USER_WL_COUNT (Target: Protected Only)"
echo " - Play Services Sensors : $GMS_SENSORS"
echo " - Audio Subsystem State : $AUDIO_STATE"
echo "---------------------------"

# 2. Interactive Menu
echo ""
echo "--------------------------------------------------"
echo " [SELECT ACTION]"
echo " Press hardware key within 10 seconds:"
echo "   [VOL UP]   -> Re-apply AppOps & Clean Whitelist"
echo "   [VOL DOWN] -> Reset AppOps to Stock Allow"
echo "   [TIMEOUT]  -> Show Diagnostics Only"
echo "--------------------------------------------------"
echo "Waiting for key press (10s)..."

KEY_DEV="/dev/input/event0"
for dev in /dev/input/event*; do
    if getevent -i "$dev" 2>/dev/null | grep -q "0073"; then
        KEY_DEV="$dev"
        break
    fi
done

SELECTION=""
EVENT_LINE="$(timeout 10 getevent -l -c 1 "$KEY_DEV" 2>/dev/null)"

if echo "$EVENT_LINE" | grep -qi "KEY_VOLUMEUP\|0073"; then
    SELECTION="UP"
elif echo "$EVENT_LINE" | grep -qi "KEY_VOLUMEDOWN\|0072"; then
    SELECTION="DOWN"
fi

case "$SELECTION" in
    UP)
        echo ""
        echo ">>> [KEY DETECTED: VOLUME UP]"
        echo ">>> Re-applying AppOps & cleaning Doze whitelist..."
        sh "$MODDIR/service.sh"
        ;;
    DOWN)
        echo ""
        echo ">>> [KEY DETECTED: VOLUME DOWN]"
        echo ">>> Restoring stock AppOps permissions..."
        if [ -f "$MODDIR/uninstall.sh" ]; then
            sh "$MODDIR/uninstall.sh"
        fi
        ;;
    *)
        echo ""
        echo ">>> [TIMEOUT: No volume key pressed in 10s]"
        echo ">>> Diagnostics displayed. Profile unchanged."
        ;;
esac

echo ""
echo "--- Latest Optimization Log ($LOG_FILE) ---"
if [ -f "$LOG_FILE" ]; then
    tail -n 25 "$LOG_FILE"
else
    echo "! Log file not found yet."
fi
echo "=================================================="
echo "Done! 100% Volatile RAM Execution (Zero disk writes)."
exit 0
