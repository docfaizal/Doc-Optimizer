# Usage Stats Tab + Bottom Icon Nav — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development
> (user pre-selected this on 2026-11-11) or superpowers:executing-plans. Steps use
> checkbox (`- [ ]`) syntax for tracking.

**Goal:** A 7th "Usage" tab in Doc Optimizer showing every app's calendar-day screen
time and exact since-last-charge battery (fg/bg split), with a full root drill-down
per app — PLUS a hand-built zero-dependency bottom icon-nav bar replacing the
cluttered top pill row (user decisions 2026-11-11).

**Architecture:** One new static controller (`UsageController`) with three data
layers (cycle battery from one `dumpsys batterystats --charged` pull; calendar-day
screen time from UsageStatsManager; drill-down from per-pkg `dumpsys batterystats
--charged <pkg>` + `dumpsys procstats <pkg>` + `/proc/uid_io/stats`). MainActivity
gains a 7th tab following the existing Maintain-tab pattern (executor +
mainHandler threading). The top pill row is replaced by a bottom navigation bar:
7 programmatic icon+label items, M3-style pill indicator on the selected icon,
framework ripple — no external libraries.

**Tech Stack:** Zero-Gradle build (`build.ps1`, android.jar only, flat package
`com.poco.opthelper`), framework Theme.Material + AMOLED palette (NO new
dependencies — Material Components AAR explicitly declined twice, 2026-11-11),
minSdk 30. Icons = vector drawables with official Material Icons 24dp path data
(Apache-2.0, copied from google/material-design-icons).

**Spec (user request 2026-11-11 + locked decisions):**
- "Usage stats of all the app: how much time I used it the whole day, how much
  battery they consumed exactly, how much they ran in background, background
  battery — with the power of root; like Digital Wellbeing but without the bloat."
- Battery scope = **since-last-charge cycle** (exact batterystats mAh, labeled as
  such); screen time = **calendar-day today** (UsageStatsManager). Two time
  domains, both labeled honestly.
- New 7th tab; **full drill-down** on tap (fg/bg/cached mAh, CPU split, wakelock,
  background run time via procstats, UFS writes).
- **No Material 3 library** — AMOLED monochrome stays; **bottom icon nav,
  hand-built** (pill row is cluttered: 6 pills already wrap, screenshot
  2026-11-11 21:33); card eye-candy polish included.
- View-only feature: zero device state changes (read-only queries). Usage access
  self-grant (`cmd appops set com.poco.opthelper GET_USAGE_STATS allow`) is the
  only write and is idempotent.

## Global Constraints

- Zero-Gradle: javac `-cp android.jar` only — **no external libraries, no androidx,
  no material**. All UI via framework views + existing `res/values/colors.xml` +
  `@drawable/card_background`.
- Flat package `com.poco.opthelper`; build glob is `src\com\poco\opthelper\*.java`.
- Root shell: single command → `RootShell.run()`; anything multiline →
  `RootShell.runScript()` (AGENTS.md §5.1). No `\s` in toybox grep (§5.2b).
- All slow work on `MainActivity.executor`; UI via `mainHandler.post` (never
  network/shell on main thread). No `sleep > 60s` anywhere.
- This project's testing protocol overrides TDD (AGENTS.md §4.4): no JUnit
  infrastructure exists. Verification = `build.ps1` compile + static gates +
  on-device live checks (EXEC_ROOT triggers, `logcat -b crash`, UI screenshots).
- Version bump to **1.7.0 (code 116)** — one release carrying Usage tab + bottom
  nav (per-task git commits enable bisect); full §5.8 APK sync chain (6 steps) at
  the last task — the `/data/adb/modules/poco_appops_standby/app/` sync is
  mandatory.
- One change at a time with user "go" per device-affecting step (approval workflow).

## Review Focus

1. **Usage access lost** (HyperOS resets `GET_USAGE_STATS`): tab must show a
   "screen time unavailable" note + auto re-grant, never crash or show zeros as if real.
2. **App missing from batterystats** (fresh install, uid absent from power section):
   row must render with screen time and `0.0 mAh`, not disappear.
3. **Uid with no bg/cached tokens** (`UID 0: 212 fg: 0.144 ( cpu=...` — no `bg:`):
   regex must make fg/bg/cached optional; bg defaults 0.0.
4. **Cycle just reset** (charged seconds ago): "Time on battery" ~0s; summary must
   render 0s cycle, no divide-by-zero/NaN.
5. **procstats/uid_io empty for a pkg**: drill-down shows that section as
   "no data", remaining sections still render.
6. **Bottom nav on all 7 tabs**: every existing tab must still open, poll-stop on
   switch must still fire (loops killed in switchTab), no tab left behind by the
   pill-row removal.

---

### Task 1: UsageController — cycle battery parse (`loadCycleBattery`)

**Files:**
- Create: `tools/PocoOptHelper/src/com/poco/opthelper/UsageController.java`
- Modify: `tools/PocoOptHelper/src/com/poco/opthelper/InsightsController.java:60`
  (`private static Map<Integer, String> uidPackageMap()` → package-private
  `static Map<Integer, String> uidPackageMap()` — nothing else changes)

**Interfaces:**
- Consumes: `RootShell.run(String)` returning `CommandResult{exitCode, stdout,
  stderr, isSuccess()}`; `InsightsController.uidPackageMap()` → `Map<Integer,String>`;
  `MaintainController.appNameFor(String pkg)` → String (public, line 190).
- Produces: `static class CycleEntry { String packageName; String appName; int uid;
  double totalMah, fgMah, bgMah, cachedMah, wakelockMah; }` and
  `public static List<CycleEntry> loadCycleBattery()` — sorted by totalMah desc.
  Also `public static String cycleOnBatteryLabel()` returning the "Time on battery"
  realtime string (e.g. `"11h 5m"`), or `""` when absent.

- [ ] **Step 1: Implement the parse**

One `RootShell.run("dumpsys batterystats --charged")` pull; parse the
`Estimated power use (mAh):` section (section ends at first empty line, same rule
as `InsightsController.java:97-102`). Per line regex — fg/bg/cached are OPTIONAL
because `UID 0:` lines carry only `fg:` (verified on device 2026-11-11):

```java
Pattern.compile("^UID (u0a(\\d+)|(\\d+)):\\s*([\\d.]+)"
    + "(?: fg:\\s*([\\d.]+))?(?: bg:\\s*([\\d.]+))?(?: cached:\\s*([\\d.]+))?\\s*(.*)$")
```

Map uid→pkg via `uidPackageMap()` (uid formula already proven at
`InsightsController.java:109`: `u0aN → 10000+N`, bare → itself); displayName via
`MaintainController.appNameFor(pkg)`, with the same uid-1000/uid-0 special names as
`InsightsController.java:124-125`. `wakelockMah` via the existing `grab(rest,
"wakelock=")` pattern (copy the 4-line `grab` helper into UsageController).
Skip uids whose `totalMah` parses to 0.0 AND pkg is null.

- [ ] **Step 2: Implement `cycleOnBatteryLabel`**

From the same dump's top section, first line matching
`Time on battery: <dur> (x%) realtime` (verified format 2026-11-11:
`Time on battery: 11h 5m 56s 552ms (93.5%) realtime, ...`) → return the duration
token up to the seconds/-ms (`"11h 5m"` — drop `s`+`ms` segments).

- [ ] **Step 3: Compile check**

Run: `powershell -ExecutionPolicy Bypass -File build.ps1` from `tools/PocoOptHelper`
Expected: `>>> SUCCESS: Built PocoOptHelper.apk` (no javac errors).

- [ ] **Step 4: Commit**

```bash
git add tools/PocoOptHelper/src/com/poco/opthelper/UsageController.java tools/PocoOptHelper/src/com/poco/opthelper/InsightsController.java
git commit -m "feat(usage): cycle battery parse from batterystats --charged"
```

### Task 2: UsageController — calendar-day screen time (UsageStatsManager)

**Files:**
- Modify: `tools/PocoOptHelper/src/com/poco/opthelper/UsageController.java`
- Modify: `tools/PocoOptHelper/AndroidManifest.xml` (add one `<uses-permission>`)

**Interfaces:**
- Produces: `public static void ensureUsageAccess()` — one-liner via
  `RootShell.run("cmd appops set com.poco.opthelper GET_USAGE_STATS allow")`
  (idempotent, called on every refresh); `public static Map<String, Long>
  loadDailyScreenTime()` — pkg → foreground ms summed over all buckets returned;
  `public static boolean usageAccessWorks()` — true if query returns ≥1 bucket.

- [ ] **Step 1: Add manifest permission**

Insert after the existing permissions (AndroidManifest.xml:11-16), no `tools:` attrs:

```xml
<uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />
```

- [ ] **Step 2: Implement the three methods**

`loadDailyScreenTime`: `(UsageStatsManager) AppContextHolder.get().getSystemService("usagestats")`;
window = local midnight (`Calendar` HOUR_OF_DAY=0) → `System.currentTimeMillis()`,
`INTERVAL_DAILY`; sum `getTotalTimeInForeground()` per `getPackageName()` across
ALL returned `UsageStats` buckets (system may split the day into multiple buckets).
`usageAccessWorks`: same query, return `!result.isEmpty()`. Callers are off the
main thread (Global Constraints).

- [ ] **Step 3: Compile check** — same as Task 1 Step 3.

- [ ] **Step 4: Commit**

```bash
git add tools/PocoOptHelper/src/com/poco/opthelper/UsageController.java tools/PocoOptHelper/AndroidManifest.xml
git commit -m "feat(usage): calendar-day screen time via UsageStatsManager"
```

### Task 3: UsageController — drill-down sources (procstats, uid_io, per-pkg detail)

**Files:**
- Modify: `tools/PocoOptHelper/src/com/poco/opthelper/UsageController.java`

**Interfaces:**
- Produces: `public static String parseDur(String s)` — `"9h 22m 58s 295ms"`
  → milliseconds long (handles any subset of d/h/m/s/ms tokens; empty → 0);
  `public static String loadPkgDetail(String pkg, int uid)` — one formatted
  multi-line String for the drill-down dialog (callers render it verbatim);
  `public static Map<String, Long> loadProcstats24h(String pkg)` — state → ms.

- [ ] **Step 1: Probe the two formats on the live device (read-only, gate-checked)**

Run:
`adb shell "dumpsys batterystats --charged com.instagram.android" | head -40` and
`adb shell "dumpsys procstats com.instagram.android" | head -60` and
`adb shell "head -2 /proc/uid_io/stats"`
Record: per-uid detail lines (`Foreground activities: 9h 22m 58s 295ms realtime
(8 times) (running)`, `Total cpu time: u=... s=...`, `Total partial wakelock
time:`), procstats per-state aggregate format, uid_io column order. Pin the
regexes in Steps 2-3 to EXACTLY what the device prints; if procstats state tokens
differ from `TOP / FOREGROUND_SERVICE / BACKGROUND / CACHED`, use the observed
tokens.

- [ ] **Step 2: Implement `loadProcstats24h(String pkg)`**

`RootShell.run("dumpsys procstats " + pkg)` (pkg is a PackageManager-derived
package name — no shell metacharacters; assert `[a-zA-Z0-9._]+` and refuse
otherwise, returning empty map). Parse the `AGGREGATED OVER LAST 24 HOURS` block's
per-process `* pkg / ...` summary line, extracting each `<STATE>: <dur>` pair with
`parseDur`. Return only states with ms > 0.

- [ ] **Step 3: Implement `loadPkgDetail(String pkg, int uid)`**

Three one-line `RootShell.run` pulls (never runScript — each is a single command):
1. `dumpsys batterystats --charged <pkg>` → capture first per-uid block for this
   uid: `Foreground activities:` duration + count, `Total cpu time: u=… s=…`.
2. `/proc/uid_io/stats` (columns probed in Step 1) — filter rows whose uid column
   == this uid; sum write bytes (fg+bg columns once identified). procfs is NOT
   namespace-masked — plain path via root works. `uid == -1` → skip, report
   `UFS writes: no data`.
3. `loadProcstats24h(pkg)` + `MaintainController.appNameFor(pkg)`.
Format as the drill-down text (labels: `Screen (today)` comes from the merged
entry in Task 7, not here; this method returns cycle-scoped + procstats + writes).

- [ ] **Step 4: Compile check** — same as Task 1 Step 3.

- [ ] **Step 5: Commit**

```bash
git add tools/PocoOptHelper/src/com/poco/opthelper/UsageController.java
git commit -m "feat(usage): drill-down procstats + uid_io + per-pkg battery detail"
```

### Task 4: Bottom icon-nav bar (replaces the top pill row)

**Files:**
- Create: `tools/PocoOptHelper/res/drawable/ic_nav_battery.xml`, `ic_nav_hw.xml`,
  `ic_nav_standby.xml`, `ic_nav_insights.xml`, `ic_nav_power.xml`,
  `ic_nav_maintain.xml`, `ic_nav_usage.xml` (7 vector drawables)
- Create: `tools/PocoOptHelper/res/drawable/nav_item_bg.xml` (selected pill),
  `tools/PocoOptHelper/res/drawable/nav_bar_bg.xml`
- Modify: `tools/PocoOptHelper/res/layout/activity_main.xml`
- Modify: `tools/PocoOptHelper/src/com/poco/opthelper/MainActivity.java`
  (`setupTabs()` 336, `switchTab()` 340-394)
- Modify: `tools/PocoOptHelper/res/drawable/card_background.xml` (radius polish)

**Interfaces:**
- Produces: field `LinearLayout navBar` populated by
  `buildBottomNav()` — 7 items, each a vertical LinearLayout
  `{ImageView 24dp, TextView 9sp}` with id `nav_item_<i>` i=0..6 and tag = tab
  index; `selectNavItem(int)` applies selected/unselected visuals. `switchTab(int)`
  keeps its exact signature and behavior (poll-stop + refresh call) — only its
  pill-visual block is replaced by `selectNavItem(i)`.
- Icon source (exact, Apache-2.0): fetch each icon's `<path android:pathData=.../>`
  from `https://raw.githubusercontent.com/google/material-design-icons/master/symbols/web/<name>/materialsymbolsrounded/<name>_24px.xml`
  with `<name>` = `battery_full`, `memory`, `bedtime`, `insights`, `bolt`,
  `cleaning_services`, `schedule`. Each drawable: `<vector android:width/height=
  24dp android:viewportWidth/Height=24>` + that single path
  (`android:fillColor="@color/text_muted"`, tint overridden in code).

- [ ] **Step 1: Fetch the 7 icon path data and write the vector drawables**

One file per icon per the source above. Verify each XML has exactly one `<path>`
with non-empty `pathData` (a path that fails to parse = blank icon on device —
visual check in Task 8).

- [ ] **Step 2: Write `nav_item_bg.xml` + `nav_bar_bg.xml` + card polish**

`nav_item_bg`: rounded-rect pill (16dp radius) `#2200E676` (dim accent behind the
selected icon). `nav_bar_bg`: solid `#0D0D0D` with 1dp top line `#222222`.
`card_background.xml`: corner radius 10dp → 14dp (subtle M3-ish polish; color and
stroke unchanged).

- [ ] **Step 3: Restructure `activity_main.xml`**

Root vertical LinearLayout: (a) header row keeps only the title + ROOT badge
(DELETE the 6 pill buttons, activity_main.xml:100-145); (b) wrap ALL tab
containers in an inner vertical LinearLayout with `layout_height=0dp
layout_weight=1`; (c) after it, the nav bar:

```xml
<LinearLayout android:id="@+id/nav_bar" android:layout_width="match_parent"
    android:layout_height="64dp" android:orientation="horizontal"
    android:background="@drawable/nav_bar_bg">
  <!-- 7 items built programmatically into this container -->
</LinearLayout>
```

- [ ] **Step 4: Implement `buildBottomNav()` + `selectNavItem(int)` in MainActivity**

`buildBottomNav()`: loop 7 items (labels: Bat, Hdw, Stby, Ins, Pwr, Mnt, Use),
`setOnClickListener(v -> switchTab(tag))`, background
`?android:attr/selectableItemBackgroundBorderless` (framework attr, API 21+).
`selectNavItem(i)`: selected = icon tint `accent_green` + label `text_white` +
icon container background `nav_item_bg`; unselected = tint/label `text_muted`,
background transparent.

- [ ] **Step 5: Rewire `switchTab()`**

Replace the per-pill `setBackgroundResource`/`setTextColor` block with one
`selectNavItem(tabIndex)` call. Everything else (loop-stop flags, container
visibility, per-tab refresh) unchanged. The 7 `btnTab*` pill fields and their
`findViewById`s are deleted (Review Focus 6: verify all 7 tabs still open).

- [ ] **Step 6: Compile check** — same as Task 1 Step 3.

- [ ] **Step 7: Commit**

```bash
git add tools/PocoOptHelper/res/drawable tools/PocoOptHelper/res/layout/activity_main.xml tools/PocoOptHelper/src/com/poco/opthelper/MainActivity.java
git commit -m "feat(ui): bottom icon nav replaces top pill row"
```

### Task 5: Usage row layout + list adapter

**Files:**
- Create: `tools/PocoOptHelper/res/layout/item_usage.xml`
- Modify: `tools/PocoOptHelper/res/layout/activity_main.xml` (usage container only)
- Modify: `tools/PocoOptHelper/src/com/poco/opthelper/MainActivity.java` (inner
  `UsageAdapter`, after `CandidateAdapter` at MainActivity.java:1784)

**Interfaces:**
- Consumes: `@drawable/card_background`, colors `bg_black/text_white/text_gray/
  text_muted/accent_green` (colors.xml), WhitelistAdapter inflation pattern
  (MainActivity.java:1688-1727).
- Produces: `UsageAdapter extends BaseAdapter` with ctor
  `UsageAdapter(List<UsageRow> rows)` where `class UsageRow { String pkg, appName;
  int uid; long screenMs; double totalMah, bgMah; }` (uid = CycleEntry.uid, or
  -1 for screen-time-only rows — Task 7's drill-down needs it; uid -1 renders
  uid_io as "no data"); `getView` inflates
  `R.layout.item_usage.xml` binding `tv_usage_name`, `tv_usage_pkg`,
  `tv_usage_screen`, `tv_usage_mah` (mah line = `"94.2 fg / 4.3 bg mAh"`,
  accent_green when totalMah ≥ 100).

- [ ] **Step 1: Write `item_usage.xml`**

Horizontal LinearLayout, `@drawable/card_background`, 12dp padding, vertical
pair (`tv_usage_name` 14sp text_white bold, `tv_usage_pkg` 9sp text_gray) +
right-aligned vertical pair (`tv_usage_screen` 12sp text_white, `tv_usage_mah`
11sp accent_green). Match `item_app.xml` margins/heights.

- [ ] **Step 2: Add the usage container to `activity_main.xml`**

Inside the Task 4 inner container group, sibling after Maintain:

```xml
<ScrollView android:id="@+id/layout_usage_tab" ... android:visibility="gone">
  <LinearLayout android:orientation="vertical">
    <TextView android:id="@+id/tv_usage_summary" .../>
    <Button android:id="@+id/btn_usage_sort" .../>
    <LinearLayout android:id="@+id/usage_list_container" .../>
  </LinearLayout>
</ScrollView>
```

Copy every styling attr from the Maintain container's wrapper. (No pill button —
the nav item came from Task 4's loop.)

- [ ] **Step 3: Implement `UsageAdapter`**

WhitelistAdapter structure (convertView reuse, no re-inflate when recycled).

- [ ] **Step 4: Compile check** — same as Task 1 Step 3.

- [ ] **Step 5: Commit**

```bash
git add tools/PocoOptHelper/res/layout/item_usage.xml tools/PocoOptHelper/res/layout/activity_main.xml tools/PocoOptHelper/src/com/poco/opthelper/MainActivity.java
git commit -m "feat(usage): list row layout + UsageAdapter + container"
```

### Task 6: Tab wiring — switchTab(6), refresh, merge, sort toggle

**Files:**
- Modify: `tools/PocoOptHelper/src/com/poco/opthelper/MainActivity.java`
  (fields ~131-151, `initViews()` 289-310, new `setupUsageTab()` +
  `refreshUsageTab()` following 1214-1225 pattern)

**Interfaces:**
- Consumes: `UsageController.loadCycleBattery()`, `.loadDailyScreenTime()`,
  `.ensureUsageAccess()`, `.usageAccessWorks()`, `.cycleOnBatteryLabel()`;
  `UsageAdapter(UsageRow)`; executor/mainHandler fields (MainActivity.java:157-158);
  Task 4's nav bar (Usage = tag 6).
- Produces: field `UsageAdapter usageAdapter`; volatile `boolean usageSortByBattery
  = true`; merged in-memory `List<UsageRow> usageRows` (rebuilt on every refresh).
  switchTab(6) = Usage tab (Maintain is 5).

- [ ] **Step 1: Wire chrome**

Field declarations, `findViewById`s (`tv_usage_summary`, `btn_usage_sort`,
`usage_list_container`, `layout_usage_tab`), `setupUsageTab()` called from
`onCreate`'s setup chain, switchTab else-chain gains
`case 6: refreshUsageTab()` — identical to the Maintain pattern recorded at
MainActivity 289-310/1214-1225.

- [ ] **Step 2: Implement `refreshUsageTab()`**

`executor.execute`: `ensureUsageAccess()` → `loadDailyScreenTime()` →
`loadCycleBattery()` → merge into `usageRows` by packageName (union: rows with
only screen time, or only mAh, both kept; `UsageRow.uid` = CycleEntry.uid or -1)
→ sort by `usageSortByBattery` (totalMah
desc) else screenMs desc → `mainHandler.post` rebuild ListView.
Summary line (honest dual-domain labels):
`Cycle <cycleOnBatteryLabel> since last charge • Screen today <h m> • <n> apps`.
If `!usageAccessWorks()`: summary shows `Screen time unavailable (usage access
denied)` and rows keep battery-only data (Review Focus 1).

- [ ] **Step 3: Sort toggle**

`btn_usage_sort` click → flip `usageSortByBattery`, re-sort `usageRows`,
`usageAdapter.notifyDataSetChanged()`, button text updates
(`"Sort: Battery"` / `"Sort: Screen"`). No re-query.

- [ ] **Step 4: Compile check** — same as Task 1 Step 3.

- [ ] **Step 5: Commit**

```bash
git add tools/PocoOptHelper/src/com/poco/opthelper/MainActivity.java
git commit -m "feat(usage): 7th tab wiring, refresh + merge + sort toggle"
```

### Task 7: Drill-down dialog

**Files:**
- Modify: `tools/PocoOptHelper/src/com/poco/opthelper/MainActivity.java`
  (`setupUsageTab`, dialog code after `buildAppSelectDialog` ~1351)

**Interfaces:**
- Consumes: `UsageController.loadPkgDetail(pkg, uid)` (Task 3 — returns formatted
  text), `UsageRow.screenMs`.
- Produces: on row tap → programmatic AlertDialog (bg_black, card styling, title =
  appName, body TextView): line 1 `Screen (today): Xh Ym`; then `loadPkgDetail`
  output verbatim; footer `Report generated in <ms> ms` (§5.5: show ms timings).

- [ ] **Step 1: Implement tap → dialog**

`usage_list_container` is a ListView-host or ListView itself (Match the Maintain
container's list pattern): `setOnItemClickListener` → executor fetch, measure ms,
`mainHandler.post` dialog.

- [ ] **Step 2: Compile check** — same as Task 1 Step 3.

- [ ] **Step 3: Commit**

```bash
git add tools/PocoOptHelper/src/com/poco/opthelper/MainActivity.java
git commit -m "feat(usage): per-app drill-down dialog"
```

### Task 8: Version bump, §5.8 sync chain, live validation

**Files:**
- Modify: `tools/PocoOptHelper/AndroidManifest.xml:4-5` (versionCode 115→116,
  versionName 1.6.8→1.7.0)

**Interfaces:**
- Consumes: AGENTS.md §5.8 six-step chain verbatim; §6 ADB ROOT GATE.

- [ ] **Step 1: Bump version + build + full §5.8 chain**

build.ps1 → `adb install -r` → cp to `modules/poco-appops-standby/app/` →
`verify_and_build.bat` (expect `ALL PASSED: 6 module(s)`) → on-device
`/data/adb/modules/poco_appops_standby/app/PocoOptHelper.apk` sync (tmp+cp,
chmod 0644, chown root:root) → push zips + APK to `/sdcard/Download/` — md5
verify every hop.

- [ ] **Step 2: Crash + permission check**

Run: `adb shell cmd appops get com.poco.opthelper GET_USAGE_STATS` (expect
`allow`) and after exercising the app: `adb shell logcat -d -b crash | grep -c
poco.opthelper` (expect 0).

- [ ] **Step 3: Live UI validation**

Open app. Expected: bottom nav with 7 icons, no top pills, all 7 tabs open
(Review Focus 6 — walk every tab; battery tab polling starts/stops on switch);
Usage tab: summary shows cycle label + today screen time; list ~190 apps sorted
by mAh; sort toggle flips order without re-query; tapping IG shows full
drill-down (fg/bg/cached mAh, cpu, wakelock, procstats 24h durations, uid_io
writes, ms timing footer). Review Focus cases: find one app absent from
batterystats (renders with 0.0 mAh); screenshots of Battery + Usage tabs sent to
user for visual sign-off (icon rendering, card radius polish).

- [ ] **Step 4: Final commit (user-gated)**

```bash
git add -A
git commit -m "feat: v1.7.0 - Usage tab (screen time + cycle battery + root drill-down) + bottom icon nav"
```
(Ask user "go" before this commit — commit approval is the user's call.)
