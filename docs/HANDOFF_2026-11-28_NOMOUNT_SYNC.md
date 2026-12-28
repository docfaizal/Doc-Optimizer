# SESSION HANDOFF — NoMount Rules, Module-Audit Skill & Sync-Chain Hardening (2026-11-28)

> **STATUS 2026-11-29:** HISTORICAL RECORD — superseded by `docs/HANDOFF_MASTER.md`.
> Note: §3 "Not yet deployed to device" is OUTDATED — the 02070a0-era zips were
> deployed on 2026-11-28 via direct module-dir sync (see HANDOFF_MASTER §2/§3).

> **Purpose:** Feed this file to the Zcode agent so it has the exact post-`v1.7.5` changes committed on branch `Zcode` (`02070a0`, on top of `bfd320c`).
> Authoritative docs to read alongside this: `AGENTS.md`, `docs/HANDOFF_MASTER.md`, `docs/HANDOFF_v175_2026-11-15.md`.

---

## 1. Git State on `Zcode`

- **Current HEAD:** `02070a0` (`chore: add module-audit skill, update AGENTS/packager/build scripts for NoMount & sync chain`)
- **Base:** `bfd320c` (`docs: v1.7.5 session handoff (compact-safe) + HANDOFF_MASTER status update`)
- **Changed files in `02070a0` (12 files, `+289 / -53`):**
  - `.agents/skills/poco-x7-pro-module-audit/SKILL.md` *(new)*
  - `.agents/skills/ksu-temproot-packager/SKILL.md`
  - `AGENTS.md`
  - `verify_and_build.bat`
  - `build_module.ps1`
  - `tools/PocoOptHelper/build.ps1`
  - `modules/poco-appops-standby/customize.sh`
  - `modules/poco-vowifi-forcer/customize.sh`
  - `modules/poco-x7pro-optimizer/customize.sh`
  - `dist/poco-appops-standby.zip`
  - `dist/poco-vowifi-forcer.zip`
  - `dist/poco-x7pro-optimizer.zip`
- **Untracked (pre-existing, untouched):** `docs/post-audit-report.md`
- **Device connection:** Poco X7 Pro was **not** connected during this session — all changes are host-side, static-verified, and packaged into `dist/*.zip`.

---

## 2. Primary Changes & Why

### A. Added `poco-x7-pro-module-audit` Skill
- **Path:** `.agents/skills/poco-x7-pro-module-audit/SKILL.md`
- **Scope:** Pre-flash audit checklist for Magisk/KernelSU/APatch modules on `rodin` (`2412DPC0AI`, `mt6899`, HyperOS `2.0.204.0.VOJINXM`, Kernel `6.6.56-android15-8`, locked bootloader, DirtyFrag + KernelSU-Next + **NoMount** `nomount-android15-6.6.ko`).
- **Key context encoded:**
  - `fstab.mt6899` layout: read-only `erofs` logical partitions inside `super` (`/system`, `/system_ext`, `/product`, `/vendor`, `/odm`, `/mnt/vendor/mi_ext` → `/mi_ext`, `*_dlkm`), stock read-only Xiaomi `overlay` mounts, and writable GPT partitions (`/data` F2FS, `/metadata` F2FS, `/cache` ext4, `/mnt/vendor/protect_f` ext4).
  - Hard-brick checks (`/dev/block/*`, `dd`, `flash_image`, `bootctl`, `magiskboot`, `lptools`, `superrepack`, `simg2img`, `avbctl`, `blockdev --setrw`, `rw` remounts, `/metadata` & `/data/system` destructive edits).
  - NoMount & DirtyFrag timing: early-`init` (`*.rc`, `fstab.*`, `ueventd.rc`) is NOT re-parsed on late-load + soft reboot; Zygote/`system_server` targets require `ksud late-load --soft-reboot`.
  - Testing/recovery protocol: RO Partition Protection ON, Autorun OFF while testing, Soft Reboot to activate, 10–15s Power hard-reboot to stock, `/data/adb/nomount/disable` bootloop guard.

### B. Updated `AGENTS.md` (Resolved Contradictions)
- **§1 Environment Profile:** Updated to `rodin` / `mt6899` / HyperOS `2.0.204.0.VOJINXM` / GKI `6.6.56-android15-8`, KernelSU-Next, **NoMount** (`maxsteeel/nomount`, `nomount-android15-6.6.ko`), and full `fstab.mt6899` partition layout.
- **§2 Hard Safety Rules:** Added the explicit flashing-tool bans and `/metadata` + `/data/system` protections from the module-audit skill.
- **§3 Module Architecture:** Replaced outdated `OverlayFS meta / Mountify` wording with **NoMount** (`$MODPATH/system/...` and `$MODPATH/{product,system_ext,vendor,odm}/...`), added temp-root timing & recovery rules, narrowed "RAM-only" to non-mounting optimizer scripts, and referenced `poco-x7-pro-module-audit`.
- **§4.4b Safety Audit Grep:** Removed the blanket ban on `a system/ overlay directory` that previously contradicted NoMount systemless mounting.

### C. Updated `ksu-temproot-packager` Skill
- **Path:** `.agents/skills/ksu-temproot-packager/SKILL.md`
- **Changes:**
  - Updated workspace path from `Poco X7 Pro Temp root/` to `Poco X7 Pro/`.
  - Split packaging blueprints into **RAM-Only modules (Variant C1, keeps `skip_mount`)** and **NoMount Systemless-Mount modules (Variant C2, omits `skip_mount`)**.
  - Added **§3 Systemless Mounting Rules (NoMount on `rodin` / `mt6899`)** covering `erofs`/AVB safety, `.replace`/`.remove`/whiteouts/symlinks (NoMount v2.3.1+), `android15-6.6` `arm64` `.ko` compatibility, early-`init` vs. Zygote soft-reboot timing, and persistent `/data` side-effect warnings.

### D. Dynamic Build & Verification Pipeline (`verify_and_build.bat` + `build_module.ps1`)
- **`verify_and_build.bat`:**
  - Dynamically detects `HAS_MOUNTS` (`system`, `vendor`, `product`, `system_ext`, `odm`):
    - **NoMount mode (`HAS_MOUNTS=1`):** Allows mount trees, requires only `module.prop` (`service.sh` / `action.sh` optional), and deletes `skip_mount` if present so NoMount can redirect the mount tree.
    - **RAM-only mode (`HAS_MOUNTS=0`):** Requires `module.prop` + `service.sh` + `action.sh` (unless `system.prop`-only) and enforces 0-byte `skip_mount`.
- **`build_module.ps1`:**
  - Rejects `metamodule=true` in `module.prop` (conflicts with NoMount).
  - Added brick-risk regex checks (`flash_image`, `bootctl`, `magiskboot`, `lptools`, `superrepack`, `simg2img`, `avbctl`, `blockdev --setrw`).
  - Normalized LF + UTF-8 (No BOM) on `*.list` and `*.rc` as well as `*.sh`/`*.prop`/`*.conf`/`*.md` (binary files and compiled XML untouched).
  - Prints non-fatal advisories if a mount tree contains early-`init` files (`*.rc`/`fstab.*`/`ueventd.rc`), Zygote/`system_server` targets (`framework.jar`/`services.jar`/`.apk`/`overlay`/`privapp-permissions`), or `.ko` modules.

### E. Module & App Sync-Chain Fixes
- **`modules/poco-appops-standby/customize.sh`:**
  - Added `am broadcast -a android.intent.action.PACKAGE_REPLACED -d package:com.poco.opthelper -n com.poco.opthelper/.DriftGuard` immediately after `pm install -r "$MODPATH/app/PocoOptHelper.apk"` so `07:00` and `12h` alarms are re-armed automatically on module flash (MIUI never delivers `PACKAGE_REPLACED` spontaneously).
  - Updated RAM-only mount-guard wording.
- **`modules/poco-vowifi-forcer/customize.sh`:**
  - Replaced banned `"Wi-Fi Only"` banner text with `"Mode 2 (Wi-Fi Preferred, dual-bound)"` and added `touch "$MODPATH/skip_mount"`.
- **`modules/poco-x7pro-optimizer/customize.sh`:**
  - Updated RAM-only mount-guard wording.
- **`tools/PocoOptHelper/build.ps1`:**
  - Changed Java source glob to `-Recurse`.
  - Auto-copies `PocoOptHelper.apk` to `modules/poco-appops-standby/app/PocoOptHelper.apk` with MD5 verification and prints the remaining `adb` sync-chain steps (`AGENTS.md` §5.8).
- **APK MD5 (unchanged `v1.7.5`):** `626302aa6708f59d4d10bc374d9bb238` in both `tools/PocoOptHelper/PocoOptHelper.apk` and `modules/poco-appops-standby/app/PocoOptHelper.apk`.

---

## 3. Verification Status

- `cmd /c verify_and_build.bat` passed with exit code `0` (`ALL PASSED: 3 module(s) verified and packaged in .\dist\`) across `poco-appops-standby`, `poco-vowifi-forcer`, and `poco-x7pro-optimizer`.
- **Not yet deployed to device** (phone was disconnected). When the phone is connected and `adb shell id -u` returns `0`, the updated `dist/*.zip` files are ready to sync/flash if needed; otherwise all open items from `docs/HANDOFF_v175_2026-11-15.md` §6 remain unchanged.
