#!/system/bin/sh
# Poco X7 Pro (HyperOS) - VoWiFi Optimizer & SSID Sentinel Daemon
# Target SSID: "yb1-LAN" (Home Wi-Fi)
# Failsafe: Uses Mode 2 (Wi-Fi Preferred). Never uses Mode 0 (which violates carrier config & crashes MTK RIL).

TARGET_SSID="yb1-LAN"
STATE_FILE="/data/local/tmp/vowifi_forcer.state"
OVERRIDE_FILE="/data/local/tmp/vowifi_manual_override"
LOG_FILE="/data/local/tmp/vowifi_forcer.log"
PID_FILE="/data/local/tmp/vowifi_forcer.pid"

log_msg() {
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] $1" >> "$LOG_FILE"
}

send_notif() {
  notif_title="$1"
  notif_msg="$2"
  pm grant com.poco.opthelper android.permission.POST_NOTIFICATIONS 2>/dev/null
  am broadcast -a com.poco.opthelper.NOTIFY -n com.poco.opthelper/.NotificationReceiver \
      --es title "$notif_title" --es msg "$notif_msg" 2>/dev/null
}

apply_vowifi_pref() {
  # Mode 2 = Wi-Fi Preferred (fully compliant with Indian CarrierConfig, keeps cellular standby, zero RIL crash)
  content update --uri content://telephony/siminfo --bind wfc_ims_enabled:i:1 --bind wfc_ims_mode:i:2 --bind wfc_ims_roaming_mode:i:2 2>/dev/null
}

apply_cellular_pref() {
  # Mode 1 = Cellular Preferred (stock default when outside home Wi-Fi)
  content update --uri content://telephony/siminfo --bind wfc_ims_enabled:i:1 --bind wfc_ims_mode:i:1 2>/dev/null
}

# 0. Single-Instance Enforcement & Zombie Daemon Cleanup:
current_pid="$$"
if [ -f "$PID_FILE" ]; then
  old_pid="$(cat "$PID_FILE" 2>/dev/null)"
  if [ -n "$old_pid" ] && [ "$old_pid" != "$current_pid" ] && [ -d "/proc/$old_pid" ]; then
    kill -9 "$old_pid" 2>/dev/null
  fi
fi

for p in $(pgrep -f "poco_vowifi_forcer/service.sh" 2>/dev/null); do
  if [ "$p" != "$current_pid" ]; then
    kill -9 "$p" 2>/dev/null
  fi
done

echo "$current_pid" > "$PID_FILE"
log_msg "VoWiFi Sentinel Daemon started (PID: $current_pid)"

# 1. Wait for Android boot completion
until [ "$(getprop sys.boot_completed)" = "1" ]; do
  sleep 2
done

# 2. Baseband Stabilization Guard:
# Do NOT touch telephony database during boot. Allow MTK RIL modem to attach undisturbed.
log_msg "System boot complete. Allowing baseband 45s to attach undisturbed..."
sleep 45
log_msg "Baseband stabilized. Sentinel active."

while true; do
  # Check for manual user override
  if [ -f "$OVERRIDE_FILE" ]; then
    override_val="$(cat "$OVERRIDE_FILE" 2>/dev/null)"
    current_state="$(cat "$STATE_FILE" 2>/dev/null)"
    
    if [ "$override_val" = "1" ] && [ "$current_state" != "FORCED_WIFI_PREF" ]; then
      log_msg "Manual override active: Enforcing Wi-Fi Preferred (Mode 2)"
      apply_vowifi_pref
      echo "FORCED_WIFI_PREF" > "$STATE_FILE"
      send_notif "VoWiFi Sentinel" "Manual Override: Wi-Fi Preferred active on all networks."
    elif [ "$override_val" = "0" ] && [ "$current_state" != "NORMAL_CELL_PREF" ]; then
      log_msg "Manual override active: Setting Cellular Preferred (Mode 1)"
      apply_cellular_pref
      echo "NORMAL_CELL_PREF" > "$STATE_FILE"
      send_notif "VoWiFi Sentinel" "Manual Override: Cellular Preferred restored."
    fi
    sleep 25
    continue
  fi

  # Auto SSID Detection Mode
  current_ssid="$(cmd wifi status 2>/dev/null | grep 'Wifi is connected to' | head -n 1 | cut -d '"' -f 2)"
  current_state="$(cat "$STATE_FILE" 2>/dev/null)"

  if [ "$current_ssid" = "$TARGET_SSID" ]; then
    if [ "$current_state" != "WIFI_PREF" ]; then
      log_msg "Connected to $TARGET_SSID. Enforcing Wi-Fi Calling Preferred (Mode 2) on Airtel & Jio."
      apply_vowifi_pref
      echo "WIFI_PREF" > "$STATE_FILE"
      send_notif "VoWiFi Sentinel" "Connected to ${TARGET_SSID}. VoWiFi locked to Wi-Fi Preferred."
    fi
  else
    if [ "$current_state" = "WIFI_PREF" ]; then
      log_msg "Left $TARGET_SSID (Current SSID: '$current_ssid'). Restoring Normal Mode."
      apply_cellular_pref
      echo "NORMAL" > "$STATE_FILE"
      send_notif "VoWiFi Sentinel" "Left ${TARGET_SSID}. Restored Normal Network Preferred."
    fi
  fi

  sleep 25
done
