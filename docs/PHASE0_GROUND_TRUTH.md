# PHASE 0 — REFRESH-RATE GROUND TRUTH CAPTURE (Poco X7 Pro / rodin)
> Captured: 2026-11-03, HyperOS 2.0.204.0.VOJINXM, live device via ADB (read-only).
> Method: user toggled HyperOS **Display → Refresh rate** UI; full settings + display
> snapshot after each state. State C verified byte-identical to State A (reproducible).
> Raw snapshots: `$TEMP/phase0_stateA_60hz.txt`, `phase0_stateB_default.txt`, `phase0_stateC_60hz.txt`.

## The two HyperOS key maps (authoritative — any toggle must write EXACTLY these)

| Key | 60 Hz (State A = C) | Default / Dynamic (State B) |
|---|---|---|
| `secure.user_refresh_rate` | 60 | 120 |
| `secure.miui_refresh_rate` | 60 | 120 |
| `system.is_smart_fps` | **0** | **1** |
| `system.peak_refresh_rate` | 60 | 120 |
| `system.min_refresh_rate` | 60.0 | 60.0 |
| `secure.thermal_limit_refresh_rate` | 0 | 0 |
| `system.user_preferred_refresh_rate` | 0.0 (inert, do not touch) | 0.0 |
| `secure.support_highfps` | 1 (static) | 1 |
| Panel (dumpsys) | `mActiveSfDisplayMode` 60Hz mode, `mActiveRenderFrameRate=60.0` | 120Hz mode (adaptive via smart fps) |

## Root-cause findings (why the module toggle failed)

1. **"Default" is NOT "force 120".** HyperOS Default writes `user_refresh_rate=120` +
   `miui_refresh_rate=120` **but with `is_smart_fps=1`**, which enables MIUI's adaptive
   policy (drops to 60 on static content). The 120s alone = hard-locked 120Hz.
2. **`system.is_smart_fps` is the master switch** and `modules/poco-x7pro-optimizer/
   scripts/04-display-refresh.sh` never writes it in either branch:
   - Old 60-branch: wrote the 60 keys but left `is_smart_fps` stale → MIUI adaptive
     policy overrode the 60 keys → toggle appeared dead.
   - Old dynamic-branch: wrote 120 keys (correct per this capture) but without
     `is_smart_fps=1` → hard 120 instead of HyperOS-Default adaptive (violates the
     project rule "never force 120 directly").
3. `system.user_preferred_refresh_rate=0.0` is present in BOTH working states → inert,
   leave as-is (earlier suspicion withdrawn).
4. `mUserPreferredModeId=-1` in both states → `cmd display set-user-preferred-display-mode`
   is NOT part of HyperOS's native toggle flow; not required.
5. action.sh never reached the toggle: `poco_refresh_mode.cfg` still `dynamic` (Oct 27)
   → volume-key `getevent` capture unreliable under KSU Manager (Bug A).

## Phase 1 target writes (IMPLEMENTED & VERIFIED on-device 2026-11-03)

```
# 60 Hz Power Saver:
settings put secure user_refresh_rate 60
settings put secure miui_refresh_rate 60
settings put system  is_smart_fps 0
settings put system  peak_refresh_rate 60
settings put system  min_refresh_rate 60.0
settings put secure thermal_limit_refresh_rate 0

# Default / Dynamic (HyperOS native, adaptive — never force 120):
settings put secure user_refresh_rate 120
settings put secure miui_refresh_rate 120
settings put system  is_smart_fps 1
settings put system  peak_refresh_rate 120
settings put system  min_refresh_rate 60.0
settings put secure thermal_limit_refresh_rate 0
```

Post-apply verification (both modes): read back `settings get` for all keys +
`dumpsys display | grep mActiveRenderFrameRate` and require the expected value
(60.0 / 120.00001 respectively) before reporting success.

Doc Optimizer app: Refresh card (two buttons) via existing `RootShell`, same key maps,
plus live readback line. action.sh becomes diagnostic dashboard only (no getevent).
