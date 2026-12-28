# PONYTAIL AUDIT — VERIFIED FINDINGS + FIX SPEC

> **Date:** 2026-11-13 · **Auditor:** ponytail-audit (static, full read) + live device verification
> **Scope:** `tools/PocoOptHelper/src` (app v1.7.3, code 119) + `modules/poco-appops-standby/scripts`
> + `modules/poco-x7pro-optimizer/scripts` + packaging (`verify_and_build.bat`).
> **Status:** report + fix spec. NO changes made by the audit. Every fix below must be
> executed by a fix agent following the prompt at the bottom of this file.
> **Approval workflow (binding):** the fix agent implements + static-verifies + builds,
> then STOPS. Device deploy happens only after the user says "go".

## 0. USER RULINGS (2026-11-13 — these OVERRIDE any earlier framing)

1. **WhatsApp (`com.whatsapp`) + WhatsApp Business (`com.whatsapp.w4b`):**
   - They are **enforcement targets, permanently**. The enforcer freezing them
     (`RUN_ANY_IN_BACKGROUND=ignore`, currently set, live-verified) is **exactly the
     wanted behavior**. The enforcer must KEEP doing its thing on them.
   - They must **NEVER** be added to `DEFAULT_WHITELIST`, `whitelist.txt`, the doze
     whitelist, or any protected/exempt case list. "Exempt" for these two means:
     *exempt from protection, guaranteed-frozen*.
   - Module script 01's `is_protected_app` case currently contains
     `com.whatsapp|com.whatsapp.w4b` — that protection is WRONG per this ruling and
     must be removed (so the doze cleaner strips them if they ever land on the doze
     whitelist). Live state: they are not on the doze whitelist today.
2. **No guessing rule:** if the fix agent hits any ambiguity not covered by this
   document, it must ASK, not guess.
3. **07:00 night snapshot alarm (ruled 2026-11-14):** the alarm FIRES correctly
   (live evidence: `poco_night_log.txt` entries at 2026-11-13 07:00 and 2026-11-14
   07:00). KEEP the alarm, but STRIP the two stats outputs — no more
   `poco_night_log.txt` line, no more `poco_night_history_<date>.txt` (superseded
   by usageDirect data; also ends the unbounded-file issue F10). The alarm's
   remaining job = daily IG write-jail tmpfs flush, which is LOAD-BEARING — the
   alarm itself must never be removed.
4. **Usage strategy (ruled 2026-11-14): TWO-TRACK.**
   (a) PocoOpt: replace the broken Usage-tab internals (2-event walk + baseline
   system) with usageDirect's event engine ported to plain Java, joined with root
   battery data (per-app fg/bg mAh + UFS writes). Tab is REBUILT, not deleted.
   (b) Build the separate usageDirect-mod app (`.mod` suffix, original UI
   untouched, database flavor) as the dedicated pretty usage app.
   NO wholesale migration of PocoOpt to Kotlin/AndroidX/Room — evaluated and
   REJECTED (the speed gap is the algorithm, not the stack; a rewrite re-rolls
   every encoded device quirk).
5. **Raw usagestats protobuf files on THIS build live at
   `/data/system_ce/0/usagestats/` (daily/weekly/monthly/yearly, date-named
   files ~20:15 daily; `/data/system/usagestats/` is empty).** Not needed for the
   rebuild — usageDirect itself is accurate via the public
   `UsageStatsManager.queryEvents` API (verified: its Room DB on-device holds
   433 sane rows / 11 days). Raw-file root reads = optional future accuracy
   upgrade only.

## 1. LIVE VERIFICATION RESULTS (device: LRVKK7UOGYFUUGKZ, uid=0 ksu context)

| # | Claim | Device evidence (2026-11-13) | Verdict |
|---|---|---|---|
| 1 | Night snapshot runs inside receiver goAsync window; ANR would kill the one-shot re-arm chain | `dumpsys alarm`: NIGHT_SNAPSHOT armed `RTC_WAKEUP` exact + DRIFT_ALARM census armed; driftguard log shows self-update re-arm working; no ANR yet. Code path confirmed: `DriftGuard.onReceive` runs `handleNightSnapshot` + 2 full dumpsys pulls inline (L84-89, 293-363) | CONFIRMED (risk, not yet fired) |
| 2 | `EXEC_ROOT` receiver exported, no guard → any app gets root command exec; log echo expands `$`/backticks | Manifest `exported="true"`; receiver registered on device; code `RootCommandReceiver.java:27-30` | CONFIRMED |
| 3 | Batch-uninstall system-app guard dead (`case "$path" in /system/*` vs real `package:/product/...` prefix) | `pm path com.miui.msa.global` → `package:/product/app/MSA-Global/MSA-Global.apk` | CONFIRMED |
| 4 | "Top UFS writers" parses read bytes (cols 2/4) and sorts by reads | `/proc/uid_io/stats` = 11 columns; top by col5 (real writes): **uid 0 = 27.4 GB** — absent from the col2 ranking the app displays (top: 10508, 1000, 10160) | CONFIRMED + quantified |
| 5 | WhatsApp/WA-B whitelist divergence | `whitelist.txt` = 20 entries, whatsapp NOT in it; both apps live-frozen `ignore` since ~8-9 days; **user rules: this frozen state is WANTED**; the actual bug = 01's protected case would keep them on the doze whitelist | CONFIRMED (direction reversed by ruling §0.1) |
| 6 | Stale `backup-*` v1.0.x modules packaged | `dist/` contains all 3 stale zips, built 2026-11-12 22:59 | CONFIRMED |
| 9 | Battery tab pulls full `dumpsys batterystats` every 1.5s | measured **273 ms per pull** → ~18% duty cycle of a heavy binder dump during measurement | CONFIRMED |
| 10 | Night-history files grow unbounded | `poco_night_history_2026-11-11.txt` 2.1 MB, `..._12_manual.txt` 4.7 MB, no pruning | CONFIRMED |
| 11 | Doze-cleaner grep `",$pkg,"` may silently no-op | **CORRECTED:** dumpsys format is `user,<pkg>,<uid>` — trailing uid makes the comma-after exist → grep WORKS on this build. Downgraded to portability note (add comment only, no code change) | CORRECTED — works |
| 12 | Java-side read of `/data/adb/.../whitelist.txt` can never work | `ls -ld /data/adb` → `drwx------ root root` → app uid gets EACCES, `exists()` silently false | CONFIRMED |
| — | Findings 7, 8, 13, 14, 15, 16-20 | code-level (multiline via `run()`, uninstall.sh restores only ~24 of ~190, runScript name collision, probe writes GMS op, dead SCREEN_OFF branch, dead/duplicated helpers, O(n²) parser, exported NotificationReceiver) | verified by code read |

## 2. FIX LIST (execute in this order)

### P0 — device-state / security / wrong output

**F1. Night-snapshot alarm chain hardening** — `DriftGuard.java`
- In `onReceive` `ACTION_NIGHT_SNAPSHOT` branch (L84-89): call
  `scheduleNightSnapshot(context)` **BEFORE** `handleNightSnapshot(context)`.
- Preferred full fix: add `OP_NIGHTSNAPSHOT` to `EnforcementService` and route the
  snapshot work through it (same pattern as `OP_REASSERT`), keeping the receiver
  work to schedule-only. Keep `RootCommandReceiver.__nightsnap` working (it already
  runs the work in a bare thread — update it to call the same service op so there is
  one path).
- Verify: `adb shell "dumpsys alarm | grep NIGHT_SNAPSHOT"` still shows exact
  RTC_WAKEUP alarm; EXEC_ROOT `__nightsnap` trigger writes the log line.

**F2. Gate the exported root-command surface** — `RootCommandReceiver.java` + `AndroidManifest.xml`
- Keep the receiver and the two fixed triggers (`__bootreassert`, `__nightsnap`)
  always available.
- Gate the free-form `cmd` path behind a shared secret: app generates a random token
  once (prefs), shows it on the debug/EXEC screen; the receiver rejects any free-form
  cmd whose `token` extra doesn't match. adb users pass `--es token <value>`.
- Fix the log line: replace the `echo "..."` interpolation (expands `$`/backticks in
  stdout) with a `RootShell.runScript` append or base64-encode the payload.
- Optional same-token gate for `NotificationReceiver` (any app can currently post
  notifications under this app's identity). MUST first test that root-side
  `am broadcast ... -n com.poco.opthelper/.NotificationReceiver` (used by
  `modules/poco-appops-standby/service.sh:51` and vowifi scripts) still delivers with
  the gate; if it breaks, leave NotificationReceiver unchanged and note it.
- Verify: broadcast without token → no exec, log records rejection; with token → works.

**F3. Dead system-app guard in batch uninstall** — `MaintainController.java:397-401`
- `path=$(pm path $p 2>/dev/null | head -1)` then case-matches `/system/*|/product/*…`
  against `package:/product/...` — never matches (live-verified).
- Fix: strip prefix once: `path=$(pm path $p 2>/dev/null | head -1 | sed 's/^package://')`.
- Verify: `EXEC_ROOT` dry check — `pm path com.miui.msa.global` then the built script
  text contains the sed; system app line yields "SYSTEM APP - REFUSED" in a test run
  (test on a harmless app or by dry-reading the generated script text).

**F4. Top-UFS-writers shows READS** — `MaintainController.java:605-634`
- Change parsed columns to real write bytes: `fg = p[4]`, `bg = p[8]` (11-column v3,
  cols 5+9 — matches `UsageController.loadPkgDetail` and live evidence) and sort by
  col 5: `sort -rn -k5 /proc/uid_io/stats`.
- Verify: on device, uid 0 (kernel/root) tops the list (~27 GB) — matches live data.

**F5. Enforce the WhatsApp/WA-B ruling** — `modules/poco-appops-standby/scripts/01-doze-whitelist-cleaner.sh:55-56`
- Remove `com.whatsapp|\` and `com.whatsapp.w4b|\` from `is_protected_app` case list.
- Do NOT touch `AppOpsController.DEFAULT_WHITELIST` (they are not in it — keep it that
  way), do NOT add them to `whitelist.txt`, do NOT change 02 (it already freezes them
  — user-mandated), do NOT change `Switchboard.messagingBoost` (manual boost is
  unrelated).
- While here (same hazard class, small): single-source the protected list — make 01's
  and 02's hardcoded case lists explicit FALLBACKS-ONLY with a comment naming
  `/data/adb/modules/poco_appops_standby/whitelist.txt` as the single source, and have
  module `customize.sh` ship a starter `whitelist.txt` so the file can never be
  missing. Do not add entries beyond what the app writes.
- Verify: `grep -n whatsapp modules/poco-appops-standby/scripts/01-doze-whitelist-cleaner.sh`
  → no match; `grep -n whatsapp tools/PocoOptHelper/src/com/poco/opthelper/AppOpsController.java`
  → no match; `cmd appops get com.whatsapp RUN_ANY_IN_BACKGROUND` still `ignore` after
  next harden.

### P1 — battery / storage / robustness

**F6. Battery tab self-pollution** — `BatteryTelemetry.java` + `MainActivity.java:527-545`
- Split capture: fast path (sysfs current/voltage/temp/capacity) stays at 1.5s;
  the `dumpsys batterystats` section (SOT, drain rates, deep-sleep, ~273 ms/pull)
  refreshes at 10-15 s cadence inside the same loop (counter or timestamp gate).
- Verify: logcat/DBG markers show batterystats pull ~every 10-15 s, sysfs updates at
  1.5 s; UI values still correct.

**F7. ~~Night-history pruning~~ — SUPERSEDED by F21 (2026-11-14 ruling §0.3):**
the history files are no longer written at all; pruning is moot. Existing old
`poco_night_history_*.txt` files stay on `/sdcard/Download` unless the user says
otherwise.

**F8. uninstall.sh restores everything it froze** — `modules/poco-appops-standby/uninstall.sh:28-52`
- Replace the hardcoded ~24-package list with the dynamic loop:
  `pm list packages -3 | sed 's/package://'` → for each (skip nothing; also restore
  GMS ops as today) set the 4 ops to `allow`, `am set-inactive false`.
  Keep the existing kill-list iptables cleanup and netpolicy disable.
- Verify: `sh -n`; count of restore targets = count of `pm list packages -3`.

**F9. Multiline shell through `runScript`** — `AppOpsController.java:114-120` (`syncModuleFiles` heredocs),
`InsightsController.java:314` (`writeKillList` heredoc), `VoWifiController.java:53-68` (`toggleVoWifi`)
- Convert all three to build a script string and call `RootShell.runScript(...)`
  (base64→file→sh). No behavior change intended; identical command sequence.
- Verify: `sh -n` on `poco_last_job.sh` after triggering each path once on device
  (after user "go"); toggleVoWifi round-trips (forced → normal → forced).

**F10. Move stale backup modules out of the packaging loop** — `modules/backup-*`, `verify_and_build.bat`
- `git mv modules/backup-daemon-neutralizer modules/backup-dimensity-logkiller
  modules/backup-display-deepsleep archive/` (or exclude `backup-*` in the
  `for /d %%D in ("modules\*")` loop — choose ONE, don't do both), then delete the 3
  stale `dist/backup-*.zip` files.
- Verify: next `verify_and_build.bat` run builds only the 3 live modules + vowifi.

**F11. Delete the dead reverse whitelist sync** — `AppOpsController.java:126-138`
- `/data/adb` is `drwx------ root root` (live-verified) → the Java `File` read always
  silently fails. Remove the `File modWl...` block and the "Bi-directional sync"
  comment; app→module sync (via root shell) remains the only direction. If a manual
  module-file edit should reach the app later, do it through `RootShell.run("cat ...")`
  on the whitelist editor screen — do NOT add it now.
- Verify: whitelist manager still loads/persists; grep confirms block gone.

**F12. runScript job-name collision** — `RootShell.java:106`
- Job name: `"/data/local/tmp/poco_job_" + (System.currentTimeMillis() % 100000) + "_" + (int)(Math.random()*900+100) + ".sh"`.

**F13. Delete the dead screen-off branch** — `PowerReceiver.java:34-39` + `AppOpsController.java:412-424`
- `ACTION_SCREEN_OFF` cannot reach a manifest-declared receiver; delete the else-if
  branch and `enforceScreenOffStandby` (unreachable, and if ever wired it would spawn
  ~190 su sessions per screen-off against the documented "NO screen-off re-apply"
  design). Keep the POWER_DISCONNECTED reset path unchanged.

**F14. probeHyperOs honesty** — `Switchboard.java:143-165`
- It writes `GMS ACTIVITY_RECOGNITION ignore` while claiming READ-ONLY. Minimal fix:
  relabel the UI text/button to "POKE (writes one GMS op)" — OR make it read-only by
  dropping the write and reporting the current mode + a note that the re-grant check
  needs the poke. Choose the relabel (smallest change; keep diagnostic value).

### P2 — lean / speed (safe, mechanical)

**F15. Delete dead `safe_appops_restore`** (`appops-standby/scripts/lib.sh:64-90`, incl. its
duplicated command block) — zero callers anywhere.

**F16. One duration parser, one grab()** — keep `UsageController.parseDur` (public, handles
packed + spaced), delete `BatteryTelemetry.parseTimeStringToMs` (route
`BatteryTelemetry` through `UsageController.parseDur`), and delete the copied `grab()`
in `UsageController.java:153` (make `InsightsController.grab` package-visible or move
both to a tiny `DumpParse` helper — one location only).

**F17. Batch per-package su spawns** — `InsightsController.syncNetpolicyWhitelist`
(one runScript: hoist `pm list packages -U` once, emit all
`cmd netpolicy add restrict-background-whitelist <uid>` lines), same for
`AppOpsController.cleanDozeWhitelist` (single script for all `-pkg`/`+pkg`), and in
module scripts 01/03/04 hoist `pm list packages -U` out of the per-package loop.

**F18. Single-pass network-line attribution** — `InsightsController.findEntryForBlock`
(currently `indexOf` per line over the full dump). Walk lines once tracking the last
seen UID header; no output change.

**F19. NotificationReceiver spoofing** — folded into F2 (same token gate, after the
root-broadcast delivery test). If the test fails, document and leave.

**F11-portability note (no code change):** `lib.sh` `safe_whitelist_remove` grep
works because this build prints `user,<pkg>,<uid>`; add a one-line comment above it
naming the assumed format so a future format change is findable.

## 3. HARD CONSTRAINTS FOR ANY FIX AGENT (zero tolerance)

1. NEVER `mount -o rw` / remount / `dd` / `/dev/block` writes / flash anything; NEVER
   `echo 3 > /proc/sys/vm/drop_caches`; NEVER touch telephony/VoWiFi modes beyond the
   existing `VoWifiController` content-provider keys.
2. POSIX `sh` only (`#!/system/bin/sh`), no bashisms; EVERY `.sh`/`.prop` saved with
   LF endings (`.gitattributes` enforces; verify with a CRLF grep before committing).
3. ALL multiline shell from Java goes through `RootShell.runScript` — never inline
   multiline through `RootShell.run`.
4. `/data/data` and `/data/media` fs ops only via `MaintainController.dataPrefix()`
   (`/proc/1/root`); mounts checked via `/proc/1/mounts`.
5. Zero-dependency design stands: android.jar only, no androidx/Material/libs, no
   new gradle. AMOLED pure-black UI and the SelectAdapter patterns are NOT to be
   redesigned.
6. `case` hygiene in generated shell: no leading `|` after `in`, always a space after
   `in`; no `\s` in toybox grep (POSIX classes only).
7. No `sleep`/wait over 60 s anywhere (poll in short increments instead).
8. App version bump follows the FULL sync chain (AGENTS.md §5.8): `build.ps1` →
   `adb install -r` → **manual re-arm broadcast**
   `am broadcast -a android.intent.action.PACKAGE_REPLACED -d package:com.poco.opthelper
   -n com.poco.opthelper/.DriftGuard` → cp APK to host embed
   `modules/poco-appops-standby/app/` → `verify_and_build.bat` → sync
   `/data/adb/modules/poco_appops_standby/app/PocoOptHelper.apk` (push to
   `/data/local/tmp/` then root `cp` + `chmod 0644` + `chown root:root`) → push zips +
   APK to `/sdcard/Download/`. md5-verify every hop.
9. Version bump ONLY if any app source changed (code 120 / v1.7.4). Module
   module.prop bump (v1.2.1) if module scripts changed. One theme per commit;
   rollback anchor commit FIRST (`audit-rollback-anchor` on the pre-fix tree).
10. The fix agent does NOT deploy to the device autonomously. It builds + static-gates
    + commits, prints the verification matrix, and waits for the user's "go".

## 4. STATIC VERIFICATION GATES (must all pass before reporting done)

- `sh -n` on every changed `.sh` (Git Bash).
- Forbidden grep sweep over all scripts:
  `grep -rnE "mount -o (rw|remount)|dd if=|/dev/block|drop_caches|declare -a|&>>|\[\[" modules/ archive-excluded`
  → zero hits (comments mentioning drop_caches by name are allowed).
- CRLF sweep: `grep -rl $'\r' modules tools/PocoOptHelper/src` → zero hits.
- `grep -rn whatsapp modules/poco-appops-standby/scripts/01-doze-whitelist-cleaner.sh
  tools/PocoOptHelper/src/com/poco/opthelper/AppOpsController.java` → zero hits (F5).
- Java: `javac` via `build.ps1` passes; no new imports outside android.* / java.* /
  org.json (already used).
- `verify_and_build.bat` runs green with only the live modules.
- Post-deploy (only after user "go"): `dumpsys alarm | grep poco.opthelper` shows the
  exact NIGHT_SNAPSHOT alarm; `cmd appops get com.whatsapp RUN_ANY_IN_BACKGROUND`
  = `ignore`; EXEC_ROOT no-token broadcast rejected.

## 5. ~~EXACT PROMPT FOR THE FIX AGENT~~ — SUPERSEDED by §7 (2026-11-14 second audit round; kept for history only)

```
You are the fix agent for the Poco X7 Pro optimization suite at
"C:\Users\Admin\Documents\Project\Zcode\Poco X7 Pro" (git branch: Zcode, Windows host,
Git Bash shell). Your spec is docs/ponytail_audit_fix.md — read it FIRST and follow it
exactly. Also read AGENTS.md and docs/PROJECT_RULES.md before touching anything; where
wording differs, AGENTS.md + the spec's §0 USER RULINGS and §3 HARD CONSTRAINTS win.

Mission: implement fixes F1–F19 from docs/ponytail_audit_fix.md (skip F11's
portability note — comment only). Nothing else. No refactors beyond what the fixes
name. Do not redesign UI, do not add libraries, do not change the zero-Gradle build.

Rules you must not break:
- §0.1 user ruling: com.whatsapp and com.whatsapp.w4b are PERMANENT enforcement
  targets. Never whitelist/protect them anywhere. Remove only the 01 case-list
  protection entries. The enforcer freezing them is the wanted end state — verify
  with `cmd appops get` after any harden-related change.
- Never run device-mutating adb commands. Deploy steps run ONLY after the user says
  "go" (then follow §3.8's full sync chain incl. the manual PACKAGE_REPLACED
  re-arm broadcast).
- Before the adb root gate: any adb device command requires `adb shell id -u` = 0
  first; if not root, STOP and ask.
- All multiline shell from Java → RootShell.runScript. POSIX sh + LF endings always.
- No sleep > 60 s. No new dependencies. AMOLED black UI untouched.
- If anything is ambiguous or missing from the spec, ASK — do not guess.

Order of work:
1. `git status` must be clean; create rollback anchor commit "audit-rollback-anchor
   pre-F1-F19" on the current tree.
2. Implement P0 fixes (F1–F5) as one commit; then P1 (F6–F14) as one commit; then
   P2 (F15–F19) as one commit. Use the exact files/lines from §2.
3. Run every gate in §4 (sh -n, forbidden grep, CRLF grep, whatsapp grep,
   verify_and_build.bat, build.ps1). Attach the raw gate outputs.
4. Bump versions only as §3.9 allows (app → v1.7.4/code 120 only if app source
   changed; module → v1.2.1 only if module scripts changed).
5. Finish with a report: per-fix "done / not done + why", changed-files list, gate
   results, and the exact device-deploy checklist you will run after the user's
   "go". Then STOP and wait. Do NOT install, sync, or broadcast anything.
```

---

## 6. SECOND AUDIT ROUND (2026-11-14) — USAGE ACCURACY + 07:00 ALARM + NEW FIXES

### 6.1 Live evidence (device, root gate passed)

- **07:00 alarm FIRES:** `poco_night_log.txt` has lines `2026-11-13 07:00` and
  `2026-11-14 07:00` (level/charge/screen + cycle stats). The user-visible issue
  ("retains last day battery stats") = the snapshot reads whatever charge cycle is
  currently live; a multi-day cycle shows old cumulative numbers by design (it must
  not reset batterystats — that would destroy the evidence it preserves).
- **usageDirect on device:** package `godau.fynn.usagedirect` v0.8.1 (code 10),
  `GET_USAGE_STATS: allow` (used ~1h before audit). Database flavor (Room DB
  `history`: 433 rows / 11 distinct days; 2026-11-14 top: Brave 147m, Telegram 82m,
  IG 55m). Persistence: `EventLogRunnable` daily JobScheduler (24h periodic,
  persisted) → `EventLogWrapper` → Room insert → `lastWrite` pref.
- **Data source:** the PUBLIC `UsageStatsManager.queryEvents` API — same source
  PocoOpt uses. NOT raw files. Raw protobuf daily files exist but at
  `/data/system_ce/0/usagestats/daily/` (date-named, 150–360KB, written ~20:15);
  `/data/system/usagestats/` is EMPTY on this build.
- **Usage tab inaccuracy root cause:** `UsageController.loadScreenTimeSince`
  handles only RESUMED(1)/PAUSED(2). usageDirect handles 7 event types:
  ACTIVITY_STOPPED(23), END_OF_DAY(3), DEVICE_SHUTDOWN(26 → close all sessions),
  DEVICE_STARTUP(27 → invalidate opens, advance window start), plus
  `UnmatchedCloseEventGuardian` (24h-lookback heuristic for mismatched closes) and
  a live foreground-process check (importance 100/200) for trailing sessions. On
  HyperOS, MIUI stops/kills activities without PAUSED → PocoOpt counts those
  sessions open-until-now → inflated screen time.

### 6.2 New fixes

**F20. Rebuild the Usage tab with the ported engine** (ruling §0.4a) —
`UsageController.java` + `MainActivity.java` usage tab
- REMOVE: `loadScreenTimeSince` (2-event walk), the baseline v2 prefs system
  (`usage_baseline_v2` / legacy key / START FRESH COUNT button / long-press clear /
  auto-invalidate logic), and any UI rows fed only by them.
- KEEP: `loadCycleBundle` + `loadPkgDetail` + uid_io/drill-down parsers (battery
  columns remain batterystats-sourced) — with the F4 column fix applied where used.
- ADD `UsageEventEngine.java` (plain Java, ~150–200 lines, ZERO new deps):
  behavior-identical port of
  `C:\Users\Admin\Documents\Project\usageDirect-mod\jadx_out\sources\godau\fynn\usagedirect\wrapper\EventLogWrapper.java`
  + `UnmatchedCloseEventGuardian.java` — THE DECOMPILED FILES ARE THE SPEC; port
  from them, not from prose. Handle event types 1, 2, 3, 4, 23, 26, 27 exactly as
  the source does (4 = legacy open; 23 = stop-close, unmatched dropped silently;
  26 = close ALL sessions at that timestamp; 27 = invalidate opens + advance window
  start); guardian = 24h-lookback query for unmatched 2/3 closes; trailing sessions
  emitted only for processes currently foreground (importance 100/200 via
  ActivityManager) up to min(now, end); aggregate per package = sum(end−begin).
  No j$/desugared/java.time types — `Calendar`/plain long math like the rest of
  PocoOpt.
- WINDOW: one coherent window = the current charge cycle. Cycle start =
  `now − cycleRealtimeMs` (from the "Time on battery" parse already in
  `loadCycleBundle`); engine window = [cycleStart, now]; battery columns from the
  same pull. No baseline system in v2.
- TAB v2 rows (AMOLED black cards, existing style, no libraries): per app —
  screen time, fg mAh, bg mAh, total mAh, UFS writes (cols 5+9). Plain-language
  header kept.
- VERIFY (device step only after user "go"): side-by-side against usageDirect's
  DB — pull `/data/data/godau.fynn.usagedirect/databases/history` (adb from Git
  Bash mangles /data paths: use `adb pull "//data/..."` or MSYS_NO_PATHCONV=1 on
  the remote path only), compare same-day same-package minutes; tolerance ±5%;
  investigate any package outside it before claiming done.

**F21. 07:00 alarm → flush-only + silent morning notify** (rulings §0.3 + 2026-11-14
notification decision) — `DriftGuard.java`
- In `handleNightSnapshot`: delete the `poco_night_log.txt` append block and the
  `saveNightHistory(...)` call + its now-dead method; KEEP the IG jail flush
  (`rm -rf tmpfs contents` via dataPrefix) and the exact-alarm self-re-arm.
- ADD a **silent morning notification** (user decision 2026-11-14 — the old design
  was documented silent, which left the user unable to tell the alarm ran without
  adb): reuse the existing `doc_optimizer_drift` channel but post with
  `IMPORTANCE_LOW` semantics — either a dedicated low-importance channel
  (e.g. `doc_optimizer_night`, IMPORTANCE_LOW, no sound/vibration) or the existing
  channel only if the agent verifies a low-priority delivery is possible without
  heads-up/sound; prefer the DEDICATED LOW CHANNEL. Content: one line — overnight
  battery delta (level captured before/after is NOT available at 07:00 alone, so
  show current level + "IG jail flushed" + the cycle label from batterystats, e.g.
  "Battery 58% · jail flushed · cycle 8h23m"). Must never buzz/headsup. Fixed
  notification id (e.g. 2003, replace daily — no notification pileup).
- F1 applies here too: re-arm FIRST, then flush+notify; prefer routing the
  remaining work through `EnforcementService` (OP_NIGHTSNAPSHOT) per F1's
  preferred fix.
- VERIFY: after deploy, next 07:00 writes no new /sdcard files, driftguard log
  shows the flush, silent notification appears in the shade with no sound,
  `dumpsys alarm | grep NIGHT_SNAPSHOT` still armed.

**F22. usageDirect-mod app (separate deliverable)** (ruling §0.4b)
- Workspace already exists: `C:\Users\Admin\Documents\Project\usageDirect-mod\`
  (source clone `usageDirect/` + decompile `jadx_out/`). Upstream master == the
  attached APK (code 10 / 0.8.1). AGP 8.3.1 / Gradle 8.4 / Kotlin 1.8.10 /
  compileSdk 34 / minSdk 21 / targetSdk 28 — machine satisfied.
- Build the `database` flavor with `applicationIdSuffix ".mod"` (repo already uses
  suffix patterns), `versionName "0.8.1-mod1"`, `versionCode 110`. **USER RULE:
  coexists with the F-Droid original; never replaces it.** Sign with a local debug
  keystore. **Gradle on this host needs `JAVA_HOME` pointed at
  `C:\Program Files\Microsoft\jdk-17.0.21.21-hotspot` (PATH `java` is Zulu 11 —
  gradle will fail otherwise).**
- Original UI/data pipeline untouched. Root battery join inside the mod = OPTIONAL
  phase 2, NOT in this run's scope.
- Deploy (install on device) gated on explicit user "go" like everything else.

### 6.3 Out of scope (documented, not built now)

- Raw protobuf root-reads at `/data/system_ce/0/usagestats/` (accuracy upgrade
  path; the public API is proven adequate by usageDirect's own on-device data).
- Root battery join inside usageDirect-mod (phase-2 option).
- Any UI/chart library in PocoOpt (still zero-dependency).

## 7. EXACT PROMPT FOR THE FIX AGENT (CURRENT — replaces §5)

Copy-paste everything in the block below as the agent's FIRST message in a fresh
conversation in this same project folder.

```
You are the fix agent for the Poco X7 Pro optimization suite at
"C:\Users\Admin\Documents\Project\Zcode\Poco X7 Pro" (git branch: Zcode, Windows
host, Git Bash). Your spec is docs/ponytail_audit_fix.md — read it FIRST and
follow it exactly; §0 USER RULINGS and §3 HARD CONSTRAINTS override everything.
Second-round fixes F20-F22 are in §6 (evidence + spec). §5 is obsolete history.

Mission: implement fixes F1-F9, F11-F22 in this order (F10 superseded; F2 folds
in F19; F21 folds into F1's service-routing fix):
  Phase A (P0): F1-F5 — alarm-chain hardening, EXEC_ROOT gate, uninstall guard
    prefix, uid_io columns, whatsapp/w4b protection removal (single-source).
  Phase B (P1): F6, F8, F9, F11-F14 — battery-tab split cadence, uninstall.sh
    dynamic restore, runScript migration, backup modules archived, dead reverse
    sync deleted, runScript name suffix, dead screen-off branch deleted,
    probeHyperOs relabel.
  Phase C (P2): F15-F18 — dead code, parser merge, su-spawn batching, single-pass
    attribution.
  Phase D: F20 Usage-tab rebuild (port EventLogWrapper + UnmatchedCloseEventGuardian
    from the jadx_out files listed in §6.2 — those files are the spec; plain Java,
    zero deps, Calendar math) + F21 alarm flush-only WITH the silent IMPORTANCE_LOW
    morning notification (dedicated low channel, fixed id, never buzzes). App bump
    v1.7.4 / code 120.
  Phase E: F22 usageDirect-mod (separate workspace, gradle, JAVA_HOME=JDK17 per
    §6.2; .mod suffix; code 110; coexist with the original — never replace).
One commit per phase, conventional messages. Do NOT start a phase until the
previous one commits clean.
Step 0 (before Phase A): verify `git status` is CLEAN and the tag
`audit-rollback-anchor` exists (created 2026-11-14 at commit 843d882 — the
pre-fix restore point). If the tree is dirty or the tag is missing, STOP and
ask the user — do not create a second anchor tag. Per-phase commits make every
phase independently revertable (`git revert` / `git checkout audit-rollback-anchor`).

Rules you must not break:
- §0.1: com.whatsapp / com.whatsapp.w4b are PERMANENT enforcement targets — never
  protect them anywhere; remove only 01's case entries; after any harden-related
  change verify `cmd appops get com.whatsapp RUN_ANY_IN_BACKGROUND` stays `ignore`.
- §0.3: keep the 07:00 alarm forever; it loses only its two stats outputs; the IG
  jail flush stays.
- §3: no rw-mounts/dd/partition writes/drop_caches/telephony changes; POSIX sh + LF
  endings; ALL multiline shell from Java via RootShell.runScript; /data/data ops
  via MaintainController.dataPrefix(); ZERO new libraries or permissions in
  PocoOpt (the engine port is plain Java; usageDirect-mod may use its own repo
  deps — it is a different app); no sleep > 60s; AMOLED pure-black UI style kept;
  SelectAdapter pattern kept.
- No device-mutating adb commands, no installs, no broadcasts, no /data/adb sync —
  EVER — until the user says "go". Read-only device checks (dumpsys/ls/cat pulls)
  are allowed after passing the ADB ROOT GATE (`adb shell id -u` must be 0; if not
  root, STOP and ask). UI/screen interaction is NOT needed in this run; if you ever
  need it, request a session PIN from the user first (AGENTS.md §7).
- adb from Git Bash mangles /data paths: prefix the remote path with `//` or set
  MSYS_NO_PATHCONV=1 (remote path only).
- Version bumps: PocoOpt → v1.7.4 / code 120 (Phase D); usageDirect-mod →
  0.8.1-mod1 / code 110 (Phase E). Module module.prop → v1.2.1 only if module
  scripts changed (Phase A touches 01 → yes, bump it).
- If anything is ambiguous or missing from the spec, ASK — do not guess.

After EVERY phase: run the §4 static gates that apply (sh -n on changed scripts,
forbidden grep, CRLF grep, whatsapp grep after Phase A, build.ps1 green from
Phase D, verify_and_build.bat green after the module change) and include raw
outputs in the phase report. Final report: per-fix done/why, changed files, gate
outputs, APK md5s, and the exact deploy checklist (the §3.8 sync chain incl. the
manual PACKAGE_REPLACED re-arm broadcast; module zip push; usageDirect-mod
side-by-side install; F20 verification against usageDirect's DB per §6.2). Then
STOP and wait for the user's "go".
```
