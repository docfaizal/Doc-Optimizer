# Doc Optimizer Next — Progress Log (`kotlin-temproot`)

**Repository:** `https://github.com/docfaizal/Doc-Optimizer`  
**Branches:** `main` (legacy v1.7.5), **`kotlin-temproot`** (active stable track), `kotlin-permroot` (future unlocked-BL track)  
**Rollback Checkpoint:** `v1.7.5-checkpoint`

---

## Completed Milestones

### Phase 0 — Clean Repo, Checkpoint Release & Branch Split (`199a766`)
- Created public, binary-free repo `docfaizal/Doc-Optimizer`.
- Published `v1.7.5-checkpoint` with legacy Java APK (`v1.7.5`) and modules (`v1.2.1` / `v1.2.3`).
- Configured GitHub Actions signing secrets (`KEYSTORE_B64`, `KEYSTORE_PASSWORD`).

### Phase 1 — Module-Led HyperOS 3/4 + GhostLock Engine (`219e73b`)
- Added `engine_lib.sh` (atomic `mkdir` + `boot_id` lock, log rotation, bounded `WAIT_SETTLE`, no-`chmod` `/proc/sys/vm/*` writes, atomic `engine_status.json`) and `harden.sh` (`--boot`/`--now`/`--delta`/`--status`/`--dry-run` + `+45s` `SETTLE_RECHECK`).
- Whitelisted `kqvdie.zeykvw.hpbcyd` (KSU-Next manager) and `com.poco.opthelper.next`; removed `poco-vowifi-forcer`.
- Added `tests/shell_safety_check.sh` and `.github/workflows/shell-ci.yml`.

### Phase 2–4.5 — Kotlin/Compose Rewrite, Safety Core, Audit Fixes & `libsu` (`a9351af` → `ad0c471`)
- Built full AMOLED Compose app (`app-next/`) with zero local SDK bloat and zero `INTERNET` permission.
- Implemented `SafetyPolicy`, `CapabilityProber`, `HardwareControlArbiter`, `TelemetryReader`, `BatteryStatsTelemetry`, FrostTime-inspired `core/screentime/`, 8-color `AccentPalette`, `bg-dexopt` speed drift scanner, persistent `CacheCapStore`, `WhitelistController`, `CacheTrimRunner`, `WriteJailViewer`, and `EngineUpdatedReceiver`.
- Fixed all verified claims from independent read-only audit (`B1`–`B7`, `M3`, `M5`, `S1` redaction).
- Adopted persistent **`com.github.topjohnwu.libsu:core:6.0.0`** (zero temp `.job_*.sh` writes).
- Enforced **manual-only Night Doze** (removed 07:00 alarm).

### Phase 5 — Live Cutover & Production Releases (`temproot-v2.0.0-tr1` → `temproot-v2.0.6`)
- **`v2.0.0-tr1`** — Full device backup (PC + device), synced v2 modules, removed legacy `com.poco.opthelper` v1.7.5 (retiring old `EXEC_ROOT` token), verified soft reboot (`BOOT_SETTLED`).
- **`v2.0.1-tr1` (`bf458b8` / `d3b0ba7`)** — Added `BatteryStatsTelemetry` (active/idle `%/hr`, SOT, screen-off, deep sleep `%`, awake while off; fixed `ms|d|h|m|s` regex), dedicated `Apps` tab, `StatusPill` wrap fix, `FlowRow` cache-cap chips, 1-tap `Add Night Doze Tile`.
- **`v2.0.2-tr1` (`40985f5`)** — Restored legacy half-cut crescent moon QS tile icon (`ic_night_doze_moon.xml`), separated OS-Exempt/Active Widgets from real drift, hardened `harden.sh` `+45s` `SETTLE_RECHECK` to re-run `01-doze-whitelist-cleaner.sh` (stripping all 8 HyperOS boot-re-added Doze entries), added `appops_enforced.list` session tracking.
- **`v2.0.3-tr1` (`4ef1728`)** — Restored Night Doze Toast prompts & live `forceIdle`/`dozeState` display, built sleek floating pill bottom nav (6 icons) + auto-dismissing floating status pill, added `BackHandler` + `←` header arrow on Audit, replaced 400+ `cmd`/`am` forks with batched `dumpsys appops` + `dumpsys usagestats` (**`476 ms`** for 450 packages — **44× faster**), added per-app `Fix` with in-place re-verification.
- **`v2.0.4-tr1` (`5fdd2ce` / `60425a0`)** — Wired silent AppOps/boot-only summary notification into `EngineUpdatedReceiver` using explicit `-n` component broadcast in `harden.sh` (no notification from `poco-x7pro-optimizer`).
- **`v2.0.5-tr2` (`3f8f61c` / `779c045`)** — Instant 3-stage Home dashboard (2×2 battery KPI grid, CPU cluster bars), modern rounded icons replacing text actions, real app names across all AppOps lists, honest **Recently Triggered / Cooldown** group (`u-ns`/`u-si`/`u-mb`), exact-to-the-second Screen Time (removed 5s cutoff, excluded Home launcher, fixed pre-midnight ghost guard, `Xh Ym Zs`), batched `harden.sh` `SETTLE_RECHECK` logging exact flipped ops, tidied `04-killlist-jail.sh` logs. (**23/23 unit tests passed.**)
- **`v2.0.6` (Stable Release)** — Enabled **R8 code minification & resource shrinking** (`isMinifyEnabled = true`, `isShrinkResources = true`) with explicit keep rules for `libsu` and manifest components, marked release as **stable (`Latest`)** with both updated module zips attached, rewrote `README.md` in plain developer voice, and updated `STATUS.md` & `PROGRESS.md`.

---

## Future Tracks

- **Optional polish:** Pass a valid suspending package name when freezing apps so Android's `SuspendedAppActivity` dialog stops throwing `Package root does not exist!`.
- **`kotlin-permroot`:** Port shared Kotlin core & UI to unlocked-bootloader privileged system-app track when ready.
