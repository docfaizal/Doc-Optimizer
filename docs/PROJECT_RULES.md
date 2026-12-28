# POCO X7 PRO (rodin) — MASTER PROJECT RULES
> Consolidated, authoritative rule set. Supersedes any conflicting note elsewhere in the repo.
> Target: Xiaomi Poco X7 Pro (`rodin`), HyperOS 3 (`OS3.0.304.0.WOJINXM`, Android 16 userspace),
> kernel `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k` (`mt6899`, Dimensity 8400-Ultra).
> Root: Ephemeral **Sesame** (`GhostLock` `select_stack` + `futex`, native 64-bit, `init_cred` pinned) + KernelSU-Next runtime (`kqvdie.zeykvw.hpbcyd`). *(Previously HyperOS 2 `2.0.204.0.VOJINXM` / `6.6.56` / DirtyFrag.)*
> Full adapted baseline: `docs/LOCKED_BL_TEMP_ROOT_MODULE_RULES.txt` (61 rules).
> Architecture / history: `docs/MIGRATION_MASTER_GUIDE.md` (Single Source of Truth).

---

## A. HARD SAFETY — ZERO TOLERANCE (violation = bootloop)

| # | Rule |
|---|------|
| A1 | **NEVER mount/rename any partition `rw`** (`mount -o rw`, `remount`, blockdev setro/rw). No writes to `/system`, `/vendor`, `/product`, `/system_ext`, `/odm`, `/vendor_dlkm`, `/dev/block/*`, or by-name partitions. Verified-partition writes fail AVB/vbmeta + dm-verity → "System Destroyed" bootloop. |
| A2 | **NEVER flash or dump partitions**: no `dd`, no `fastboot flash`, no recovery flashing, no OTA sideload, no `flash_erase`/mtd-utils. |
| A3 | **NEVER touch the boot chain**: boot, init_boot, vendor_boot, dtbo, vbmeta, super, modem, persist, metadata, rollback-index. No AVB/dm-verity/verified-boot state changes. No relock attempts. |
| A4 | **PAGE CACHE PROTECTION**: NEVER `echo 3 > /proc/sys/vm/drop_caches` (or 1/2) in modules or scripts. GhostLock (`6.6.118`) pins `init_cred` in kernel RAM rather than page cache (Sesame itself reclaims cache pre-handoff), but keeping this ban protects against DirtyFrag-class exploits and sudden memory thrash. |
| A5 | **NEVER load custom .ko kernel modules, patch kernel memory, or alter kernel code.** Kernel-level changes are prohibited by default. |
| A6 | **NEVER alter early boot**: fstab, first-stage init, init.rc, vendor init rc files, SELinux policy files. Never disable SELinux or force permissive. |
| A7 | **Strict LF (`\n`) line endings** on every `.sh`, `.prop`, `update-binary`, `.txt`. Never CRLF. Enforced by `.gitattributes` (`* text=auto eol=lf`); build script strips `\r` before packaging. |
| A8 | Never represent the setup as "brick-proof"/"100% safe"; never promise banking-app or Play Integrity outcomes. |

## B. TELEPHONY / VoWiFi — DO NOT REGRESS

| # | Rule |
|---|------|
| B1 | **NEVER set `wfc_ims_mode=0` (Wi-Fi Only).** Indian CarrierConfig has `carrier_wfc_supports_wifi_only_bool = false`; Mode 0 kills the radio (`mRadioPowerState=0`) and Jio 5G SA rejects PDN (`mainErr=1082, subErr=24`). |
| B2 | **NEVER dial telephony secret codes** (`*#*#869434#*#*` severs the MTK RIL mid-boot). |
| B3 | **NEVER run `cmd phone ims enable`, reset the modem, or any IMS/radio reset.** |
| B4 | **Production VoWiFi = Mode 2 dual-bound** (home + roaming): `wfc_ims_enabled:i:1`, `wfc_ims_mode:i:2`, `wfc_ims_roaming_mode:i:2` via `content://telephony/siminfo`, managed by `modules/poco-vowifi-forcer/service.sh` with its 45-second boot stabilization guard and PID-based process de-duplication across soft reboots. Do not weaken these guards. |
| B5 | `content://telephony/siminfo` writes are the allowed userspace-DB surface; no telephony framework APK changes. |

## C. OPERATION SURFACE — WHAT IS ALLOWED

| # | Rule |
|---|------|
| C1 | **RAM-only execution**: `/sys`, `/proc`, `resetprop -n`, `cmd`/`pm`/`am`/`device_config` runtime calls, AppOps, userspace Android databases. |
| C2 | **Systemless mounting IS allowed** via a KernelSU-Next **metamodule** (e.g. NoMount `nomount-android15-6.6.ko` — *not currently installed on HyperOS 3.304; keep rules active if reinstalled*). Mounting modules' `system/` trees systemlessly does not touch partitions and is AVB-safe. Constraints in §E apply. |
| C3 | **Only in-memory Zygisk/LSPosed-style hooks** if ever needed — treated as separate high-risk compatibility layer (LOCKED_BL #27); require explicit user approval first. |
| C4 | Every `service.sh` / `action.sh` must be idempotent and re-runnable after each Sesame/GhostLock re-run: PID-file de-duplication, no duplicate loops, no compounding of properties. |
| C5 | Wrap every sysfs/procfs write in an existence+writability check helper (`write_val`); MediaTek paths differ from Snapdragon — never write blindly. |

## D. MODULE DESIGN & PACKAGING

| # | Rule |
|---|------|
| D1 | One module = one purpose. Separate properties, AppOps, scripts, overlays. Never enable multiple new modules in one test cycle. |
| D2 | `skip_mount` present on every module; no module ships an un-audited `system/` tree. |
| D3 | `#!/system/bin/sh` shebang; strict POSIX sh + BusyBox ash. No bashisms (no arrays, `${var,,}`, `source`). |
| D4 | `service.sh` for background work; `boot-completed.sh` preferred for deferrable work; `post-fs-data.sh` only when truly necessary (blocking stage). Never `setprop` from post-fs-data (deadlock risk); use `resetprop` only. No initrc injection / preinit content. |
| D5 | Fail closed: check exit statuses; on missing prerequisites, log to a module-owned dir and leave device unchanged. No `set -e` where a failed probe must not abort cleanup. |
| D6 | No unbounded loops, busy-waits, long sleeps, or network ops at startup; time out all waits. Stop only processes owned by this module (PID files), never kill generic Android processes by name. |
| D7 | Do not disable critical packages (SystemUI, Settings, telephony, encryption, credential services...). One-off bloat freezing stays within the existing audited scripts. |
| D8 | Installers must not add scripts outside the module's own directories; uninstall removes only module-owned files. |
| D9 | `build_module.ps1` gates every release: LF audit + forbidden-command grep (`mount -o rw`, `remount`, `dd if=`, `/dev/block`, `drop_caches`) + syntax check (`sh -n` / `shellcheck -s sh`). Never ship a ZIP that failed the gate. |
| D10 | Every module carries a manifest of touched paths/properties/services/packages (LOCKED_BL #55) and a risk label: READ_ONLY / USERSPACE / PROPERTY / OVERLAY / FRAMEWORK / KERNEL. OVERLAY & FRAMEWORK need manual user approval; KERNEL is rejected. |

## E. METAMODULE / OVERLAYFS POLICY (systemless mounts on temp root)

| # | Rule |
|---|------|
| E1 | OverlayFS/metamodule mounts are a **mount mechanism, not a safety boundary**. KernelSU-Next ≥ metamodule-era builds require one installed metamodule for module mounts to work at all; our modules must therefore run under exactly **one** compatible metamodule. Never stack multiple metamodules/mount managers. |
| E2 | Verify the chosen metamodule (currently the OverlayFS meta / Mountify class) works with this exact KSU-Next build + kernel + HyperOS build on rodin. Install success ≠ compatibility; test mount + soft reboot + full reboot before relying on it. |
| E3 | **Never overlay boot-critical paths**: init/fstab/SELinux files, kernel modules, vendor firmware, modem files, anything needed before the mount stage. Overlay the minimum specific file(s); never replace whole directories or broad system trees. |
| E4 | Preserve ownership, mode, SELinux labels, capabilities, symlink semantics. A successful mount can still fail at runtime (labels/signatures/framework checks). |
| E5 | Never edit active overlay sources while mounted: stage → validate → activate in a controlled test. Keep a tested disable procedure that does not rely on root being available (LOCKED_BL #45, #50). |
| E6 | Remember persistence asymmetry: the Sesame/GhostLock session dies on full reboot, but `/data/adb`, `/data/property/persistent_properties`, `chattr +i` files, and data-partition changes **persist**. A full reboot does not "clean" bad module files. |
| E7 | Sesame/GhostLock temp root loads KSU-Next post-boot (`ksud late-load --kmi android15-6.6`); if a metamodule's mount stage runs later than stock-KSU boot flow, re-verify that module mounts actually apply on every fresh root run. |

## F. TESTING, RECOVERY & RELEASE GATE

| # | Rule |
|---|------|
| F1 | One change at a time; after each: verify boot completion, telephony (`dumpsys telephony.registry` → `mVoiceRegState`/`mRadioPowerState`), Wi-Fi, BT, camera, biometrics, banking apps. Capture logs **before** rebooting. |
| F2 | Test soft reboot **and** full reboot; keep a known-good config + enabled-module list at all times. |
| F3 | Static verification on Windows host — never execute Android root scripts on the PC: `sh -n` / `shellcheck -s sh`, safety-audit grep (see D9), and `DRY_RUN=1` mode logging every `resetprop`/sysfs target to `/data/local/tmp/poco_opt_dryrun.log`. |
| F4 | Boot hang: no repeated force-restart loops; use the least destructive known-good recovery path for this exact build. |
| F5 | Do not ship unless every RELEASE GATE item in `docs/LOCKED_BL_TEMP_ROOT_MODULE_RULES.txt` passes. |
