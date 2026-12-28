# Poco X7 Pro (rodin) HyperOS & Dimensity 8400-Ultra Optimizer Suite Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Create a primary unified KernelSU module (`poco-x7pro-optimizer`) with an interactive `action.sh` dashboard, plus 3 standalone backup modules (`backup-daemon-neutralizer`, `backup-display-deepsleep`, `backup-dimensity-logkiller`) for Poco X7 Pro (rodin) running HyperOS 2.0 (Android 15) on DirtyFrag temp-root.

**Architecture:** 
- **Primary Deliverable:** Single-module KernelSU package (`modules/poco-x7pro-optimizer/`) utilizing an internal modular `scripts/` directory (`01-daemon-neutralizer.sh`, `02-deep-sleep.sh`, `03-dimensity-energy.sh`, `04-display-refresh.sh`) with an interactive `action.sh` dashboard in KernelSU Manager.
- **Standalone Backup Modules:** Three dedicated modules allowing targeted testing:
  1. `modules/backup-daemon-neutralizer/` (Focus: `com.miui.daemon`, `msa`, `analytics` AppOps + standby).
  2. `modules/backup-display-deepsleep/` (Focus: dynamic 60-90Hz refresh rate + Android 15 Doze deep sleep tuning).
  3. `modules/backup-dimensity-logkiller/` (Focus: Dimensity 8400-Ultra CPU EAS `sugov_ext` rate limits, uclamp 25% background cap, GED GPU idle, stops ultra logging `logd`, `traced`, `statsd`).
- **Build Pipeline:** `verify_and_build.bat` audits syntax, forbidden patterns (`mount -o rw`, `drop_caches [123]`, etc.), LF endings, and outputs all 4 packages to `dist/`.

**Architecture Diagram:**

```mermaid
graph TD
    subgraph "Universal Builder & Verifier"
        BUILDER[verify_and_build.bat]
    end

    subgraph "Primary All-in-One Module"
        BUILDER --> P1[modules/poco-x7pro-optimizer/]
        P1 --> ACT[Interactive action.sh Dashboard]
        P1 --> S1[scripts/01-daemon-neutralizer.sh]
        P1 --> S2[scripts/02-deep-sleep.sh]
        P1 --> S3[scripts/03-dimensity-energy.sh]
        P1 --> S4[scripts/04-display-refresh.sh]
    end

    subgraph "Standalone Backup Modules"
        BUILDER --> B1[modules/backup-daemon-neutralizer/]
        BUILDER --> B2[modules/backup-display-deepsleep/]
        BUILDER --> B3[modules/backup-dimensity-logkiller/]
    end

    subgraph "Build Artifacts in ./dist/"
        P1 -.-> ZIP_MAIN[poco-x7pro-optimizer.zip]
        B1 -.-> ZIP_B1[backup-daemon-neutralizer.zip]
        B2 -.-> ZIP_B2[backup-display-deepsleep.zip]
        B3 -.-> ZIP_B3[backup-dimensity-logkiller.zip]
    end
```

**Tech Stack:** POSIX Shell (`#!/system/bin/sh`), KernelSU-Next runtime, Android 15 HyperOS 2.0 (`mt6899`), PowerShell verification suite.

**Spec:** [docs/superpowers/specs/2026-10-27-poco-x7pro-optimizer-design.md](file:///c:/Users/Admin/Documents/Project/Poco%20X7%20Pro%20Temp%20root/docs/superpowers/specs/2026-10-27-poco-x7pro-optimizer-design.md)

## Global Constraints
- Target device: Xiaomi Poco X7 Pro (`rodin`), MediaTek Dimensity 8400-Ultra (`mt6899`), HyperOS 2.0 (Android 15).
- Zero partition writes: No mounting `/system`, `/vendor`, etc. as `rw`; no `dd`; no flashing partitions.
- Zero DirtyFrag flushes: Absolutely forbid `echo [123] > /proc/sys/vm/drop_caches`.
- Enforce LF line endings and UTF-8 No BOM on all `.sh`, `.prop`, and `.conf` files.
- Mandatory 0-byte `skip_mount` file in every module root.
- All scripts must pass `sh -n` and PowerShell audit checks via `verify_and_build.bat`.

---

## Tasks

### Task 1: Safety Verifier & Packager Enhancements

**Files:**
- Modify: [verify_and_build.bat](file:///c:/Users/Admin/Documents/Project/Poco%20X7%20Pro%20Temp%20root/verify_and_build.bat)
- Modify: [.agents/skills/ksu-temproot-packager/SKILL.md](file:///c:/Users/Admin/Documents/Project/Poco%20X7%20Pro%20Temp%20root/.agents/skills/ksu-temproot-packager/SKILL.md)

**Interfaces:**
- Consumes: Module directory path argument or scans all in `modules/*`
- Produces: Hardened verifier that audits recursive `scripts/*.sh` and forbids all `drop_caches` variants (`[123]`)

- [ ] **Step 1: Update `verify_and_build.bat` forbidden patterns**
  Replace `echo\s+[23]\s*>\s*/proc/sys/vm/drop_caches` and `vm\.drop_caches\s*=\s*[23]` with `echo\s+[123]\s*>\s*/proc/sys/vm/drop_caches` and `vm\.drop_caches\s*=\s*[123]`.
- [ ] **Step 2: Update `verify_and_build.bat` recursive `sh -n` checks**
  Ensure Step 5 finds all `.sh` files recursively inside the module (e.g. `scripts/*.sh`), not just root-level scripts.
- [ ] **Step 3: Update `ksu-temproot-packager/SKILL.md`**
  Document the Dimensity 8400-Ultra MediaTek nodes, HyperOS secure table display keys, and the modular `scripts/` layout.
- [ ] **Step 4: Verify `verify_and_build.bat` runs cleanly without argument**
  Run `.\verify_and_build.bat` to confirm scanner operates without errors.

---

### Task 2: Primary Module Scaffolding & Helper Library (`poco-x7pro-optimizer`)

**Files:**
- Create: `modules/poco-x7pro-optimizer/module.prop`
- Create: `modules/poco-x7pro-optimizer/skip_mount`
- Create: `modules/poco-x7pro-optimizer/customize.sh`
- Create: `modules/poco-x7pro-optimizer/uninstall.sh`
- Create: `modules/poco-x7pro-optimizer/scripts/lib.sh`

**Interfaces:**
- Produces: Safe helper functions (`write_val`, `set_prop_ram`, `safe_appops_strip`) in `lib.sh`

- [ ] **Step 1: Create `module.prop`**
  Set `id=poco_x7pro_optimizer`, `name=Poco X7 Pro - HyperOS & Dimensity 8400 Optimizer`, `version=v1.0.0`, `versionCode=100`, `author=Faizal`, `description=RAM-only battery, 90Hz adaptive display, deep sleep, and Dimensity EAS tuning for Poco X7 Pro (rodin).`.
- [ ] **Step 2: Create `skip_mount`**
  Ensure empty (0-byte) marker.
- [ ] **Step 3: Create `customize.sh`**
  Include safety check to remove any physical partition folders, set permissions (`0755` for scripts).
- [ ] **Step 4: Create `uninstall.sh`**
  Cleans `/data/local/tmp/poco_x7pro_optimizer.log` and dryrun logs.
- [ ] **Step 5: Create `scripts/lib.sh`**
  Implement defensive helper functions:
  - `write_val <target> <val>`
  - `set_prop_ram <prop> <val>`
  - `safe_appops_strip <pkg>`

---

### Task 3: Primary Module Components (`scripts/01` to `scripts/04`)

**Files:**
- Create: `modules/poco-x7pro-optimizer/scripts/01-daemon-neutralizer.sh`
- Create: `modules/poco-x7pro-optimizer/scripts/02-deep-sleep.sh`
- Create: `modules/poco-x7pro-optimizer/scripts/03-dimensity-energy.sh`
- Create: `modules/poco-x7pro-optimizer/scripts/04-display-refresh.sh`

**Interfaces:**
- Consumes: `lib.sh` helpers
- Produces: 4 specialized sub-scripts executed by `service.sh`.

- [ ] **Step 1: Implement `01-daemon-neutralizer.sh`**
  Apply complete AppOps strip on `com.miui.daemon`, `com.miui.analytics`, `com.miui.msa.global`:
  `WAKE_LOCK ignore`, `RUN_IN_BACKGROUND ignore`, `RUN_ANY_IN_BACKGROUND ignore`, `BOOT_COMPLETED ignore`.
  Set `am set-inactive <pkg> true`.
  Apply iptables drop for standalone UIDs (`10197`, `10179`).
  Silence telemetry properties and stop `traced`, `statsd`, `dumpstate`.
- [ ] **Step 2: Implement `02-deep-sleep.sh`**
  Configure Android 15 Doze via `device_config put device_idle` (`inactive_to=2500`, `sensing_to=0`, `locating_to=0`, `idle_after_inactive_to=0`).
  Set `wifi_sleep_policy 2`, `wifi_scan_always_enabled 0`, `ble_scan_always_enabled 0`.
- [ ] **Step 3: Implement `03-dimensity-energy.sh`**
  Set `sugov_ext` rate limits (`down_rate_limit_us=1500` & `up_rate_limit_us=500` on `policy0`, `2000` on `policy4`, `3000` on `policy7`).
  Cap background tasks to 25% compute: `/dev/cpuctl/background/cpu.uclamp.max 25`.
  Set GED GPU idle: `/sys/kernel/ged/hal/gpu_idle 1`, `/sys/module/ged/parameters/ged_smart_boost 1`.
- [ ] **Step 4: Implement `04-display-refresh.sh`**
  Set `settings put secure miui_refresh_rate 90`, `settings put secure user_refresh_rate 90`, `settings put secure thermal_limit_refresh_rate 0`.
  Set SurfaceFlinger render latency: `resetprop -n debug.sf.latch_unsignaled 1`.

---

### Task 4: Primary Module Service & Interactive Action Dashboard

**Files:**
- Create: `modules/poco-x7pro-optimizer/service.sh`
- Create: `modules/poco-x7pro-optimizer/action.sh`

**Interfaces:**
- Produces: Boot completed runner and interactive KernelSU Manager Action dashboard.

- [ ] **Step 1: Implement `service.sh`**
  Waits for `sys.boot_completed=1` (skips if `--dry-run`), executes all scripts in `scripts/`, logs output to `/data/local/tmp/poco_x7pro_optimizer.log`.
- [ ] **Step 2: Implement `action.sh`**
  Provides an interactive dashboard printing:
  - Current CPU frequencies and governor
  - Active Refresh Rate (60Hz / 90Hz / 120Hz)
  - Battery Temperature & State
  - Deep Sleep state
  - Menu options: `[1]` Diagnostics, `[2]` Set Dynamic 90Hz, `[3]` Set Dynamic 120Hz, `[4]` Re-apply all tweaks now.

---

### Task 5: Standalone Backup Module 1 (`backup-daemon-neutralizer`)

**Files:**
- Create: `modules/backup-daemon-neutralizer/module.prop`
- Create: `modules/backup-daemon-neutralizer/skip_mount`
- Create: `modules/backup-daemon-neutralizer/customize.sh`
- Create: `modules/backup-daemon-neutralizer/service.sh`
- Create: `modules/backup-daemon-neutralizer/action.sh`
- Create: `modules/backup-daemon-neutralizer/uninstall.sh`

**Interfaces:**
- Produces: Standalone flashable module focused strictly on `com.miui.daemon`, `msa`, and `analytics` AppOps & standby neutralization.

- [ ] **Step 1: Create metadata & installer**
  Set `id=backup_daemon_neutralizer`, `name=Poco X7 Pro - Daemon & Telemetry Neutralizer (Backup)`.
- [ ] **Step 2: Implement `service.sh` & `action.sh`**
  Executes the AppOps strip, `am set-inactive`, and iptables drops on UIDs 10197 and 10179.

---

### Task 6: Standalone Backup Module 2 (`backup-display-deepsleep`)

**Files:**
- Create: `modules/backup-display-deepsleep/module.prop`
- Create: `modules/backup-display-deepsleep/skip_mount`
- Create: `modules/backup-display-deepsleep/customize.sh`
- Create: `modules/backup-display-deepsleep/service.sh`
- Create: `modules/backup-display-deepsleep/action.sh`
- Create: `modules/backup-display-deepsleep/uninstall.sh`

**Interfaces:**
- Produces: Standalone flashable module focused strictly on dynamic 60-90Hz display and Android 15 Doze deep sleep.

- [ ] **Step 1: Create metadata & installer**
  Set `id=backup_display_deepsleep`, `name=Poco X7 Pro - Dynamic 90Hz & Deep Sleep (Backup)`.
- [ ] **Step 2: Implement `service.sh` & `action.sh`**
  Sets `secure miui_refresh_rate 90`, `user_refresh_rate 90`, `thermal_limit_refresh_rate 0`, SurfaceFlinger latching, and `device_config put device_idle` parameters.

---

### Task 7: Standalone Backup Module 3 (`backup-dimensity-logkiller`)

**Files:**
- Create: `modules/backup-dimensity-logkiller/module.prop`
- Create: `modules/backup-dimensity-logkiller/skip_mount`
- Create: `modules/backup-dimensity-logkiller/customize.sh`
- Create: `modules/backup-dimensity-logkiller/service.sh`
- Create: `modules/backup-dimensity-logkiller/action.sh`
- Create: `modules/backup-dimensity-logkiller/uninstall.sh`

**Interfaces:**
- Produces: Standalone flashable module focused strictly on Dimensity 8400-Ultra EAS CPU/GPU tuning and killing HyperOS logging daemons.

- [ ] **Step 1: Create metadata & installer**
  Set `id=backup_dimensity_logkiller`, `name=Poco X7 Pro - Dimensity EAS & Ultra Log Killer (Backup)`.
- [ ] **Step 2: Implement `service.sh` & `action.sh`**
  Applies `sugov_ext` rate limits on policy0/4/7, caps background uclamp to 25%, configures GED GPU idle, and stops `traced`, `statsd`, `dumpstate`, setting `ro.logd.size 64K`.

---

### Task 8: Verification, Batch Audit & Packaging

**Files:**
- Output: `dist/poco-x7pro-optimizer.zip`
- Output: `dist/backup-daemon-neutralizer.zip`
- Output: `dist/backup-display-deepsleep.zip`
- Output: `dist/backup-dimensity-logkiller.zip`

- [ ] **Step 1: Run universal batch audit with `verify_and_build.bat`**
  Run `.\verify_and_build.bat` across all modules inside `modules/*`.
- [ ] **Step 2: Verify zero audit violations**
  Confirm all 4 modules report `[OK]` for LF line endings, UTF-8 No BOM, POSIX `sh -n` syntax, and 0-byte `skip_mount`.
- [ ] **Step 3: Confirm all 4 zip files exist in `dist/`**
  Verify contents of `dist/poco-x7pro-optimizer.zip`, `dist/backup-daemon-neutralizer.zip`, `dist/backup-display-deepsleep.zip`, and `dist/backup-dimensity-logkiller.zip`.
