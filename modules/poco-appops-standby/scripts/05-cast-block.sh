#!/system/bin/sh
# ==============================================================================
# scripts/05-cast-block.sh - Kernel-level Cast/mDNS block (DORMANT by default)
# Target: Poco X7 Pro (rodin) / HyperOS 2.0 (Android 15)
#
# GMS cannot undo iptables (unlike appops, which it re-grants in real time -
# verified 2026-11-06). Rules match ONLY multicast destinations for GMS's uid:
#   224.0.0.251 (mDNS IPv4) / ff02::fb (mDNS IPv6)
# Private DNS / DoT (unicast tcp/853) and FCM push are completely unaffected.
#
# DORMANT unless the flag file exists (created by the Doc Optimizer POWER tab):
#   /data/adb/modules/poco_appops_standby/cast_blocked
# ==============================================================================

DRY_RUN="${DRY_RUN:-0}"
FLAG="/data/adb/modules/poco_appops_standby/cast_blocked"

if ! command -v log_info >/dev/null 2>&1; then
    log_info() {
        echo "[$(date +%H:%M:%S)] $1"
    }
fi

if [ ! -f "$FLAG" ]; then
    log_info "[SKIP] Cast block disabled by user - no rules applied"
    return 0 2>/dev/null || exit 0
fi

UID_GMS="$(pm list packages -U 2>/dev/null | grep 'package:com.google.android.gms ' | grep -oE 'uid:[0-9]+' | cut -d: -f2)"
if [ -z "$UID_GMS" ]; then
    log_info "[SKIP] GMS uid not found"
    return 0 2>/dev/null || exit 0
fi

for ipt in iptables ip6tables; do
    if command -v "$ipt" >/dev/null 2>&1; then
        if [ "$ipt" = "iptables" ]; then DST="224.0.0.251"; else DST="ff02::fb"; fi
        if ! "$ipt" -C OUTPUT -m owner --uid-owner "$UID_GMS" -d "$DST" -j DROP 2>/dev/null; then
            "$ipt" -I OUTPUT -m owner --uid-owner "$UID_GMS" -d "$DST" -j DROP 2>/dev/null
            log_info "[OK] mDNS block: uid $UID_GMS -> $DST DROP ($ipt)"
        else
            log_info "[SKIP] mDNS block already present ($ipt)"
        fi
    fi
done

log_info "[OK] Cast block pass complete"
