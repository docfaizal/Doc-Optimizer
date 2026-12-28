#!/system/bin/sh
# Restore default VoWiFi mode (Wi-Fi Preferred)
content update --uri content://telephony/siminfo --bind wfc_ims_mode:i:2 --where "_id=1" 2>/dev/null
content update --uri content://telephony/siminfo --bind wfc_ims_mode:i:2 --where "_id=2" 2>/dev/null

cmd phone ims disable -s 0 2>/dev/null
sleep 1
cmd phone ims enable -s 0 2>/dev/null
cmd phone ims disable -s 1 2>/dev/null
sleep 1
cmd phone ims enable -s 1 2>/dev/null

rm -f /data/local/tmp/vowifi_manual_override /data/local/tmp/vowifi_forcer.state /data/local/tmp/vowifi_forcer.log 2>/dev/null
exit 0
