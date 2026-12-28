#!/system/bin/sh
# ==============================================================================
# customize.sh - Sourced by KernelSU Manager during module ZIP installation
# NOTE: Do NOT call 'exit' in this script; KernelSU sources it in its own shell.
# Target: Poco X7 Pro (HyperOS Temp-Root Mode)
# ==============================================================================

ui_print "================================================"
ui_print " Installing: $MODID"
ui_print " Target: Poco X7 Pro (rodin / Dimensity 8400-Ultra)"
ui_print " Mode: 100% RAM-Only (AVB / vbmeta Safe)"
ui_print "================================================"

# 1. Hard safety check: RAM-only module must not ship unexpected mount folders
for dir in system vendor product system_ext odm oem; do
    if [ -d "$MODPATH/$dir" ]; then
        ui_print "! [SAFETY] Removing unexpected mount directory in RAM-only module: $dir"
        rm -rf "$MODPATH/$dir"
    fi
done

# 2. Force create skip_mount marker so KernelSU skips OverlayFS mounting
touch "$MODPATH/skip_mount"

# 3. Set standard permissions (0755 for scripts, 0644 for configs/web)
set_perm_recursive "$MODPATH" 0 0 0755 0644
for script in post-fs-data.sh service.sh action.sh uninstall.sh; do
    if [ -f "$MODPATH/$script" ]; then
        set_perm "$MODPATH/$script" 0 0 0755
    fi
done

if [ -d "$MODPATH/scripts" ]; then
    set_perm_recursive "$MODPATH/scripts" 0 0 0755 0755
fi

ui_print "- Mode: 100% RAM-Only (Zero physical partition writes)"
ui_print "- Interactive Features:"
ui_print "  * [Action] Tap Action in KernelSU Manager:"
ui_print "    - Vol UP   -> Dynamic 60-120Hz + Re-apply optimizations"
ui_print "    - Vol DOWN -> 60Hz Power Saver + Re-apply optimizations"
ui_print "    - Timeout  -> Keep profile & show diagnostic telemetry"
ui_print "================================================"
