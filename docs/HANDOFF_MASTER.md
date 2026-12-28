# HANDOFF MASTER — Poco X7 Pro Optimization Suite (current state: 2026-12-29)

> **Read this file first, in full.** It is the single master index: current live
> state, complete work summary, where every file lives, and the memory index.
> Then read `AGENTS.md` (binding rules — safety, app-dev, ADB ROOT GATE + daemon
> hygiene, §5.8 sync chains, §5.9 module direct-sync + /data/local/tmp discipline)
> before touching anything. **Updated 2026-12-29 for HyperOS 3.0.304.0.WOJINXM
> / kernel `6.6.118` / Sesame GhostLock** (the §2–§3 module versions table reflects
> the 2026-11-29 baseline; live 2026-12-29 deltas are recorded in §1.1 below).

---

## 0. Quick-start for a new agent

1. Read this file → `AGENTS.md` (binding) → `docs/PROJECT_RULES.md` (§A–§F).
2. **ADB ROOT GATE first, always**: `adb shell id -u` must return `0` (ksu
   context) before any device-touching command; if not root → STOP and ask the
   user to re-run **Sesame / GhostLock** (every FULL reboot wipes temp root; a soft reboot
   via `ksud soft-reboot` preserves it). **Keep the `adb` daemon running for the
   entire session** — never run `adb kill-server` unless recovering from an error.
3. Approvals: never change device state without the user's explicit "go";
   answer doubts first, never guess; NEVER sleep >60s — poll instead
   (memory `pocox7pro-approval-workflow.md`).
4. Rollback: git branch `Zcode`, tree clean at `c2ffc21`; anchors in §7.

## 1. Device & root profile

- Xiaomi Poco X7 Pro (codename **rodin**, `2412DPC0AI`, Dimensity 8400-Ultra /
  mt6899), stock **HyperOS 3 (`OS3.0.304.0.WOJINXM`, SystemUI `16.03.251211.r` /
  Android 16 userspace, Poco Launcher `RELEASE-6.01.05.2239-03141600`, ThemeManager
  `3.0.4.32-global`)**, kernel `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k`
  (GKI android15-6.6). **Bootloader LOCKED** (AVB enforced).
- Root = **Sesame (`1.2+993`) ephemeral temp root via GhostLock** (`select_stack` /
  `pselect6` + `futex CMP_REQUEUE_PI`, native 64-bit, `mm_struct` stride `1280`,
  `init_cred` pinned in kernel RAM; DirtyFrag does NOT land on `6.6.118`) →
  `ksud late-load --kmi android15-6.6` → **KernelSU-Next** (spoofed manager
  `kqvdie.zeykvw.hpbcyd`) → restores `SELinux enforce=1` (~22–27s). **NoMount** is
  **NOT currently installed** on HyperOS 3.304.
- Full reboot → root gone; `ksud soft-reboot` → userspace/zygote restart only:
  kernel uptime + sysfs persist, root survives, `resetprop -n` props survive,
  system_server state (AlarmManager) resets. `/data/adb`, `/data/property/persistent_properties`,
  and `chattr +i` files on `/data` survive FULL reboots without root.

### 1.1 HyperOS 3.304 verified deltas (2026-12-28/29)
- **Active KSU modules (6):** `poco_appops_standby`, `poco_x7pro_optimizer`, `zygisksu`,
  `frostkernel_gyro`, `hma_oss_zygisk`, `unlimitedphotos` (NoMount absent).
- **Persistent visual props (verified post-reboot):** `persist.sys.advanced_visual_release=4`,
  `persist.sys.background_blur_supported=true`, `persist.sys.computility.cpulevel=6`,
  `persist.sys.computility.gpulevel=6`, `persist.sys.mi_shadow_supported=false`,
  `global.disable_window_blurs=1`. (`global.support_dynamic_island_blur` resets to `1` on
  boot — needs boot re-assert to `0`.) Backup: `/data/local/tmp/poco_optimizer/state/visual_backup_20261228.txt`.
- **AMOLED black theme (`chattr +i` locked, survived 4× `CHECK_TIME_UP` + full reboot):**
  `/data/system/theme/{com.android.systemui (incl. 44 1:1 iOS battery assets), miui.systemui.plugin, framework-miui-res, com.android.settings, com.mi.android.globallauncher}`.
- **Why old re-assert is hit-and-miss on HyperOS 3:** Sesame/GhostLock can run at 37s OR
  4m 43s post-boot, racing `BOOT_COMPLETED + 5 min` (`shortService` 3-min cap). Spec:
  `docs/superpowers/specs/2026-12-28-doc-optimizer-kotlin-hyperos3-design.md`.
- **Health (2026-12-29):** ~6 lines/s logcat, 0 fatal crashes, MIUI CPU clean,
  `com.google.android.as` (`bucket=10 reason=u-si`, privileged) negligible (0s CPU, 0.5s wake);
  `com.google.android.as.oss` disabled. Watch items: whitelist `kqvdie.zeykvw.hpbcyd` (KSU
  manager), `com.akshaykadam.pixelboard` (25m CPU / 228 MB Wi-Fi), `poffreason=AP_WDT` in
  GhostLock boot cmdline, `com.instagram.android` currently absent.
- Battery 93.1% health (6099/6550 mAh, 243 cycles); UFS wear band 1 (pristine).
- fstab.mt6899 layout fully verified on-device 2026-11-28 and documented in
  AGENTS.md §1 (erofs super partitions + ext4 fallback rows, AVB specifics,
  22 stock OverlayFS mounts, writable GPT: /data f2fs inlinecrypt dm-67,
  /metadata f2fs, /mnt/rescue, protect_f/protect_s, raw emmc firmware mounts,
  `/vendor/etc/fstab.enableswap` = stock zram `zramsize=100%` — modules must
  NOT touch zram).

## 2. Live state on device (as of 2026-11-29)

| Item | State |
|---|---|
| Doc Optimizer app | **v1.7.5** (code 121, commit `67c2ca7`), APK md5 `626302aa6708f59d4d10bc374d9bb238` — installed + embedded everywhere |
| Module poco_x7pro_optimizer | **v1.2.1** (code 121) on device AND in dist zips: display key maps, Dimensity energy tuning, **NEW `scripts/05-thermal-logreduce.sh`** (HyperCool port: 88% cpufreq cap, Mali power_policy, input-boost pins, logging reduction, `pm.dexopt.bg-dexopt=speed`, standby keys) + uninstall restore path |
| Module poco_appops_standby | **v1.2.3** (code 123) on device AND in dist zips: AppOps enforcer (+6 explicit freezes), doze-whitelist cleaner, cast-block, **06-write-jail.sh** (IG analytics tmpfs), **killlist.txt ships 8 telemetry pkgs** (network jail re-applied each boot), **v1.2.3: service.sh self-healing DriftGuard re-arm broadcast after the boot marker** |
| Module poco_vowifi_forcer | v1.0/1 — untouched (VoWiFi sentinel) |
| HyperCool module | **NOT installed** (decision: gap ported into our optimizer instead); audited zip archived at `modules-repo/HyperCool_v2.4.2.zip` |
| Enforcement | ~190 3rd-party apps frozen (4 AppOps modes + RESTRICTED bucket); whitelist 22 apps protected (single source: `/data/adb/modules/poco_appops_standby/whitelist.txt`) |
| Debloat jail (killlist) | 8 pkgs: miui analytics/daemon/bugreport/msa.global/systemAdSolution + facebook appmanager/services/system. On-device reality: analytics (uid 10179) + msa.global (10197) iptables/ip6tables OUTPUT DROP live (3 rules incl. cast-block); daemon = uid 1000 → jail interlock correctly refuses (freeze covers it); 6 pkgs not installed → `[SKIP]` placeholders |
| Post-boot enforcement | BOOT_COMPLETED received → app re-arms alarms → **BOOT_REASSERT +5 min exact** → EnforcementService harden (27 s fast path) → census → "Enforcement hardened after boot" notification. v1.2.3 broadcast = defense-in-depth. KNOWN ONE-OFF: on a COLD system_server the harden can exceed the shortService ~3-min cap → final notify lost (once, 19:16:40 2026-11-28; second reboot completed in 27 s + notified) |
| Night snapshot | RTC_WAKEUP exact 07:00 one-shot, self re-arming, F21 flush-only + silent morning notify (channel `doc_optimizer_night`, id 2003); night stats files REMOVED by F21 |
| Write jail | tmpfs 64MB over `/data/data/com.instagram.android/app_analytics` (~600 MB/day kept off UFS), auto-flushed daily 07:00, re-mounted each re-root |
| DriftGuard alarms | NIGHT_SNAPSHOT (07:00) + DRIFT_ALARM (12h census) both armed; **v1.2.3 makes soft/full reboots fully self-healing** (only a rootless full reboot still needs the app opened once) |
| 88% CPU cap | One-shot at boot via cpufreq scaling_max_freq (never-raise guard; state files + uninstall restore). **Boot-moment lottery**: cluster caps are owned by the stock **MTK power HAL (`libPowerHal`/mtkpower-service) + mi_thermald** (proven: uncapped policy0 snapped back 1.2 GHz in ~2.5 s); HAL re-imposes its own state within seconds, so our cap lands only when the boot-moment value exceeds 88% of max. Headroom intent served by the HAL either way; manual re-run possible via the Doc Optimizer module toggle |
| Logging state | `log.tag=W` (an unknown boot-time setter resets it to `M` before our script runs — we win), atrace flags 0, tracing_on 0, bpf_trace_printk 0, printk_ratelimit 5, block_dump absent on 6.6; steady-state logging ≈ **6 lines/s** |
| GPU | Mali power_policy = coarse_demand (stock, verified); GED `apo_*` nodes are DEBUG/STATUS only — do NOT write them |
| `/data/local/tmp` discipline | **AGENTS §5.9**: staging/state/new-logs ONLY under `/data/local/tmp/poco_optimizer/` (+ `logs/` subfolder); app-contract files stay at tmp root (`poco_appops_standby.log` boot-marker, `poco_x7pro_optimizer.log`, `poco_last_job.sh`, `poco_root_exec.log`, `poco_refresh_mode.cfg`, `poco_whitelist.txt`); never dump elsewhere |
| Module deploy method | **AGENTS §5.9: direct file sync into `/data/adb/modules/<id>/`** via the staging folder (push → md5 → root cp → chown/chmod: .prop 0644, scripts 0755, killlist 0666 → md5-verify) — NO `ksud module install`, NO KSU-manager flash needed for these RAM-only modules; scripts then applied by running them (idempotent) and verified live |
| Reboot risk | The 2026-11-28 RollbackManager reboots (`Rollback staged install`) were triggered by the uninstalled `com.drxconsult.drx_consult` crash loop — trigger gone (app uninstalled, 0 packages). Any future sudden reboot: triage via bootreason props → pstore console-ramoops tail → dropbox timeline (recipe in memory `pocox7pro-hypercool-audit.md`) |
| Health snapshot (2026-11-28 ~19:50 audit) | ALL GREEN: 0 new crashes since drx removal, no MIUI CPU spike source (SystemUI 10% screen-on, 87% idle), 6 lines/s logging, UFS writers = normal usage (Telegram/ReVanced GMS/MediaProvider/GMS/WhatsApp/GMessages), app self-footprint 0.16 MB, SecurityCenter clean (~1% of one core, 3 benign alarms) |

## 3. Work summary 2026-11-13 → 2026-11-29 (developments since the old master)

- **2026-11-13/15 — Ponytail audit fix (v1.7.5):** all fixes F1–F22 implemented,
  deployed, live-verified (app v1.7.5/121, optimizer module v1.2.1/121 base,
  Usage tab calendar-day + silent 07:00 notify + NightDrainAnchor). Full detail:
  `docs/HANDOFF_v175_2026-11-15.md` + `docs/post-audit-report.md` (22/22
  verification matrix). Rollback anchor `audit-rollback-anchor` = `843d882`.
- **2026-11-28 morning — antigravity sync (NoMount era, commit `02070a0`):**
  module-audit skill born, verify_and_build HAS_MOUNTS dual mode, customize.sh
  auto-re-arms PACKAGE_REPLACED on flash, build.ps1 auto-embeds APK.
  `docs/HANDOFF_2026-11-28_NOMOUNT_SYNC.md` records that session.
- **2026-11-28 — device stability audit:** STABLE vs 11-15 baseline (sync chain
  md5s, 07:00 chain live 13 days, 0 GB app writes, fake load confirmed; 4 user
  zygisk modules clean; PUBG #1 UFS writer = usage).
- **2026-11-28 — fstab.mt6899 fully verified on device; 6 corrections committed
  into AGENTS.md §1 + both skills (`d2d0f5e`)**: firmware emmc partitions,
  fstab.emmc/fstab.enableswap (stock zram), /mnt/rescue (not /cache), protect_s,
  AVB specifics, ext4 fallback rows on ALL super partitions.
- **2026-11-28 — HyperCool v2.4.2 audited** (`.agents/skills/poco-x7-pro-module-audit`,
  zip archived `dfecd0d`): SAFE with caveats; user decision = port the gap into
  our optimizer, do NOT flash it (zram rebuild forbidden here; PPM ioctl-only;
  WALT absent on Dimensity).
- **2026-11-28 evening — reboot mystery root-caused:** two orderly
  `Rollback staged install` reboots (18:24:07 + 18:25:52) triggered by the drx
  consult app's flutter notification-receiver crash loop; user then uninstalled
  the app (trigger gone). Triage recipe documented.
- **2026-11-28 night — HyperCool port implemented + deployed ("go-implement"):**
  `05-thermal-logreduce.sh` + module bumps; commits `67cabf5` (port, optimizer
  v1.2.1/121 + appops v1.2.2/122) → `b030f9e` (state files moved to the
  poco_optimizer staging dir) → `3b99d1b` (AGENTS §5.9 direct-sync + tmp
  discipline) → `067cf11` (appops v1.2.3/123 self-healing re-arm broadcast) →
  `f8edf0c`/`c2ffc21` (soft-reboot facts corrected: BOOT_COMPLETED IS delivered).
  **Deployed by direct file sync** (user mandate: no ksud module install), all
  features applied live and verified with on-device values.
- **2026-11-28 late — final audit ALL GREEN** (see §2 health snapshot) +
  cap owner attributed (mtkpower HAL) + SecurityCenter cleared + one-off
  shortService cap kill identified; second soft reboot confirmed fast path.
- **2026-11-29 — this master rewrite + memory mirror re-sync.**
- **2026-11-29 evening — AOT `speed` + `bg-dexopt=speed`:** safely trimmed caches + cleared `/data/system/package_cache/*`, then AOT `speed`-compiled all 179 enabled apps (172 3rd-party + 7 key system apps, 0 failures); added `pm.dexopt.bg-dexopt=speed` (with `uninstall.sh` state restore) to `05-thermal-logreduce.sh`, verified live + direct-synced (`pm.dexopt.install` kept `speed-profile` for fast installs; `usap64` 3-worker pool confirmed active via `/product/etc/build.prop`).

## 4. Document index (STATUS flag = currency)

| Document | STATUS | Contents |
|---|---|---|
| `docs/HANDOFF_MASTER.md` | **CURRENT** | This file — entry point, live state, file index, memory index |
| `AGENTS.md` | **CURRENT** | Binding rules: §1 env+fstab, §2 hard safety, §3 module architecture, §4 shell/LF/dry-run, §5 app-dev + §5.8 sync chains + §5.9 module direct-sync/tmp discipline, §6 ADB root gate, §7 screen protocol, §8 REA pointer |
| `docs/PROJECT_RULES.md` | CURRENT | Consolidated §A–§F safety/telephony/allowed-surfaces/release gate |
| `docs/PHASE0_GROUND_TRUTH.md` | CURRENT | HyperOS refresh-rate key maps — read before ANY display work |
| `docs/HANDOFF_2026-11-28_PORT.md` | HISTORICAL (banner) | Port spec; §5 records evidence-based deviations — the port is DONE/DEPLOYED |
| `docs/HANDOFF_2026-11-28_NOMOUNT_SYNC.md` | HISTORICAL (banner) | antigravity session handoff; §3 "not yet deployed" is outdated (deployed 11-28) |
| `docs/HANDOFF_v175_2026-11-15.md` | HISTORICAL (banner) | v1.7.5 complete state (F1–F22 details) |
| `docs/post-audit-report.md` | HISTORICAL | Post-fix verification audit 2026-11-15 (22/22 matrix) |
| `docs/ponytail_audit_fix.md` | HISTORICAL | Original audit + fix spec (§0 rulings remain binding) |
| `docs/PROJECT_SUMMARY_FOR_AUDIT.md` | HISTORICAL (banner) | 2026-11-12 audit brief — versions stale, framing still useful |
| `docs/MIGRATION_MASTER_GUIDE.md` | HISTORICAL (chronological log) | Work log §1–§10; old version numbers are historical facts |
| `docs/LOCKED_BL_TEMP_ROOT_MODULE_RULES.txt` | CURRENT (binding) | Original 61 temp-root rules |
| `docs/PHASE0/…`, `docs/superpowers/plans/2026-11-11-usage-stats-tab.md` | REFERENCE | Usage tab implementation plan |
| `docs/memory/` | **CURRENT (mirror)** | Copy of the persistent agent memory — 12 files, re-synced 2026-11-29 (see §8) |

## 5. Repository file index (branch `Zcode`, no remote)

| Path | What it is |
|---|---|
| `AGENTS.md` | Binding rules (see §4) |
| `verify_and_build.bat` | CANONICAL packaging pipeline: LF/UTF8-no-BOM/forbidden-grep/sh-n gates → `dist/` (dual mode: RAM-only vs NoMount mount-tree) |
| `build_module.ps1` | Single-module zip helper (absolute path required) |
| `.gitattributes` | `* text=auto eol=lf` |
| `modules/poco-appops-standby/` | **v1.2.3/123**: `module.prop`, `customize.sh` (auto re-arm on flash), `service.sh` (marker + v1.2.3 DriftGuard re-arm broadcast), `scripts/01-doze-whitelist-cleaner.sh`, `02-appops-standby-enforcer.sh` (explicit freeze list incl. 8 debloat pkgs + dynamic 3rd-party scan), `03-netpolicy-optional.sh` (dormant), `04-killlist-jail.sh` (reads `killlist.txt`), `05-cast-block.sh`, `06-write-jail.sh` (reads `jails.list`), `lib.sh`, **`killlist.txt`** (8 telemetry pkgs), **`jails.list`** (IG analytics write jail), **`whitelist.txt`** (22 apps — single source of truth), `app/PocoOptHelper.apk` (embedded APK — re-sync after every app build) |
| `modules/poco-x7pro-optimizer/` | **v1.2.1/121**: `module.prop`, `customize.sh`, `service.sh` (boot-wait + `[0-9][0-9]-*.sh` glob), `scripts/01-daemon-neutralizer.sh`, `02-deep-sleep.sh`, `03-dimensity-energy.sh` (sugov_ext, uclamp, GED, VM), `04-display-refresh.sh` (60Hz key maps), **`scripts/05-thermal-logreduce.sh`** (88% cpufreq cap w/ state files, Mali power_policy, pgboost pins, logging reduce, standby keys), `lib.sh` (write_val/set_prop_ram/jail helpers), `action.sh` (diagnostic dashboard), `uninstall.sh` (restores freqs+props from state files), `skip_mount` (RAM-only) |
| `modules/poco-vowifi-forcer/` | v1.0/1 — VoWiFi sentinel (Mode 2 Wi-Fi-preferred wording; untouched) |
| `tools/PocoOptHelper/` | **Doc Optimizer app** source (zero-Gradle: `build.ps1` = aapt2+javac+d8+apksigner; `src/com/poco/opthelper/`: MainActivity, RootShell (runScript), DriftGuard (BOOT_REASSERT/census/snapshot/night-doze), EnforcementService (shortService), MaintainController (dataPrefix `/proc/1/root`), AppOpsController, UsageController, UsageEventEngine (usageDirect port), NightDrainAnchor, NightDozeTileService, RootCommandReceiver (EXEC_ROOT + token gate), InsightsController) |
| `modules/poco-appops-standby/app/PocoOptHelper.apk` | Embedded APK copy — **MUST match `tools/PocoOptHelper/PocoOptHelper.apk` (md5 `626302aa…`) before packaging** |
| `dist/` | Built zips: `poco-x7pro-optimizer.zip` (v1.2.1), `poco-appops-standby.zip` (v1.2.3), `poco-vowifi-forcer.zip`; mirrors pushed to `/sdcard/Download/` (md5-verified) |
| `modules-repo/HyperCool_v2.4.2.zip` | Audited third-party module archive (NOT installed; gap ported) |
| `.agents/skills/poco-x7-pro-module-audit/SKILL.md` | Module audit checklist (fstab/brick/NoMount/temp-root/overhead) |
| `.agents/skills/ksu-temproot-packager/SKILL.md` | Packaging blueprints (RAM-only vs NoMount variants) |
| `docs/` | See §4 |
| `docs/memory/` | Live-memory mirror (12 files) |
| `archive/`, `backups/`, `tools/theme_backup_work/` | Old script generations, v1.0.0 backup, Super26 theme recovery (`build_mtz.ps1` + mtz master) |

## 6. Hard rules quick reference (full text: AGENTS.md / PROJECT_RULES.md)

- NEVER: rw/remount/flash/dd partitions, `drop_caches`, telephony/VoWiFi mode
  changes, forcing 120Hz, boot-chain edits, custom .ko, SELinux permissive,
  CRLF in scripts, `/metadata` or `/data/system` destructive edits, zram
  rebuilds (fstab.enableswap owns it), writing GED `apo_*` nodes.
- ALWAYS: `#!/system/bin/sh` + POSIX sh + LF endings + DRY_RUN mode; package
  via `verify_and_build.bat`; re-sync the embedded APK before packaging;
  `adb shell id -u` = 0 gate; one change at a time with explicit user "go".
- App dev (§5): multiline shell ONLY via `RootShell.runScript()`; `/data/data`
  ops via `/proc/1/root` prefix; ELAPSED alarms take elapsedRealtime(), RTC
  take wall clock (verify with `dumpsys alarm`); no sleep >60s; standalone
  numbered scripts are SILENT (lib.sh `log_info` needs `$LOG_FILE`) — verify
  via `sh -x` trace into `poco_optimizer/logs/` or live values.
- Deploy (§5.8/§5.9): APK chain = build → install → step-2.5 manual re-arm
  broadcast → embed → package → `/data/adb` APK sync → Download push (md5 every
  hop). Module file changes = DIRECT SYNC into `/data/adb/modules/<id>/` via
  `/data/local/tmp/poco_optimizer/` (staging → md5 → cp → perms → md5) — no
  manager flash; then run the scripts and verify live values.

## 7. Git state

- Branch `Zcode` (base `main` @ `a97e9d5`), **no remote**. HEAD `c2ffc21`,
  tree clean (2026-11-29). Rollback anchors: `audit-rollback-anchor` = `843d882`
  (pre-ponytail-fix), `67c2ca7` (v1.7.5 deployed), `c8a7169` (v1.7.3),
  `1d973ff` (v1.7.2), `dc3373d` (v1.7.1), `6024b52` (v1.6.8 device state).
- Key recent commits (2026-11-28/29): `d2d0f5e` fstab corrections · `c8c49f1`
  post-audit report · `27628f0` NoMount handoff · `dfecd0d` HyperCool archive ·
  `701fc28`+`a8a53bd` port handoff · `67cabf5` **HyperCool port (optimizer
  v1.2.1/121 + appops v1.2.2/122)** · `b030f9e` staging-dir rule · `3b99d1b`
  **AGENTS §5.9** · `f8edf0c` soft-reboot lesson · `067cf11` **appops
  v1.2.3/123 self-healing re-arm** · `c2ffc21` BOOT_COMPLETED correction.

## 8. Persistent memory (live store mirrored to `docs/memory/` 2026-11-29)

Live store: `C:\Users\Admin\.zcode\cli\memories\projects\poco-x7-pro-84e1e7b348f90eb6\memory\`
(11 content files + `MEMORY.md` index). Mirror = same content, read either.

| File | One-liner |
|---|---|
| `MEMORY.md` | Index of all 11 |
| `pocox7pro-hypercool-audit.md` | **MOST CURRENT — read first for the 11-28 state**: HyperCool audit + port + deploy + reboot saga + cap owner (mtkpower HAL) + final ALL-GREEN audit |
| `pocox7pro-planb-storage.md` | Richest app-dev file: Maintain/Usage tab saga, namespace masking, alarm-clock bugs, batterystats accounting facts, v1.6.x–v1.7.3 |
| `pocox7pro-ponytail-audit.md` | v1.7.5 deployed (67c2ca7), guardian STRICT kept, NightDrainAnchor, silent 07:00 notify |
| `pocox7pro-diagnostics-and-plan.md` | Night Doze solved (manual 20 mAh/h floor), fake load-17, GMS op re-grants, recents quirks, early module history |
| `pocox7pro-apk-sync-chain.md` | The mandatory APK sync chain (§5.8) — /data/adb step never skipped |
| `pocox7pro-approval-workflow.md` | Doubts first, explicit "go", dormant-by-default risky features, no sleep >60s |
| `poco-x7pro-safety-rules.md` | Zero-tolerance rules + NoMount metamodule facts |
| `poco-x7pro-suite-takeover.md` | Workspace takeover, root method, 02070a0 NoMount era |
| `pocox7pro-rea-usagedirect.md` | REA CLI-only rule (MCP disabled), usageDirect accuracy proof, mod app phase-2 deferral |
| `pocox7pro-adb-gitbash-quirks.md` | MSYS path mangling, `$'\r'` grep false alarms, binary pushes, uiautomator recipe, `ksud soft-reboot` flag |
| `pocox7pro-user-usage-patterns.md` | User = doctor; laptop consults; AMOLED pure-black UI taste, no libraries; recents coaching |

## 9. Open items (next actions for any agent)

1. **Night-Doze auto-release safety net** — PLANNED, awaiting explicit user
   "go" (requirement 2026-11-12: forced idle + screen on 10+ min → auto
   unforce + toast; changes device state autonomously → do NOT build without
   the go).
2. **Charge-transition release test** (user at charger: tile ON → unplug →
   replug → check tile state).
3. **Plan A: PowerKeeper disable experiment** — the only unexplored big
   battery lever.
4. **usageDirect-mod phase 2** (root battery join + AMOLED) — deferred,
   separate project at `C:\Users\Admin\Documents\Project\usageDirect-mod`.
5. **Reassert-notify restructure** — ONLY if the cold-boot notification loss
   recurs (one-off so far); fix = post the notify right after the appops step.
6. **`log.tag=M` boot-time setter origin** — harmless curiosity; our script
   overrides it to W every boot.
7. **88% cap enforcement** — one-shot by design; if the user ever wants it
   forced on demand, re-run via the Doc Optimizer module toggle (or accept the
   HAL's tighter dynamic caps as the de-facto ceiling).
8. **HyperCool** — do NOT install; the gap is ported. Archive kept for
   provenance (`modules-repo/`).
