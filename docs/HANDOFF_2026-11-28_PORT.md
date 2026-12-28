# SESSION HANDOFF — HyperCool Port Implementation (2026-11-28)

> **STATUS 2026-11-29:** HISTORICAL RECORD — the port described here is
> IMPLEMENTED, DEPLOYED (direct module-dir sync) and VERIFIED (commits
> `67cabf5` → `c2ffc21`; optimizer v1.2.1/121, appops now v1.2.3/123 which also
> adds the self-healing re-arm broadcast). Current state: `docs/HANDOFF_MASTER.md`.
> §5 records the evidence-based deviations from this spec (GED apo_* debug-only,
> Mali power_policy instead; enforcer freeze +6 → appops version bumped).

> **Purpose:** Feed this file to the Zcode agent after conversation compaction so it can
> continue WITHOUT re-deriving anything. All decisions are FINAL (user-ruled) — do not
> re-ask. Read alongside: `AGENTS.md`, `docs/ponytail_audit_fix.md` (§0/§3/§6 constraints),
> `docs/HANDOFF_2026-11-28_NOMOUNT_SYNC.md`, memory `pocox7pro-hypercool-audit.md`.

## 0. What happened this session (2026-11-28, pre-compact)

1. **Stability audit of the device — STABLE vs 2026-11-15 baseline.** Sync chain intact
   (app 1.7.5/121 + module v1.2.1, md5 `626302aa…` both hops); 07:00 chain live 13 days
   straight; app self-footprint 0 GB writes; crash buffer 0; logging 7 lines/s; fake load
   (wdtk/hang_detect D-state — known pattern). NEW since 11-15: 4 user-installed Zygisk
   modules (`zygisksu`, `frostkernel_gyro`, `hma_oss_zygisk`, `unlimitedphotos`) — brick
   sweep clean, minor per-spawn injection cost; PUBG Mobile = #1 UFS writer (10.8 GB,
   game usage, not a defect); `log.tag` prop = `M` (nonstandard, origin unknown, harmless).
2. **HyperCool v2.4.2 audited** (`modules-repo/HyperCool_v2.4.2.zip`, committed
   `dfecd0d`): SAFE with caveats (no brick tools, no `drop_caches`, no network, MTK PPM
   support, GPL-3). Decision: do NOT flash it — PORT the gap into our optimizer module.
3. **fstab verified on-device; 6 corrections committed to docs** (`d2d0f5e`):
   firmware-partition emmc section, fstab.emmc + fstab.enableswap (stock zram
   `zramsize=100%`), rescue mounts at `/mnt/rescue` (NOT /cache), protect_s, AVB
   specifics (`avb=vbmeta_system`+GSI keys on system/system_ext), ext4 fallback rows on
   ALL super partitions. Overlay list (22 mountpoints) + `/data` f2fs inlinecrypt dm-67
   verified unchanged. Also committed: `c8c49f1` (post-audit-report.md),
   `27628f0` (antigravity handoff), `dfecd0d` (HyperCool zip provenance).

## 1. CURRENT STATE

- **Git:** branch `Zcode`, HEAD `dfecd0d`, tree clean. Rollback anchors:
  `audit-rollback-anchor` = `843d882`; also `c8a7169` (v1.7.3), `67c2ca7` (v1.7.5).
- **Device:** connected via USB this session; adbd root confirmed (uid=0, ksu context)
  — RE-VERIFY the root gate at session start (`adb shell id -u`), the phone may have
  rebooted (full reboot = root gone → STOP and ask user to re-run DirtyFrag).
- **Device modules present:** poco_appops_standby v1.2.1, poco_x7pro_optimizer v1.2.0,
  poco_vowifi_forcer + 4 third-party Zygisk modules (see §0.1). HyperCool NOT installed.

## 2. THE PENDING TASK (user said "go-implement" is next)

Port HyperCool's missing layer into **`poco-x7pro-optimizer` v1.2.1** (module.prop bump,
versionCode 121) via ONE new script `scripts/05-thermal-logreduce.sh` (~200 lines,
sourced by `service.sh`'s `[0-9][0-9]-*.sh` glob like 01-04; POSIX sh; `write_val`
guards; `DRY_RUN=1` support; one-shot boot apply, NO loops). User decisions (FINAL):

- **cpu_cap = 88%** via **cpufreq** (`/sys/devices/system/cpu/cpufreq/policy{0,4,7}/
  scaling_max_freq` = nearest-below value from `scaling_available_frequencies` of
  pct×`cpuinfo_max_freq`). `/proc/ppm` on this 6.6 GKI kernel has only ioctl nodes
  (fpsgo_lr_ioctl/perf_ioctl/xgff_ioctl) — do NOT use PPM. Record originals in a state
  file (`/data/local/tmp/poco_cpu_cap_state`) and restore on uninstall.
  Config key `cpu_cap_pct` in module config style (0 = off).
- **GPU:** extend existing GED tuning with the `apo_*` autosuspend nodes observed at
  `/sys/kernel/ged/hal/` (apo_autosuspend_delay_ms etc.) — verify readback at impl.
- **input_boost_off:** `mtk_ioctl_touch_boost`, `pgboost`, `touch_boost`, `usb_boost`
  module params exist — disable guarded (`write_val`), skip silently if param names differ.
- **Logging reduce:** `resetprop -n log.tag W` (current value `M`), debug/log props off
  (persist.* logging props list — reimplement minimal, GPL-clean: do NOT copy HyperCool
  files, re-derive from its committed zip `modules-repo/HyperCool_v2.4.2.zip` +
  extracted copy may still be at `C:\Users\Admin\AppData\Local\Temp\hypercool_audit`),
  kernel quieting subset valid on MTK: `/proc/sys/kernel/printk_ratelimit 5`,
  `/proc/sys/vm/block_dump 0`, tracing bpf_trace_printk off. HyperCool's
  qcom-llcc edac paths do NOT exist on MTK — skip those.
- **Standby keys + doze_aggr:** `settings put global app_standby_enabled 1`,
  `adaptive_battery_management_enabled 1`, `forced_app_standby_enabled 1`,
  `app_auto_restriction_enabled 1` — our boot reassert self-heals whitelisted apps.
- **Debloat = data change, no code:** append 8 packages to
  `modules/poco-appops-standby/killlist.txt` (network jail re-applied by
  `04-killlist-jail.sh` every boot; freeze already active via enforcer):
  `com.miui.analytics, com.miui.daemon, com.miui.bugreport, com.miui.msa.global,
  com.miui.systemAdSolution, com.facebook.appmanager, com.facebook.services,
  com.facebook.system` — none are whitelisted (verified).
- **DO NOT PORT:** walt_tune (NO WALT on Dimensity — node absent), zram
  (`fstab.enableswap` owns it — `zramsize=100%`), refresh-rate keys + standby buckets +
  bg_block (Doc Optimizer owns display key-maps + bucket/AppOps enforcement),
  x_cache_auto (daily cache wipe = UFS amplification, against our 7-day policy),
  charge keeper (user uses HyperOS built-in battery protection — same kernel nodes
  `night_charging`/`input_suspend`; a custom keeper would duplicate stock for zero gain).

## 3. WORK ORDER ON "go-implement"

1. Write `05-thermal-logreduce.sh` + `module.prop` bump (v1.2.1/121) + killlist data
   change + uninstall restore path (restore cpu freqs from state file).
2. Static gates: `sh -n` on changed scripts; forbidden grep
   (`mount -o rw|dd if=|/dev/block|drop_caches|flash_image|...` zero hits); CRLF grep;
   `cmd /c verify_and_build.bat` must pass 3 modules → rebuilt `dist/`.
3. Commit (conventional, context-rich message for cross-agent handoff).
4. Deploy checklist for the user (device changes ONLY after their deploy go):
   push `dist/poco-x7pro-optimizer.zip` to `/sdcard/Download/` → flash via KSU-Next
   manager (customize.sh flow) → **soft reboot** (full reboot = root gone) → verify:
   `cat /data/adb/modules/poco_x7pro_optimizer/*.log` / module log shows applied keys,
   `cat /sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq` shows the 88% cap,
   `settings get global app_standby_enabled` = 1, killlist iptables rules present
   (`iptables -S OUTPUT | grep -c DROP` ≥ 16), battery tab unaffected.

## 4. OPEN ITEMS (unchanged, not this task's scope)

- Deploy of the 02070a0-era rebuilt `dist/` zips (appops-standby v1.2.1 with auto
  re-arm customize.sh) — pending phone-connected flash, per
  `docs/HANDOFF_2026-11-28_NOMOUNT_SYNC.md` §3.
- usageDirect-mod phase 2 (root battery join + AMOLED) — deferred, separate project at
  `C:\Users\Admin\Documents\Project\usageDirect-mod`.
- `log.tag=M` origin — optional curiosity, no action needed.

## 5. IMPLEMENTED (go-implement executed 2026-11-28 — see git log for the commit)

Static gates ALL PASS (`sh -n`, forbidden-pattern grep 0, CRLF 0,
`verify_and_build.bat` 3/3) → `dist/` rebuilt. **Deploy pending user go.**
Deviations from §2, evidence-based:

- **(a) GED apo_* nodes get NO writes.** Readback proved they are debug/status
  nodes, not autosuspend tunables (`apo_force_hint` = manual hint trigger,
  "Others: No Operation"; `apo_status` = read-only dump;
  `apo_autosuspend_delay_ms` displays a live counter). The GPU idle control
  implemented instead: Mali `power_policy` → `coarse_demand` (guarded).
- **(b) Debloat is NOT purely a data change.** `02-appops-standby-enforcer.sh`
  explicit freeze list extended +6 (`com.miui.daemon`, `com.miui.bugreport`,
  `com.miui.systemAdSolution`, `com.facebook.appmanager/services/system`) —
  they are system apps the third-party dynamic scan never covered; user ruling
  "freeze + network jail, never pm-disable". appops bumped **v1.2.2/122**.
- **(c) `killlist.txt` ships in the repo** (the device file existed empty,
  0 bytes, created by the app editor 2026-11-03; the flash lands the 8 entries).
- **Device reality of the 8:** `com.miui.daemon` = uid 1000 → the 04-jail
  safety interlock refuses to network-jail it (correct — uid 1000 is Android
  system; its control path is the enforcer freeze). `com.miui.bugreport`,
  `com.miui.systemAdSolution`, all 3 Facebook preloaders **not installed** on
  this ROM → jail/freeze log `[SKIP]` (harmless placeholders, pre-jailed if a
  ROM update ever installs them). Effective on-device jail: `com.miui.analytics`
  (uid 10179) + `com.miui.msa.global` (uid 10197).
