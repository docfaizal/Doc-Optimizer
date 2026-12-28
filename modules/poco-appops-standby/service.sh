#!/system/bin/sh
# ==============================================================================
# service.sh - Boot Orchestrator for Poco AppOps Standby Suite
# Target: Poco X7 Pro (rodin) / HyperOS 2.0 (Android 15)
# Safety: Strictly RAM-only (No physical partition writes, AVB / vbmeta safe)
# ==============================================================================

MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"
DRY_RUN=0

if [ "$1" = "--dry-run" ]; then
    DRY_RUN=1
    LOG_FILE="/data/local/tmp/${MODNAME}_dryrun.log"
else
    LOG_FILE="/data/local/tmp/${MODNAME}.log"
fi

echo "=== [$MODNAME] Execution Started: $(date) (DRY_RUN=$DRY_RUN) ===" > "$LOG_FILE"

# Source reusable defensive helpers
if [ -f "$MODDIR/scripts/lib.sh" ]; then
    . "$MODDIR/scripts/lib.sh"
else
    echo "! [ERROR] scripts/lib.sh not found!" >> "$LOG_FILE"
    exit 1
fi

# Wait for boot completion unless in dry-run mode
if [ "$DRY_RUN" -eq 0 ]; then
    while [ "$(getprop sys.boot_completed)" != "1" ]; do
        sleep 2
    done
fi

log_info "Boot complete detected. Applying AppOps and Doze standby policies..."

# Execute modular component scripts
for script in "$MODDIR"/scripts/[0-9][0-9]-*.sh; do
    if [ -f "$script" ]; then
        log_info "-> Running: $(basename "$script")"
        . "$script"
    fi
done

log_info "=== [$MODNAME] All Standby Policies Applied Successfully ==="

# Post clean status notification on boot/soft-reboot via Doc Optimizer app
if [ "$DRY_RUN" -eq 0 ]; then
    pm grant com.poco.opthelper android.permission.POST_NOTIFICATIONS 2>/dev/null
    am broadcast -a com.poco.opthelper.NOTIFY -n com.poco.opthelper/.NotificationReceiver \
        --es title "Doc Optimizer" \
        --es msg "AppOps Standby Policies & Kernel Tweaks Applied. Standby Bucket: Restricted." 2>/dev/null
    # Self-healing alarm re-arm after EVERY boot (v1.2.3): any reboot - including
    # `ksud soft-reboot` - clears AlarmManager, and HyperOS does NOT deliver
    # BOOT_COMPLETED to this app even with stopped=false (observed 2026-11-28,
    # AGENTS 5.8 lesson: the 07:00 chain died silently post-soft-reboot). The
    # explicit -n component broadcast always delivers; DriftGuard re-arms
    # idempotently (07:00 exact night snapshot + 12h census).
    am broadcast -a android.intent.action.PACKAGE_REPLACED \
        -d package:com.poco.opthelper -n com.poco.opthelper/.DriftGuard 2>/dev/null
fi

exit 0
