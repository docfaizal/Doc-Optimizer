# Doc Optimizer Next — Read-Only Audit Status (`kotlin-temproot`)

**Last Updated:** 2026-12-31 00:22 IST  
**Branch:** `kotlin-temproot` (temporary-root track; separate from `kotlin-permroot`, `kotlin-hyperos`, and `main`)  
**Target Device:** Xiaomi Poco X7 Pro (`2412DPC0AI`, codename `rodin`, SoC `mt6899` / Dimensity 8400-Ultra)  
**Target OS / Kernel:** HyperOS 3 `OS3.0.304.0.WOJINXM` (Android 16 userspace), Kernel `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k`, **locked bootloader**  
**Root Method:** Sesame `1.2+993` (`GhostLock` `select_stack` + `futex`) → `ksud late-load --kmi android15-6.6` → KernelSU-Next (`kqvdie.zeykvw.hpbcyd`)

> **Important:** Nothing from `kotlin-temproot` has been installed or synced to the phone yet. The device is still running legacy `v1.7.5` / `poco-appops-standby v1.2.3` / `poco-x7pro-optimizer v1.2.1` until all phases are audited and approved for cutover.

---

## 1. Safety & Storage Guarantees (Audit Checklist)

- **Zero physical partition writes:** No `mount -o rw`, `remount`, `dd if=`, `/dev/block/*`, `flash_image`, `bootctl`, `magiskboot`, `avbctl`, or `blockdev --setrw` anywhere in `modules/` or `app-next/`.
- **Zero forbidden runtime calls:** No `drop_caches`, no `wfc_ims_mode=0`, no `zram0` rebuilds (`mkswap`/`swapoff`), no `bypass_charging` (unsupported on stock `6.6.118`), no VoWiFi module/UI.
- **No `INTERNET` permission** in `app-next/app/src/main/AndroidManifest.xml` (pure local root control plane).
- **Strict `/data/local/tmp/` discipline:** Every v2 module & app file lives strictly under `/data/local/tmp/poco_optimizer/{logs,state}/`. Zero files are written directly to `/data/local/tmp/` root (verified by CI check `6b` in `tests/shell_safety_check.sh`). Personal files (`Frost-*`, `old-paradise-loader.sh`, `paradise-loader.sh`) are never touched.
- **Strict POSIX + LF endings:** Enforced by `.gitattributes`, `sh -n`, `dash -n`, `shellcheck -s sh -S error`, and CRLF scan in `.github/workflows/shell-ci.yml`.
- **Release signing:** Signed in GitHub Actions with `docfaizal-release.p12` via repository secrets (`KEYSTORE_B64`, `KEYSTORE_PASSWORD`); zero keystores or passwords committed.

---

## 2. Live Read-Only Compatibility Verification (2026-12-31 00:22 IST)

All probes executed read-only on the connected phone (`uid=0`, `context=u:r:ksu:s0`, `enforce=1`, uptime `5h 35m`, zero changes made):

| Probe | Result | Notes |
|---|---|---|
| `/sys/devices/system/cpu/cpufreq/policy{0,4,7}/scaling_cur_freq` | `OK` | `300000` / `2300000` / `1000000` |
| `/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq` | `OK` | `1200000` |
| `/sys/class/misc/mali0/device/power_policy` | `OK` | `[coarse_demand] always_on` |
| `/sys/block/zram0/{disksize,mm_stat,backing_dev,comp_algorithm}` | `OK` | `8589934592`, `backing_dev=none`, `[lz4]` |
| `/sys/class/power_supply/battery/{temp,capacity}` | `OK` | `272` (`27.2°C`), `47%` |
| `/proc/sys/vm/{page-cluster,swappiness,vfs_cache_pressure}` | `OK` | Stock post-reboot `3 / 100 / 100` (proves Phase 1 boot re-assert is needed) |
| `settings get global support_dynamic_island_blur` | `OK` | `1` post-reboot (Phase 1 re-asserts `0`) |
| `settings get global disable_window_blurs` | `OK` | `1` |
| All 7 switches (`wifi_scan`, `cast_cnt`, `BODY_SENSORS`, `location`, `nfc`, `bluetooth_on`, `mobile_data`) | `OK` | All commands returned valid state; GMS UID `10151` parsed cleanly |
| `dumpsys deviceidle get deep` / `get force` | `OK` | `ACTIVE` / `false` |
| `hma_oss_zygisk` module check | `OK` | `ACTIVE` |
| `04-display-refresh.sh` | `PRESENT` | Verified on device |
| `dumpsys package dexopt` regex | **FIXED** | Caught `toybox grep` rejecting `\s`; switched `DexoptDriftParser.kt` to POSIX `[[:space:]]` and verified real format (`  [pkg]` / `      arm64: [status=...] [reason=...]`) |
| `com.android.thememanager` disabled check | `OK` | `enabled=3`, `stopped=true`, no PID; survived reboot; **zero** `ThemeReceiver-drm`, **zero** `LoaderTask`, **zero** crashes across 3 `CHECK_TIME_UP` runs (`117ms` total!) |

---

## 3. Feature Matrix (`kotlin-temproot`)

| Area | Implemented | Unit Tested | Not Yet Wired (Optional Phase 4.5) |
|---|---|---|---|
| Module-led HyperOS 3/4 + GhostLock engine (`engine_lib.sh`, `harden.sh`) | Yes | CI (`dash -n`, `shellcheck`, dry-run JSON schema) | Live on-device test (awaiting Phase 5 cutover) |
| `SafetyPolicy`, `CapabilityProber`, `RootSession`, `HardwareControlArbiter`, `EngineStatusParser` | Yes | Yes (`SafetyPolicyTest`, `HardwareControlArbiterTest`, `EngineStatusParserTest`) | On-device smoke test |
| Live telemetry reader (CPU/GPU/RAM/ZRAM/battery/VM/blur) | Yes | — (shell output verified read-only on device) | Live UI verification |
| 8-color AMOLED Accent Palette (`AccentPalette.kt` + `AccentStore`) | Yes | Yes (`AccentPaletteTest`) | Visual check on device |
| 3 one-tap profiles + all 7 individual switches + `RUN POKE` + `NightDozeTileService` | Yes | — (all read probes verified on device) | Live toggle test on device |
| Preview-then-apply VM sliders + HyperIsland blur + 60Hz/Dynamic toggle | Yes | Yes (via `HardwareControlArbiterTest`) | Live write test on device |
| FrostTime-inspired Screen Time instrument (`core/screentime/`, zero drain, replaces old Battery Usage) | Yes | Yes (`ScreenTimeAccumulatorTest`, `ScreenTimeInsightsTest`) | Custom date picker dialog (Today/Yday/7D/30D wired) |
| `bg-dexopt` speed drift scanner + `Compile Drifted Only` + full `bg-dexopt` | Yes | Yes (`DexoptDriftParserTest`) | Live compile run on device |
| Persistent Cache Trim Cap (`SharedPreferences` + `/data/local/tmp/poco_optimizer/state/cache_cap.cfg`) | Yes | Yes (`CacheCapCodecTest`) | Per-app LRU cache trim execution button |
| AppOps whitelist/blacklist app-picker dialog & Write Jails viewer + 07:00 flush alarm | Module ready | — | Optional UI dialogs (Phase 4.5) |

---

## 4. Key Caveats for Read-Only Auditors

1. **Two known paths are NOT yet wired in UI (documented honestly):**
   - `AppOps` searchable whitelist/blacklist picker UI (and `Run Cache Trim` execution button using the saved persistent cap).
   - Write Jails UI viewer & 07:00 Night Doze morning-flush alarm (module already enforces `jails.list` and `whitelist.txt` on boot).
2. **`/data/local/tmp` root check:** Only files inside `/data/local/tmp/poco_optimizer/` are created by `kotlin-temproot`. Legacy files currently seen at `/data/local/tmp/poco_*` belong to the *old* `v1.7.5` app still installed on the phone.
3. **Read-only checks recommended before Phase 5 cutover:**
   - Review `modules/poco-appops-standby/scripts/harden.sh` and `engine_lib.sh`.
   - Review `app-next/app/src/main/java/com/poco/opthelper/next/core/atlas/SafetyPolicy.kt` and `core/hardware/HardwareControlArbiter.kt`.
   - Review `app-next/app/src/main/java/com/poco/opthelper/next/core/screentime/ScreenTimeAccumulator.kt`.
   - Verify `tests/shell_safety_check.sh` and both GitHub Actions workflows pass green.
