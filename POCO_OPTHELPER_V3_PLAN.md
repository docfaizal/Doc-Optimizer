# PocoOptHelper v3.0: Monochrome AMOLED Overhaul & Architecture Plan

## 1. Executive Summary & Goals
`PocoOptHelper` is a native, zero-bloat companion app and KernelSU module bridge designed specifically for the **Xiaomi Poco X7 Pro (MediaTek Dimensity 8400-Ultra / HyperOS 2.0)** running DirtyFrag temporary root.

### Core Objectives:
1. **Monochrome AMOLED Aesthetics:** Pure OLED Black (`#000000`), crisp white typography, pill-shaped action badges, vector drawables, and zero emojis across all views, dialogs, and menus.
2. **Zero Battery Footprint:** Telemetry and hardware polling loops strictly terminate upon `onPause()` / `onStop()`. Background drain of the helper app itself is 0.00%.
3. **Advanced Standby Enforcement:** Full migration from generic idle to Android Standby **Bucket 45 (`Restricted`)**, cutting background Wi-Fi/cellular socket polling and wakelocks while preserving 100% functionality for foreground use, shopping payment redirects, and ride-sharing foreground services.
4. **Interactive Safety:** Every single interactive action provides an informative Monochrome AMOLED confirmation modal explaining what will happen.
5. **Boot & Soft-Reboot Notifications:** KernelSU `service.sh` sends an Android system notification once all optimizations and standby policies are successfully applied.
6. **Bi-Directional Whitelist Synchronization:** Changes in `PocoOptHelper` reflect on disk at `/data/adb/modules/poco_appops_standby/whitelist.txt` instantly, and vice versa.

---

## 2. Technical Q&A & Operational Principles

### A. Shopping Apps (Flipkart / Blinkit) During Payment Redirection
- **Mechanism:** When a shopping app redirects to Kotak811, GPay, or a UPI app, the shopping app remains in the Android **Activity Task Back Stack** (`onPause()` / `onStop()`).
- **Safety Guarantee:** Standby Buckets (`Restricted`) and AppOps (`WAKE_LOCK ignore`) only restrict **background daemons and background alarms**. They **never** kill or corrupt activities waiting in the task back stack.
- **Resume Behavior:** Once payment completes in the banking app, returning to Flipkart/Blinkit promotes the app immediately to the `ACTIVE` bucket, triggering `onResume()` and successfully completing checkout.

### B. Ride-Sharing Apps (Rapido / Uber) With Screen Off
- **Mechanism:** Active rides operate via an Android **Foreground Service** (`FOREGROUND_SERVICE_TYPE_LOCATION`) paired with an ongoing, non-dismissible notification.
- **Safety Guarantee:** Under Android OS specifications, any app running an active Foreground Service is **exempt from Standby Bucket restrictions**, even when the screen is locked and turned off. Network sockets and GNSS GPS remain open until the ride ends and the notification is cleared.

### C. 24/7 Wi-Fi & Background Data Fetching
- **Mechanism:** When non-whitelisted apps enter the `Restricted` bucket and have `RUN_IN_BACKGROUND ignore`, Android's kernel eBPF network filters block their UID from transmitting background Wi-Fi packets while the screen is locked.
- **Result:** You can leave Wi-Fi connected all day and night without background apps draining battery. Only whitelisted apps (e.g., WhatsApp, Banking, Notes, ViMusic) receive background network privileges.

---

## 3. UI/UX & Monochrome AMOLED Design System

### A. Color Palette
| Token | Hex Value | Purpose |
| :--- | :--- | :--- |
| `COLOR_BG` | `#000000` | Pure OLED true black background for maximum panel efficiency. |
| `COLOR_CARD` | `#0D0D0D` | Elevated surfaces with 1dp `#222222` border. |
| `COLOR_TEXT_PRIMARY` | `#FFFFFF` | Headers, primary values, active icons. |
| `COLOR_TEXT_SECONDARY`| `#A0A0A0` | Subtitles, labels, descriptions. |
| `COLOR_TEXT_MUTED` | `#666666` | Unit tags, hints, inactive labels. |
| `COLOR_BORDER` | `#222222` | Card borders, dividers, modal strokes. |
| `COLOR_PILL_GREEN` | `#112A18` | Background for Root OK status pill badge. |
| `COLOR_PILL_GREEN_TEXT`| `#00E676` | High-contrast text/border for Root OK status pill badge. |
| `COLOR_PILL_NEUTRAL` | `#1A1A1A` | Background for action buttons and tab pills. |

### B. Typography & Iconography
- **Zero Emojis:** All emojis (⚡, ➕, 🔄, 🛡️) are replaced with clean Android XML Vector Drawables (`ic_refresh.xml`, `ic_power.xml`, `ic_cpu.xml`, `ic_standby.xml`, `ic_add.xml`, `ic_delete.xml`, `ic_search.xml`).
- **Pill Badges:** Action buttons use rounded pill drawables (`radius="24dp"`) with 1dp `#333333` borders.
- **Top Bar Pill:** A pill badge in the top right corner: `[ ROOT: ACTIVE ]` featuring a dark green container (`#112A18`) and glowing emerald text (`#00E676`).

---

## 4. Screen Specifications

### Tab 1: Battery & Power Flow (Monochrome AMOLED)
- **Real-Time Power Flow:**
  - Charging: `+XXX mA (Charging)` in `#00E676` (or White in strict monochrome).
  - Discharging: `-XXX mA (Discharging)` in `#FFFFFF` (or Dim White).
  - Full / Idle: `0 mA (Full / Idle)`.
- **Drain Rate Cards:**
  - Active Drain Rate: `X.X % / hr`
  - Idle Drain Rate: `X.XX % / hr`
- **Cycle Durations:**
  - Screen-On Time (SOT), Screen-Off Time, Deep Sleep %, Awake while Screen Off.
- **Hardware Health & Capacity:**
  - Charge Counter: `XXXX / 6099 mAh`, Battery Cycle Count, Battery Temp (°C).
- **Interactive Action Pills:**
  1. `[ RESET STATS ]`: Clears batterystats and resets baseline to zero.
  2. `[ FORCE DEEP DOZE ]`: Manually commands kernel to enter Deep Doze instantly.

### Tab 2: Hardware & Dimensity CPU Clusters (New Feature)
- **Cluster Frequency Monitor:**
  - Little Cluster (Cores 0-3): `XXX MHz [|||||░░░░░]`
  - Big Cluster (Cores 4-6): `XXX MHz [||||||||░░]`
  - Prime Cluster (Core 7): `XXX MHz [||||||||||]`
- **Governor & Schedutil Limits:**
  - Displays active `sugov_ext` rate limits: `up=500us`, `down=1500us/2000us/3000us`.
- **Background Clamp:**
  - Displays `/dev/cpuctl/background/cpu.uclamp.max = 25.0%`.
- **Display Refresh Rate Status:**
  - Displays live refresh rate mode (`Dynamic: 60Hz - 120Hz`).

### Tab 3: Standby & Bucket Inspector (Enhanced)
- **Universal Standby Action:**
  - `[ APPLY STANDBY ]`: Pill button enforcing AppOps freeze and Bucket 45 (`Restricted`) on all non-whitelisted apps.
- **Standby Bucket Inspector:**
  - Lists installed apps with clean bucket indicators:
    `[RESTRICTED]`, `[ACTIVE]`, `[WORKING SET]`, `[FREQUENT]`, `[RARE]`.
- **Whitelist Manager:**
  - Displays all exempt packages with a `[ REMOVE ]` action pill.
  - `[ + ADD TO WHITELIST ]` button.

---

## 5. Searchable "Add to Whitelist" Modal (AMOLED Styled)
When tapping `[ + ADD TO WHITELIST ]`:
1. Launches a custom AMOLED Dialog (`#000000` background, `#222222` outline).
2. Displays a top `EditText` search bar with real-time text watcher.
3. As the user types, the list filters instantaneously.
4. Each row displays:
   - Monochrome filtered App Icon
   - Application Label & Package Name
   - Action: `[ ADD ]` pill button
5. Tapping `[ ADD ]`:
   - Immediately calls `AppOpsController.addToWhitelist()`.
   - Saves to `SharedPreferences`.
   - Writes directly to `/data/adb/modules/poco_appops_standby/whitelist.txt`.
   - Un-restricts the app live.
   - Dismisses the modal and updates Tab 3.

---

## 6. Confirmation Modals Specification
Every interactive button triggers an informative, monochrome confirmation dialog before execution:

### 1. Reset Battery Stats Confirmation
- **Title:** `RESET BATTERY METRICS`
- **Body:** `This executes a complete reset of Android batterystats counters and clears historical duration baselines. Use this immediately after unplugging to benchmark a new cycle from 0.`
- **Pills:** `[ CANCEL ]` | `[ RESET NOW ]`

### 2. Force Deep Doze Confirmation
- **Title:** `FORCE INSTANT DEEP DOZE`
- **Body:** `This commands the Android power manager directly into Deep Sleep state, bypassing standard inactivity delays. Best used right before putting your device into your pocket or going to sleep.`
- **Pills:** `[ CANCEL ]` | `[ FORCE DOZE ]`

### 3. Apply Universal Standby Confirmation
- **Title:** `APPLY STANDBY OPTIMIZATION`
- **Body:** `This restricts background wake locks and enforces Android Standby Bucket 45 (Restricted) on all non-whitelisted applications. Whitelisted apps (Banking, WhatsApp, Notes, ViMusic, Syncthing) will remain completely unaffected.`
- **Pills:** `[ CANCEL ]` | `[ APPLY STANDBY ]`

---

## 7. Boot & Soft-Reboot Notification Engine
In `/data/adb/modules/poco_appops_standby/service.sh`, once all scripts execute successfully on boot:
```sh
# Post clean status notification on boot
cmd notification post -S bigtext \
    -t "Poco Standby Optimizer" \
    "poco_standby_boot" \
    "AppOps Standby Policies & Kernel Tweaks Applied Successfully (Bucket: Restricted)." 2>/dev/null
```
The user receives an immediate, non-intrusive confirmation that root boot optimization was successfully triggered.

---

## 8. Zero Battery Drain Guarantee
1. **Activity-Bound Executors:** The hardware monitoring thread is tied strictly to `onResume()` and `onPause()`. While the screen is off or the app is closed, thread execution is 0%.
2. **Direct Kernel Sysfs I/O:** CPU cluster frequencies are queried through standard Java file descriptors without executing heavy subshells.
3. **No Polling Services:** The application runs strictly on-demand. There are no background services or persistent wake locks registered by `PocoOptHelper`.
