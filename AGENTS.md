# CRITICAL ENVIRONMENT CONSTRAINTS: POCO X7 PRO (HYPEROS TEMP-ROOT)

> **Authoritative rule set:** `docs/PROJECT_RULES.md` (consolidated) — read it together
> with `docs/MIGRATION_MASTER_GUIDE.md` and `docs/LOCKED_BL_TEMP_ROOT_MODULE_RULES.txt`.
> This file remains binding; where wording differs, PROJECT_RULES.md wins.

## 1. Environment Profile
- **Device:** Xiaomi Poco X7 Pro (`2412DPC0AI`, codename `rodin`, SoC MediaTek Dimensity 8400-Ultra / `mt6899`).
- **OS & Kernel:** Stock HyperOS 3 (`OS3.0.304.0.WOJINXM`, SystemUI `16.03.251211.r` / Android 16 userspace, Poco Launcher `RELEASE-6.01.05.2239-03141600`, ThemeManager `3.0.4.32-global`), Kernel `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k` (GKI `android15-6.6`, `arm64`). *(Previously HyperOS 2 `2.0.204.0.VOJINXM`, kernel `6.6.56`.)*
- **Bootloader:** **Locked** (AVB / `dm-verity` enforced — cannot `fastboot flash` to recover).
- **Root Method:** Ephemeral temporary root via **Sesame** (`1.2+993`) using the **GhostLock** route (`select_stack` / `pselect6` + `futex CMP_REQUEUE_PI`, native 64-bit, `mm_struct` stride `1280`, `init_cred` pinned in kernel RAM) → `ksud late-load --kmi android15-6.6` → **KernelSU-Next** (spoofed manager `kqvdie.zeykvw.hpbcyd`) → restores `SELinux enforce=1` (~22–27s). *(DirtyFrag `CVE-2026-43284` / `CVE-2026-43500` does NOT land on `6.6.118`; Sesame automatically falls back to GhostLock.)*
- **Metamodule:** **NoMount** (`maxsteeel/nomount`, `nomount-android15-6.6.ko`) is **NOT currently installed** on HyperOS 3.304 (verified 2026-12-28). Keep §3.2 NoMount rules binding *if* NoMount is reinstalled.
- **Persistence:** Non-persistent (ephemeral). Every **full** reboot wipes root, `ksud`, LKMs, and mounts, returning to clean unrooted stock. **Soft** reboots preserve root and tmpfs/VFS mounts; `/data/adb`, `/data/property/persistent_properties`, and `chattr +i` files on `/data` persist across full reboots.

### Partition & `fstab.mt6899` Layout (verified on-device 2026-11-28)
- **Dynamic Partitions Inside `super` (Read-Only, `erofs` + `ext4` fallback rows, AVB `slotselect,logical,first_stage_mount`):**
  `/system`, `/system_ext`, `/product`, `/vendor`, `/odm`, `/mnt/vendor/mi_ext` (bind-mounted at `/mi_ext`), `/system_dlkm`, `/vendor_dlkm`, `/odm_dlkm`. **AVB detail:** `/system` & `/system_ext` use `avb=vbmeta_system` + the GSI pubkey chain (`/avb/{q,r,s}-gsi.avbpubkey`); `/vendor` & `/product` use plain `avb`; `/mnt/vendor/mi_ext` uses `avb=vbmeta`. EVERY super partition has a paired `ext4` fallback row (not just `/product`).
- **Stock Xiaomi OverlayFS Mounts (Read-Only):** `fstab.mt6899` stacks 22 read-only `overlay` mounts merging `/mnt/vendor/mi_ext/...` and `/product/pangu/...` (pangu lowerdirs only under `/system/{app,priv-app}` etc.) over `/product/{overlay,app,priv-app,lib,lib64,bin,framework,media,opcust,data-app,usr}`, `/product/etc/{sysconfig,permissions,precust_theme,preferred-apps,security}`, `/system/{app,priv-app,framework}`, `/system/etc/{sysconfig,permissions}`, and `/system_ext/etc/permissions`.
- **Separate Writable Physical GPT Partitions (NOT Inside `super`):**
  - `/data` (`/dev/block/by-name/userdata`, device-mapper `dm-67`) — **F2FS** (`rw`, `inlinecrypt`, file-based encryption; KernelSU modules live in `/data/adb/modules`).
  - `/metadata` (`/dev/block/by-name/metadata`) — **F2FS** (`rw`, holds metadata encryption keys — **never corrupt**).
  - `/mnt/rescue` (`/dev/block/by-name/rescue`) — `ext4` (`rw`). (Legacy note: older docs called this mountpoint `/cache` — the actual mountpoint is `/mnt/rescue`.)
  - `/mnt/vendor/protect_f` (`/dev/block/by-name/protect1`) and `/mnt/vendor/protect_s` (`/dev/block/by-name/protect2`) — `ext4` (`rw`).
- **Firmware partitions (raw `emmc` mounts in `fstab.mt6899`):** `/vbmeta`, `/apusys1`, `/apusys2`, `/mvpu_algo1`, `/mvpu_algo2`, `/spmfw`, `/audio_dsp`, `/pi_img`, `/boot_para`, `/odmdtbo`, `/dtbo`, `/connsys_wifi`, `/connsys_bt`, `/otp` — treat strictly as read-only (writing `/vbmeta` or firmware images = hard brick on the locked bootloader).
- **Auxiliary fstab files:** `/vendor/etc/fstab.emmc` (duplicate erofs/ext4 super rows — eMMC fallback) and `/vendor/etc/fstab.enableswap` (`/dev/block/zram0 none swap defaults zramsize=100%,swapprio=10` — **stock zram is defined here**; modules must not fight it, e.g. HyperCool-style zram rebuilds are forbidden on this device).

## 2. HARD SAFETY RULES (ZERO TOLERANCE — VIOLATION CAUSES BOOTLOOP / BRICK)
1. **NEVER Modify Physical or EROFS Partitions:** Do NOT generate any code, shell script, or command that mounts as read-write (`mount -o rw,remount`) or writes directly to `/system`, `/vendor`, `/product`, `/system_ext`, `/odm`, `/mi_ext`, or `/dev/block/*` devices. These partitions are read-only `erofs` inside `super` and AVB-protected.
2. **Respect Android Verified Boot (AVB / `dm-verity`):** On a locked bootloader, any modification to verified partitions fails `vbmeta` / `dm-verity` hash checks on reboot, causing a "System Destroyed / Corrupted" hard brick/bootloop.
3. **NEVER Flash or Write Raw Block Devices:** Never use `dd`, `fastboot`, `flash_image`, `bootctl`, `magiskboot`, `lptools`, `superrepack`, `simg2img`, `avbctl`, or `blockdev --setrw` targeting device partitions (`by-name/*`, `boot`, `init_boot`, `vendor_boot`, `vbmeta`, `super`, `lk`, `preloader`, `nvram`, `persist`).
4. **Protect Writable Critical Partitions:** Never run destructive commands (`rm -rf`, `mv`, `sed -i`, SQLite edits) targeting `/metadata`, `/data/system` (`packages.xml`, `users/`, `locksettings.db`, keystore), or `/data/misc` (clearing `/data/system/package_cache/*` is safe).
5. **Page Cache / `drop_caches` Rule:** **GhostLock** (`6.6.118`) pins `init_cred` in kernel RAM rather than relying on page cache (Sesame itself runs a memory reclaim fixup before `ksud late-load`). Still **do NOT run `echo 3 > /proc/sys/vm/drop_caches`** in optimizer modules or scripts — conservative hygiene, and mandatory if a DirtyFrag-class page-cache exploit is ever used.

## 3. MODULE ARCHITECTURE CONSTRAINTS
1. **No raw read-write remounts, ever.** NEVER remount `/system`, `/vendor`, `/product`, `/system_ext`, `/odm`, or `/` as `rw`. That prohibition is absolute.
2. **Systemless mounting IS allowed via NoMount (KernelSU-Next metamodule) under strict conditions:**
   - Modules may ship replacement files under `$MODPATH/system/...` (or `$MODPATH/{product,system_ext,vendor,odm}/...`) to be redirected systemlessly by **NoMount** (`nomount-android15-6.6.ko`). This touches no `erofs` partition and is AVB-safe.
   - **Compatibility:** Must not conflict with NoMount (e.g., do not stack another `metamodule=true` or hardcode OverlayFS/Magic Mount assumptions). NoMount v2.3.1+ supports `.replace`, `.remove`, whiteouts, and symlinks. Any shipped `.ko` must target `android15-6.6` (`arm64`).
   - **Temp-Root Timing & Soft Reboot:**
     - Early-`init` files (`*.rc` under `/system_ext/etc/init/`, `fstab.*`, `ueventd.rc`) are **NOT** re-parsed on Sesame/GhostLock late-load + soft reboot.
     - Zygote / `system_server` files (`framework.jar`, `services.jar`, system APKs, overlays, `privapp-permissions`) **require a soft reboot** (`ksud late-load --soft-reboot`) after NoMount injects them.
   - **Testing & Recovery Precautions:** Keep **RO Partition Protection ON** and **Autorun / Start on Boot OFF** while testing mounting modules; use **Soft Reboot** (not Full Reboot) to activate; audit any persistent `/data` side effects (`pm uninstall-system-updates`, `pm disable`, `settings put`, `cmd overlay`). If a soft-bootloop occurs, hold Power 10–15s for a hard reboot into clean stock (or delete `/data/adb/nomount/disable` if NoMount's bootloop guard tripped).
3. **RAM-Only / Runtime Interfaces (Preferred for Optimizer Scripts):** For non-mounting tweaks, operate strictly in volatile memory or safe runtime interfaces:
   - Use `resetprop -n <prop> <value>` (modify properties in memory).
   - Write to virtual kernel filesystems: `/proc/*`, `/sys/*` (sysfs governors, schedulers, VM tunables, thermal limits).
   - Use `cmd` / `pm` / `am` runtime Android service calls (`cmd package bg-dexopt-job`, `pm disable-user --user 0`, `device_config`).
   - Use lightweight in-memory hooks (Zygisk/LSPosed) when runtime hooking is needed.
4. **Idempotent Re-apply Scripts:** Design module scripts (`service.sh`, `action.sh`) so they can be safely re-executed on demand after re-running Sesame/GhostLock without duplicating background loops or needing a re-flash.
5. **Module Audits:** Use the `.agents/skills/poco-x7-pro-module-audit/SKILL.md` skill whenever inspecting or verifying third-party Magisk/KernelSU/APatch modules before flashing.

## 4. ANDROID SHELL SYNTAX, LINE ENDINGS & DRY-RUN VERIFICATION RULES
1. **Strict POSIX / Android Shell (`sh` / BusyBox `ash` / `mksh`) Compatibility:**
   - Always use `#!/system/bin/sh` as the shebang.
   - NEVER use `/bin/bash` or GNU Bash-specific syntax (`declare -a`, bash arrays, `${var,,}`, `source` instead of `.`). Stick strictly to POSIX `sh` and KernelSU's internal BusyBox applets.
2. **Enforce LF Line Endings (Windows Host Protection):**
   - Because this workspace runs on Windows (`C:\Users\Admin\...`), EVERY `.sh`, `.prop`, and `update-binary` file MUST be saved with **LF (`\n`)** line endings, never `CRLF (`\r\n`)`. Always include a `.gitattributes` file enforcing `* text=auto eol=lf` or strip `\r` via `sed -i 's/\r$//'` during packaging.
3. **Defensive Sysfs/Procfs Writes (Safe Helper Function):**
   - Never write blindly to `/sys/*` or `/proc/*` paths (MediaTek Dimensity kernels on Poco X7 Pro differ from Snapdragon paths). Always wrap writes in a helper function that checks if the node exists and is writable first:
     ```sh
     write_val() {
       [ -e "$1" ] && chmod 0644 "$1" 2>/dev/null && echo "$2" > "$1" 2>/dev/null
     }
     ```
4. **Testing & Dry-Run Protocol (Override Standard TDD):**
   - When using Superpowers or testing workflows, DO NOT execute Android root shell scripts directly on the Windows host OS.
   - Instead, verify scripts using:
     a) **Static Syntax Check:** `sh -n <script.sh>` (via Git Bash/WSL) or `shellcheck -s sh <script.sh>`.
     b) **Safety Audit Grep:** Scan all generated scripts to confirm zero occurrences of `mount -o rw`, `remount`, `dd if=`, `/dev/block`, `flash_image`, `bootctl`, `magiskboot`, `lptools`, `superrepack`, `simg2img`, `avbctl`, or `blockdev --setrw`, and verify any `$MODPATH/{system,product,system_ext,vendor,odm}/...` tree complies with NoMount & temp-root rules (RAM-only optimizer modules keep `skip_mount`).
     c) **Dry-Run Flag (`--dry-run`):** Include a `DRY_RUN=1` mode in `action.sh` / `service.sh` that logs every `resetprop` and `sysfs` target to `/data/local/tmp/poco_opt_dryrun.log` before applying live changes.
## 5. DOC OPTIMIZER APP DEVELOPMENT RULES (tools/PocoOptHelper — MANDATORY)

> Learned the hard way 2026-11-07/08. Any agent working on this app MUST follow
> these; they exist because each one cost a debugging session.

1. **NEVER build multiline shell inline.** Any script longer than one simple
   line MUST go through `RootShell.runScript(script)` (base64 → temp file →
   `sh`, stderr merged into stdout, last job kept at
   `/data/local/tmp/poco_last_job.sh` for forensics). Do NOT pass multiline
   strings through `RootShell.run()` — Java→su→mksh escaping is fragile and
   failures are silent.
2. **Known silent killers in generated shell:** (a) `case "$p" in|a|b)` — a
   LEADING `|` after `in`, or a MISSING SPACE after `in` (fuses into
   `incom.pkg`), kills the whole script with no error; (b) toybox grep rejects
   `\s` (use POSIX classes); (c) `find -delete` prints every deleted path;
   (d) `su` sessions must end with `exit` or waitFor blocks.
3. **Namespace masking:** the app's `su` inherits the APP's mount namespace;
   HyperOS masks frozen/RESTRICTED apps' `/data/data/<pkg>` dirs there
   ("No such file or directory" for dirs that exist). ALL `/data/data` and
   `/data/media` filesystem ops MUST go through `MaintainController.dataPrefix()`
   (`/proc/1/root` — init's namespace). Check mounts via `/proc/1/mounts`,
   never `mount`. Binder calls (`pm`, `cmd`, `dumpsys`, `am`) are unaffected.
4. **Debug protocol for shell ops:** add `echo "DBG|stage"` markers at script
   start/end; show them ONLY on failure; `logcat -b crash` for real crashes
   (the main buffer echoes your own adb command strings — never grep those);
   the exported receiver `com.poco.opthelper.EXEC_ROOT` (--es cmd "...") runs
   any command inside the app's su and logs to
   `/data/local/tmp/poco_root_exec.log` — use it to reproduce app-context
   failures from adb without rebuilding.
5. **UI pattern:** no raw package-name text inputs — use the SelectAdapter
   app-picker (search + checkboxes) + summary confirm popup (established
   2026-11-08). Show ms timings for every mutating op.
6. **NO sleep/wait over 60 seconds — ever** (user rule, 2026-11-08). For long
   operations (scans, fstrim drains, module applies), poll for completion in
   short increments (sleep 10-20 + check) instead of one long sleep. Applies
   to adb interactions, test loops, and any blocking wait.
7. **AlarmManager clock domains:** ELAPSED_* alarm types take triggers based
   on SystemClock.elapsedRealtime() (uptime); RTC_* types take wall-clock
   millis. Mixing them = alarms scheduled +20765 days out (v1.6.3 BOOT_REASSERT
   bug) or permanently due (the ancient 12h DRIFT_ALARM flood). Verify with
   `dumpsys alarm | grep poco.opthelper` after any change. DriftGuard is
   exported=false - adb cannot deliver test broadcasts to it; use the
   EXEC_ROOT debug triggers (`__bootreassert`, `__nightsnap`) instead.
8. **FULL APK sync chain — never skip the on-device module dir** (user
   mandate 2026-11-11). Every Doc Optimizer version bump, in order:
   build.ps1 → `adb install -r` → **step 2.5: re-arm alarms** — MIUI NEVER
   spontaneously delivers PACKAGE_REPLACED to this app (0 deliveries ever,
   verified 2026-11-12), so after EVERY install send:
   `adb shell "am broadcast -a android.intent.action.PACKAGE_REPLACED -d
   package:com.poco.opthelper -n com.poco.opthelper/.DriftGuard"`
   (re-arms exact 07:00 snapshot + 12h census; skip = alarms dead until
   reboot/app-open) → cp to host embed
   `modules/poco-appops-standby/app/` → `verify_and_build.bat` → **sync
   `/data/adb/modules/poco_appops_standby/app/PocoOptHelper.apk` on device**
   (push to the staging folder `/data/local/tmp/poco_optimizer/` then root
   `cp` + `chmod 0644` + `chown root:root`; direct push to `/data/adb` =
   spurious Permission denied) → push zips + APK to `/sdcard/Download/`.
   md5-verify each hop. Skipping the /data/adb step means a soft reboot
   re-mounts the OLD APK.

   **SOFT-REBOOT FACTS (verified 2026-11-28; an earlier "BOOT_COMPLETED not
   delivered" claim was WRONG — corrected same day after reading the FULL
   DriftGuard log, not just its tail):** `ksud soft-reboot` restarts
   userspace only — kernel uptime/sysfs persist, root survives, `resetprop
   -n` props survive; system_server state (AlarmManager) resets.
   BOOT_COMPLETED **IS** delivered to the app after a soft reboot (arrived
   19:11:39, app `stopped=false`) and the app re-arms its alarms itself
   (~19:11:40). The v1.2.3 service.sh re-arm broadcast stays as
   defense-in-depth (covers force-stopped/cached edge cases). REAL watch
   item after a soft reboot: the +5min BOOT_REASSERT harden
   (`DriftGuard.handleBootReassert`) can exceed the shortService ~3-min cap
   while system_server is cold (every `cmd appops` call slow) — the
   19:16:40 run was killed before its final "Enforcement hardened after
   boot" notification (log stops mid-harden; no `reassert: census done`).
   Enforcement itself is already covered by the module's boot scripts; only
   the app's final notify is lost. Verify via DriftGuard log lines
   (`reassert: appops done` / `census done`) or by opening the app.

9. **MODULE FILE SYNC — direct sync into `/data/adb/modules`, no manager
   flash** (user mandate 2026-11-28, supersedes "flash via KSU manager" for
   module-script/prop/list changes). When ANY module file changes (scripts,
   `module.prop`, `killlist.txt`, `jails.list`, `whitelist.txt`,
   `customize.sh`), sync the changed files DIRECTLY into the live module dir:
   push to staging `/data/local/tmp/poco_optimizer/` → `adb shell md5sum`
   the staging copies → root `cp -f` each into `/data/adb/modules/<id>/…` →
   `chown root:root` + match the existing file's perms (`.prop` 0644,
   scripts 0755, killlist 0666) → `md5sum` destinations must equal staging.
   NO `ksud module install`, NO KSU-manager flash needed for these modules
   (RAM-only; scripts re-run idempotently). Then apply immediately by running
   the changed scripts (`sh /data/adb/modules/<id>/service.sh` or the single
   numbered script) and verify live values — no reboot required; the next
   boot re-runs everything. **`/data/local/tmp` DISCIPLINE (user mandate
   2026-11-28): NEVER dump files directly into `/data/local/tmp` root.** All
   staging, module state files, and new logs live under
   `/data/local/tmp/poco_optimizer/` (logs in its `logs/` subfolder).
   EXCEPTION (app contract, user-approved): the pre-existing module log
   files `/data/local/tmp/poco_appops_standby.log` (DriftGuard boot-race
   marker grep target), `poco_x7pro_optimizer.log`, `poco_last_job.sh`,
   `poco_root_exec.log`, `poco_refresh_mode.cfg`, `poco_whitelist.txt` stay
   at their established root paths — moving them breaks app↔module logic.
   Cleanup: remove only verified-unreferenced stale files (grep repo +
   `/data/adb/service.d` first); keep app-owned files (other uids) and
   anything of unknown origin. Known lib.sh quirk: running a numbered script
   standalone is SILENT (its `log_info` writes to `$LOG_FILE`, unset outside
   `service.sh`) — verify via `sh -x` trace into `poco_optimizer/logs/` or by
   checking the resulting live values, never by expecting stdout.

## 6. ADB ROOT GATE & DAEMON HYGIENE (MANDATORY — applies to every adb interaction)

> Sesame/GhostLock root is ephemeral. A full reboot wipes it; a fresh adbd session
> may come up WITHOUT root even though the phone looks identical.

- **Before running ANY adb command that touches device state, file system,
  or modules, verify adbd is root:** run `adb shell id -u` — it MUST return
  `0` (and `adb shell id` should show `context=u:r:ksu:s0`).
- **If adbd is NOT running as root: STOP immediately.** Do not run the
  intended command, do not attempt workarounds, do not guess. End the
  response there and ask the user what to do (usually: re-run Sesame / GhostLock).
- **Keep the `adb` daemon running for the whole session:** NEVER run
  `adb kill-server` or manually restart the daemon unless recovering from an
  actual hung/errored connection. *(Note: if a Windows command runner automatically
  reaps child processes between calls and prints `* daemon not running; starting now`,
  that is runner behavior — still never kill it manually.)*
- Read-only outputs like `adb devices` / `adb shell id` itself are the only
  commands permitted before the gate check.

## 7. DEVICE SCREEN-ON / UI-TESTING PROTOCOL (MANDATORY during interactive sessions)

> Purpose: stop agents from looping on black screenshots when HyperOS dozes /
> locks the screen mid-test. No credential bypass is ever attempted.

1. **Non-UI work needs no screen** — root shell, files, packages, dumpsys all run
   with the display off. Leave the user's screen timeout alone.
2. **Sustained UI-driving sessions** (many interactions, visual verification):
   enable `stay_awake` (svc power stayon true) and **disable it when done**.
   For brief one-off UI checks, do NOT use stay_awake — instead: `wakeup` →
   swipe up → interact → `press_key sleep`, letting the user's timeout reclaim
   the screen.
3. **If the screen is already off/locked:** `wakeup` → swipe up → enter the PIN
   ONLY if the user provided one **for this session in conversation** — NEVER a
   PIN stored in rules/docs/memory/scripts, which is forbidden (git history +
   every-session context exposure). Max 2 unlock attempts, then STOP and hand
   back to the user. Never bypass, brute, or remove a lock credential the user
   did not hand over in this conversation.
4. **Black screenshot** → do not retry blindly: run `describe_ui` (works
   regardless of display) or check `screen_off` in the capture result, then
   follow step 3 before continuing.
5. During overnight/long monitoring, do NOT fight the lock — poll with short
   checks (never sleep > 60s) and only wake the screen when an interaction is
   actually needed.

## 8. REA (REVERSE ENGINEER ANYTHING) — POINTER

REA usage rules live in the GLOBAL rules (`C:\Users\Admin\.gemini\config\rules\hyperos_rea.md` and global personal rules):
REA MCP is intentionally disabled — agents must use the persistent global CLI
(`rea <command> --format json`, never `npx`) and never enable the MCP server.
