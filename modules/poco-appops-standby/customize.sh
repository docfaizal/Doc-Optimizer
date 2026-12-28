#!/system/bin/sh
# ==============================================================================
# customize.sh - Sourced by KernelSU Manager during module installation
# Target: Poco X7 Pro (HyperOS Temp-Root Mode)
# ==============================================================================

ui_print "================================================"
ui_print " Installing: $MODID"
ui_print " Target: Poco X7 Pro (Universal AppOps Standby)"
ui_print " Mode: 100% RAM-Only (AVB / vbmeta Safe)"
ui_print "================================================"

# 1. Hard safety check: RAM-only module must not ship unexpected mount folders
for dir in system vendor product system_ext odm oem; do
    if [ -d "$MODPATH/$dir" ]; then
        ui_print "! [SAFETY] Removing unexpected mount directory in RAM-only module: $dir"
        rm -rf "$MODPATH/$dir"
    fi
done

# 2. Force create skip_mount marker
touch "$MODPATH/skip_mount"

# 2b. Ensure control files exist. kill-list ships EMPTY (no jailed apps);
#     netpolicy lock stays OFF (no flag file) until enabled from the app.
#     whitelist.txt = the SINGLE SOURCE of protected apps (starter ships with
#     the module; the Doc Optimizer whitelist manager overwrites it at sync).
#     It must never be missing - scripts 01/02 fall back to empty protection.
[ -f "$MODPATH/killlist.txt" ] || touch "$MODPATH/killlist.txt"
[ -f "$MODPATH/whitelist.txt" ] || touch "$MODPATH/whitelist.txt"

# 3. Set standard permissions
set_perm_recursive "$MODPATH" 0 0 0755 0644
for script in post-fs-data.sh service.sh action.sh uninstall.sh; do
    if [ -f "$MODPATH/$script" ]; then
        set_perm "$MODPATH/$script" 0 0 0755
    fi
done

if [ -d "$MODPATH/scripts" ]; then
    set_perm_recursive "$MODPATH/scripts" 0 0 0755 0755
fi

# 4. Auto-install Helper APK if bundled
if [ -f "$MODPATH/app/PocoOptHelper.apk" ]; then
    ui_print "- Installing Native Helper App (PocoOptHelper)..."
    pm install -r "$MODPATH/app/PocoOptHelper.apk" >/dev/null 2>&1
    if [ $? -eq 0 ]; then
        ui_print "  [OK] PocoOptHelper installed successfully!"
        am broadcast -a android.intent.action.PACKAGE_REPLACED \
            -d package:com.poco.opthelper \
            -n com.poco.opthelper/.DriftGuard >/dev/null 2>&1
        ui_print "  [OK] Re-armed Doc Optimizer alarms (DriftGuard)"
    else
        ui_print "  [INFO] Auto-install skipped; APK available in module folder."
    fi
fi

ui_print "- Mode: 100% RAM-Only (Zero physical partition writes)"
ui_print "- Protected: Banking, Messages, Telegram, Brave"
ui_print "- Tip: Tap [Action] in KernelSU Manager for live telemetry."
ui_print "================================================"
