# Doc Optimizer Next — Progress Log (`kotlin-temproot`)

**Repository:** `https://github.com/docfaizal/Doc-Optimizer`  
**Branches:** `main` (v1.7.5 baseline), `kotlin-hyperos` (anchor), **`kotlin-temproot`** (active), `kotlin-permroot` (future unlocked-BL system-app track)  
**Checkpoint Release (Rollback Target):** `v1.7.5-checkpoint`

---

## Completed Phases

### Phase 0 — Clean Repo, Checkpoint Release & Branch Split (`199a766`)
- Created public, binary-free repo `docfaizal/Doc-Optimizer` (local history & personal files untouched).
- Published `v1.7.5-checkpoint` release with `PocoOptHelper.apk` (v1.7.5 / 121), `poco-x7pro-optimizer.zip` (v1.2.1 / 121), and `poco-appops-standby.zip` (v1.2.3 / 123).
- Uploaded permanent signing secrets (`KEYSTORE_B64`, `KEYSTORE_PASSWORD` from `docfaizal-release.p12`).
- Split rewrite into two tracks: `kotlin-temproot` (`temproot-v*`) and `kotlin-permroot` (`permroot-v*`).

### Phase 1 — Module-Led HyperOS 3/4 + GhostLock Engine (`219e73b`)
- Added `modules/poco-appops-standby/scripts/engine_lib.sh` (atomic `mkdir` + `boot_id` stale lock recovery, 1 MB log rotation, bounded `WAIT_SETTLE`, direct `/proc/sys/vm/*` writes without `chmod`, atomic `engine_status.json`).
- Added `modules/poco-appops-standby/scripts/harden.sh` (`--boot`, `--now`, `--delta`, `--status`, `--dry-run` with `+45s` `SETTLE_RECHECK`).
- Converted `service.sh` to thin wrapper; whitelisted `kqvdie.zeykvw.hpbcyd` (KSU-Next manager) and `com.poco.opthelper.next`.
- Updated `poco-x7pro-optimizer` (`scripts/lib.sh` skips `chmod` on `/proc/sys/*`; `05-thermal-logreduce.sh` + `uninstall.sh` re-assert & restore `support_dynamic_island_blur=0`, `vm.page-cluster=0`, `vm.swappiness=60`).
- Removed `modules/poco-vowifi-forcer` from `kotlin-temproot`.
- Added `tests/shell_safety_check.sh`, `.github/workflows/shell-ci.yml`, `.gitattributes`.
- **CI Run:** `52751359263` (`Module Shell Safety CI`) — **PASS (9s)**.

### Phase 2 — Kotlin + Compose AMOLED App Skeleton & Cloud Build (`a9351af`)
- Created `app-next/` (`com.poco.opthelper.next`, zero local SDK bloat, no `INTERNET` permission, pure `#000000` AMOLED Material 3 theme, 6 typed routes).
- Added `.github/workflows/android-ci.yml` (`testDebugUnitTest`, `lintDebug`, signed `assembleRelease`, artifact upload).
- Added `.github/workflows/release-temproot.yml` (publishes signed APK + both temp-root module zips on `temproot-v*` tags).
- Dropped `bypass_charging` (unsupported on stock `6.6.118`).
- **CI Runs:** `52752807721` (`Android Kotlin CI`) — **PASS (3m34s)**; `52752807432` (`Module Shell Safety CI`) — **PASS**.

### Phase 3 — Core Safety, Arbiter, FrostTime-Inspired Screen Time & 8-Color Accents (`7abafc8`)
- Implemented `SafetyPolicy`, `CapabilityProber`, `RootSession`, `EngineClient` + pure-Kotlin `EngineStatusParser`, `HardwareControlArbiter`, `TelemetryReader`.
- Replaced old Battery Usage completely with clean, original FrostTime-inspired Screen Time engine (`core/screentime/`), fixing all 7 identified FrostTime bugs (local IST timezone slicing, screen-off/keyguard/shutdown state machine, accurate per-hour opens, Late Night `22–00` + After Midnight `00–05`, exact default Home launcher exclusion, bounded `LruCache` + coroutines, arbiter-gated freeze/unfreeze).
- Added 8-color AMOLED `AccentPalette` + `AccentStore` (`Pure White`, `Titanium`, `Ice Blue`, `Emerald`, `Amber`, `Coral`, `Violet`, `Teal`).
- Upgraded `shell-ci.yml` with `dash -n` and strict `engine_status.json` schema validation.
- Added 6 new JVM unit test suites (7 total).
- **CI Runs:** `52755007308` (`Module Shell Safety CI`) — **PASS**; `52755007465` (`Android Kotlin CI`) — **PASS (3m59s)**.

### Phase 4 — Expressive M3 UI, Switches/Profiles/Probe, `bg-dexopt` Drift & Persistent Cache Cap (`b9b2cec`)
- Built `ExpressiveSwitch` (spring thumb morph `16dp→24dp`, inner check/close glyph, haptics), `AnimatedAmoledCard`, `AccentPickerRow`, `HourlyBandChart`, `PreviewSliderRow`, and smooth `AnimatedContent` tab transitions.
- Wired all 6 live screens (`Dashboard`, `Standby`, `Tuning`, `Usage`, `Maintain`, `Audit`) + `MainViewModel`.
- Preserved all 3 one-tap profiles (`Messaging Boost`, `Night Doze`, `Daily Saver`), all 7 individual switches (`wifiScan`, `castBlocked`, `gmsBodySensors`, `location`, `nfc`, `bluetooth`, `mobileData`), `RUN POKE`, and `NightDozeTileService`.
- Added `bg-dexopt` speed-drift scanner (`DexoptDriftParser` + `Compile Drifted Only` + `Full bg-dexopt`).
- Fixed full-reboot cache cap persistence (`CacheCapStore`: `SharedPreferences` + `/data/local/tmp/poco_optimizer/state/cache_cap.cfg`).
- Added HMA-OSS read-only status chip.
- Added `DexoptDriftParserTest` and `CacheCapCodecTest` (9 total unit test suites).
- **CI Run:** `52756919145` (`Android Kotlin CI`) — **PASS (4m10s)**.

### Audit Prep & Read-Only Device Check (2026-12-31)
- Caught and fixed **two real issues** via live read-only device audit before installing anything:
  1. `DexoptController`: replaced `\s` with POSIX `[[:space:]]` (HyperOS `toybox grep` rejects `\s`).
  2. Moved **all** remaining `/data/local/tmp/poco_*` root references in `modules/` and `app-next/` strictly under `/data/local/tmp/poco_optimizer/{logs,state}/` and added CI check `6b` enforcing it forever.
- Verified `com.android.thememanager` stays disabled (`enabled=3`) across reboot with zero crashes, zero `ThemeReceiver-drm`, and zero `LoaderTask` reloads across 3 `CHECK_TIME_UP` runs.
- Added `STATUS.md` and `PROGRESS.md` for independent read-only agent audit.

---

## Remaining Steps

1. **Independent read-only audit** (using `STATUS.md` + `PROGRESS.md`).
2. *(Optional)* **Phase 4.5:** Add UI dialogs for AppOps whitelist/blacklist picker, `Run Cache Trim` execution button, Write Jails viewer, and 07:00 Night Doze morning-flush alarm.
3. **Phase 5 — Release & Controlled Cutover (only on user's explicit "go"):**
   - Tag & publish `temproot-v2.0.0-tr1` on GitHub Actions.
   - Backup live `/data/adb/modules/*` + app prefs on device.
   - Direct-sync new modules → uninstall legacy `com.poco.opthelper` → install signed `com.poco.opthelper.next`.
   - Verify live behavior; log any error verbatim and rollback cleanly to `v1.7.5-checkpoint` if needed.
4. **Later (`kotlin-permroot`):** Port verified shared Kotlin core & UI to unlocked-BL privileged system-app track (`/system_ext/priv-app/` + `privapp-permissions-docoptimizer.xml`).
