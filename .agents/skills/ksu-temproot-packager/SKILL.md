---
name: ksu-temproot-packager
description: Complete blueprint and packaging workflow for creating KernelSU-Next modules — both RAM-only optimizer modules and NoMount systemless-mount modules — for Poco X7 Pro (rodin, MediaTek Dimensity 8400-Ultra) running HyperOS 3 + Sesame/GhostLock temporary root.
---

# Multi-Module KernelSU Temp-Root Architect & Packager

## 1. Multi-Module Workspace Architecture
Never hardcode a single module in the project root. Every module requested by the user MUST be created inside its own dedicated directory under `modules/<module-slug>/`, and compiled into `dist/<module-slug>.zip` using `verify_and_build.bat`:

```text
Poco X7 Pro/
├── AGENTS.md                                      # Always-On Temp-Root, NoMount & AVB Safety Rules
├── verify_and_build.bat                           # Universal Syntax, Safety, LF & ZIP Builder
└── modules/
    ├── hyperos-log-killer/                        # Example 1: RAM-Only Module (uses skip_mount)
    │   ├── module.prop
    │   ├── skip_mount
    │   ├── customize.sh
    │   ├── post-fs-data.sh
    │   ├── service.sh
    │   ├── action.sh
    │   └── uninstall.sh
    ├── systemless-overlay-mod/                    # Example 2: NoMount Systemless Module (NO skip_mount)
    │   ├── module.prop
    │   ├── customize.sh
    │   ├── system.prop
    │   ├── system/
    │   │   └── product/overlay/...
    │   └── uninstall.sh
    └── smart-battery-opt/                         # Example 3: Modular RAM-Only Layout
        ├── module.prop
        ├── skip_mount
        ├── customize.sh
        ├── service.sh
        ├── action.sh
        ├── uninstall.sh
        └── scripts/
            ├── 01_cpu_sugov.sh
            ├── 02_eas_uclamp.sh
            ├── 03_ged_gpu.sh
            ├── 04_display_hz.sh
            └── 05_network_jail.sh
```

---

## 2. File-by-File Annotated Blueprints
When generating a new module inside `modules/<module-slug>/`, use these exact annotated templates.

### Blueprint A: `module.prop` (Module Metadata)
*Rules: No spaces around `=`. Keep `id` strictly alphanumeric + underscores (`a-z`, `0-9`, `_`). Must use LF (`\n`) line endings.*
```ini
id=poco_x7pro_<module_slug>
name=Poco X7 Pro - <Readable Module Name> (Temp-Root Safe)
version=v1.0.0
versionCode=100
author=DrFaizal
description=<Concise of summary tweaks>. 100% RAM-only for Sesame/GhostLock + KernelSU. Tap [Action] to re-apply anytime.
```

### Blueprint B: `skip_mount` (RAM-Only vs. NoMount Systemless Modules)
*Rules:*
- **RAM-Only modules** (tunables, `resetprop`, `appops`, `iptables`, no file replacements): MUST include an empty (0-byte) `skip_mount` file so KernelSU-Next/NoMount skips VFS redirection.
- **Systemless-Mount modules** (shipping `$MODPATH/system/...` or `$MODPATH/{product,system_ext,vendor,odm}/...` for **NoMount**): MUST **OMIT** `skip_mount` so `nomount-android15-6.6.ko` redirects those paths at runtime.

### Blueprint C: `customize.sh` (Installation Guard & Permission Setter)
*Rules: Sourced (not executed directly) by the KernelSU-Next installer. Do NOT put `exit 0` at the end of `customize.sh` or it will abort KernelSU's post-install steps.*

#### Variant C1 — RAM-Only Modules (Default for Optimizers)
```sh
#!/system/bin/sh
# ==============================================================================
# customize.sh - Sourced by KernelSU-Next during RAM-only module installation
# NOTE: Do NOT call 'exit' in this script; KernelSU sources it in its own shell.
# ==============================================================================

ui_print "================================================"
ui_print " Installing: $MODID"
ui_print " Target: Poco X7 Pro (rodin / HyperOS Temp-Root)"
ui_print "================================================"

# 1. Hard safety check: RAM-only modules must not ship unexpected mount trees
for dir in system vendor product system_ext odm; do
    if [ -d "$MODPATH/$dir" ]; then
        ui_print "! [SAFETY] Removing unexpected mount directory in RAM-only module: $dir"
        rm -rf "$MODPATH/$dir"
    fi
done

# 2. Force create skip_mount marker (no NoMount redirection needed)
touch "$MODPATH/skip_mount"

# 3. Set standard permissions (0755 for directories/scripts, 0644 for configs)
set_perm_recursive "$MODPATH" 0 0 0755 0644
for script in post-fs-data.sh service.sh action.sh uninstall.sh; do
    if [ -f "$MODPATH/$script" ]; then
        set_perm "$MODPATH/$script" 0 0 0755
    fi
done

ui_print "- Mode: 100% RAM-Only (Zero physical partition writes)"
ui_print "- Tip: Tap [Action] in KernelSU-Next anytime to re-apply or view logs."
ui_print "================================================"
```

#### Variant C2 — NoMount Systemless-Mount Modules
*Use ONLY when the module intentionally ships replacement files under `$MODPATH/system/...` (or `$MODPATH/{product,system_ext,vendor,odm}/...`). Never remount physical `erofs` partitions as `rw`, never ship `metamodule=true`, and never write to `/dev/block/*`.*
```sh
#!/system/bin/sh
# ==============================================================================
# customize.sh - Sourced by KernelSU-Next during NoMount systemless installation
# NOTE: Do NOT call 'exit' in this script; KernelSU sources it in its own shell.
# ==============================================================================

ui_print "================================================"
ui_print " Installing: $MODID (NoMount Systemless)"
ui_print " Target: Poco X7 Pro (rodin / KernelSU-Next + NoMount)"
ui_print "================================================"

# 1. Ensure skip_mount is NOT present so NoMount redirects $MODPATH/{system,...}
rm -f "$MODPATH/skip_mount"

# 2. Set standard permissions (0755 dirs/bins, 0644 files/APKs/overlays)
set_perm_recursive "$MODPATH" 0 0 0755 0644
for script in post-fs-data.sh service.sh boot-completed.sh action.sh uninstall.sh; do
    if [ -f "$MODPATH/$script" ]; then
        set_perm "$MODPATH/$script" 0 0 0755
    fi
done

ui_print "- Mode: Systemless VFS redirection via NoMount (no EROFS/AVB writes)"
ui_print "- IMPORTANT: Use SOFT REBOOT (not Full Reboot) to activate Zygote/APK mounts."
ui_print "================================================"
```

### Blueprint D: `post-fs-data.sh` (Optional Early RAM Property Hook)
*Rules: Only include if early `resetprop -n` changes are needed. Under Sesame/GhostLock temp-root, root is achieved post-boot in userland, so keep this lightweight and non-blocking (must finish in under 5 seconds).*
```sh
#!/system/bin/sh
# ==============================================================================
# post-fs-data.sh - Early RAM property overrides (Non-blocking)
# On Sesame/GhostLock Temp-Root, avoid heavy logic here; place main logic in service.sh
# ==============================================================================
MODDIR="${0%/*}"

# Example: Silence early logd/traced properties in RAM only (-n skips persistent storage)
if command -v resetprop >/dev/null 2>&1; then
    resetprop -n persist.traced.enable 0 2>/dev/null
fi
```

### Blueprint E: `service.sh` (Core Idempotent RAM-Only Engine)
*Rules: Must be 100% idempotent (safe to run multiple times without spawning duplicate loops). Must support `--dry-run` so the user or ADB MCP can test without changing live kernel states.*
```sh
#!/system/bin/sh
# ==============================================================================
# service.sh - Main RAM-Only Optimization Engine (Idempotent & Dry-Run Ready)
# Target: Xiaomi Poco X7 Pro (MediaTek Dimensity 8400-Ultra / HyperOS)
# Safety: Strictly modifies volatile RAM (/proc, /sys, resetprop -n, runtime cmd)
# ==============================================================================

MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"
DRY_RUN=0

# Check if invoked in Dry-Run verification mode
if [ "$1" = "--dry-run" ]; then
    DRY_RUN=1
    LOG_FILE="/data/local/tmp/${MODNAME}_dryrun.log"
else
    LOG_FILE="/data/local/tmp/${MODNAME}.log"
fi

# Initialize fresh log header
echo "=== [$MODNAME] Execution Started: $(date) (DRY_RUN=$DRY_RUN) ===" > "$LOG_FILE"

log_info() {
    echo "[$(date +%H:%M:%S)] $1" >> "$LOG_FILE"
}

# ------------------------------------------------------------------------------
# HELPER 1: write_val <sysfs_or_procfs_path> <value>
# Safely checks if kernel node exists before unlocking permissions in RAM and writing.
# Prevents errors on MediaTek Dimensity 8400-Ultra specific paths.
# ------------------------------------------------------------------------------
write_val() {
    target="$1"
    val="$2"
    if [ -e "$target" ]; then
        cur="$(cat "$target" 2>/dev/null | head -n 1)"
        if [ "$DRY_RUN" -eq 1 ]; then
            log_info "[DRY-RUN] Write '$val' -> $target (Current: '$cur')"
        else
            chmod 0644 "$target" 2>/dev/null
            if echo "$val" > "$target" 2>/dev/null; then
                log_info "[OK] Wrote '$val' -> $target (Was: '$cur')"
            else
                log_info "[DENIED] Could not write '$val' -> $target"
            fi
        fi
    else
        log_info "[SKIP] Kernel node does not exist: $target"
    fi
}

# ------------------------------------------------------------------------------
# HELPER 2: set_prop_ram <property_name> <value>
# Uses 'resetprop -n' to update Android properties purely in RAM memory without
# triggering persistent property file writes where risky.
# ------------------------------------------------------------------------------
set_prop_ram() {
    prop="$1"
    val="$2"
    if command -v resetprop >/dev/null 2>&1; then
        cur="$(getprop "$prop" 2>/dev/null)"
        if [ "$DRY_RUN" -eq 1 ]; then
            log_info "[DRY-RUN] resetprop -n $prop '$val' (Current: '$cur')"
        else
            resetprop -n "$prop" "$val" 2>/dev/null
            log_info "[OK] Prop $prop = '$val' (Was: '$cur')"
        fi
    else
        log_info "[WARN] resetprop not found in PATH"
    fi
}

# ------------------------------------------------------------------------------
# HELPER 3: stop_service_ram <init_service_name>
# Safely stops battery/UFS-draining background daemons (e.g., logd, statsd, miuibooster)
# in RAM without touching system binaries on disk.
# ------------------------------------------------------------------------------
stop_service_ram() {
    svc="$1"
    state="$(getprop "init.svc.$svc" 2>/dev/null)"
    if [ -n "$state" ]; then
        if [ "$DRY_RUN" -eq 1 ]; then
            log_info "[DRY-RUN] Would stop service '$svc' (Current state: $state)"
        else
            stop "$svc" 2>/dev/null
            set_prop_ram "ctl.stop" "$svc"
            log_info "[OK] Stopped daemon '$svc' in RAM (Was: $state)"
        fi
    else
        log_info "[SKIP] Service '$svc' not present on this ROM"
    fi
}

# Wait for Android boot completion before applying live tweaks
if [ "$DRY_RUN" -eq 0 ]; then
    while [ "$(getprop sys.boot_completed)" != "1" ]; do
        sleep 2
    done
fi

# ==============================================================================
# MODULE-SPECIFIC HYPEROS & DIMENSITY 8400-ULTRA TWEAKS GO BELOW THIS LINE
# NEVER use 'echo 1', 'echo 2', or 'echo 3' > /proc/sys/vm/drop_caches (conservative hygiene; mandatory on DirtyFrag-class exploits!)
# ==============================================================================

log_info "Applying module tweaks..."

# [AGENT: Insert module-specific write_val, set_prop_ram, or stop_service_ram calls here]

log_info "=== [$MODNAME] Execution Finished Successfully ==="
exit 0
```

### Blueprint F: `action.sh` (Interactive KernelSU Manager "Action" Button)
*Rules: Triggered when the user taps the "Action" button on the module card in KernelSU Manager. Re-runs `service.sh` on demand (crucial after re-running Sesame/GhostLock temp-root) and prints the log directly to the user's screen.*
```sh
#!/system/bin/sh
# ==============================================================================
# action.sh - Executed interactively when tapping [Action] in KernelSU Manager
# Allows instant re-application of tweaks after re-running Sesame/GhostLock temp-root.
# ==============================================================================

MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"
LOG_FILE="/data/local/tmp/${MODNAME}.log"

echo "=================================================="
echo " Poco X7 Pro Temp-Root Action: $MODNAME"
echo "=================================================="
echo "- Re-applying RAM-only optimizations now..."

sh "$MODDIR/service.sh"

echo ""
echo "--- Latest Execution Log ($LOG_FILE) ---"
if [ -f "$LOG_FILE" ]; then
    cat "$LOG_FILE"
else
    echo "! Log file not found."
fi
echo "=================================================="
echo "Done! Zero physical partitions modified."
exit 0
```

### Blueprint G: `uninstall.sh` (Clean Temp Log Removal)
*Rules: Cleans up temporary log files in `/data/local/tmp/` if the user uninstalls the module from KernelSU Manager.*
```sh
#!/system/bin/sh
# ==============================================================================
# uninstall.sh - Executed when the module is removed from KernelSU Manager
# (Note: A full reboot also resets all RAM tweaks automatically)
# ==============================================================================
MODDIR="${0%/*}"
MODNAME="$(basename "$MODDIR")"
rm -f "/data/local/tmp/${MODNAME}.log" "/data/local/tmp/${MODNAME}_dryrun.log" 2>/dev/null
```

### Blueprint H: Modular `scripts/*.sh` Subscripts
For larger modules with multiple tuning domains (CPU governor, EAS uclamp, GPU GED, display refresh rate, network firewalling), decompose the tuning logic into modular scripts inside a `scripts/` subfolder:
```sh
#!/system/bin/sh
# ==============================================================================
# scripts/01_cpu_sugov.sh - Subscript for CPU governor tuning
# Note: Executed or sourced by service.sh in POSIX sh mode
# ==============================================================================
# Inherits write_val, set_prop_ram, log_info, and DRY_RUN from service.sh
```

In `service.sh`, source or run modular scripts sequentially:
```sh
if [ -d "$MODDIR/scripts" ]; then
    for script in "$MODDIR"/scripts/*.sh; do
        if [ -f "$script" ]; then
            log_info "Running modular script: $(basename "$script")"
            . "$script"
        fi
    done
fi
```

In `customize.sh`, grant permissions to `scripts/`:
```sh
if [ -d "$MODPATH/scripts" ]; then
    set_perm_recursive "$MODPATH/scripts" 0 0 0755 0755
fi
```

---

## 3. Systemless Mounting Rules (NoMount on `rodin` / `mt6899`)

On stock HyperOS 3 (`OS3.0.304.0.WOJINXM`, kernel `6.6.118`, Android 16 userspace — previously HyperOS 2 `2.0.204.0.VOJINXM`), `/system`, `/system_ext`, `/product`, `/vendor`, `/odm`, `/mi_ext`, and `*_dlkm` are read-only **`erofs`** logical partitions inside `super`, protected by AVB / `dm-verity` on a locked bootloader (`/system` & `/system_ext`: `avb=vbmeta_system` + GSI pubkey chain; `/vendor` & `/product`: plain `avb`; `/mi_ext`: `avb=vbmeta`). Never remount them `rw` or write to `/dev/block/*`. Auxiliary fstab files also exist — `fstab.emmc` (eMMC fallback rows) and `fstab.enableswap` (`/dev/block/zram0` swap `zramsize=100%,swapprio=10`: **stock zram is defined here — modules must not rebuild it**); `fstab.mt6899` also raw-mounts `emmc` firmware partitions (`/vbmeta`, `apusys`, `mvpu_algo`, `spmfw`, `audio_dsp`, `pi_img`, `boot_para`, `odmdtbo`, `dtbo`, `connsys_*`, `otp`) — strictly read-only. The rescue partition mounts at `/mnt/rescue` (not `/cache`). Full verified layout: `AGENTS.md` §1.

Systemless mounting **IS** supported through the installed **NoMount** metamodule (`nomount-android15-6.6.ko`), subject to these packaging rules:

1. **Directory Layout:** Place replacement files under `$MODPATH/system/...` (or `$MODPATH/{product,system_ext,vendor,odm}/...`) and **omit** `skip_mount`. NoMount v2.3.1+ supports `.replace`, `.remove`, whiteouts, and symlinks.
2. **No Metamodule Conflicts:** Never set `metamodule=true` in `module.prop` and never hardcode OverlayFS or Magisk Magic Mount assumptions. Any shipped `.ko` must target `android15-6.6` (`arm64`).
3. **Temp-Root Timing & Soft Reboot:**
   - **Early-`init` files** (`*.rc` under `/system_ext/etc/init/`, `fstab.*`, `ueventd.rc`) are **NOT** re-parsed on Sesame/GhostLock late-load + soft reboot. Use `system.prop` (`resetprop`) or `service.sh` runtime hooks instead.
   - **Zygote / `system_server` files** (`framework.jar`, `services.jar`, system APKs, overlays, `privapp-permissions`) **require a soft reboot** (`ksud late-load --soft-reboot`) after NoMount injects them. Never instruct the user to do a Full Reboot to activate (a full reboot wipes temp root).
4. **Persistent `/data` Side Effects:** If `customize.sh` or scripts run `pm uninstall-system-updates`, `pm install`, `pm disable`, `settings put`, or `cmd overlay`, document them clearly — those changes persist on `/data` even after a full reboot returns the phone to unrooted stock.
5. **Testing & Recovery Precautions:** Always remind the user to keep **RO Partition Protection ON** and **Autorun / Start on Boot OFF** while testing a new mounting module. If a soft-bootloop occurs, holding Power 10–15s hard-reboots into clean stock; if NoMount's bootloop guard trips, delete `/data/adb/nomount/disable` after removing the offending module.
6. **Pre-Flash Audit:** Before packaging or flashing any third-party module with mounts, run the `.agents/skills/poco-x7-pro-module-audit/SKILL.md` checklist.

---

## 4. MediaTek Dimensity 8400-Ultra Hardware & Kernel Tunables

The MediaTek Dimensity 8400-Ultra kernel uses architecture-specific paths distinct from Qualcomm Snapdragon devices. Always verify paths using the safe `write_val` helper.

### 4.1. `sugov_ext` CPU Governor Tunables
MediaTek's extended schedutil governor exposes fine-grained rate limits and frequency transition thresholds under `/sys/devices/system/cpu/cpufreq/policy*/sugov_ext/`:
- `up_rate_limit_us`: Microseconds before ramping up CPU frequency. Set lower (e.g., `500` - `1000`) for responsive UI touch bursts; set higher (e.g., `2000` - `4000`) for battery-saving modes.
- `down_rate_limit_us`: Microseconds before ramping down CPU frequency. Set higher (e.g., `10000` - `20000`) to prevent rapid oscillation or jitter during interactive workloads.
- `hispeed_freq`: Transition target frequency when high load is detected.
- `hispeed_load`: Utilization percentage (e.g., `85` - `95`) required to jump immediately to `hispeed_freq`.

Example safe helper call:
```sh
for policy in /sys/devices/system/cpu/cpufreq/policy*; do
    [ -d "$policy/sugov_ext" ] || continue
    write_val "$policy/sugov_ext/up_rate_limit_us" "1000"
    write_val "$policy/sugov_ext/down_rate_limit_us" "15000"
    write_val "$policy/sugov_ext/hispeed_load" "90"
done
```

### 4.2. EAS Uclamp (Energy Aware Scheduler Utilization Clamping)
EAS task placement and CPU capacity allocation are governed by utilization clamping (`uclamp`) nodes under `/proc/sys/kernel/` and `/dev/cpuset/`:
- `/proc/sys/kernel/sched_util_clamp_min`: Global minimum clamp floor (default `1024` or `0`; keep at `0` to prevent idle task power drain).
- `/proc/sys/kernel/sched_util_clamp_max`: Global maximum clamp ceiling (`1024`).
- `/proc/sys/kernel/sched_uclamp_latency_sensitive`: Enable (`1`) or disable (`0`) latency sensitivity prioritization.
- `/dev/cpuset/top-app/uclamp.min`: Minimum compute capacity for the active foreground app (e.g., `50` - `100` for smooth scrolling, `0` for maximum power saving).
- `/dev/cpuset/background/uclamp.max`: Maximum compute cap on background tasks (e.g., `50` - `100` to prevent background sync tasks from consuming big core power).
- `/dev/cpuset/system-background/uclamp.max`: Clamping cap for non-critical system background jobs.

Example:
```sh
write_val "/proc/sys/kernel/sched_util_clamp_min" "0"
write_val "/proc/sys/kernel/sched_util_clamp_max" "1024"
write_val "/proc/sys/kernel/sched_uclamp_latency_sensitive" "1"
write_val "/dev/cpuset/top-app/uclamp.min" "64"
write_val "/dev/cpuset/background/uclamp.max" "80"
write_val "/dev/cpuset/system-background/uclamp.max" "100"
```

### 4.3. GED (Graphics Extension Device) GPU Idle & Power Tunables
MediaTek devices utilize the GED kernel driver for Mali/Immortalis GPU DVFS and governor management located under `/sys/module/ged/parameters/`:
- `gpu_idle`: Toggle GPU idle state power saving (`1` to enable aggressive GPU idle down-clocking).
- `gx_game_mode`: Dynamic gaming boost toggle (`0` during normal/battery operation, `1` when Game Turbo / game mode is active).
- `gx_force_cpu_boost`: Force CPU frequency boost during high GPU loads (`0` to reduce thermal throttling and battery drain).
- `boost_gpu_enable`: Immediate GPU frequency scaling boost (`0` for battery conservation, `1` for performance).
- `gpu_dvfs_enable`: Ensure dynamic voltage and frequency scaling is active (`1`).

Example:
```sh
write_val "/sys/module/ged/parameters/gpu_idle" "1"
write_val "/sys/module/ged/parameters/gx_force_cpu_boost" "0"
write_val "/sys/module/ged/parameters/boost_gpu_enable" "0"
write_val "/sys/module/ged/parameters/gpu_dvfs_enable" "1"
```

---

## 5. HyperOS Display Refresh Rate Controls (Secure Settings)

HyperOS manages display panel refresh rates (60Hz, 90Hz, 120Hz) through the Android Settings `secure` namespace table, not system build properties:
- `settings put secure miui_refresh_rate <rate>`: MIUI/HyperOS framework target refresh rate (e.g. `120`, `60`, or `0` for auto).
- `settings put secure user_refresh_rate <rate>`: User-selected display refresh rate in Display Settings.

Applying these keys in volatile RAM avoids modifying system partitions:
```sh
set_refresh_rate() {
    rate="$1"
    if [ "$DRY_RUN" -eq 1 ]; then
        log_info "[DRY-RUN] settings put secure miui_refresh_rate $rate"
        log_info "[DRY-RUN] settings put secure user_refresh_rate $rate"
    else
        settings put secure miui_refresh_rate "$rate" 2>/dev/null
        settings put secure user_refresh_rate "$rate" 2>/dev/null
        log_info "[OK] Display refresh rate set to ${rate}Hz in secure settings"
    fi
}
```

---

## 6. IPTables Network Jail for Isolated Telemetry & Daemon UIDs

Under HyperOS, certain tracking, advertising, and telemetry services execute under dedicated isolated Android UIDs (e.g., UID `10197`, `10179`, or other analytics daemons identified via `pm list packages -U`).

To cleanly silence their outbound telemetry without modifying or disabling system packages, configure runtime `iptables` and `ip6tables` drop rules in volatile RAM. Always verify whether a rule already exists before appending or inserting to maintain idempotence:

```sh
jail_uid() {
    target_uid="$1"
    for ipt in iptables ip6tables; do
        if command -v "$ipt" >/dev/null 2>&1; then
            if [ "$DRY_RUN" -eq 1 ]; then
                log_info "[DRY-RUN] $ipt -I OUTPUT -m owner --uid-owner $target_uid -j DROP"
            else
                if ! "$ipt" -C OUTPUT -m owner --uid-owner "$target_uid" -j DROP 2>/dev/null; then
                    "$ipt" -I OUTPUT -m owner --uid-owner "$target_uid" -j DROP 2>/dev/null
                    log_info "[OK] Jailed UID $target_uid using $ipt"
                else
                    log_info "[SKIP] UID $target_uid already jailed in $ipt"
                fi
            fi
        fi
    done
}

# Example usage for identified HyperOS telemetry / tracking UIDs:
jail_uid 10197
jail_uid 10179
```

---

## 7. Mandatory Verification & Packaging Command
Whenever you create or modify any file inside `modules/<module-slug>`, you MUST run the batch verifier before telling the user the module is ready:
```cmd
.\verify_and_build.bat modules\<module-slug>
```
If `verify_and_build.bat` returns a non-zero exit code, fix every reported violation immediately and re-run until it prints `[SUCCESS]`.