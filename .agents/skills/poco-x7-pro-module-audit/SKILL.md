---
name: poco-x7-pro-module-audit
description: Audit Magisk/KernelSU/APatch modules for safety, systemless compatibility, temp-root behavior, and brick risk on a Sesame/GhostLock temp-rooted Poco X7 Pro (rodin) running HyperOS 3 and KernelSU-Next.
---

# Poco X7 Pro (rodin) Temp-Root Module Audit Skill

Use this skill whenever the user asks to inspect, review, or verify a Magisk, KernelSU, or APatch module (ZIP, repo, or release URL) before flashing on their device.

## 1. Target Device & Environment Context

- **Device:** Poco X7 Pro (`2412DPC0AI`, codename `rodin`, SoC Dimensity 8400-Ultra / `mt6899`)
- **OS:** Stock HyperOS 3 (`OS3.0.304.0.WOJINXM`, Android 16 userspace) *(previously HyperOS 2 `2.0.204.0.VOJINXM`)*
- **Kernel:** `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k` (GKI `android15-6.6`, `arm64`)
- **Bootloader:** **Locked** (AVB / `dm-verity` enforced — cannot `fastboot flash` to recover)
- **Root Method:** Ephemeral temporary root via **Sesame (`1.2+993`) GhostLock** (`select_stack` + `futex`, `init_cred` pinned) → `ksud late-load --kmi android15-6.6` — root, `ksud`, LKMs, and mounts vanish on a full reboot
- **Root Manager:** KernelSU-Next (`kqvdie.zeykvw.hpbcyd`)
- **Metamodule:** NoMount (`maxsteeel/nomount`, `nomount-android15-6.6.ko`) — *not currently installed on HyperOS 3.304; verify before assuming systemless mounts*

## 2. Poco X7 Pro (`rodin` / `mt6899`) Partition & `fstab` Layout (verified on-device 2026-11-28)

### Dynamic Partitions Inside `super` (Read-Only)
All logical partitions inside `super` are mounted `ro` with AVB (`slotselect,logical,first_stage_mount`); every one has a paired `ext4` fallback row in `fstab.mt6899`:
- `/system` — `erofs`; AVB `avb=vbmeta_system` + GSI pubkey chain (`/avb/{q,r,s}-gsi.avbpubkey`)
- `/system_ext` — `erofs`; AVB `avb=vbmeta_system` + GSI pubkey chain
- `/product` — `erofs` on stock HyperOS; AVB plain `avb`
- `/vendor` — `erofs`; AVB plain `avb`
- `/odm` — `erofs`
- `/mnt/vendor/mi_ext` (bind-mounted at `/mi_ext`) — `erofs`
- `/system_dlkm`, `/vendor_dlkm`, `/odm_dlkm` — `erofs`

### Stock Xiaomi OverlayFS Mounts (Read-Only)
`fstab.mt6899` stacks read-only `overlay` mounts merging `/mnt/vendor/mi_ext/...` and `/product/pangu/...` over:
- `/product/{overlay,app,priv-app,lib,lib64,bin,framework,media,opcust,data-app,usr}`
- `/product/etc/{sysconfig,permissions,precust_theme,preferred-apps,security}`
- `/system/{app,priv-app,framework}` and `/system/etc/{sysconfig,permissions}`
- `/system_ext/etc/permissions`

### Separate Writable Physical GPT Partitions (NOT Inside `super`)
- `/data` (`/dev/block/by-name/userdata`, device-mapper `dm-67`) — **F2FS** (`rw`, `inlinecrypt`, file-based encryption). KernelSU modules live in `/data/adb/modules`.
- `/metadata` (`/dev/block/by-name/metadata`) — **F2FS** (`rw`, holds metadata encryption keys).
- `/mnt/rescue` (`/dev/block/by-name/rescue`) — `ext4` (`rw`). (Actual mountpoint is `/mnt/rescue` — legacy docs called it `/cache`.)
- `/mnt/vendor/protect_f` (`/dev/block/by-name/protect1`) and `/mnt/vendor/protect_s` (`/dev/block/by-name/protect2`) — `ext4` (`rw`).

### Firmware Partitions & Auxiliary fstab Files
- `fstab.mt6899` also raw-mounts `emmc` firmware partitions: `/vbmeta`, `/apusys1`, `/apusys2`, `/mvpu_algo1`, `/mvpu_algo2`, `/spmfw`, `/audio_dsp`, `/pi_img`, `/boot_para`, `/odmdtbo`, `/dtbo`, `/connsys_wifi`, `/connsys_bt`, `/otp` — strictly read-only (writing `/vbmeta` or firmware images = hard brick).
- `/vendor/etc/fstab.emmc` — duplicate erofs/ext4 super rows (eMMC fallback).
- `/vendor/etc/fstab.enableswap` — `/dev/block/zram0 none swap defaults zramsize=100%,swapprio=10`: **stock zram is defined here**; modules must not fight it (no zram rebuilds on this device).

## 3. Module Audit Checklist (Run on Every Module)

Always download and extract the actual ZIP (do not rely solely on READMEs). Inspect **all** scripts: `module.prop`, `customize.sh`, `post-fs-data.sh`, `service.sh`, `boot-completed.sh`, `uninstall.sh`, `system.prop`, `sepolicy.rule`, and for Dynamic Installer (DI) zips, everything inside `META-INF/com/google/android/` (`updater-script`, `update-binary`, `magisk/*`).

### A. Hard-Brick & Partition Write Checks (CRITICAL — Locked Bootloader)
1. **Raw block device writes:** Search all scripts and binaries for `/dev/block`, `dd`, `flash_image`, `bootctl`, `magiskboot`, `lptools`, `superrepack`, `simg2img`, `avbctl`, or `blockdev --setrw`.
   - **Verdict:** Any write to `boot`, `init_boot`, `vendor_boot`, `vbmeta`, `super`, `lk`, `preloader`, `nvram`, or `persist` is a **HARD BRICK RISK** on a locked bootloader (breaks AVB/`dm-verity`). Reject immediately.
2. **Direct system remounts:** Check for `mount -o rw,remount` on `/system`, `/vendor`, `/product`, `/system_ext`, or `/`. Note: Dynamic Installer's `setdefault ensure_rw on` in `updater-script` only applies outside `BOOTMODE` if `magisk_support on` is set — still verify `META-INF/com/google/android/magisk/customize.sh` writes strictly to `$MODPATH/system/...`.
3. **Writable partition corruption:** Check for destructive commands (`rm -rf`, `mv`, `sed -i`, SQLite edits) targeting `/metadata`, `/data/system` (e.g., `packages.xml`, `users/`, `locksettings.db`, keystore), or `/data/misc`. Clearing `/data/system/package_cache/*` is safe (regenerated on boot).

### B. Systemless & Metamodule (NoMount) Compatibility
1. Verify all replacement files are placed under `$MODPATH/system/...` (or `$MODPATH/{product,system_ext,vendor,odm}/...`).
2. Check if the module requires a metamodule (KernelSU 3.0+ / KernelSU-Next) and whether it conflicts with NoMount (e.g., ships its own `metamodule=true` or hardcodes OverlayFS/Magic Mount assumptions).
3. Check if the module relies on `.replace`, `.remove`, whiteouts, or symlinks (supported by NoMount v2.3.1+).
4. If the module ships kernel modules (`.ko`), verify it includes an **`android15-6.6` (`arm64`)** build and check how it loads (`ksud insmod` / `lkmloader` / `insmod`).

### C. Temp-Root (Sesame/GhostLock) & Soft-Reboot Compatibility
1. **Early-init vs. Zygote timing:**
   - Files parsed only by PID 1 `init` at early boot (e.g., `*.rc` under `/system_ext/etc/init/`, `fstab.*`, `ueventd.rc`) will **not** be re-parsed on a Sesame/GhostLock late-load + soft reboot. Flag these and check whether `system.prop` (`resetprop`) or runtime hooks cover the behavior.
   - Files loaded by **Zygote / `system_server`** (e.g., `/system/framework/framework.jar`, `services.jar`, system APKs, overlays, `privapp-permissions`) **require a soft reboot** (`ksud late-load --soft-reboot`) after NoMount injects them.
2. **Full-reboot persistence & side effects:**
   - Identify every persistent change made to `/data` (e.g., `pm uninstall-system-updates`, `pm install`, `pm disable`, `settings put`, `cmd overlay`).
   - Warn the user about what happens when they do a full reboot back to unrooted stock (e.g., downgraded system apps resetting databases/layouts, leftover unsigned user APKs in `/data/app/`, disabled system packages remaining disabled after unrooting).
3. **HyperOS 3 / Android 16 userspace requirements:**
   - Check SDK/Android version gates (SystemUI `16.03.251211.r` targets SDK 36), signature verification dependencies, and Poco-specific package names (`com.mi.android.globallauncher` vs `com.miui.home`).

### D. Runtime Overhead, Battery Drain, & Suspicious Behavior
1. **Background scripts/daemons:** Inspect `service.sh` and `post-fs-data.sh` for infinite `while true` polling loops, heavy `find`/`dumpsys`/`pm` calls in loops, or persistent binaries.
2. **ART / Boot-image impact:** Flag modules replacing `framework.jar` / `services.jar` (one-time CPU/battery bump on first soft reboot for ART/package cache rebuild).
3. **Suspicious / opaque payloads:** Flag unexplained ELF binaries, network calls (`curl`/`wget`), credential/token access, or obfuscated shell scripts.

## 4. Mandatory Precautions & Safe Testing Protocol

Always remind the user of applicable precautions from this list when giving a green light:
1. **Keep RO Partition Protection ON** to guard against accidental block-device writes.
2. **Keep Autorun / Start on Boot OFF** while testing any new or updated module. Only enable Autorun after verifying clean soft reboots.
3. **Back up affected app data first** if the module runs `pm uninstall-system-updates`, `pm clear`, or swaps a core app (like Poco Launcher).
4. **Use Soft Reboot, not Full Reboot**, to activate modules. A full reboot wipes temp root and returns to clean stock.
5. **Recovery path if something crashes/soft-bootloops:**
   - Hold Power (10–15s) to force a hard reboot → boots cleanly into unrooted stock.
   - If Autorun was accidentally enabled and causes a bootloop → boot into Android Safe Mode (or run `adb uninstall <root_loader_pkg>` from PC) and disable modules before re-rooting.
   - If NoMount's bootloop guard trips after an incomplete boot, it creates `/data/adb/nomount/disable`; delete that file (or re-enable in NoMount WebUI) once the offending module is removed.

## 5. Output Format for Audits

Present every module audit concisely with:
1. **Verdict:** Safe / Safe with Caveats / Unsafe (Brick Risk).
2. **Partition & Brick-Risk Check:** Confirm zero `/dev/block/*` writes, zero `/metadata` or critical `/data/system` edits, and systemless `$MODPATH` layout.
3. **Temp-Root & NoMount Behavior:** Soft-reboot requirements, early-`init` caveats, and full-reboot side effects on unrooted stock.
4. **Battery / CPU / Background Impact:** Any persistent loops, daemons, or ART/GPU overhead.
5. **Exact Flash Order & Precautions** tailored to the module.
