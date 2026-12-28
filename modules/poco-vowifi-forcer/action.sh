#!/system/bin/sh
# KernelSU Action Script for VoWiFi Optimizer
# Toggles between Wi-Fi Preferred (Mode 2) and Cellular Preferred (Mode 1).
# Failsafe: Never uses Mode 0 (which violates carrier specs and causes radio drops).

OVERRIDE_FILE="/data/local/tmp/vowifi_manual_override"
STATE_FILE="/data/local/tmp/vowifi_forcer.state"
LOG_FILE="/data/local/tmp/vowifi_forcer.log"

send_notif() {
  pm grant com.poco.opthelper android.permission.POST_NOTIFICATIONS 2>/dev/null
  am broadcast -a com.poco.opthelper.NOTIFY -n com.poco.opthelper/.NotificationReceiver \
      --es title "$1" --es msg "$2" 2>/dev/null
}

apply_wifi_pref() {
  content update --uri content://telephony/siminfo --bind wfc_ims_enabled:i:1 --bind wfc_ims_mode:i:2 --bind wfc_ims_roaming_mode:i:2 2>/dev/null
}

apply_cell_pref() {
  content update --uri content://telephony/siminfo --bind wfc_ims_enabled:i:1 --bind wfc_ims_mode:i:1 2>/dev/null
}

current_override="$(cat "$OVERRIDE_FILE" 2>/dev/null)"

if [ "$current_override" = "1" ]; then
  # Currently Forced -> Toggle to Normal (Cellular Preferred)
  rm -f "$OVERRIDE_FILE" 2>/dev/null
  echo "NORMAL" > "$STATE_FILE"
  apply_cell_pref
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] Action button: Switched to Cellular Preferred (Stock)" >> "$LOG_FILE"
  send_notif "VoWiFi Sentinel" "VoWiFi Mode: Normal (Cellular Preferred) restored."
  echo "VoWiFi Mode: Normal (Cellular Preferred) restored."
else
  # Toggle to Force Wi-Fi Preferred
  echo "1" > "$OVERRIDE_FILE"
  echo "FORCED_WIFI_PREF" > "$STATE_FILE"
  apply_wifi_pref
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] Action button: Manually Forced Wi-Fi Preferred (Mode 2)" >> "$LOG_FILE"
  send_notif "VoWiFi Sentinel" "VoWiFi Mode: LOCKED to Wi-Fi Preferred (Airtel & Jio active)."
  echo "VoWiFi Mode: LOCKED to Wi-Fi Preferred active."
fi

exit 0
