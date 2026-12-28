# PROJECT SUMMARY FOR AUDIT — Poco X7 Pro Optimization Suite

> **STATUS 2026-11-29:** the app/module versions and git state in this brief
> are from 2026-11-12 and STALE (current: app v1.7.5/121, optimizer module
> v1.2.1/121, appops module v1.2.3/123, branch `Zcode`). Read
> `docs/HANDOFF_MASTER.md` for the current state; keep this file for the
> original audit-priorities framing.

> **Purpose:** single self-contained brief for a code auditor (ponytail-audit or
> any reviewer). It explains WHAT exists, WHY it is built the way it is, and
> which "smells" are deliberate defenses against real, reproducible device
> quirks — so findings can be judged against device reality instead of generic
> best practice. Read together with `AGENTS.md` (binding rules) and
> `docs/PROJECT_RULES.md` (§A–F safety/release rules). Audit target: the
> zero-Gradle Android app `tools/PocoOptHelper/src` + `modules/*/scripts`.
> The auditor should CHANGE NOTHING — this is a second-opinion report only.

## 1. What this project is

A battery/storage optimization suite for ONE user's Xiaomi Poco X7 Pro
(codename `rodin`, Dimensity 8400-Ultra, HyperOS 2.0 / Android 15). Root is
**ephemeral** (DirtyFrag CVE-2026-43284/43500 page-cache exploit + KernelSU-Next
runtime; adbd runs as uid=0 in ksu context; a full reboot wipes root; soft
reboots keep it). The suite has two parts:

1. **Doc Optimizer app** (`tools/PocoOptHelper`, v1.7.3, code 119) — a
   zero-Gradle Android app (aapt2 + javac + d8 + apksigner via `build.ps1`;
   android.jar ONLY — no androidx, no Material, no third-party libs; flat
   package `com.poco.opthelper`; minSdk 30, targetSdk 34). 7 tabs:
   Battery / Hardware / Standby / Insights / Power / Maintain / Usage.
2. **KernelSU modules** (`modules/`): poco-appops-standby v1.2.0 (AppOps
   enforcement scripts 01–06, doze-whitelist cleaner, write-jail tmpfs mounts,
   embedded APK), poco-x7pro-optimizer v1.2.0 (display/energy tweaks),
   poco-vowifi-forcer (pre-existing, untouched). Packaged by
   `verify_and_build.bat` (LF/UTF-8/forbidden-grep/sh -n gates, 6 modules).

**Hard device constraints (context for every finding):** NEVER rw-mount/flash/
dd partitions (AVB/dm-verity → bootloop); NEVER `drop_caches` (kills the
page-cache root payload); NEVER telephony/VoWiFi mode changes (bricks radio);
POSIX sh only (`#!/system/bin/sh`), LF endings, no bashisms; `/data/data`
operations must go through `/proc/1/root` (init's namespace — see §5 quirk 3).

## 2. App architecture (what to audit)

- **Threading model:** one `Executors.newCachedThreadPool()` + `mainHandler`.
  ALL root shell work happens on executor/background threads; UI only ever
  touched via `mainHandler.post`. Two gated polling loops (Battery tab, 1.5s)
  killed on `onPause`/tab switch.
- **RootShell** (`RootShell.java`): `run(cmd)` = one command through a `su`
  session (blocking ≤120s, reader threads, destroyForcibly on timeout);
  `runScript(script)` = base64 → temp job file → `sh job` (THE safe path for
  multiline; forensics copy at `/data/local/tmp/poco_last_job.sh`).
- **Controllers (static utility classes over `AppContextHolder.get()`):**
  - `AppOpsController` — 4-op freeze (WAKE_LOCK/RUN_IN_BACKGROUND/
    RUN_ANY_IN_BACKGROUND/BOOT_COMPLETED = ignore) + RESTRICTED bucket for
    ~190 3rd-party apps; whitelist (messaging/banking/Mihon/dialer…).
  - `MaintainController` — stale-cache census/clean (7d/15MB floor, protected
    path patterns from a real data-loss incident), cache caps (LRU trim), batch
    uninstall, **IG tmpfs write-jail** (64MB tmpfs bind-mounted over
    `/data/data/com.instagram.android/app_analytics`; mounts via `/proc/1/root`),
    UFS health/fstrim/top-writers from `/proc/uid_io/stats` (11-column v3,
    writes = cols 5+9).
  - `InsightsController` — per-uid battery parse of `dumpsys batterystats`
    ("Estimated power use" section), AppOps drift census, Data-Saver lock.
  - `BatteryTelemetry` / `HardwareTelemetry` — sysfs + batterystats greps.
  - `Switchboard` — BT/NFC/PrivateDNS/doze/cast-block iptables toggles;
    `forceDeepIdle()`/`exitDeepIdle()` (single source of doze commands).
  - `UsageController` (v1.7.0–1.7.3) — per-uid cycle battery from ONE
    `dumpsys batterystats --charged` pull (`loadCycleBundle` → {list, label,
    cycleTotalMah}; regex makes fg/bg/cached OPTIONAL — `UID 0:` lines carry
    only fg:); events-based screen time (`loadScreenTimeSince` via
    UsageEvents ACTIVITY_RESUMED/PAUSED — one coherent window with the battery
    column); drill-down via `dumpsys batterystats --charged <pkg>` +
    `dumpsys procstats <pkg>` (Per-UID-Stats section; per-process duration
    lines do NOT exist on this build) + `/proc/uid_io/stats`; `parseDur`
    handles packed `+1h8m55s455ms` AND spaced `9h 22m 58s 295ms` tokens.
  - `DriftGuard` (BroadcastReceiver) + `EnforcementService` (shortService
    foreground, ~3min window) — post-boot +5min exact re-harden, 12h census
    (notify-only), 07:00 exact night snapshot (see §4 alarms).
  - `NightDozeTileService` — Quick Settings tile: ON =
    `dumpsys deviceidle force-idle deep`, OFF = `unforce` (NOT
    disable;enable — that leaves stale mForceIdle=true). State re-read live
    via `dumpsys deviceidle get force` on every shade pull. Toasts every
    toggle. Live-verified: screen-ON does NOT exit forced idle on this build.
- **UI:** manual pill-turned-floating-pill nav → per-tab visibility-toggled
  containers; programmatic views + XML mix; AMOLED monochrome palette
  (`colors.xml`, `card_background.xml`); dialogs built programmatically
  (full-black custom panel + transparent window — framework AlertDialog grey
  strips were a user complaint); SelectAdapter app-picker pattern.
- **Baseline-delta Usage view (v1.7.2/1.7.3):** "START FRESH COUNT" stores a
  prefs JSON baseline (rows {total,bg,fg,cached} + cycleTotalMah + timestamp);
  displayed values = current − baseline clamped ≥0; auto-invalidates when the
  charge cycle resets; long-press clears. REAL batterystats is NEVER modified
  by this feature (view-only deltas). Screen time and battery now always
  measure the SAME window (baseline time or midnight).

## 3. Modules (what to audit)

- `modules/poco-appops-standby/scripts/01–06` — POSIX sh, PID-guarded,
  idempotent, `write_val` existence+writability helper for every sysfs write.
  06 = write-jail (force-stop → flush underlying → tmpfs mount; refuses
  non-/data/data dirs). `jails.list` drives it (IG entry).
- Boot flow: module applies at boot-complete → MIUI/PowerKeeper resets ~50-100
  AppOps modes seconds later (PROVEN twice) → the app's +5min BOOT_REASSERT
  exact alarm re-hardens (receiver does zero long work; a receiver window
  ~10s ANR-killed the app once — all long work lives in EnforcementService).

## 4. Alarm reliability (recent deep-dive — 2026-11-12)

- Root-caused missed 07:00 snapshot: app updates pi_cancel alarms; inexact
  alarms get strangled by doze + standby-bucket demotion. Fixes: exact
  allow-while-idle one-shot + self-re-arm + self-update re-arm.
- **DEVICE FACT (deliberate design constraint):** MIUI never spontaneously
  delivers PACKAGE_REPLACED to this app (0 deliveries across ~10 installs,
  though manifest-registered; manual root broadcast works). Hence AGENTS.md
  §5.8 step 2.5 = manual re-arm broadcast after every install. An auditor may
  flag "dead code path" — it is defense-in-depth, kept intentionally.
- Known clock-domain trap: ELAPSED_* alarms take elapsedRealtime(), RTC_*
  take wall clock (a wall-clock-in-ELAPSED bug once scheduled +20,765 days;
  a bare-interval trigger caused a permanent alarm flood).

## 5. Hard-won device quirks (defend these against "simplify" findings)

1. `case "$p" in|a|b)` with a LEADING pipe or missing space after `in` kills
   the whole mksh script SILENTLY (bit twice). toybox grep rejects `\s`.
   `find -delete` prints every deleted path.
2. Java→su→mksh multiline escaping is fragile: ALL multiline shell goes
   through `RootShell.runScript` (base64→file→sh). Not paranoia — proven.
3. HyperOS namespace masking: the app's su inherits the APP's mount namespace;
   frozen/RESTRICTED apps' `/data/data` dirs appear as "No such file or
   directory" (not EACCES). All `/data/data` fs ops go through
   `/proc/1/root` (`MaintainController.dataPrefix()`); mounts via that path
   land in init's ns and propagate. Check mounts via `/proc/1/mounts`.
4. HyperOS resets batterystats on UNPLUG (not plug-in) — discovery of
   2026-11-12; it made a missed-snapshot rescue possible.
5. Batterystats accounting facts: uid totals include hardware components
   attributed while the app is on-screen, so fg:/bg:/cached: tokens do NOT sum
   to the uid total (they are a process-state cut). uid_io does NOT count
   tmpfs writes. procstats has per-UID state durations only.
6. AppOps `ignore` ≠ kill: WAKE_LOCK ignore blocks wakelock holds; background
   aliveness (1h20m for IG) with 50s actual CPU is the ENFORCEMENT WORKING.
   FCM high-priority delivery is exempt by design.
7. THEME SAFETY: a stale-cache sweep once deleted the applied theme's cached
   packages (2026-11-08 incident). Protected path patterns
   (`.wallpaper*`, `preset*`, `.config`, `theme/.data/rights|meta`) and
   thememanager/gallery exclusion-by-default are NON-NEGOTIABLE.

## 6. Self-footprint evidence (why "no polling/bloat" claims hold)

Read-only audits 2026-11-11/12: full Usage refresh + drill-down = 0 bytes UFS
storage writes (≈47KB page-cache only); Insights+Usage session = 60KB total;
CPU 0.0% at every sample; no su daemon (KSU per-exec spawns: 2 per refresh,
3 per drill-down); no log spam; crash buffer 0 throughout; the app had ZERO
wakeup events overnight (provably inert during sleep).

## 7. Known open items / risks (audit focus suggestions)

1. **Alarm delivery depends on manual steps** (§4) — a missed manual re-arm
   after an install silently disables the 07:00 snapshot until reboot/app-open.
   Consider: is there a root-side watchdog that fits the module model?
2. `RootShell.run` failures return exitCode −1 with stderr merged — callers
   mostly `isSuccess()`-check; some fire-and-forget paths exist (sysfs writes
   via `write_val`, dbgLog appends). Acceptable? Flag any that gate UI claims.
3. Prefs-JSON baseline (org.json, hand-rolled) — corrupt input dropped
   silently; is that the right failure mode?
4. Two `Thread.sleep` loops (Battery tab polling) — gated by volatile flags;
   verify no path re-enters without stopping the previous loop.
5. Regex parsers against live dumpsys output — formats verified 2026-11-11/12
   on THIS build; HyperOS updates can change them (documented formats live in
   `docs/superpowers/plans/2026-11-11-usage-stats-tab.md` + memory).
6. The module's `06-write-jail.sh` binds tmpfs over a live app dir — the
   force-stop-before-mount ordering is load-bearing; flag any reordering.
7. No automated tests exist (project testing protocol = static gates +
   on-device validation; AGENTS.md §4.4 overrides TDD). Audit findings should
   propose checks compatible with that (shell `sh -n`, grep gates, EXEC_ROOT
   triggers), not a JUnit port.

## 8. Pointer map (deeper docs)

| Area | Where |
|---|---|
| Binding rules (safety, shell, app dev, root gate) | `AGENTS.md` |
| Consolidated §A–F rules | `docs/PROJECT_RULES.md` |
| Master index + live state + full work log | `docs/HANDOFF_MASTER.md` |
| v1.7.0 implementation plan (exact formats/regexes) | `docs/superpowers/plans/2026-11-11-usage-stats-tab.md` |
| Display key maps (never force 120Hz) | `docs/PHASE0_GROUND_TRUTH.md` |
| Locked temp-root module rules (61 rules) | `docs/LOCKED_BL_TEMP_ROOT_MODULE_RULES.txt` |
| Agent memory mirror (richest: pocox7pro-planb-storage) | `docs/memory/` |
| Packaging pipeline | `verify_and_build.bat`, `build.ps1` |
| Single-module zip helper | `build_module.ps1` |

## 9. Current state (2026-11-12 night)

App v1.7.3 (code 119, APK md5 `69e0d654…`) in sync across installer /
host-embed / `/data/adb/modules/poco_appops_standby/app/` / Download (md5
verified every hop). Modules v1.2.0. Git branch `Zcode` (no remote); rollback
anchors: `6024b52` v1.6.8, `dc3373d` v1.7.1, `1d973ff` v1.7.2, `c8a7169`
v1.7.3 (binaries committed). Planned-but-not-built (user-gated): Night-Doze
auto-release safety net (forced idle + screen-on 10+min → auto-unforce);
charge-transition release verification. Battery/health facts: night doze floor
≈15–20mAh/h; daytime screen-off ≈144mAh/h (HyperOS floor, modem poor-signal
dominated); battery 93.1% health, UFS wear band 1 (pristine).
