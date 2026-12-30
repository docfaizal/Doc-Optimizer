#!/system/bin/sh
# ==============================================================================
# service.sh - Thin Boot Entrypoint for Poco AppOps Standby Engine (Temp-Root)
# Target: Poco X7 Pro (rodin) / HyperOS 3-4 + Sesame/GhostLock
# Safety: Strictly RAM-only (No physical partition writes, AVB / vbmeta safe)
# ==============================================================================

MODDIR="${0%/*}"
if [ "$1" = "--dry-run" ]; then
    exec sh "$MODDIR/scripts/harden.sh" --boot --dry-run
fi
exec sh "$MODDIR/scripts/harden.sh" --boot
