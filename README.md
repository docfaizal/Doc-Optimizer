# Doc Optimizer

I built **Doc Optimizer** for my own daily driver - a **Poco X7 Pro (`rodin`, Dimensity 8400-Ultra)** running stock **HyperOS 3 (`OS3.0.304.0.WOJINXM`, kernel `6.6.118`)** on a **locked bootloader** with temporary root (Sesame / GhostLock → KernelSU-Next).

Between hospital shifts I got tired of HyperOS silently resetting my background limits, turning blurs back on after reboots, and letting random apps sip battery in the background. Everything here stays strictly RAM-only and respects AVB / `dm-verity` - nothing touches physical partitions, nothing gets flashed, and a normal reboot always puts the phone back to clean stock.

## What's Inside

This repo has two parts that work together:

1. **Doc Optimizer Next (`app-next/`)** - A local, offline Kotlin + Jetpack Compose control app (no `INTERNET` permission, zero background services, zero scheduled alarms, pure AMOLED black UI with 8 accent colors).
2. **Two RAM-only KernelSU-Next modules (`modules/`):**
   - **`poco-appops-standby`** - Cleans stray entries from the Doze whitelist, enforces strict AppOps (`WAKE_LOCK`, `RUN_IN_BACKGROUND`, `RUN_ANY_IN_BACKGROUND`) + `restricted` standby buckets on non-whitelisted apps, blocks mDNS cast discovery, supports optional per-UID kill-list network jails and write jails, and runs a `+45s` post-boot settle re-check because HyperOS re-adds some defaults after soft reboot.
   - **`poco-x7pro-optimizer`** - Applies safe runtime tweaks on boot: CPU cluster headroom caps, Mali GPU `coarse_demand` policy, `vm.page-cluster=0` & `vm.swappiness=60` (no `zram0` rebuilds), `support_dynamic_island_blur=0`, reduced kernel/logd noise (`log.tag=W`), `pm.dexopt.bg-dexopt=speed`, and display refresh-rate switching.

## App Features

- **Home Dashboard:** Loads in stages so the screen paints immediately - engine status card (`Harden Now` / `Audit`), 2×2 battery KPI grid (`Active %/hr`, `Idle %/hr`, `SOT`, `Deep Sleep %`), compact CPU cluster cards with frequency bars, GPU policy, RAM/ZRAM stats, and accent picker.
- **Standby & Quick Switches:**
  - One-tap profiles: **Messaging Boost** (temporarily lifts WhatsApp / Messages for consultations), **Night Doze** (manual deep idle toggle, also available as a **Quick Settings tile** with crescent moon icon and toast prompt), and **Daily Saver** (re-applies everything).
  - Instant toggles for WiFi background scanning, kernel mDNS Cast block (NextDNS safe), GMS `BODY_SENSORS`, Location, NFC, Bluetooth, and Mobile Data.
  - **HyperOS Interference Probe (`RUN POKE`)** to check if PowerKeeper / joyose / GMS re-granter is actively flipping ops back.
- **Apps & Whitelist:**
  - Dedicated whitelist manager (shows real app names, add/remove with icons, never touches what you didn't pick).
  - Fast batched **AppOps & standby-bucket scanner** (~0.5s across all installed apps via a single `dumpsys appops` + `dumpsys usagestats` pass).
  - Honest grouping - **Drifted** (any `allow` op or unexplained low bucket), **Recently Triggered / Cooldown** (all 3 ops still `ignore`, temporary Android bump like `u-ns` / `u-si` / `u-mb`), and **OS-Exempt / Active Widgets** (Doze-exempt or bound home-screen widgets).
  - **Per-app `Fix`** and **`Fix All`** (only touches drifted apps and re-verifies them in place).
- **Hardware Tuning:** Preview-then-apply sliders for `vm.swappiness` and `vm.page-cluster`, HyperIsland blur toggle, and 60Hz / Dynamic refresh-rate switch.
- **Screen Time (Zero Drain):** Reads Android `UsageEvents` on demand (no accessibility service, no background tracker). Accurate to the second (`Xh Ym Zs`), excludes the Home launcher, handles IST midnight boundaries properly, includes hourly drill-down + day insights, and lets you freeze/unfreeze non-system apps with one tap.
- **Maintenance:** `bg-dexopt` speed-drift scanner (**Compile Drifted Only** or full baseline run), persistent Cache Trim Cap (remembered across full reboots), Write Jails viewer, and read-only HMA-OSS module status.
- **Boot / AppOps Notification Only:** When `harden.sh` finishes a boot settle or manual harden run, the app posts one quiet summary notification (`12 applied • 0 drifted`). No spam from the kernel module, no background alarms.
- **Modern Navigation:** Floating AMOLED pill bottom bar (6 tabs, icons-only), auto-dismissing floating status pill above the bar, system back gesture + header back arrow on Audit.

## Safety Rules

Because the bootloader is locked, a few lines never get crossed:
- Never remount or write to `/system`, `/vendor`, `/product`, `/system_ext`, `/odm`, `/mi_ext`, or `/dev/block/*`.
- Never run `echo 3 > /proc/sys/vm/drop_caches`.
- Never touch stock `zram0` swap config or set `wfc_ims_mode=0`.
- Strict POSIX `sh` with `LF` line endings across every module script, validated automatically on every push.
- All runtime logs and state files live under `/data/local/tmp/poco_optimizer/{logs,state}/`.

See [`AGENTS.md`](AGENTS.md) and [`docs/PROJECT_RULES.md`](docs/PROJECT_RULES.md) for the full rule set.

## Branches

- **`kotlin-temproot`** - Active branch for locked-bootloader temporary root (current stable releases: `temproot-v*`).
- **`kotlin-permroot`** - Reserved for the future unlocked-bootloader / privileged system-app track (`permroot-v*`).
- **`main`** - Legacy Java `v1.7.5` checkpoint snapshot (`v1.7.5-checkpoint` release kept as rollback).

## Building

All APKs are built, tested, linted, R8-shrunk, and signed via **GitHub Actions** - no Android SDK bloat needed on a local machine.

- Push to `kotlin-temproot` → runs `Module Shell Safety CI` (`sh -n`, `dash -n`, `shellcheck`, safety grep, dry-run JSON schema check) + `Android Kotlin CI` (unit tests, lint, release build).
- Push a `temproot-v*` tag → builds the signed, R8-shrunk APK + both module zips, prints SHA-256 checksums, and publishes a GitHub Release.

## Quick Setup

1. Grab the latest release assets from [Releases](../../releases):
   - `DocOptimizer-temproot-v*.apk`
   - `poco-appops-standby-temproot-v*.zip`
   - `poco-x7pro-optimizer-temproot-v*.zip`
2. Flash both module zips in KernelSU-Next (after running Sesame / GhostLock).
3. Install the APK and grant root in KernelSU-Next + Usage Access (for Screen Time).
4. Wait **~2 minutes** after a soft reboot for the settle notification, then open **Apps → Scan AppOps** to confirm everything is clean.

For day-to-day module updates, scripts can also be synced directly to `/data/adb/modules/<id>/` with matching permissions and MD5 checks.
