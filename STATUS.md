# Doc Optimizer Next - Live Status (`kotlin-temproot`)

**Last Updated:** 2026-12-31 23:56 IST  
**Branch:** `kotlin-temproot` (temporary-root track)  
**Target Device:** Xiaomi Poco X7 Pro (`2412DPC0AI`, codename `rodin`, SoC `mt6899` / Dimensity 8400-Ultra)  
**OS / Kernel:** HyperOS 3 `OS3.0.304.0.WOJINXM` (Android 16 userspace), Kernel `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k`, **locked bootloader**  
**Root Method:** Sesame `1.2+993` (`GhostLock` `select_stack` + `futex`) → `ksud late-load --kmi android15-6.6` → KernelSU-Next (`kqvdie.zeykvw.hpbcyd`)  
**Current Stable Release:** **`temproot-v2.0.6`** (R8-shrunk APK + both updated modules)

---

## 1. Live Device Health Snapshot (2026-12-31 23:51 IST)

Verified read-only on connected device (`uid=0`, `u:r:ksu:s0`, `SELinux=1`, `up 1d 5h 04m`):

| Metric | Live Value |
|---|---|
| Engine Phase | `BOOT_SETTLED` (`104s`) - **`12/12 APPLIED, 0 drifted, 0 halOwned, 0 unsupported`** |
| Runtime Controls | `dynamic_island_blur=0`, `disable_window_blurs=1`, `swappiness=60`, `page-cluster=0`, `log.tag=W` |
| Theme Manager | `com.android.thememanager` disabled (`0` CPU, `0` ThemeReceiver/LoaderTask stalls) |
| Doze User Whitelist | `14` entries - **all 14 match `whitelist.txt`**, **`0` stray entries** |
| AppOps Audit (104 non-whitelisted `-3` apps) | **`97` enforced**, **`5` cooldown** (`u-mb`/`u-ui`/`u-si`, all ops `ignore`), **`2` OS-exempt widgets** (all ops `ignore`), **`0` drifted** |
| Battery (across ~45.7h w/ partial charges) | **SOT `19h 56m`** (`~9.4%/hr` active), **Screen-off `25h 47m`** (`~0.66%/hr` idle), **Deep Sleep `93.4%`** |
| CPU | `768% / 800%` idle; `miui.daemon` `~0.2%`, `powerkeeper` `~0.1%`, `securitycenter` `~0.05%` avg over 29h |
| Doc Optimizer Next | **`00:00:00` bg CPU**, **`0` alarms**, **`0` crashes**, `~117 MB` cached RSS when open |
| Known Minor Crash | `android:ui` (`SuspendedAppActivity.onClick`) throws `IllegalArgumentException: Package root does not exist!` when tapping a root-suspended app (harmless popup dialog; optional future polish) |

---

## 2. Safety & Storage Checklist

- Zero physical partition writes (`rw`, `remount`, `dd`, `/dev/block/*`, `flash_image`, etc.) - enforced by `tests/shell_safety_check.sh`.
- Zero `drop_caches`, zero `wfc_ims_mode=0`, zero `zram0` rebuilds, zero `bypass_charging`, zero VoWiFi.
- Zero `INTERNET` permission, zero background services, zero AlarmManager alarms in `com.poco.opthelper.next`.
- All v2 logs and state strictly under `/data/local/tmp/poco_optimizer/{logs,state}/` (enforced by CI check `6b`).
- Strict POSIX `sh` + `LF` endings (`sh -n`, `dash -n`, `shellcheck`).
- Persistent `libsu:core:6.0.0` root session (zero temp `.job_*.sh` writes).
- Release APKs R8-minified, resource-shrunk, and signed in GitHub Actions with `docfaizal-release.p12`.

---

## 3. Feature Verification Matrix (`v2.0.6`)

| Area | Status | Notes |
|---|---|---|
| Module-led GhostLock engine (`engine_lib.sh`, `harden.sh`) | Live & verified | Batched `dumpsys appops` settle re-check + `01-doze-whitelist-cleaner.sh` re-run at `+45s` |
| Explicit `ENGINE_UPDATED` boot/AppOps notification | Live & verified | Silent summary notification only; zero notification from `poco-x7pro-optimizer` |
| Instant 3-stage Home dashboard + 2×2 Battery KPIs | Live & verified | Paints `< 200 ms` from `engine_status.json` + hardware telemetry; secondary tabs load lazily |
| Floating pill bottom nav (6 icons) + floating status pill | Live & verified | Auto-dismisses in 3.5s; tap/swipe to dismiss; spinner when busy |
| Standby profiles, 7 switches, `RUN POKE`, Night Doze QS tile | Live & verified | Legacy crescent moon icon + Toast prompts + live `forceIdle`/`dozeState` + API 30+ subtitle |
| Fast AppOps scanner + Cooldown / OS-Exempt grouping | Live & verified | `~476 ms` batched scan; real app labels; per-app `Fix` + `Fix All` with in-place re-verify |
| Exact-to-the-second Screen Time (`core/screentime/`) | Live & verified | No 5s cutoff, Home launcher excluded, `Xh Ym Zs`, `AcUnit`/Play freeze icons |
| `bg-dexopt` speed drift + persistent Cache Cap + Write Jails | Live & verified | `SharedPreferences` + `/data/local/tmp/poco_optimizer/state/cache_cap.cfg` |
| Audit screen navigation | Live & verified | System `BackHandler` + header `←` icon button |
| R8 shrinking + resource shrinking | Enabled in `v2.0.6` | Shrinks release APK from `40 MB` to single-digit MB |
| Unit tests | **23/23 PASS** | Verified in `Android Kotlin CI` |

---

## 4. Open / Optional Future Items

1. Pass a valid suspending package name when suspending apps so Android's `SuspendedAppActivity` dialog does not crash on `"root"`.
2. Port verified shared Kotlin core & UI to `kotlin-permroot` once the bootloader is unlocked.
3. Optional: move `whitelist.txt` / `killlist.txt` / `jails.list` to `/data/adb/poco_optimizer/` so module updates never touch user lists.
