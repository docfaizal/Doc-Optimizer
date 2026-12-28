package com.poco.opthelper;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** Quick Settings tile for the Night Doze toggle (Switchboard force-idle deep).
 *
 *  State source of truth: {@code dumpsys deviceidle get force} (returns a clean
 *  "true"/"false" on this build - verified 2026-11-11). The persisted preference
 *  is only a fallback for when the root probe itself fails, so the tile still
 *  reflects the last known toggle direction.
 *
 *  All RootShell work happens off the main thread (run() blocks for seconds);
 *  every outcome - success or failure - toasts, per user requirement.
 */
public class NightDozeTileService extends TileService {

    private static final String PREF_FILE = "night_doze_prefs";
    private static final String KEY_FORCED = "night_doze_forced";

    private static final String TOAST_ON =
            "Night Doze ON — deep idle forced (lock screen for best results)";
    private static final String TOAST_OFF = "Night Doze OFF — device back to normal";
    private static final String TOAST_FAIL =
            "Night Doze failed (root?) — see poco_last_job.sh";

    @Override
    public void onStartListening() {
        refreshTile();
    }

    @Override
    public void onClick() {
        // run() is blocking (~120s worst case) - never on the binder/main thread.
        new Thread(() -> {
            Boolean live = Switchboard.isForceIdleSet();
            boolean currentlyForced = (live != null) ? live : prefForced();

            RootShell.CommandResult r = currentlyForced
                    ? Switchboard.exitDeepIdle()
                    : Switchboard.forceDeepIdle();

            if (r.isSuccess()) {
                // Trust the controller over our guess - unforce/force-idle may
                // auto-exit (screen-on/charge) between the two commands.
                Boolean after = Switchboard.isForceIdleSet();
                boolean nowForced = (after != null) ? after : !currentlyForced;
                persistPref(nowForced);
                updateTile(nowForced);
                toast(nowForced ? TOAST_ON : TOAST_OFF);
            } else {
                // Failure: re-probe so we never lie about a state we changed;
                // if the probe also fails, fall back to INACTIVE.
                Boolean after = Switchboard.isForceIdleSet();
                updateTile(after != null && after);
                persistPref(after != null && after);
                toast(TOAST_FAIL);
            }
        }, "night-doze-toggle").start();
    }

    /** Live probe with pref fallback; never blocks the calling thread. */
    private void refreshTile() {
        new Thread(() -> {
            Boolean live = Switchboard.isForceIdleSet();
            boolean forced = (live != null) ? live : prefForced();
            if (live != null && live.booleanValue() != prefForced()) {
                persistPref(forced); // keep fallback in sync with ground truth
            }
            updateTile(forced);
        }, "night-doze-refresh").start();
    }

    private void updateTile(final boolean forced) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(forced ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (forced && Build.VERSION.SDK_INT >= 30) {
            tile.setSubtitle("Forced idle");
        }
        tile.updateTile();
    }

    private boolean prefForced() {
        return getSharedPreferences(PREF_FILE, MODE_PRIVATE)
                .getBoolean(KEY_FORCED, false);
    }

    private void persistPref(boolean forced) {
        getSharedPreferences(PREF_FILE, MODE_PRIVATE).edit()
                .putBoolean(KEY_FORCED, forced).apply();
    }

    /** Toasts must be shown on a Looper thread; TileService callbacks run on
     *  the main thread only until our worker takes over, so re-post there. */
    private void toast(final String msg) {
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show());
    }
}
