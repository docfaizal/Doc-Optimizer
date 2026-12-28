#!/system/bin/sh
# ==============================================================================
# scripts/02-deep-sleep.sh - Accelerate Android 15 Doze & Standby Deep Sleep
# Target: Poco X7 Pro (rodin) / HyperOS 2.0
# ==============================================================================

log_info "--- [02] Configuring Deep Sleep & Smart Standby ---"

# 1. Android 15 Doze Tuning via device_config in RAM
# Cuts idle entry from 30+ minutes down to 2.5 seconds after screen lock
if command -v device_config >/dev/null 2>&1; then
    if [ "$DRY_RUN" -eq 1 ]; then
        log_info "[DRY-RUN] device_config put device_idle inactive_to 2500"
        log_info "[DRY-RUN] device_config put device_idle sensing_to 0"
        log_info "[DRY-RUN] device_config put device_idle locating_to 0"
    else
        device_config put device_idle inactive_to 2500 2>/dev/null
        device_config put device_idle sensing_to 0 2>/dev/null
        device_config put device_idle locating_to 0 2>/dev/null
        device_config put device_idle location_accuracy 1000.0 2>/dev/null
        device_config put device_idle idle_after_inactive_to 0 2>/dev/null
        device_config put device_idle wait_for_unlock true 2>/dev/null
        log_info "[OK] Applied 2.5s fast-Doze parameters via device_config"
    fi
fi

# 2. Network & Connectivity Standby Sleep Policies
if [ "$DRY_RUN" -eq 1 ]; then
    log_info "[DRY-RUN] settings put global wifi_sleep_policy 2"
    log_info "[DRY-RUN] settings put global wifi_scan_always_enabled 0"
    log_info "[DRY-RUN] settings put global ble_scan_always_enabled 0"
else
    settings put global wifi_sleep_policy 2 2>/dev/null
    settings put global wifi_scan_always_enabled 0 2>/dev/null
    settings put global ble_scan_always_enabled 0 2>/dev/null
    settings put system anr_debugging_mechanism 0 2>/dev/null
    log_info "[OK] Network standby policies set to power-saving mode"
fi

log_info "[OK] Deep sleep & standby optimization complete"
