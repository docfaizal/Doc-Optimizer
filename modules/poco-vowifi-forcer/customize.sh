#!/system/bin/sh
SKIPUNZIP=0

ui_print "- Installing VoWiFi Optimizer & Forcer..."
ui_print "- Device: Poco X7 Pro (MediaTek Dimensity 8400-Ultra)"
ui_print "- Target SSID: yb1-LAN"

touch "$MODPATH/skip_mount"
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755

ui_print "- Setting permissions completed."
ui_print "- Ready! VoWiFi will enforce Mode 2 (Wi-Fi Preferred, dual-bound)."
