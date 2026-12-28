# Doc Optimizer v2 (Kotlin + HyperOS 3/4 + GhostLock) — Design Spec

**Date:** 2026-12-28  
**Target Device:** Xiaomi Poco X7 Pro (`rodin`, MT6899 / Dimensity 8400-Ultra), locked bootloader  
**Verified OS/Kernel:** HyperOS 3.304, kernel `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k`  
**Root Method:** Sesame (`GhostLock` `select_stack` + `futex` native 64-bit route → `ksud late-load --kmi android15-6.6` → KernelSU-Next)  
**Status:** Draft for user review (no repo created, no push, no code scaffolded yet)

---

## 1. Goals & Explicit Decisions

| Decision | Choice |
|---|---|
| **Why rewrite** | Current Java app relies on a fixed `BOOT_COMPLETED + 5 min` alarm inside a 3-min `shortService`. On HyperOS 3.304 + GhostLock, root may arrive at 37s or at 4m 43s post-boot, causing missed/silent re-asserts. |
| **App stack** | Kotlin + Jetpack Compose + Material 3, pure AMOLED black theme (`#000000`), zero local Android SDK/Gradle bloat. |
| **Coexistence** | New package ID `com.poco.opthelper.next` side-by-side with existing Java `com.poco.opthelper` until verified. |
| **Feature scope** | All existing Doc Optimizer features (AppOps standby, whitelist/blacklist picker, Insights/drift, Maintenance, Night Doze tile + 07:00 flush, UsageEvents today/yesterday screen time, kernel/display/Cast switches) **MINUS VoWiFi** (removed completely). |
| **MaxManager patterns adopted** | (1) Single serialized write arbiter, (2) Read-back verification + rollback/drifted state, (3) Honest `UNKNOWN` telemetry (never fake `0` or green checkmarks), (4) Runtime capability probing for kernel `6.6.118` / HyperOS 3–4, (5) Live CPU/GPU/RAM/thermal/battery telemetry dashboard, (6) Safe ZRAM/VM/charging/thermal runtime sliders. |
| **Explicitly excluded** | VoWiFi feature, per-app/game performance profiles, raw swap/ZRAM rebuilds (stock `fstab.enableswap` owns `zram0`), any physical partition `rw` remount or raw block write. |
| **Re-assert engine** | **Module-led engine + thin Kotlin app control plane** (immune to HyperOS killing app broadcasts or `shortService`). |
| **GitHub & CI** | New **public** repo `docfaizal/Doc-Optimizer` (clean, no-binary history; local files & old git history untouched). Release checkpoint tagged with v1.7.5 APK + `poco-x7pro-optimizer` v1.2.1 zip + `poco-appops-standby` v1.2.3 zip. Then create & work on branch `kotlin-hyperos`, compiled via GitHub Actions. |

---

## 2. GhostLock / HyperOS 3.304 Findings (from `ghostlock-report-20261228-002252.zip`)

1. **DirtyFrag is no longer used on `6.6.118`:** Sesame logs `pipeline fallback: dirtyfrag: measured DB says the primitive does not land` and runs **GhostLock** (`select_stack`, `mm_struct` stride `1280`, `init_cred` pinned in kernel RAM).
2. **All 4 logged runs succeeded cleanly** in 22–27 seconds (`late-load exit=0`, `enforce=1`), starting at **37s, 50s, 255s (4m 15s), and 283s (4m 43s)** after boot.
3. **Old `drop_caches` note needs nuance:** GhostLock pins `init_cred` directly (not page cache) and runs its own memory reclaim before `ksud late-load` (`free_kb` rises from ~210 MB to ~2.2 GB). We still keep conservative VM handling — no automatic `drop_caches` triggers inside our app/module — and all locked-BL/AVB safety rules remain absolute.
4. **Watch item:** All 4 boots show `poffreason=AP_WDT` in cmdline (`pstore` unreadable pre-root). Track reboot reasons safely in diagnostics without assuming crashes.
5. **No hard-coded `6.6.56` assumptions:** Every sysfs/proc/thermal/GPU/charging path is probed at runtime before exposing or writing it.

---

## 3. Why Current Re-Assert Fails (Root Causes)

1. **Fixed-timer race:** `BOOT_COMPLETED + 5 min` fires before or during late GhostLock runs (`255s`–`283s` start → `281s`–`305s` finish).
2. **Silent failures:** `dbgLog()` shells out to `su` (vanishes when root is absent), exceptions are swallowed, and missed one-shots never retry.
3. **`shortService` 3-min kill:** Cold-boot `cmd appops` loops exceed Android/HyperOS `shortService` time limits.
4. **Write-blindness:** No read-back verification. When HyperOS PowerKeeper or MTK `mtkpower` HAL reverts a value (e.g., 88% CPU cap snapping back within ~2.5s), the UI/logs still claim success.

---

## 4. Target System Architecture

```
┌──────────────────────────────────────────────────────────────────────┐
│  Kotlin App Control Plane (com.poco.opthelper.next)                  │
│  Compose + Material 3 (AMOLED Black)                                 │
│  ┌──────────────┐  ┌───────────────────┐  ┌───────────────────────┐  │
│  │ UI Screens   │→ │ ViewModels        │→ │ HardwareControlArbiter│  │
│  │ (no su/sysfs)│  │ (StateFlow only)  │  │ (single write queue)  │  │
│  └──────────────┘  └───────────────────┘  └──────────┬────────────┘  │
│                                                      │               │
│  ┌──────────────────────┐  ┌─────────────────────────▼────────────┐  │
│  │ CapabilityProber     │  │ RootSession (persistent libsu /      │  │
│  │ (6.6.118 / MT6899    │  │ single-session sh + base64 scripts + │  │
│  │  node availability)  │  │ read-back verification + timeout)    │  │
│  └──────────────────────┘  └─────────────────────────┬────────────┘  │
└──────────────────────────────────────────────────────┼───────────────┘
                                                       │ JSON state &
                                                       │ commands
┌──────────────────────────────────────────────────────▼───────────────┐
│  KSU Module Engine (/data/adb/modules/poco_appops_standby & opt)     │
│  • service.sh: waits for SELinux enforce=1 + sys.boot_completed=1 +  │
│    binder readiness (short bounded poll, <=10s increments, max 120s) │
│  • Runs single batched POSIX sh enforcement pass (AppOps + buckets + │
│    GMS best-effort + write jails + optimizer caps)                   │
│  • Performs read-back verification -> classifies each item:          │
│      APPLIED | DRIFTED | HAL_OWNED | UNSUPPORTED | UNKNOWN           │
│  • Schedules 1 bounded settle re-check (+45s after apply) to catch   │
│    HyperOS PowerKeeper / mtkpower post-load resets (no infinite loop)│
│  • Writes atomic JSON status file:                                   │
│    /data/local/tmp/poco_optimizer/state/engine_status.json           │
│  • Posts optional explicit broadcast to com.poco.opthelper.next      │
│    (UI refresh + notification; engine NEVER depends on the app!)     │
└──────────────────────────────────────────────────────────────────────┘
```

### 4.1 Re-Assert State Machine (HyperOS 3/4 + GhostLock Safe)

1. **`WAIT_SETTLE`**: Triggered by KSU `service.sh` on late-load (or soft reboot). Polls in short 5s intervals (never a single sleep > 60s) until:
   - `sys.boot_completed == 1`
   - `cmd package list packages` responds (binder alive)
   - `enforce` check settled (reads `/sys/fs/selinux/enforce` — waits up to 30s if still `0` during GhostLock handoff restore)
2. **`APPLY_PASS_1`**: Runs batched AppOps, standby buckets (`restricted`), Doze cleaner, killlist, jails, and optimizer scripts. Writes progress stages to `/data/local/tmp/poco_optimizer/logs/engine.log` (never dumps loose files in `/data/local/tmp` root).
3. **`SETTLE_RECHECK` (+45s)**: One bounded re-check after PowerKeeper / `mtkpower` HAL settles:
   - Re-applies only items that drifted (fast delta, not a blind full re-apply).
   - Reads back final state for every managed control.
   - Marks HAL-fought items (like cpufreq 88% cap if `mtkpower` immediately restores max) as `HAL_OWNED` instead of lying that they applied.
4. **`PERSIST_STATUS`**: Atomically writes `engine_status.json` (timestamp, boot_id, kernel release, GhostLock/KSU readiness, counts of `APPLIED` / `DRIFTED` / `HAL_OWNED` / `UNSUPPORTED`, per-app drift list).
5. **Periodic / Event Triggers (Module + App):**
   - **No screen-off re-apply** (preserves active doctor consultations).
   - **App update (`PACKAGE_REPLACED`):** Re-restricts only that updated package if not whitelisted.
   - **07:00 Night Doze flush:** Exact alarm in app (with fallback check when app opens) flushes IG tmpfs jail contents and posts silent morning drain summary.
   - **Manual `HARDEN NOW`:** Invokes the module's idempotent `harden.sh` directly through `HardwareControlArbiter` and refreshes `engine_status.json`.
   - **Periodic drift check (12h, opt-in):** Lightweight census + bucket restore; never exceeds `shortService` limits because work is executed in the root script via fast delta checks.

### 4.2 Core Safety Invariants (Borrowed from MaxManager + Project Rules)

1. **Single Write Path (`HardwareControlArbiter`):** UI screens and ViewModels are forbidden from calling root or writing sysfs directly. Every mutation goes through the arbiter with:
   - Pre-flight capability check (`CapabilityProber`)
   - Safety policy check (rejects forbidden paths: `/system`, `/vendor`, `/product`, `/dev/block/*`, `wfc_ims_mode=0`, `drop_caches`, zram swap rebuilds)
   - Execution via base64-encoded POSIX temp script (no fragile inline multiline `su` strings; LF-only)
   - Read-back verification returning `ApplyResult(Verified | Drifted | HalOwned | Unsupported | Error)`
   - Original-value capture for one-tap restore/rollback
   - Append-only JSONL audit entry in `/data/local/tmp/poco_optimizer/logs/arbiter.jsonl`
2. **Capability Before Control:** Controls only appear if the target sysfs/proc/settings node exists, is readable, and passes a probe on kernel `6.6.118`. Unsupported controls show as hidden or explicitly `UNSUPPORTED` (never dummy sliders).
3. **Honest Telemetry:** If a sensor/sysfs node is unreadable or returns invalid data, render `UNKNOWN` (`—`) — never fake `0`.
4. **Namespace Safety:** All `/data/data` and `/data/media` inspections/flushes use `/proc/1/root` prefix; mounts read from `/proc/1/mounts`.
5. **No Local Bloat:** All Android/Gradle/Kotlin compilation happens in GitHub Actions. No Android SDK installation required locally.

### 4.3 Kotlin App Module Layout (Clean, Single-Module First — YAGNI)

Keeping it as a single clean Gradle app module (`app/`) with well-separated packages avoids multi-module build complexity:

```
app-next/ (on branch kotlin-hyperos)
├── app/src/main/java/com/poco/opthelper/next/
│   ├── DocOptimizerApp.kt
│   ├── core/
│   │   ├── hardware/     # HardwareControlArbiter, ApplyResult, AuditLog, Backends (Cpu/Gpu/Vm/Thermal/Charging/Display)
│   │   ├── atlas/        # CapabilityProber, ControlRegistry (6.6.118 / MT6899 node specs), SafetyPolicy
│   │   ├── root/         # RootSession (persistent shell + base64 runScript + /proc/1/root helper), EngineClient
│   │   ├── telemetry/    # CpuReader, GpuReader, RamZramReader, ThermalReader, BatteryReader (honest UNKNOWN)
│   │   ├── appops/       # AppOpsRepository, WhitelistStore, DriftScanner, UsageEventEngine
│   │   ├── maintain/     # WriteJailManager, DexoptManager, CacheManager, NightDrainAnchor
│   │   └── receivers/    # PackageReplacedReceiver, NightSnapshotReceiver, BootSyncReceiver, NightDozeTileService
│   └── ui/
│       ├── theme/        # Pure AMOLED black Material 3 tokens (#000000 bg, crisp dividers, zero grey haze)
│       ├── navigation/   # Single typed route spine (Destinations.kt)
│       ├── components/   # StatusBadge, MetricCard, SafeSlider, AppPickerSheet, ConfirmSummaryDialog
│       ├── screens/
│       │   ├── DashboardScreen.kt   # Root/Engine status, live CPU/GPU/RAM/thermal/battery telemetry, quick actions
│       │   ├── StandbyScreen.kt     # AppOps list, whitelist/blacklist picker, drift scan, HARDEN NOW
│       │   ├── TuningScreen.kt      # Capability-gated VM/ZRAM stats, charging, thermal, CPU cap, 60Hz/Dynamic, Cast block
│       │   ├── UsageScreen.kt       # Today/Yesterday screen time, cycle context, drain culprits
│       │   ├── MaintainScreen.kt    # Write jails, bg-dexopt, cache/fstrim, Night Doze, diagnostics export
│       │   └── AuditLogScreen.kt    # Arbiter write history, engine_status.json viewer, dry-run diff
│       └── viewmodel/    # One ViewModel per screen (StateFlow only, zero direct root/sysfs calls)
└── .github/workflows/
    ├── android-ci.yml    # Builds Kotlin APK + lint + unit tests + POSIX sh syntax/safety checks on push/PR
    └── release.yml       # On tag v2.x: builds APK + module zips and attaches to GitHub Release
```

### 4.4 Safe Tuning Controls Matrix (for `rodin` / `6.6.118`)

- **VM / ZRAM:** Read-only ZRAM stats (`disksize`, `orig_data_size`, `compr_data_size`, compression ratio, `mm_stat`, swap used) + safe runtime sliders ONLY if probed writable: `vm.swappiness`, `vm.vfs_cache_pressure`, `vm.dirty_ratio`, `vm.dirty_background_ratio`, `vm.page-cluster`. **Forbidden:** recreating/resizing `/dev/block/zram0` (owned by `fstab.enableswap`).
- **CPU:** Per-cluster read-only freqs/temps (`policy0`, `policy4`, `policy7`), governor viewer, runtime cap slider (88% default) with honest `HAL_OWNED` badge if `mtkpower` overrides it.
- **GPU:** Live freq/load/governor telemetry from probed MTK Mali/GPUDVFS nodes; writable controls only if probed safe.
- **Thermal & Charging:** Live thermal zone temps (`soc_max`, big/mid/little clusters, battery temp/current/voltage/status) + probed charging control (e.g., input suspend / charge limit if safely exposed on `6.6.118` — otherwise read-only).
- **Display & System Switches:** Existing ground-truth HyperOS 60Hz / Dynamic refresh rate toggle, Cast mDNS block toggle, Night Doze toggle + QS tile.
- **Removed:** All VoWiFi logic, controllers, switches, and `poco-vowifi-forcer` references from the new app.

---

## 5. GitHub Public Repo, Clean History & Release Plan

**Because `docfaizal/Doc-Optimizer` will be PUBLIC, strict hygiene runs BEFORE any push:**

1. **Privacy & secret gate:** Audit all files planned for the GitHub push to ensure **zero** personal dumps, diagnostic logs, keystores, IDs, or private notes are committed:
   - Exclude via `.gitignore`: `*.apk`, `*.idsig`, `*.zip`, `*.img`, `*.tar`, `*.gz`, `*.keystore`, `*.jks`, `local.properties`, `ghostlock-report*.zip`, `batterystats_full.txt`, `installed_base.apk`, `dist/`, `backups/`, `archive/`, `modules-repo/`, `HyperOptimize_extracted/`, `tools/PocoOptHelper/build/`, `tools/theme_backup_work/`, `.zcode/`, `.openchamber/`, `.superpowers/`, `docs/memory/` (keep local workspace copy intact; check whether `docs/` contains anything private before pushing).
2. **Preserve local state:** Local branches `Zcode` and `main` and ALL local files remain untouched.
3. **Clean orphan publish branch (`main` for GitHub):** Build a clean no-binary commit tree from the curated source/module/docs files, verify zero tracked binaries and zero secrets/PII, push to new public repo `docfaizal/Doc-Optimizer` via `gh repo create docfaizal/Doc-Optimizer --public`.
4. **Checkpoint Release (`v1.7.5-checkpoint`):** Upload via `gh release create`:
   - `PocoOptHelper.apk` (v1.7.5, versionCode 121)
   - `dist/poco-x7pro-optimizer.zip` (v1.2.1, versionCode 121)
   - `dist/poco-appops-standby.zip` (v1.2.3, versionCode 123)
5. **Working branch:** Branch `kotlin-hyperos` from `main`, push to GitHub, add `.github/workflows/android-ci.yml` + `release.yml`, and build everything in the cloud.
6. **Signing:** GitHub Actions produces debug-signed APKs out of the box (no secrets needed to start); optional release signing supported via GitHub Secrets (`KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) whenever the user wants release-signed updates.

---

## 6. Verification & Testing Strategy

- **Host-side (GitHub Actions CI — zero local SDK needed):**
  - `sh -n` syntax check + forbidden-pattern safety grep on all module `.sh` scripts (LF line endings enforced by `.gitattributes`).
  - Kotlin unit tests for `HardwareControlArbiter`, `SafetyPolicy` (verifies forbidden paths are always rejected), `CapabilityProber`, `EngineStatus` JSON parser, and `UsageEventEngine` calculations.
  - `./gradlew assembleDebug lintDebug` builds the installable APK as a downloadable CI artifact.
- **On-device (after user approves deploy, strictly behind `adb shell id -u == 0` gate):**
  - Side-by-side install of `com.poco.opthelper.next`.
  - Verify `engine_status.json` generation across: (a) early GhostLock run (~40s post-boot), (b) late GhostLock run (~5 min post-boot), (c) soft reboot (`ksud late-load --soft-reboot`).
  - Verify honest status badges (e.g., `HAL_OWNED` when `mtkpower` resets 88% cap, `UNKNOWN` for absent nodes).
  - Verify every retained Doc Optimizer feature except VoWiFi.

---

## 7. Phased Rollout

1. **Phase 0 — GitHub Repo + Clean History + Checkpoint Release:** Create public `docfaizal/Doc-Optimizer`, push clean no-binary `main`, publish `v1.7.5-checkpoint` release with the 3 binaries, create & push `kotlin-hyperos` branch.
2. **Phase 1 — Module-Led Engine (HyperOS 3/4 + GhostLock):** Add POSIX `harden.sh` + settle/recheck state machine + `engine_status.json` + unit/shell safety checks (no device changes until approved).
3. **Phase 2 — Kotlin App Skeleton + GitHub Actions CI:** Gradle/Compose AMOLED project on `kotlin-hyperos`, CI green, first downloadable APK artifact from GitHub Actions.
4. **Phase 3 — Core Safety Layer (`root/`, `atlas/`, `hardware/`, `telemetry/`):** `HardwareControlArbiter`, `CapabilityProber`, read-back verification, honest telemetry, audit log.
5. **Phase 4 — Feature Parity (minus VoWiFi) + Tuning UI:** Dashboard, Standby/AppOps, Tuning sliders (safe VM/ZRAM/thermal/charging/display/Cast), Usage, Maintain/Night Doze, Audit Log.
6. **Phase 5 — On-Device Validation & Cutover:** Side-by-side test on HyperOS 3.304 + `6.6.118`; fix any real-device quirks; optional cutover once user approves.
