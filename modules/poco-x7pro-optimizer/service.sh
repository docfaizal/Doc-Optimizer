#!/system/bin/sh
# ==============================================================================
# service.sh - Boot Orchestrator for Poco X7 Pro (rodin) Optimizer (Temp-Root)
# Target: Xiaomi Poco X7 Pro (Dimensity 8400-Ultra / HyperOS 3-4 + GhostLock)
# Safety: Strictly RAM-only (No physical partition writes, AVB / vbmeta safe)
# ==============================================================================

MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"
DRY_RUN=0
OPT_STATE_DIR="/data/local/tmp/poco_optimizer/state"
LOCK_DIR="$OPT_STATE_DIR/${MODNAME}.lock"

OPT_LOG_DIR="/data/local/tmp/poco_optimizer/logs"
mkdir -p "$OPT_LOG_DIR" 2>/dev/null
if [ "$1" = "--dry-run" ]; then
    DRY_RUN=1
    LOG_FILE="$OPT_LOG_DIR/${MODNAME}_dryrun.log"
else
    LOG_FILE="$OPT_LOG_DIR/${MODNAME}.log"
fi

echo "=== [$MODNAME] Execution Started: $(date 2>/dev/null) (DRY_RUN=$DRY_RUN) ===" > "$LOG_FILE"

log_info() {
    echo "[$(date +%H:%M:%S 2>/dev/null)] $1" >> "$LOG_FILE"
}

if [ "$DRY_RUN" -eq 0 ]; then
    mkdir -p "$OPT_STATE_DIR" 2>/dev/null
    _boot_id="unknown"
    [ -r /proc/sys/kernel/random/boot_id ] && _boot_id="$(tr -d ' \t\r\n' < /proc/sys/kernel/random/boot_id 2>/dev/null)"
    if ! mkdir "$LOCK_DIR" 2>/dev/null; then
        _own="$(cat "$LOCK_DIR/owner" 2>/dev/null)"
        _opid="${_own%%|*}"
        _oboot="${_own#*|}"
        if [ "$_oboot" != "$_boot_id" ] || { [ -n "$_opid" ] && ! kill -0 "$_opid" 2>/dev/null; }; then
            rm -rf "$LOCK_DIR" 2>/dev/null
            mkdir "$LOCK_DIR" 2>/dev/null || exit 0
        else
            log_info "[LOCK] Already running (PID $_opid); skipping"
            exit 0
        fi
    fi
    printf '%s|%s\n' "$$" "$_boot_id" > "$LOCK_DIR/owner" 2>/dev/null
    trap 'rm -rf "$LOCK_DIR" 2>/dev/null' EXIT INT TERM
fi

# Source reusable defensive helpers
if [ -f "$MODDIR/scripts/lib.sh" ]; then
    . "$MODDIR/scripts/lib.sh"
else
    log_info "! [ERROR] scripts/lib.sh not found!"
    exit 1
fi

# Bounded wait for boot_completed + binder readiness (5s ticks, max 120s)
if [ "$DRY_RUN" -eq 0 ]; then
    _t=0
    while [ "$_t" -lt 24 ]; do
        if [ "$(getprop sys.boot_completed 2>/dev/null)" = "1" ] && cmd package list packages android >/dev/null 2>&1; then
            break
        fi
        sleep 5
        _t=$((_t + 1))
    done
fi

log_info "Boot settle complete. Applying optimization components..."

for script in "$MODDIR"/scripts/[0-9][0-9]-*.sh; do
    if [ -f "$script" ]; then
        log_info "-> Running: $(basename "$script")"
        . "$script"
    fi
done

log_info "=== [$MODNAME] All Optimization Components Applied Successfully ==="
exit 0
