# Implementation Plan: Universal AppOps Standby Module & Native Battery Helper Suite

**Target Device:** Xiaomi Poco X7 Pro (`rodin`), MediaTek Dimensity 8400-Ultra (`mt6899`), HyperOS 2.0 (Android 15)  
**Root Method:** DirtyFrag Exploit + KernelSU-Next (Ephemeral Temp-Root, Locked Bootloader)  
**Safety Compliance:** Strict enforcement of `LOCKED_BL_TEMP_ROOT_MODULE_RULES.txt` and `AGENTS.md` (Zero physical partition writes, AVB safe, 100% RAM/userspace execution).

---

## 1. Overview & Objectives

### Problem Identified
- Forensic ADB analysis revealed **89 minutes of wakefulness during a 9h 55m screen-off window** overnight, causing a 3–4% idle drain (1% lost every 18–22 minutes instead of the ideal 60–90 minutes).
- Primary culprits verified:
  1. `com.google.android.gms` (98 activity-detection CPU wakeups + 198 GCM check queue alarms).
  2. `com.xiaomi.xmsf` (67 push ping wakeups).
  3. `app.revanced.android.gms` (55 microG push reconnect wakeups).
  4. `dumpsys deviceidle whitelist` contained 15+ non-essential apps bypassing Doze completely.
- KernelSU WebView in `action.sh`/WebUI proved unresponsive due to Android WebView security boundaries.

### Deliverables
1. **Dedicated Standalone KernelSU Module (`poco-appops-standby`):**
   - Clean modular architecture (1 purpose = 1 module).
   - Boot-time (`service.sh`) automatic Doze whitelist cleaner and AppOps enforcer.
   - Preserves critical apps: Kotak811, GPay, Google Messages, Brave Browser, active music, active downloads.
2. **Lightweight Native Android Helper App (`Poco Battery & AppOps Suite`):**
   - Zero-bloat native Android APK (Kotlin / Material 3).
   - Direct Linux sysfs reading for exact hardware facts (mA current, cell mV, power in mW, cycles, temperature, deep sleep ratio).
   - Real-time on-the-fly toggles for every installed app.

---

## 2. Architecture & Design

### Component 1: `modules/poco-appops-standby/`
```text
modules/poco-appops-standby/
├── module.prop
├── customize.sh           (Prepares permissions and auto-installs Helper APK)
├── service.sh             (Boot completed trigger: cleans Doze whitelist & applies AppOps)
├── action.sh              (Terminal-based status & 1-click apply via KernelSU Action)
├── skip_mount             (Enforces 0-byte marker; no OverlayFS needed)
├── uninstall.sh           (Restores default AppOps on module removal)
└── scripts/
    ├── 01-doze-whitelist-cleaner.sh   (Dumps and strips non-essential apps from Doze whitelist)
    ├── 02-appops-standby-enforcer.sh  (Enforces WAKE_LOCK, RUN_IN_BACKGROUND, set-inactive)
    └── lib.sh                         (Defensive shell helpers)
```

#### Protected / Whitelisted Apps (Zero Restrictions)
- `com.google.android.apps.messaging` (SMS Messages)
- `com.kotak811mobilebankingapp.instantsavingsupiscanandpayrecharge` (Kotak 811)
- `com.google.android.apps.nbu.paisa.user` (Google Pay)
- `in.org.npci.upiapp` (BHIM / UPI)
- `com.brave.browser` (Brave Browser)
- `com.whatsapp` & `com.whatsapp.w4b` (WhatsApp - preserved for real-time messaging)
- `org.telegram.plus` & `com.c3r5b8.telegram_monet` (Telegram - preserved for real-time messaging)
- `com.android.deskclock` (Alarms)
- `com.android.phone` & `com.android.dialer` (Telephony)

#### Heavy Background Standby (Restricted via AppOps & Removed from Doze Whitelist)
- Telemetry: `com.xiaomi.xmsf`, `com.miui.msa.global`, `com.miui.analytics`, `com.xiaomi.discover`
- Social & Media: `com.instagram.android`, `com.reddit.frontpage`, `com.pinterest`, `app.revanced.android.gms`, `com.snaptube.premium`
- Shopping & Tools: `com.jio.myjio`, `com.jpl.jiomart`, `com.flipkart.android`, `com.grofers.customerapp`, `com.meesho.supply`, `com.ubercab`, `com.olacabs.customer`, `com.rapido.passenger`
- Cloud & Sync: `com.github.catfriend1.syncthingfork`, `app.mihon`
- Google Play Services: `ACTIVITY_RECOGNITION ignore`, `BODY_SENSORS ignore`, background location throttling.

---

### Component 2: Native Android Helper App (`PocoOptHelper`)

#### Tech Stack
- Language: Kotlin (Single-activity, zero heavy third-party dependencies, <3MB footprint).
- Root Engine: High-performance `su` process execution with stream buffering.
- Architecture:
  - **Tab 1: Hardware Battery Facts (Live Linux sysfs):**
    - Instantaneous current: `/sys/class/power_supply/battery/current_now` (mA)
    - Instantaneous power: Calculated $V \times I$ in mW (milliwatts)
    - Battery voltage: `/sys/class/power_supply/battery/voltage_now` (mV)
    - Battery temperature: `/sys/class/power_supply/battery/temp` (°C)
    - Battery cycle count: `/sys/class/power_supply/battery/cycle_count`
    - Remaining charge: `/sys/class/power_supply/battery/charge_counter` (mAh)
    - Real-world Deep Sleep % vs Screen-Off Awake time (calculated from `dumpsys batterystats`)
    - Estimated real-world remaining Screen-On Time based on live discharge rate.
  - **Tab 2: AppOps & Standby Control:**
    - Real-time list of installed user & system apps.
    - Status indicators: `Protected`, `Standard`, `Frozen / Restricted`.
    - Instant Toggle Switch per app: immediately flips AppOps permissions (`WAKE_LOCK`, `RUN_IN_BACKGROUND`) via root.
    - Quick Action Buttons:
      - `[⚡ Apply Recommended Standby Profile]`
      - `[🔄 Clean Doze Whitelist]`
      - `[♻️ Reset All to Default]`

---

## 3. Implementation Steps & Verification Checklist

### Phase 1: Environment & Tooling Setup
- [ ] Install JDK 17 on the host via `winget install EclipseAdoptium.Temurin.17.JDK` or portable toolchain to enable native compilation.
- [ ] Verify `javac` and `jar` availability.

### Phase 2: Standalone KernelSU Module (`modules/poco-appops-standby/`)
- [ ] Implement `scripts/lib.sh` with defensive AppOps and whitelist helpers.
- [ ] Implement `scripts/01-doze-whitelist-cleaner.sh` (removes non-essential apps from Doze whitelist while keeping Kotak811, GPay, Messages, Brave).
- [ ] Implement `scripts/02-appops-standby-enforcer.sh` (applies `ignore` on `WAKE_LOCK`, `RUN_IN_BACKGROUND`, `BOOT_COMPLETED` for heavy user apps; suspends with `am set-inactive`).
- [ ] Implement `service.sh`, `action.sh`, `module.prop`, `skip_mount`, and `uninstall.sh`.
- [ ] Run syntax check (`sh -n`), enforce Unix LF line endings, and ensure zero physical partition writes.

### Phase 3: Native Helper App Development (`PocoOptHelper`)
- [ ] Scaffold minimal Android project structure (clean Kotlin code, AndroidManifest, Root shell utility).
- [ ] Implement `BatteryTelemetryReader` reading direct sysfs nodes.
- [ ] Implement `AppOpsController` reading and writing AppOps states via root.
- [ ] Compile release APK (`PocoOptHelper.apk`) and place inside `modules/poco-appops-standby/app/`.
- [ ] Configure `customize.sh` in the module to auto-install `PocoOptHelper.apk` via `pm install -r`.

### Phase 4: Build, Package, and Verification
- [ ] Update `build_module.ps1` to audit and package `poco-appops-standby.zip` into `dist/`.
- [ ] Run `verify_and_build.bat`.
- [ ] Push `dist/poco-appops-standby.zip` to `/sdcard/Download/`.
- [ ] Live Dry-Run & Verification via ADB:
  - Check Doze whitelist: verify Kotak811, GPay, Messages, and Brave remain protected.
  - Verify `com.google.android.gms` activity-detection loop is neutralized.
  - Install and launch `PocoOptHelper.apk` and verify live hardware battery readings.

---

## 4. Safety & Rollback Protocol
- **Zero Disk Writes:** All AppOps and Doze modifications operate in userspace memory via `cmd appops` and `dumpsys deviceidle`.
- **Instant Rollback:**
  - In `PocoOptHelper.apk`: One tap on `[Reset All to Default]` restores stock behavior.
  - Module `uninstall.sh`: Automatically resets modified AppOps back to `allow`.
  - Cold reboot: If DirtyFrag is not re-applied, device completely resets to stock Xiaomi HyperOS behavior.
