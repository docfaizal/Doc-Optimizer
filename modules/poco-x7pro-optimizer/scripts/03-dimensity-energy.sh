#!/system/bin/sh
# ==============================================================================
# scripts/03-dimensity-energy.sh - MediaTek Dimensity 8400-Ultra EAS & GPU Tuning
# Target: Poco X7 Pro (rodin / mt6899)
# ==============================================================================

log_info "--- [03] Tuning Dimensity 8400-Ultra CPU/GPU Energy Models ---"

# 1. CPU Schedutil Extension (sugov_ext) Rate Limits
# Policy0: Efficiency cluster (cores 0-3)
write_val "/sys/devices/system/cpu/cpufreq/policy0/sugov_ext/down_rate_limit_us" "1500"
write_val "/sys/devices/system/cpu/cpufreq/policy0/sugov_ext/up_rate_limit_us" "500"

# Policy4: Mid cluster (cores 4-6)
write_val "/sys/devices/system/cpu/cpufreq/policy4/sugov_ext/down_rate_limit_us" "2000"

# Policy7: Prime Cortex-A725 core (core 7)
write_val "/sys/devices/system/cpu/cpufreq/policy7/sugov_ext/down_rate_limit_us" "3000"

# 2. Energy Aware Scheduler (EAS) uclamp Background Capacity Cap
# Restricts background tasks to 25% compute, keeping them off prime cores
write_val "/dev/cpuctl/background/cpu.uclamp.max" "25"
write_val "/dev/cpuctl/background/cpu.uclamp.min" "0"

# 3. MediaTek GED (Graphics Execution Daemon) Mali GPU DVFS
write_val "/sys/kernel/ged/hal/gpu_idle" "1"
write_val "/sys/module/ged/parameters/ged_smart_boost" "1"
write_val "/sys/kernel/ged/hal/dvfs_margin_value" "10"

# 4. Virtual Memory Tunables (Safe DirtyFrag-compatible settings)
# NEVER touch /proc/sys/vm/drop_caches!
write_val "/proc/sys/vm/stat_interval" "60"
write_val "/proc/sys/vm/dirty_ratio" "14"
write_val "/proc/sys/vm/dirty_expire_centisecs" "2000"

log_info "[OK] Dimensity 8400-Ultra energy tunables applied"
