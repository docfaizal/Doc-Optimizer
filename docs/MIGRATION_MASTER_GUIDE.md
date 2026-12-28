# POCO X7 PRO (HYPEROS 2.0 / DIMENSITY 8400-ULTRA)
## COMPLETE SYSTEM OPTIMIZATION & MIGRATION MASTER DOCUMENT

> **Status:** Active & Production-Ready  
> **Target Device:** Xiaomi Poco X7 Pro (`rodin`), MediaTek Dimensity 8400-Ultra (`mt6899`)  
> **OS:** HyperOS 2.0 (Android 15)  
> **Root Profile:** Temporary / Ephemeral Root via DirtyFrag (`CVE-2026-43284` / `CVE-2026-43500`) + KernelSU-Next runtime  
> **Author:** Antigravity Pair-Programming Suite  
> **Last Updated:** November 2026  

---

## 1. Executive Summary & Purpose

This document serves as the **Single Source of Truth (SSOT)** for all system tuning, kernel optimization, standby power reduction, telephony resilience, and standalone companion app development executed on the Poco X7 Pro.

Because this device utilizes **ephemeral DirtyFrag temporary root**, traditional permanent modifications (flashing partitions, writing to `/system`, `/vendor`, or modifying `vbmeta`) will **instantly soft-brick or bootloop the device**. Every optimization created in this project operates strictly in **RAM, virtual filesystems (`/sys`, `/proc`), AppOps, userspace Android databases, or Magisk/KernelSU runtime overlay scripts**.

If handing off this project to a new agent or developer, **reading this document will completely prevent restarting the process or regressing critical baseband/safety fixes**.

---

## 2. Hard Safety Guardrails (Zero Tolerance)

```
       +-------------------------------------------------------------+
       |                  CRITICAL SAFETY MATRIX                     |
       +-------------------------------------------------------------+
       | [X] NEVER mount partitions as 'rw' (/system, /vendor, etc.) |
       | [X] NEVER use 'dd' or block writes to /dev/block/*         |
       | [X] NEVER flash vbmeta or by-name partitions                |
       | [X] NEVER run 'echo 3 > /proc/sys/vm/drop_caches'           |
       |     (Dropping page cache wipes the DirtyFrag root payload)  |
       | [X] NEVER set wfc_ims_mode=0 (Wi-Fi Only)                   |
       |     (Indian CarrierConfig disables this; turns radio off)   |
       | [X] NEVER execute telephony secret code broadcasts          |
       |     (*#*#869434#*#* severs the MediaTek RIL mid-boot)       |
       | [X] NEVER use CRLF (\r\n) line endings on Android scripts   |
       +-------------------------------------------------------------+
```

---

## 3. Workspace Architecture & File Index

All project assets, tools, modules, and documentation are structured as follows:

```
C:\Users\Admin\Documents\Project\Poco X7 Pro Temp root\
├── AGENTS.md                          # Mandatory agent safety & POSIX rules
├── build_module.ps1                   # Verified packaging script (enforces LF, audits forbidden commands)
├── verify_and_build.bat               # Windows batch trigger for build pipeline
├── .gitattributes                     # Global LF line-ending enforcer
├── POCO_OPTHELPER_V3_PLAN.md          # Complete spec for Doc Optimizer companion app
├── SHIZUKU_NONROOT_ROADMAP.md         # Future fallback roadmap for non-root ADB/Shizuku mode
│
├── dist/                              # Flashable ZIP packages ready for KernelSU
│   ├── poco-x7pro-optimizer.zip       # All-in-one master performance/battery module
│   ├── poco-appops-standby.zip        # Standby AppOps optimizer + embedded Doc Optimizer app
│   ├── poco-vowifi-forcer.zip         # Sentinel daemon for Home VoWiFi locking
│   ├── backup-daemon-neutralizer.zip  # Modular split: MIUI daemon killer
│   ├── backup-dimensity-logkiller.zip # Modular split: MediaTek debugging killer
│   └── backup-display-deepsleep.zip   # Modular split: Dynamic refresh & deep sleep
│
├── modules/                           # Source directory for KernelSU modules
│   ├── poco-vowifi-forcer/            # Home SSID VoWiFi Locking Module
│   │   ├── module.prop                # Module ID: poco_vowifi_forcer
│   │   ├── service.sh                 # Background sentinel daemon (45s boot guard, deduplication)
│   │   ├── action.sh                  # KernelSU Manager quick toggle button
│   │   ├── customize.sh               # Install logic
│   │   ├── uninstall.sh               # Cleanup logic
│   │   └── skip_mount                 # Enforces RAM-only execution (no OverlayFS)
│   │
│   ├── poco-appops-standby/           # AppOps & Doze Optimizer Module
│   │   ├── module.prop                # Module ID: poco_appops_standby
│   │   ├── service.sh                 # Boot enforcer running standby scripts
│   │   ├── action.sh                  # Instant standby re-apply button
│   │   ├── whitelist.txt              # Critical apps protected from Standby/Doze restrictions
│   │   ├── app/PocoOptHelper.apk      # Pre-packaged Doc Optimizer companion APK
│   │   └── scripts/
│   │       ├── 01-doze-whitelist-cleaner.sh   # Cleans bloated vendor Doze whitelists
│   │       ├── 02-appops-standby-enforcer.sh  # Sets user apps to RESTRICTED / RARE bucket
│   │       └── lib.sh                         # Shared POSIX helper functions
│   │
│   ├── poco-x7pro-optimizer/          # Master Hardware & Kernel Module
│   │   ├── module.prop                # Module ID: poco_x7pro_optimizer
│   │   ├── service.sh                 # Sysfs, uclamp, governor, thermal tunables
│   │   ├── action.sh                  # Manual re-apply action script
│   │   └── scripts/                   # Individual subsystem tuning scripts
│   │
│   ├── backup-daemon-neutralizer/     # Standalone Xiaomi bloatware freezer
│   ├── backup-dimensity-logkiller/    # Standalone MediaTek log killer
│   └── backup-display-deepsleep/      # Standalone 60-120Hz display sleep tuner
│
└── tools/PocoOptHelper/               # Standalone Android Native Companion Application ("Doc Optimizer")
    ├── AndroidManifest.xml            # Package: com.poco.opthelper, targetSdk=34
    ├── build.ps1                      # High-speed Zero-Gradle compiler (aapt2 + javac + d8 + zipalign)
    ├── debug.keystore                 # Signing certificate
    ├── PocoOptHelper.apk              # Compiled, signed, aligned binary
    ├── res/                           # AMOLED Pure Black UI (#000000) layouts & drawables
    └── src/com/poco/opthelper/
        ├── MainActivity.java          # 3-Tab Controller (Battery, Hardware, Standby)
        ├── BatteryTelemetry.java      # Hardware battery driver reader (/sys/class/power_supply/battery)
        ├── HardwareTelemetry.java     # Dimensity CPU cluster monitor (Cores 0-3, 4-6, 7)
        ├── AppOpsController.java      # AppOps runner (RUN_IN_BACKGROUND, RUN_ANY_IN_BACKGROUND)
        ├── VoWifiController.java      # VoWiFi state manager and safe content resolver
        ├── NotificationReceiver.java  # System broadcast notification handler
        └── RootShell.java             # Safe root execution abstraction
```

---

## 4. Key Work Streams & Technical Breakthroughs

### Stream 1: Master Kernel & Performance Tuning (`poco-x7pro-optimizer`)
* **Target SoC:** MediaTek Dimensity 8400-Ultra (4x Cortex-A725 Little @ 2.0GHz, 3x Cortex-A725 Big @ 3.0GHz, 1x Cortex-X925 Prime @ 3.25GHz).
* **Tunables Applied in RAM:**
  * Background processes clamped via EAS `uclamp`: `uclamp.max = 25%` (256/1024) to stop background apps from spiking Prime cores.
  * Governor tuned to `sugov_ext` with optimized `up_rate_limit_us=500` and `down_rate_limit_us=20000`.
  * RAM Management: ZRAM swappiness tuned, `dirty_ratio=10`, `dirty_background_ratio=5`.
  * Logging overhead wiped: MediaTek `aee`, `emlog`, `mdlogger`, `mobile_log_d` daemons disabled; `/dev/log` buffers minimized.
  * Xiaomi telemetry neutralized: `analytics`, `mi_connect_service`, `joyose` background loops killed/frozen.

### Stream 2: Standby Battery Drain & AppOps Engine (`poco-appops-standby`)
* **Problem:** HyperOS default background behaviors wake the CPU constantly, resulting in 2.5% to 4% overnight idle drain.
* **Solution:**
  * Cleaned system Doze whitelist, keeping only essential messaging/alarms (WhatsApp, Gmail, Telegram, Banking).
  * Automatically applies `pm set-app-standby-bucket <pkg> restricted` or `rare` to non-essential user apps.
  * Revokes `RUN_IN_BACKGROUND` (op 63) and `RUN_ANY_IN_BACKGROUND` (op 70) for background-heavy apps.
  * Preserved full notification delivery via FCM high-priority channel while completely eliminating CPU wake-locks.

### Stream 3: The Native Companion App ("Doc Optimizer" - `com.poco.opthelper`)
* Built completely from scratch with a **Zero-Gradle lightweight build chain** (`aapt2`, `javac`, `d8`, `zipalign`, `apksigner`) compiling in under 4 seconds without external dependencies.
* **Pure Black AMOLED Interface (#000000):**
  * **Tab 1 (Battery):** Real-time hardware battery driver telemetry (Microamps current, Millivolts, Watts, active drain rate, idle drain rate, deep sleep ratio, cycle count, temperature). Instant Force Deep Doze trigger.
  * **Tab 2 (Hardware):** Real-time Dimensity 8400 CPU frequency bars across all three clusters, uclamp clamp status, dynamic refresh rate status, and the **VoWiFi Sentinel Hardware Card**.
  * **Tab 3 (Standby):** AppOps and Standby Bucket manager with live package filtering, category badges, and customizable Whitelist manager.
* **Integrated Notification System:** Custom heads-up notifications with AMOLED confirmation dialogs for all root triggers.

### Stream 4: The Home VoWiFi Sentinel & Handover Hardening (`poco-vowifi-forcer`)

This was the most intricate and critical problem solved in the project:

#### The Bug
* In the user's home (SSID: `yb1-LAN`), cellular reception is very weak.
* The user has **Airtel (SIM 1)** and **Jio (SIM 2)**.
* Even though the user selected "Prefer Wi-Fi" (`wfc_ims_mode = 2`) in Android settings, Airtel frequently switched mid-call to VoLTE, immediately dropping the call because indoor cellular signal was too weak. It would then lock out Wi-Fi calling for 15–20 minutes.

#### The Investigation & Root Causes
1. **2.4GHz Jitter Fallback:** `yb1-LAN` was running on 2.4GHz channel 8. Airtel's CarrierConfig has:
   ```text
   imsvoice.rtp_jitter_threshold_millis_int = 120
   imsvoice.rtp_packet_loss_rate_threshold_int = 40
   ```
   Transient packet collisions on 2.4GHz spiked jitter above 120ms, causing the MTK RIL firmware to trigger an autonomous handover to VoLTE.
2. **The 15-Minute Hysteresis Lockout:**
   ```text
   opportunistic_network_data_switch_hysteresis_time_long = 10000
   premium_capability_notification_backoff_hysteresis_time_millis_long = 1800000
   ```
   Xiaomi's `MiuiImsController` locked the modem to cellular for 15–20 minutes before re-evaluating Wi-Fi.
3. **The Roaming Mode Loophole:**
   When Airtel connected to a neighbor tower, HyperOS treated it as intra-circle roaming, where `wfc_ims_roaming_mode` quietly defaulted to `1` (Cellular Preferred).

#### The Forbidden Trap (Why Mode 0 Crashes the Phone)
* An initial attempt was made to force Mode 0 (`WFC_MODE_WIFI_ONLY`) in `content://telephony/siminfo`.
* **Result:** **Complete loss of cellular network ("Radio Off" error).**
* **Why:** Indian Telecom CarrierConfig has:
  ```text
  carrier_wfc_supports_wifi_only_bool = false
  ```
  When Mode 0 was forced, Android's `GsmSST` telephony tracker threw a NullPointerException and shut down the baseband radio (`mRadioPowerState=0`), while Jio SA PDN rejected registration (`mainErr=1082, subErr=24`).
* Telephony secret codes (`*#*#869434#*#*`) also severed the MTK RIL connection.

#### The Working, Production-Grade Resolution
* **Never use Mode 0. Never use secret codes. Never run `cmd phone ims enable`.**
* **Universal Mode 2 Dual-Binding:**
  ```sh
  content update --uri content://telephony/siminfo \
      --bind wfc_ims_enabled:i:1 \
      --bind wfc_ims_mode:i:2 \
      --bind wfc_ims_roaming_mode:i:2
  ```
  Binding both home and roaming to Mode 2 completely closed the intra-circle roaming loophole.
* **45-Second Boot Guard:** MediaTek RIL is given 45s during boot to stabilize its IMS socket connection before any telephony query is issued.
* **Process De-duplication:** Lingering instances of `service.sh` surviving soft reboots are tracked via PID files and cleanly killed with `pgrep -f`.
* **UI Realism:** The Doc Optimizer app was updated to accurately reflect `LOCKED (WIFI-PREF)` rather than misleading "WIFI-ONLY" strings.

---

## 5. Current Live State & Verification

| Subsystem | State | Evidence |
| :--- | :--- | :--- |
| **Airtel SIM (SIM 1)** | `IN_SERVICE` (`mRadioPowerState=1`) | Registered on `IWLAN` (VoWiFi 1 active) |
| **Jio SIM (SIM 2)** | `IN_SERVICE` (`mRadioPowerState=1`) | Registered on `IWLAN` (VoWiFi 2 active) |
| **Wi-Fi Sentinel Daemon** | Running (`service.sh`) | Active PID monitoring `yb1-LAN`, 45s boot guard verified |
| **Doc Optimizer App** | Installed (`com.poco.opthelper`) | v1.1.0, AMOLED Black UI, Refresh Rate card + Hardware Tab & Notifications active |
| **Flashable Packages** | Pushed to `/sdcard/Download/` | `poco-vowifi-forcer.zip`, `poco-appops-standby.zip`, `poco-x7pro-optimizer.zip` (v1.2.0) |
| **Partitions** | 100% Untouched | AVB / `vbmeta` intact, 100% ephemeral RAM execution |

---

## 6. Phase 0 + Phase 1 — Display Refresh Ground Truth & Toggle Fix (2026-11-03)

Full capture and design: `docs/PHASE0_GROUND_TRUTH.md`. Consolidated rules: `docs/PROJECT_RULES.md`.

### Root causes of the broken 60Hz toggle (verified on-device)
1. **`system.is_smart_fps` is the MIUI refresh master switch** — the old `04-display-refresh.sh` never wrote it in either branch. Without `is_smart_fps=0`, the adaptive policy overrode the 60Hz keys; without `is_smart_fps=1`, writing `120` forced flat 120Hz instead of the HyperOS-Default adaptive behavior.
2. **HyperOS "Default" = `user_refresh_rate=120` + `miui_refresh_rate=120` + `is_smart_fps=1`** (120 is only the ceiling). The "never force 120" requirement means: always write the full 3-key map.
3. **action.sh volume-key getevent capture never fired** under KSU Manager (`poco_refresh_mode.cfg` stayed `dynamic` since Oct 27). Interactive key capture removed.
4. `user_preferred_refresh_rate=0.0` is inert (present in both working states); `cmd display set-user-preferred-display-mode` is not part of HyperOS's native flow (`mUserPreferredModeId=-1` in both states).

### Changes shipped
- `modules/poco-x7pro-optimizer/scripts/04-display-refresh.sh` **(v1.2.0)**: byte-exact HyperOS key maps for both modes, per-key readback gate (`[OK]`/`[ERROR]`), panel readback with screen-state awareness, `DRY_RUN` default hardening. Boot profile synced via `poco_refresh_mode.cfg`.
- `modules/poco-x7pro-optimizer/action.sh`: converted to a **read-only diagnostic dashboard** (no key capture, no waits).
- **Doc Optimizer v1.1.0** (`com.poco.opthelper`): new **Refresh Rate Control card** on the Hardware tab — 60Hz Saver / Default (Dynamic) buttons with AMOLED confirm dialog, live mode + panel readback. Calls the module script via RootShell; falls back to inline key-map writes if the module is absent.
- Repackaged: `dist/poco-x7pro-optimizer.zip` (v1.2.0), `dist/poco-appops-standby.zip` (re-embedded APK v1.1.0); flashable pushed to `/sdcard/Download/` (md5-verified).

### Verification evidence (2026-11-03)
- `--set-60`: all 6 key readbacks `[OK]`; screen-on panel settled to `mActiveRenderFrameRate=60.0` (wake shows a transient 120 reading for a few seconds — expected MIUI policy lag, not a failure).
- `--set-dynamic`: all 6 key readbacks `[OK]`; panel `120.00001` (adaptive ceiling).
- End-to-end via the app UI on-device: 60Hz → Default → 60Hz round trip; final state `is_smart_fps=0, user_refresh_rate=60, cfg=60, panel 60.0`.
- Gates: `sh -n` clean, forbidden-command audit clean, LF verified on host and on-device.

---

## 7. Phase 2 — AppOps Hardening, Drift Guard & Insights (2026-11-03)

**Design decision (user-approved):** AppOps-first enforcement. netpolicy Data Saver and the
per-UID network jail ship as **dormant opt-in features (default OFF)** — nothing active that
could "break something at an important time". Screen-off re-apply was **rejected** by the
user (frequent screen toggles during online consultations); enforcement triggers are module
boot + PACKAGE_REPLACED + manual HARDEN NOW only.

### Module `poco_appops_standby` v1.1.0
- `02-appops-standby-enforcer.sh`: `[DRIFT]` audit logging, `app.mihon` + extension whitelist,
  stricter AppOps freeze (4 ops + RESTRICTED bucket). Verified on-device: reduced drift from
  **187/190 apps** to **0** (mode-level).
- `03-netpolicy-optional.sh`: no-op unless `netpolicy_enabled` flag exists. Round-trip verified
  (enable → `Restrict background: true` + whitelist UIDs synced → disable → `false`).
- `04-killlist-jail.sh`: per-UID `iptables/ip6tables OUTPUT owner DROP`, **kill-list ships
  EMPTY**. Refuses system UIDs (<10000) and whitelisted apps. Round-trip verified with a test
  entry; restored to empty.
- `uninstall.sh`: now disables Data Saver + removes jail rules on module removal.
- `whitelist.txt`: seeded with `app.mihon`; extensions excluded by prefix rule.

### Doc Optimizer v1.2.0
- **New INSIGHTS tab (4th)**: Enforcement State (drift census, lock states, jail count),
  Top Background Drainers (batterystats parse), Background Data/Wakelock Hogs,
  HARDEN NOW + REFRESH. Verified live: Instagram 188mAh/308MB bg data correctly top-listed.
- **Background Data Lock card**: netpolicy master toggle (default OFF), SYNC LISTS
  (whitelist→netpolicy UIDs + kill-list→jail), guided WiFi-metered action (CLI needs the
  network password; HyperOS limitation), kill-list editor (empty), all with confirm dialogs.
- **DriftGuard receiver**: PACKAGE_REPLACED → instant re-freeze of the updated app;
  12h inexact drift census → **notification only when >3 apps drift** (never changes state).
- Whitelist manager now fully synced to the module file (single source of truth).

### Verified behavioral findings (on-device, 2026-11-03)
1. **AppOps modes are durable** — they hold for days. **Standby buckets are not** — MIUI
   PowerKeeper recalculates RESTRICTED back to RARE (40) within minutes for many apps.
   Therefore *drift is defined by AppOps mode only*; bucket is best-effort.
2. **Play Store auto-update has no root switch** (`UPDATE_PACKAGES` appop does not exist on
   this build). The PACKAGE_REPLACED re-freeze makes updates harmless; user's in-Play
   "don't auto-update" remains the primary control.
3. Pre-existing iptables owner rules (UID 10197 = com.miui.msa.global, 10179 =
   com.miui.analytics) are legitimate module jail targets from the daemon-neutralizer.
4. **User action needed:** WhatsApp/WA-Business are absent from the *app-side* whitelist
   (persisted prefs) while the module hardcode protects them. Drift scan therefore flags
   them. Decide: re-add via Standby tab whitelist manager, or accept freeze on HARDEN NOW.

---

## 8. Phase 3 — Full Battery Audit, WhatsApp Restriction & Drain Switchboard (2026-11-06)

### Audit results (48h cycle, read-only)
- Screen-off 129 mAh/h (~2.1%/h) — equal/slightly better than the Nov 3 cycle; the
  "worse than before" perception traces to weak-signal days + 5h Mihon reading, not the stack.
- **Doze never engaged** (deep+light = 0 across 31h screen-off) — biggest idle lever.
- Wake reasons: 756× wlan0 (GMS Cast mDNS), 705× rcs_irq (modem, weak signal),
  615× timerfd, scp_mboxdev (sensor hub).
- UID 1000 = 2006mAh (display pipeline + system_server + MIUI suite — explained, not a leak).
- `providers.media.module` 353mAh — media scanner churn from WhatsApp/Insta media, not Mihon
  (Mihon downloads live in Android/data, already scan-excluded).
- Logging audit: file logging OFF, daemons idle (mobile_log_d 3s CPU/5.4d). aee_exp 104MB
  stale dumps (Oct 25) pending user-approved cleanup.
- Module/temp-root self-cost: zero (all owned processes ~0s CPU).

### Changes shipped
- **WhatsApp + WA-Business RESTRICTED** (user decision): removed from app defaults, module
  hardcode and Doze whitelist; AppOps enforced (verified: modes ignore).
- **WiFi always-scan OFF** (device + switch).
- **GMS finding:** ops re-granted to allow *within seconds* in real time by an active
  component (GMS itself or PowerKeeper) — census re-assert keeps fighting; `WIFI_SCAN`,
  `CHANGE_WIFI_MULTICAST_STATE` appops and the multicast permission are not revocable on
  this build (pm revoke = exception). Cast discovery therefore cannot be fully killed;
  the POWER tab exposes a best-effort switch.
- **Doc Optimizer v1.3.0 — new POWER tab (Drain Switchboard):**
  - Profiles: MESSAGING BOOST (un-idles WA/WA-B/GMessages for consultations),
    NIGHT DOZE (manual `force-idle deep`, verified IDLE↔ACTIVE round trip),
    DAILY SAVER (reset: scan off + enforcement + buckets).
  - Live switches: WiFi scan, Cast (best-effort), Bluetooth (`svc`), Mobile data (`svc`).
  - First-open explainer popup + always-visible "when to use what" card.
  - **HyperOS Interference probe** (read-only): PowerKeeper/joyose process state,
    deviceidle state, live GMS re-grant test with verdict line.
- 12h census now also re-asserts GMS targeted ops (best-effort).
- Module `poco_appops_standby` v1.1.1; both zips repackaged via `verify_and_build.bat`
  and pushed (md5-verified).

### Pending
- Night Doze real-world measurement (user presses before sleep; analyze next day) →
  permanent doze fix.
- aee_exp 104MB cleanup (awaiting explicit user approval).
- Load-17/IRQ-45% anomaly re-measure under clean conditions.

---

## 9. Root Forensics + POWER Tab v2 (2026-11-06 evening)

### Root forensics results (adbd = uid 0, ksu context)
- **MediaProvider 353mAh: CONFIRMED Mihon-triggered** — 877 files in
  `Documents/mihon`, 166 created in the 48h cycle, each page image triggers a
  FUSE scan. Amplified by the doze bug (MediaProvider `IdleService` jobs gate on
  `WAIT:DEV_NOT_DOZING`, which never happens). Fixed via `.nomedia` in
  `Documents/mihon` (52 stale gallery rows remain, cosmetic — MediaProvider
  blocks shell deletes on A15).
- **GMS op re-granter identified by elimination**: NOT PowerKeeper (re-grants
  with it force-stopped), NOT GMS process (re-grants with GMS force-stopped) —
  it is **system_server re-syncing permission-backed ops**. Proof: `WAKE_LOCK`
  (not permission-backed) has held `ignore` for 342 days; `ACTIVITY_RECOGNITION`
  (permission-backed) reverts within seconds. `pm revoke ACTIVITY_RECOGNITION`
  is silently undone by GMS; **`pm revoke BODY_SENSORS` sticks permanently**.
- **Cast full kill: possible via kernel-level mDNS block** (iptables/ip6tables
  owner-match on GMS uid → `224.0.0.251` / `ff02::fb`). Verified insert/remove
  both families. **NextDNS-safe**: rules match multicast destinations only;
  Private DNS = DoT unicast tcp/853 (`b8cffa.dns.nextdns.io`), zero overlap.
  This replaces the failed appop-based switch.

### Changes shipped (Doc Optimizer v1.4.0, module v1.1.2)
- **New root switches on the POWER tab** (defaults per user): Cast blocked **ON**
  (kernel mDNS kill), BODY_SENSORS allowed **OFF**, Location master **OFF**,
  NFC **OFF**.
- `scripts/05-cast-block.sh` (module v1.1.2): flag-gated boot re-apply of the
  mDNS block via `cast_blocked` flag file — RAM-only rules re-assert at every
  re-root.
- `pm revoke BODY_SENSORS` applied (persistent).
- WiFi-scan, Bluetooth (`svc`), Mobile data (`svc`) switches verified round-trip.
- Both zips repackaged via `verify_and_build.bat`; `poco-appops-standby.zip`
  (with embedded v1.4.0 APK) pushed to `/sdcard/Download/`, md5-verified.

## 10. Night-Doze Validation + Full-Cycle Dissection (2026-11-07)

### Night Doze: VALIDATED (the idle problem is solved)
- Manual NIGHT DOZE pressed 23:44; phone locked 00:30, untouched till 06:30
  (user confirmed). Battery history (stats start 2026-11-06 23:39 @35%):
  - 00:31→06:32 **doze held FULL ~6h solid** → 29%→27% = **0.33 %/h ≈ 20 mAh/h**
    (single uninterrupted 3h8m + 3h16m discharge steps; brief off→full blips at
    01:25/02:25/04:26 are normal 30s maintenance windows).
  - Baseline before: 129 mAh/h idle → **6.5× improvement**. Keep manual NIGHT
    DOZE; no auto-scheduling (would gate FCM push during the day).
  - 12h39m screen-off average 0.46 %/h (includes pre-sleep + morning flap).

### Day-cycle culprits (17h51m cycle, 3666 mAh, 5h12m SOT)
- Screen 681 mAh (131 mAh/h at 60Hz — optimal). CPU total 1607 mAh.
- **Instagram 388 mAh is FOREGROUND cost**: bg only 3.5 mAh — AppOps profile
  vindicated. Reels ≈ 320 mAh/h during use (video 1h4m + audio 58m).
- UID 1000 658 mAh = surfaceflinger/MTK display services scaling with SOT.
- **Modem ~300 mAh**: JIO SIM at rsrp −124 / level 1 flapping cells (515→1301→2500)
  → `1001 *telephony-radio*` wakelock fired **122,196×** (13m56s) + `FiveG`
  130×/6m39s. Data+voice already ride VoWiFi/IWLAN (`mIsIwlanPreferred=true`).
- Call-recorder (AudioIn/AIRecorder) 14m = user's call recordings. WA camera
  3m25s = video call (user confirmed).

### Load average 17: SOLVED — fake load
- Only 16 D-state tasks, all permanent MTK kernel watchers (8× `wdtk-0..7`,
  `hang_detect`, `ccci_poll`, …) that loadavg counts forever on every
  Dimensity device. Real CPU 693%/800% idle at sample; no IRQ storm (wlan0
  11.3M over 6.3d ≈ 21/s). Daemons clean: mobile_log_d 3s CPU/6.3d, adbd ~0,
  powerkeeper 19min/6.3d. Temp root + modules cost ≈ 0 (re-proven).

### Battery health (fuel-gauge verified, read-only sysfs)
- `charge_full` 6099 mAh vs `charge_full_design` 6550 → **93.1% real**,
  cycle_count 243. HyperOS Settings "98%" is MIUI's smoothed software model —
  the gauge number governs runtime (batterystats capacity already = 6099).

### User actions taken 2026-11-07 (no root/script involvement)
- JIO SIM → Preferred network type LTE-only (kills 5G hunting; JIO is
  VoLTE-only anyway). IG in-app: Media quality Data Saver ON.
- Animation scales verified 0.5/0.5/0.5 (user's request; already correct).
- Instafel/modded IG evaluated: rejected by recommendation (credential +
  Meta-ban risk vs ~20-30% IG foreground saving); in-app Data Saver first.

### Open measurement
- Next clean cycle (post JIO-LTE + IG Data Saver) → confirm radio share drop;
  active ceiling ≈ 11.9h SOT physics (6099 mAh, 470 mAh/h active, minus idle).




