#!/system/bin/sh
# ==============================================================================
# service.sh - Main Orchestrator for Poco X7 Pro (rodin) Optimizer Suite
# Target: Xiaomi Poco X7 Pro (MediaTek Dimensity 8400-Ultra / HyperOS 2.0)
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

log_info() {
    echo "[$(date +%H:%M:%S)] $1" >> "$LOG_FILE"
}

# Source reusable defensive helpers
if [ -f "$MODDIR/scripts/lib.sh" ]; then
    . "$MODDIR/scripts/lib.sh"
else
    log_info "! [ERROR] scripts/lib.sh not found!"
    exit 1
fi

# Wait for boot completion unless in dry-run mode
if [ "$DRY_RUN" -eq 0 ]; then
    while [ "$(getprop sys.boot_completed)" != "1" ]; do
        sleep 2
    done
fi

log_info "Boot complete detected. Applying optimization components..."

# Sequentially execute modular component scripts
for script in "$MODDIR"/scripts/[0-9][0-9]-*.sh; do
    if [ -f "$script" ]; then
        log_info "-> Running: $(basename "$script")"
        . "$script"
    fi
done

log_info "=== [$MODNAME] All Optimization Components Applied Successfully ==="
exit 0
