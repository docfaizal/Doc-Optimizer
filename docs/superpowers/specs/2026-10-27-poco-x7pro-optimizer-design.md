# Specification: Poco X7 Pro (rodin) HyperOS & Dimensity 8400-Ultra Optimizer Suite

**Device Target:** Xiaomi Poco X7 Pro (`rodin` / `2412DPC0AI`)  
**SoC:** MediaTek Dimensity 8400-Ultra (`mt6899`)  
**OS:** Xiaomi HyperOS 2.0 (Android 15 / OS2.0.204.0.VOJINXM)  
**Root Environment:** DirtyFrag Exploit (`CVE-2026-43284`/`CVE-2026-43500`) + KernelSU-Next (Ephemeral / RAM-only)  
**Safety Protocol:** Strict Zero-Physical Partition Writes (AVB / `vbmeta` compliant, `skip_mount` enforced, `drop_caches` prohibited)  

---

## 1. Executive Summary & Goals

The user requires:
1. **Primary All-in-One Module (`poco-x7pro-optimizer`)**: A complete, unified KernelSU module with an interactive `action.sh` dashboard and internal `scripts/` architecture.
2. **Three Standalone Backup Modules**:
   - `backup-daemon-neutralizer`: Focuses strictly on neutralizing `com.miui.daemon`, `com.miui.msa.global`, and `com.miui.analytics`.
   - `backup-display-deepsleep`: Focuses strictly on dynamic 60Hz ↔ 90Hz adaptive display and Android 15 Doze deep sleep acceleration.
   - `backup-dimensity-logkiller`: Focuses strictly on Dimensity 8400-Ultra EAS `sugov_ext` rate limits, uclamp 25% background compute cap, GED Mali GPU idle, and shutting down HyperOS ultra-logging (`logd`, `traced`, `statsd`, memory dumps).
3. **Restored State Status**: `com.miui.msa.global` (UID: 10197) and `com.miui.analytics` (UID: 10179) have been restored to user 0 via `cmd package install-existing` to stop `system_server` intent loops. The modules will now apply the AppOps and standby treatment to defang them in RAM.

---

## 2. Packager & Builder Improvements (`verify_and_build.bat` & Skill)

### 2.1 Audit Enhancements in `verify_and_build.bat`
- **Drop Caches Vulnerability Fix**: Expand regex to catch `echo\s+[123]\s*>\s*/proc/sys/vm/drop_caches` and `vm\.drop_caches\s*=\s*[123]`.
- **Recursive Shell Syntax Check**: Ensure `STEP 5` (`sh -n`) traverses all directories and subdirectories (`scripts/*.sh`).
- **Multi-Module Batch Packaging**: When executed without arguments, verify and build both the primary module and all backup modules into `dist/`.

### 2.2 Packager Skill Blueprint Updates
- Update `.agents/skills/ksu-temproot-packager/SKILL.md` to document the Dimensity 8400-Ultra nodes, HyperOS secure display keys, and daemon neutralization patterns.

---

## 3. Directory & Package Structure

```text
modules/
├── poco-x7pro-optimizer/          # PRIMARY ALL-IN-ONE MODULE
│   ├── module.prop
│   ├── skip_mount
│   ├── customize.sh
│   ├── service.sh
│   ├── action.sh                  # Interactive dashboard & 60-90Hz / 60-120Hz switcher
│   ├── uninstall.sh
│   └── scripts/
│       ├── lib.sh
│       ├── 01-daemon-neutralizer.sh
│       ├── 02-deep-sleep.sh
│       ├── 03-dimensity-energy.sh
│       └── 04-display-refresh.sh
├── backup-daemon-neutralizer/     # BACKUP MODULE 1 (Daemon, MSA, Analytics)
│   ├── module.prop
│   ├── skip_mount
│   ├── customize.sh
│   ├── service.sh
│   ├── action.sh
│   └── uninstall.sh
├── backup-display-deepsleep/      # BACKUP MODULE 2 (Dynamic 90Hz & Deep Sleep)
│   ├── module.prop
│   ├── skip_mount
│   ├── customize.sh
│   ├── service.sh
│   ├── action.sh
│   └── uninstall.sh
└── backup-dimensity-logkiller/    # BACKUP MODULE 3 (Dimensity Sched & Ultra Log Killer)
    ├── module.prop
    ├── skip_mount
    ├── customize.sh
    ├── service.sh
    ├── action.sh
    └── uninstall.sh
```

---

## 4. Technical Details per Subsystem

### 4.1 Xiaomi Daemon & Telemetry Neutralization
- Target packages: `com.miui.daemon` (UID 1000), `com.miui.msa.global` (UID 10197), `com.miui.analytics` (UID 10179).
- Actions:
  - AppOps strip: `WAKE_LOCK ignore`, `RUN_IN_BACKGROUND ignore`, `RUN_ANY_IN_BACKGROUND ignore`, `BOOT_COMPLETED ignore`.
  - Inactive standby: `am set-inactive <pkg> true`.
  - For standalone UIDs (10197, 10179): `iptables -I OUTPUT -m owner --uid-owner <UID> -j DROP`. (UID 1000 is excluded from iptables to avoid blocking Android system).

### 4.2 HyperOS Ultra Logging Killer
- Silences RAM properties via `resetprop -n`:
  - `persist.sys.miui.cloud.telemetry.enable=0`
  - `persist.sys.offlinelog.bootlog=false`
  - `persist.sys.stability.nativehangII.enable=false`
  - `persist.traced.enable=0`
  - `ro.logd.size=64K`
- Stops background daemons: `stop traced`, `stop traced_probes`, `stop statsd`, `stop dumpstate`.

### 4.3 Deep Sleep & Smart Standby
- Configures Android 15 Doze via `device_config put device_idle`:
  - `inactive_to=2500` (2.5s to idle entry)
  - `sensing_to=0`, `locating_to=0`, `location_accuracy=1000.0`, `idle_after_inactive_to=0`
  - FCM whitelist preserved for instant notifications (WhatsApp, Telegram, calls, Gmail).
  - Network power policies: `wifi_sleep_policy 2`, `wifi_scan_always_enabled 0`, `ble_scan_always_enabled 0`.

### 4.4 Dimensity 8400-Ultra CPU & GPU Energy Optimization
- CPU Governor (`sugov_ext`):
  - `policy0`: `down_rate_limit_us=1500`, `up_rate_limit_us=500`
  - `policy4`: `down_rate_limit_us=2000`
  - `policy7`: `down_rate_limit_us=3000`
- EAS `uclamp`: Write `25` to `/dev/cpuctl/background/cpu.uclamp.max`.
- MediaTek GED: Write `1` to `/sys/kernel/ged/hal/gpu_idle`, `1` to `/sys/module/ged/parameters/ged_smart_boost`, `10` to `/sys/kernel/ged/hal/dvfs_margin_value`.

### 4.5 Adaptive Display Refresh Rate
- Set `secure miui_refresh_rate 90`, `secure user_refresh_rate 90`, `secure thermal_limit_refresh_rate 0`.
- SurfaceFlinger timing: `resetprop -n debug.sf.latch_unsignaled 1`.
- Interactive `action.sh` menu allows toggling between Dynamic 60-90Hz and Dynamic 60-120Hz at runtime.
