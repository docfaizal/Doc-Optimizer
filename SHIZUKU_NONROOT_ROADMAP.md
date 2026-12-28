# PocoOptHelper: Shizuku Non-Root Compatibility & Architecture Blueprint

## 1. Executive Summary & Objective
This document outlines the architectural specification and implementation roadmap to transition **PocoOptHelper** from a root-only utility into a **Hybrid Dual-Engine** application.

When root (`uid=0`) is unavailable (such as after a clean reboot on an unrooted or non-temp-rooted device), the application seamlessly falls back to **Shizuku** (leveraging Android's ADB shell privilege `uid=2000`). This grants the user full access to **Standby Bucket 45 (Restricted)** enforcement, granular **AppOps** restrictions, **Deep Doze** triggers, and **Battery Drain Telemetry** with **zero persistent root required**.

---

## 2. Privileged Execution: Root vs. Shizuku Capability Matrix

| Feature | Root (`uid=0`) | Shizuku ADB (`uid=2000`) | Fallback Strategy / Behavior |
| :--- | :---: | :---: | :--- |
| **App Standby Buckets (`am set-standby-bucket`)** | Supported | Supported | Full functionality; persists across device reboots natively in `UsageStatsService`. |
| **AppOps Background & WakeLock Restrictions** | Supported | Supported | Full functionality; persists across reboots in `/data/system/users/0/appops.xml`. |
| **Force Deep Doze (`dumpsys deviceidle force-idle`)** | Supported | Supported | Executed via Shizuku shell process. |
| **Battery Drain Rates & Stats Reset** | Supported | Supported | `dumpsys batterystats --reset` is supported by ADB `shell`. |
| **Whitelist Configuration Storage** | `/data/adb/modules/...` | `/data/data/com.poco.opthelper/files/` | Internal app storage fallback when `/data/adb/` is unreadable. |
| **CPU Cluster Frequency Telemetry** | `/sys/.../scaling_cur_freq` | Direct Java `FileInputStream` | sysfs scaling frequencies are world-readable (`0444`) on MediaTek. |
| **Hardware Kernel Tweaks (`uclamp`, sched, sysfs writes)** | Supported | **Not Supported** | Feature is disabled or hidden with an informative badge (`REQUIRES ROOT`). |
| **Boot-Time Auto-Enforcement** | KernelSU `service.sh` | **Manual / On-Demand** | Not required for Standby Buckets & AppOps (they persist). User only needs Shizuku when modifying the whitelist. |

---

## 3. HyperOS Non-Root Prerequisites & Pitfalls

On Xiaomi / HyperOS devices (Android 14 / Android 15), ADB shell (`uid=2000`) is restricted by Xiaomi's framework guardrails. To enable Shizuku to execute `appops` and `am set-standby-bucket`, the following conditions must be documented and handled:

### 3.1 Required Developer Settings
1. **Developer Options -> Wireless Debugging:** Enabled and paired with Shizuku once.
2. **Developer Options -> USB Debugging (Security settings):** **MANDATORY.**
   - *Technical Cause:* Without "Security settings", Xiaomi's `MiuiSecurity` service blocks `appops set` and `am set-standby-bucket` calls from ADB shell with a `SecurityException: Permission Denial`.
   - *User Requirement:* Requires a SIM card inserted and a Mi Account sign-in once to confirm the 3-step 10-second prompt. Once toggled on, it remains active permanently.

### 3.2 Port Randomization on Reboot
- Android randomizes the Wireless Debugging port after every reboot.
- *Workflow Advantage:* Because Standby Buckets and AppOps **persist in the Android OS database across reboots**, the user **does not** need to re-pair or restart Shizuku after a reboot just to keep their battery optimizations active. Shizuku is only required when launching the app to modify the whitelist or add newly installed apps.

---

## 4. Architectural Design: Dual-Engine Privilege Layer

```
                        ┌───────────────────────────────┐
                        │        PocoOptHelper UI       │
                        │ (Battery, Hardware, Standby)  │
                        └───────────────┬───────────────┘
                                        │
                                        ▼
                        ┌───────────────────────────────┐
                        │    ShellExecutor Interface    │
                        └───────┬───────────────┬───────┘
                                │               │
          If Root Active        │               │ If Root Absent & Shizuku Ready
                ┌───────────────┘               └───────────────┐
                ▼                                               ▼
┌───────────────────────────────┐               ┌───────────────────────────────┐
│       RootShellProvider       │               │      ShizukuShellProvider     │
│   Executes via `su` daemon    │               │  Executes via `Shizuku.       │
│                               │               │      newProcess()`            │
└───────────────┬───────────────┘               └───────────────┬───────────────┘
                │                                               │
                ├─► uclamp / sysfs (Root only)                  ├─► Standby Buckets (Restricted)
                ├─► Standby Buckets (Restricted)                ├─► AppOps (Background/WakeLock)
                ├─► AppOps (Background/WakeLock)                ├─► Force Deep Doze
                └─► Sync: /data/adb/modules/                    └─► Sync: App Internal Storage
```

---

## 5. Shizuku SDK Integration Blueprint

### 5.1 Gradle / ProGuard Dependencies
For offline / lightweight toolchains (`aapt2` + `d8`), the Shizuku API consists of two lightweight client JARs:
- `moe.shizuku.privilege.api:api:13.x` (Client interface)
- `moe.shizuku.privilege.api:provider:13.x` (ContentProvider binder bridge)

In `AndroidManifest.xml`:
```xml
<manifest ...>
    <!-- Shizuku Content Provider definition for IPC binder negotiation -->
    <application ...>
        <provider
            android:name="moe.shizuku.api.ShizukuProvider"
            android:authorities="${applicationId}.shizuku"
            android:multiprocess="false"
            android:enabled="true"
            android:exported="true"
            android:permission="android.permission.INTERACT_ACROSS_USERS_FULL" />
    </application>
</manifest>
```

### 5.2 Dynamic Privilege Detection (`ShellExecutor.java`)
```java
package com.poco.opthelper;

import android.content.Context;
import android.content.pm.PackageManager;
import rikka.shizuku.Shizuku;
import java.io.InputStream;
import java.io.OutputStream;

public class ShellExecutor {
    public enum PrivilegeMode { ROOT, SHIZUKU, NONE }

    private static PrivilegeMode currentMode = PrivilegeMode.NONE;

    public static PrivilegeMode detectPrivilege(Context context) {
        // 1. Check Root First
        if (RootHelper.isRootAvailable()) {
            currentMode = PrivilegeMode.ROOT;
            return currentMode;
        }

        // 2. Check Shizuku Service Binding
        if (Shizuku.pingBinder()) {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                currentMode = PrivilegeMode.SHIZUKU;
                return currentMode;
            }
        }

        currentMode = PrivilegeMode.NONE;
        return currentMode;
    }

    public static Process exec(String[] command) throws Exception {
        if (currentMode == PrivilegeMode.ROOT) {
            return Runtime.getRuntime().exec(new String[]{"su", "-c", join(command)});
        } else if (currentMode == PrivilegeMode.SHIZUKU) {
            // Invokes privileged ADB shell (uid=2000) through Shizuku IPC
            return Shizuku.newProcess(command, null, null);
        } else {
            throw new IllegalStateException("Neither Root nor Shizuku privilege is active.");
        }
    }

    private static String join(String[] parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append(p).append(" ");
        return sb.toString().trim();
    }
}
```

---

## 6. Storage & Whitelist Sync Migration

Currently, `AppOpsController.java` loads and saves the whitelist to:
`/data/adb/modules/poco_appops_standby/whitelist.txt`

### Hybrid Whitelist Storage Strategy:
```java
public static File getWhitelistFile(Context context) {
    if (ShellExecutor.detectPrivilege(context) == ShellExecutor.PrivilegeMode.ROOT) {
        File ksuFile = new File("/data/adb/modules/poco_appops_standby/whitelist.txt");
        if (ksuFile.getParentFile().exists()) {
            return ksuFile;
        }
    }
    // Fallback: App's private internal storage (readable without root)
    return new File(context.getFilesDir(), "whitelist.txt");
}
```

When running in Shizuku mode, `getWhitelistFile()` reads/writes directly to `context.getFilesDir() + "/whitelist.txt"`. If root is later re-acquired (e.g. user re-runs DirtyFrag), the app can sync the internal list back to `/data/adb/modules/poco_appops_standby/whitelist.txt`.

---

## 7. Command Reference for Shizuku Execution

Future implementers should verify that commands passed to `Shizuku.newProcess()` match standard array form:

1. **Standby Bucket Enforcement:**
   ```java
   Shizuku.newProcess(new String[]{"am", "set-standby-bucket", packageName, "restricted"}, null, null);
   ```
2. **AppOps Ignore Commands:**
   ```java
   Shizuku.newProcess(new String[]{"cmd", "appops", "set", packageName, "RUN_IN_BACKGROUND", "ignore"}, null, null);
   Shizuku.newProcess(new String[]{"cmd", "appops", "set", packageName, "RUN_ANY_IN_BACKGROUND", "ignore"}, null, null);
   Shizuku.newProcess(new String[]{"cmd", "appops", "set", packageName, "WAKE_LOCK", "ignore"}, null, null);
   ```
3. **Deep Doze Trigger:**
   ```java
   Shizuku.newProcess(new String[]{"dumpsys", "deviceidle", "force-idle", "deep"}, null, null);
   ```
4. **Reset Battery Stats:**
   ```java
   Shizuku.newProcess(new String[]{"dumpsys", "batterystats", "--reset"}, null, null);
   ```

---

## 8. UI Adaptations for Hybrid Privilege Mode

In `MainActivity.java`, update the status pill in the header:

- **When Root is active:** Green Pill `[ROOT: ACTIVE]`
- **When Shizuku is active:** Subtle Cyan Pill `[SHIZUKU: ACTIVE]`
- **When No Privilege is active:** Red Pill `[PRIVILEGE NEEDED]` (Tapping opens instructions modal for pairing Shizuku via Wireless Debugging).

In the **HARDWARE** tab:
- If running under Shizuku, CPU frequency monitoring continues via native sysfs reading.
- The `Energy Model & Tunables` card shows:
  - `uclamp.max: System Default (Requires Root)`
  - Thermal Envelope: `Normal / Cool`

---

## 9. Verification & Testing Checklist for Implementers

When implementing this specification in the future, execute these verification steps:

- [ ] **Static Verification:** Ensure `Shizuku.pingBinder()` is checked before invoking `Shizuku.newProcess()`.
- [ ] **Xiaomi Security Settings Check:** If `am set-standby-bucket` fails with `SecurityException`, display an AMOLED modal alerting the user to enable **"USB debugging (Security settings)"** in Developer Options.
- [ ] **Clean Standby Retention Test:** Apply standby bucket 45 via Shizuku, reboot the device without starting Shizuku, and run `adb shell am get-standby-bucket <pkg>` to verify it remains `45 (RESTRICTED)`.
- [ ] **LF Line Endings & No Partition Writes:** Ensure any generated auxiliary scripts preserve strict POSIX syntax and zero physical partition writes.
