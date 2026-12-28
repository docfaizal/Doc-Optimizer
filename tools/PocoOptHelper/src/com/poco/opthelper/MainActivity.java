package com.poco.opthelper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    // Views - Top Header
    private TextView tvRootStatus;

    // Views - Bottom Nav
    private LinearLayout navBar;
    private final LinearLayout[] navItems = new LinearLayout[7];

    // Views - Tabs
    private ScrollView layoutBatteryTab;
    private ScrollView layoutHardwareTab;
    private LinearLayout layoutStandbyTab;

    // Views - Tab 1 Battery
    private TextView tvCurrentNow;
    private TextView tvVoltageNow;
    private TextView tvPowerNow;
    private TextView tvActiveDrainRate;
    private TextView tvIdleDrainRate;
    private TextView tvSotTime;
    private TextView tvScreenOffTime;
    private TextView tvDeepSleepRatio;
    private TextView tvScreenOffAwake;
    private TextView tvTemperature;
    private TextView tvBatteryLevel;
    private TextView tvChargeCapacity;
    private TextView tvCycleCount;
    private Button btnResetStats;
    private Button btnForceDoze;

    // Views - Tab 2 Hardware
    private TextView tvFreqLittle;
    private ProgressBar pbFreqLittle;
    private TextView tvFreqBig;
    private ProgressBar pbFreqBig;
    private TextView tvFreqPrime;
    private ProgressBar pbFreqPrime;
    private TextView tvCpuGovernor;
    private TextView tvCpuUclamp;
    private TextView tvDisplayRefresh;
    private TextView tvThermalState;
    private TextView tvVowifiSsid;
    private TextView tvVowifiBadge;
    private TextView tvVowifiDesc;
    private Button btnToggleVowifi;
    private Button btnRefresh60;
    private Button btnRefreshDynamic;
    private TextView tvRefreshStatus;

    // Views - Tab 3 Standby
    private Button btnApplyStandby;
    private Button btnAddWhitelist;
    private ListView lvWhitelist;
    private WhitelistAdapter whitelistAdapter;
    private EditText etSearch;
    private ListView lvApps;
    private AppAdapter appAdapter;

    // Views - Tab 4 Insights
    private ScrollView layoutInsightsTab;
    private TextView tvEnforceState;
    private Button btnHardenNow;
    private Button btnRefreshInsights;
    private Switch swNetpolicy;
    private TextView tvLockState;
    private Button btnSyncLocks;
    private Button btnWifiMetered;
    private Button btnEditKilllist;
    private TextView tvDrainers;
    private TextView tvDataHogs;

    // Views - Tab 5 Power / Switchboard
    private ScrollView layoutPowerTab;
    private Button btnMsgBoost;
    private Button btnNightDoze;
    private Button btnDailySaver;
    private TextView tvDozeState;
    private Switch swWifiScan;
    private Switch swCastBlock;
    private Switch swBody;
    private Switch swLocation;
    private Switch swNfc;
    private Switch swBt;
    private Switch swData;
    private TextView tvSwitchState;
    private Button btnProbe;
    private TextView tvProbeOut;

    // Views - Tab 6 Maintain
    private ScrollView layoutMaintainTab;
    private Button btnStaleScan;
    private TextView tvStaleCensus;
    private Button btnStaleClean;
    private TextView tvStaleResult;
    private Button btnCacheCensus;
    private TextView tvCacheCensus;
    private Button btnCacheTrim;
    private TextView tvCacheResult;
    private Button btnUninstallRun;
    private TextView tvUninstallOut;
    private TextView tvJailState;
    private Button btnJailApply;
    private Button btnJailFlush;
    private Button btnJailRemove;
    private TextView tvUfsHealth;
    private Button btnFstrim;
    private TextView tvFstrimOut;
    private Button btnUfsWriters;
    private TextView tvUfsWriters;
    private TextView tvExecToken;

    // Views - Tab 7 Usage
    private ScrollView layoutUsageTab;
    private TextView tvUsageSummary;
    private Button btnUsageSort;
    private Button btnUsageDay;
    private LinearLayout usageListContainer;

    // State & Async
    private int currentTab = 0; // 0=Battery, 1=Hardware, 2=Standby
    private volatile boolean isBatteryLoopRunning = false;
    private volatile boolean isHardwareLoopRunning = false;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private List<AppOpsController.AppItem> allAppsList = new ArrayList<>();
    private List<AppOpsController.AppItem> filteredAppsList = new ArrayList<>();
    private List<AppOpsController.AppItem> whitelistAppsList = new ArrayList<>();
    private UsageAdapter usageAdapter;
    private volatile boolean usageSortByBattery = true;
    // Same list instance is handed to usageAdapter; refresh clears+refills it
    // so the adapter (and notifyDataSetChanged) stay valid.
    private final List<UsageAdapter.UsageRow> usageRows = new ArrayList<>();
    // Whole-cycle "Computed drain" (mAh) from the last usage refresh; the
    // drill-down card shows each app's share of it. 0.0 = unknown.
    private volatile double usageCycleTotalMah = 0.0;

    // --- usage tab refresh state (F20 2026-11-14, day window v1.7.5) --------
    // The START FRESH COUNT baseline system was removed with the 2-event
    // walk (ponytail audit F20, ruling 2026-11-14). v1.7.5 (user request
    // 2026-11-14): the tab follows the CALENDAR DAY like usageDirect
    // (pill toggle Today/Yesterday); battery columns stay charge-cycle-
    // scoped (batterystats has no per-day split) and are labelled as such.
    // last* below are main-thread only, like usageRows.
    private boolean lastUsageOk = false;
    private String lastCycleLabel = "";
    private long lastTotalScreenMs = 0;
    /** 0 = today [00:00 -> now], 1 = yesterday [00:00 -> 24:00]. */
    private int usageDayMode = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        AppContextHolder.init(this);

        initViews();
        setupTabs();
        setupBatteryTab();
        setupHardwareTab();
        setupStandbyTab();
        setupInsightsTab();
        setupPowerTab();
        setupMaintainTab();
        setupUsageTab();

        checkRootAndInit();

        // Passive drift guard: schedule the 12h inexact census + run one now
        DriftGuard.schedule(this);
        executor.execute(() -> DriftGuard.runDriftCheck(this));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (currentTab == 0) {
            startBatteryTelemetryLoop();
        } else if (currentTab == 1) {
            startHardwareTelemetryLoop();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Zero-Battery Guarantee: Immediately halt all hardware & battery polling loops
        isBatteryLoopRunning = false;
        isHardwareLoopRunning = false;
    }

    private void initViews() {
        tvRootStatus = findViewById(R.id.tv_root_status);

        layoutBatteryTab = findViewById(R.id.layout_battery_tab);
        layoutHardwareTab = findViewById(R.id.layout_hardware_tab);
        layoutStandbyTab = findViewById(R.id.layout_standby_tab);

        // Tab 1
        tvCurrentNow = findViewById(R.id.tv_current_now);
        tvVoltageNow = findViewById(R.id.tv_voltage_now);
        tvPowerNow = findViewById(R.id.tv_power_now);
        tvActiveDrainRate = findViewById(R.id.tv_active_drain_rate);
        tvIdleDrainRate = findViewById(R.id.tv_idle_drain_rate);
        tvSotTime = findViewById(R.id.tv_sot_time);
        tvScreenOffTime = findViewById(R.id.tv_screen_off_time);
        tvDeepSleepRatio = findViewById(R.id.tv_deep_sleep_ratio);
        tvScreenOffAwake = findViewById(R.id.tv_screen_off_awake);
        tvTemperature = findViewById(R.id.tv_temperature);
        tvBatteryLevel = findViewById(R.id.tv_battery_level);
        tvChargeCapacity = findViewById(R.id.tv_charge_capacity);
        tvCycleCount = findViewById(R.id.tv_cycle_count);
        btnResetStats = findViewById(R.id.btn_reset_stats);
        btnForceDoze = findViewById(R.id.btn_force_doze);

        // Tab 2
        tvFreqLittle = findViewById(R.id.tv_freq_little);
        pbFreqLittle = findViewById(R.id.pb_freq_little);
        tvFreqBig = findViewById(R.id.tv_freq_big);
        pbFreqBig = findViewById(R.id.pb_freq_big);
        tvFreqPrime = findViewById(R.id.tv_freq_prime);
        pbFreqPrime = findViewById(R.id.pb_freq_prime);
        tvCpuGovernor = findViewById(R.id.tv_cpu_governor);
        tvCpuUclamp = findViewById(R.id.tv_cpu_uclamp);
        tvDisplayRefresh = findViewById(R.id.tv_display_refresh);
        tvThermalState = findViewById(R.id.tv_thermal_state);
        tvVowifiSsid = findViewById(R.id.tv_vowifi_ssid);
        tvVowifiBadge = findViewById(R.id.tv_vowifi_badge);
        tvVowifiDesc = findViewById(R.id.tv_vowifi_desc);
        btnToggleVowifi = findViewById(R.id.btn_toggle_vowifi);
        btnRefresh60 = findViewById(R.id.btn_refresh_60);
        btnRefreshDynamic = findViewById(R.id.btn_refresh_dynamic);
        tvRefreshStatus = findViewById(R.id.tv_refresh_status);

        // Tab 3
        btnApplyStandby = findViewById(R.id.btn_apply_standby);
        btnAddWhitelist = findViewById(R.id.btn_add_whitelist);
        lvWhitelist = findViewById(R.id.lv_whitelist);
        etSearch = findViewById(R.id.et_search);
        lvApps = findViewById(R.id.lv_apps);

        // Tab 4
        layoutInsightsTab = findViewById(R.id.layout_insights_tab);
        tvEnforceState = findViewById(R.id.tv_enforce_state);
        btnHardenNow = findViewById(R.id.btn_harden_now);
        btnRefreshInsights = findViewById(R.id.btn_refresh_insights);
        swNetpolicy = findViewById(R.id.sw_netpolicy);
        tvLockState = findViewById(R.id.tv_lock_state);
        btnSyncLocks = findViewById(R.id.btn_sync_locks);
        btnWifiMetered = findViewById(R.id.btn_wifi_metered);
        btnEditKilllist = findViewById(R.id.btn_edit_killlist);
        tvDrainers = findViewById(R.id.tv_drainers);
        tvDataHogs = findViewById(R.id.tv_data_hogs);

        // Tab 5
        layoutPowerTab = findViewById(R.id.layout_power_tab);
        btnMsgBoost = findViewById(R.id.btn_msg_boost);
        btnNightDoze = findViewById(R.id.btn_night_doze);
        btnDailySaver = findViewById(R.id.btn_daily_saver);
        tvDozeState = findViewById(R.id.tv_doze_state);
        swWifiScan = findViewById(R.id.sw_wifi_scan);
        swCastBlock = findViewById(R.id.sw_cast_block);
        swBody = findViewById(R.id.sw_body);
        swLocation = findViewById(R.id.sw_location);
        swNfc = findViewById(R.id.sw_nfc);
        swBt = findViewById(R.id.sw_bt);
        swData = findViewById(R.id.sw_data);
        tvSwitchState = findViewById(R.id.tv_switch_state);
        btnProbe = findViewById(R.id.btn_probe);
        tvProbeOut = findViewById(R.id.tv_probe_out);

        // Maintain tab
        layoutMaintainTab = findViewById(R.id.layout_maintain_tab);
        btnStaleScan = findViewById(R.id.btn_stale_scan);
        tvStaleCensus = findViewById(R.id.tv_stale_census);
        btnStaleClean = findViewById(R.id.btn_stale_clean);
        tvStaleResult = findViewById(R.id.tv_stale_result);
        btnCacheCensus = findViewById(R.id.btn_cache_census);
        tvCacheCensus = findViewById(R.id.tv_cache_census);
        btnCacheTrim = findViewById(R.id.btn_cache_trim);
        tvCacheResult = findViewById(R.id.tv_cache_result);
        btnUninstallRun = findViewById(R.id.btn_uninstall_run);
        tvUninstallOut = findViewById(R.id.tv_uninstall_out);
        tvJailState = findViewById(R.id.tv_jail_state);
        btnJailApply = findViewById(R.id.btn_jail_apply);
        btnJailFlush = findViewById(R.id.btn_jail_flush);
        btnJailRemove = findViewById(R.id.btn_jail_remove);
        tvUfsHealth = findViewById(R.id.tv_ufs_health);
        btnFstrim = findViewById(R.id.btn_fstrim);
        tvFstrimOut = findViewById(R.id.tv_fstrim_out);
        btnUfsWriters = findViewById(R.id.btn_ufs_writers);
        tvUfsWriters = findViewById(R.id.tv_ufs_writers);
        tvExecToken = findViewById(R.id.tv_exec_token);
        // F2: the EXEC_ROOT shared secret - the only way to use the exported
        // debug receiver's free-form cmd path (fixed triggers need no token).
        tvExecToken.setText("token: " + RootCommandReceiver.getOrCreateToken(this));

        // Usage tab
        layoutUsageTab = findViewById(R.id.layout_usage_tab);
        tvUsageSummary = findViewById(R.id.tv_usage_summary);
        btnUsageSort = findViewById(R.id.btn_usage_sort);
        btnUsageDay = findViewById(R.id.btn_usage_day);
        usageListContainer = findViewById(R.id.usage_list_container);
    }

    private void checkRootAndInit() {
        executor.execute(() -> {
            boolean hasRoot = RootShell.isRootAvailable();
            mainHandler.post(() -> {
                if (hasRoot) {
                    tvRootStatus.setText("ROOT: ACTIVE");
                    tvRootStatus.setBackgroundResource(R.drawable.pill_root_ok);
                    tvRootStatus.setTextColor(getColor(R.color.pill_green_text));
                } else {
                    tvRootStatus.setText("ROOT: RESTRICTED");
                    tvRootStatus.setBackgroundResource(R.drawable.badge_restricted);
                    tvRootStatus.setTextColor(getColor(R.color.pill_red_text));
                }
            });
        });
    }

    private void setupTabs() {
        buildBottomNav();
        switchTab(0);
    }

    private void buildBottomNav() {
        navBar = findViewById(R.id.nav_bar);
        int[] icons = {R.drawable.ic_nav_battery, R.drawable.ic_nav_hw, R.drawable.ic_nav_standby,
                R.drawable.ic_nav_insights, R.drawable.ic_nav_power, R.drawable.ic_nav_maintain,
                R.drawable.ic_nav_usage};
        TypedValue ripple = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
        for (int i = 0; i < 7; i++) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(android.view.Gravity.CENTER);
            item.setTag(i);
            item.setBackgroundResource(ripple.resourceId);
            item.setOnClickListener(v -> switchTab((int) v.getTag()));

            // Icon container — carries the selected-pill background
            FrameLayout iconHolder = new FrameLayout(this);
            iconHolder.setPadding(dpToPx(14), dpToPx(4), dpToPx(14), dpToPx(4));
            ImageView icon = new ImageView(this);
            icon.setLayoutParams(new FrameLayout.LayoutParams(dpToPx(24), dpToPx(24)));
            icon.setImageResource(icons[i]);
            iconHolder.addView(icon);

            item.addView(iconHolder);
            navBar.addView(item, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            navItems[i] = item;
        }
        selectNavItem(0);
    }

    private void selectNavItem(int index) {
        for (int i = 0; i < navItems.length; i++) {
            LinearLayout item = navItems[i];
            if (item == null) continue;
            FrameLayout iconHolder = (FrameLayout) item.getChildAt(0);
            ImageView icon = (ImageView) iconHolder.getChildAt(0);
            if (i == index) {
                icon.setColorFilter(getColor(R.color.accent_green));
                iconHolder.setBackgroundResource(R.drawable.nav_item_bg);
            } else {
                icon.setColorFilter(getColor(R.color.text_muted));
                iconHolder.setBackgroundResource(0);
            }
        }
    }

    private void switchTab(int tab) {
        currentTab = tab;

        // Update Bottom Nav Visuals
        selectNavItem(tab);

        layoutBatteryTab.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        layoutHardwareTab.setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        layoutStandbyTab.setVisibility(tab == 2 ? View.VISIBLE : View.GONE);
        layoutInsightsTab.setVisibility(tab == 3 ? View.VISIBLE : View.GONE);
        layoutPowerTab.setVisibility(tab == 4 ? View.VISIBLE : View.GONE);
        layoutMaintainTab.setVisibility(tab == 5 ? View.VISIBLE : View.GONE);
        layoutUsageTab.setVisibility(tab == 6 ? View.VISIBLE : View.GONE);

        // Manage Telemetry Loops for Zero Drain
        if (tab == 0) {
            isHardwareLoopRunning = false;
            startBatteryTelemetryLoop();
        } else if (tab == 1) {
            isBatteryLoopRunning = false;
            startHardwareTelemetryLoop();
            refreshVoWifiStatus();
        } else if (tab == 2) {
            isBatteryLoopRunning = false;
            isHardwareLoopRunning = false;
            refreshStandbyView();
        } else if (tab == 3) {
            isBatteryLoopRunning = false;
            isHardwareLoopRunning = false;
            refreshInsightsView();
        } else if (tab == 4) {
            isBatteryLoopRunning = false;
            isHardwareLoopRunning = false;
            refreshPowerTab();
        } else if (tab == 5) {
            isBatteryLoopRunning = false;
            isHardwareLoopRunning = false;
            refreshMaintainTab();
        } else if (tab == 6) {
            isBatteryLoopRunning = false;
            isHardwareLoopRunning = false;
            refreshUsageTab();
        }
    }

    // =========================================================================
    // TAB 1: BATTERY
    // =========================================================================
    private void setupBatteryTab() {
        btnResetStats.setOnClickListener(v -> {
            showAmoledConfirmDialog(
                "RESET BATTERY METRICS",
                "• Executes a complete reset of Android batterystats counters.\n• Clears historical SOT and drain baselines.\n• Use immediately after unplugging to benchmark a new cycle from 0.",
                "RESET NOW",
                () -> {
                    Toast.makeText(MainActivity.this, "Resetting battery stats...", Toast.LENGTH_SHORT).show();
                    BatteryTelemetry.BatterySnapshot zeroSnap = new BatteryTelemetry.BatterySnapshot();
                    updateBatteryUI(zeroSnap);

                    executor.execute(() -> {
                        BatteryTelemetry.resetBatteryStats();
                        final BatteryTelemetry.BatterySnapshot snap = BatteryTelemetry.capture();
                        mainHandler.post(() -> {
                            updateBatteryUI(snap);
                            Toast.makeText(MainActivity.this, "Battery stats reset successfully!", Toast.LENGTH_SHORT).show();
                        });
                    });
                }
            );
        });

        btnForceDoze.setOnClickListener(v -> {
            showAmoledConfirmDialog(
                "FORCE INSTANT DEEP DOZE",
                "• Bypasses standard inactivity delays and immediately places the device into Deep Sleep.\n• Background network and wakelocks will be suspended until the next screen wake.\n• Best used right before putting device in pocket or going to sleep.",
                "FORCE DOZE",
                () -> {
                    executor.execute(() -> {
                        AppOpsController.forceDeepDoze();
                        mainHandler.post(() -> {
                            Toast.makeText(MainActivity.this, "Deep Doze state forced successfully!", Toast.LENGTH_SHORT).show();
                        });
                    });
                }
            );
        });
    }

    private void startBatteryTelemetryLoop() {
        if (isBatteryLoopRunning) return;
        isBatteryLoopRunning = true;

        executor.execute(() -> {
            // F6 (2026-11-13): sysfs fast path every 1.5 s; the ~273 ms
            // dumpsys batterystats pull only every 12 s (within the audited
            // 10-15 s cadence), carrying over values between pulls.
            long lastBsPull = 0L;
            BatteryTelemetry.BatterySnapshot prev = null;
            while (isBatteryLoopRunning) {
                boolean bsDue = System.currentTimeMillis() - lastBsPull >= 12_000L;
                final BatteryTelemetry.BatterySnapshot snap =
                        BatteryTelemetry.capture(prev, bsDue);
                if (bsDue) lastBsPull = System.currentTimeMillis();
                prev = snap;
                mainHandler.post(() -> updateBatteryUI(snap));

                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    break;
                }
            }
        });
    }

    private void updateBatteryUI(BatteryTelemetry.BatterySnapshot snap) {
        if (snap == null) return;

        // Current Flow
        String curText;
        if (snap.isCharging()) {
            curText = "+" + snap.currentMa + " mA (Charging)";
            tvCurrentNow.setTextColor(getColor(R.color.pill_green_text));
        } else if (snap.currentMa < 0) {
            curText = snap.currentMa + " mA (Discharging)";
            tvCurrentNow.setTextColor(snap.currentMa < -600 ? getColor(R.color.accent_red) : getColor(R.color.text_white));
        } else {
            curText = "0 mA (Full / Idle)";
            tvCurrentNow.setTextColor(getColor(R.color.text_white));
        }
        tvCurrentNow.setText(curText);

        // Voltage & Power
        tvVoltageNow.setText(String.format(Locale.US, "Voltage: %d mV", snap.voltageMv));
        tvPowerNow.setText(String.format(Locale.US, "Power: %.1f mW", snap.powerMw));

        // Drain Rates
        tvActiveDrainRate.setText(snap.activeDrainRate);
        tvIdleDrainRate.setText(snap.idleDrainRate);

        // Durations
        tvSotTime.setText(snap.sotTime);
        tvScreenOffTime.setText(snap.screenOffTime);
        tvDeepSleepRatio.setText(snap.deepSleepRatio);
        tvScreenOffAwake.setText(snap.screenOffAwake);

        // Temperature & Level
        tvTemperature.setText(String.format(Locale.US, "%.1f °C", snap.tempC));
        tvBatteryLevel.setText(snap.levelPercent + " %");

        // Health & Cycles
        tvChargeCapacity.setText(String.format(Locale.US, "Charge: %d / %d mAh", snap.chargeMah, snap.fullMah));
        tvCycleCount.setText(String.format(Locale.US, "Battery Cycle Count: %d", snap.cycleCount));
    }

    // =========================================================================
    // TAB 2: HARDWARE (CPU Clusters & Energy Tunables)
    // =========================================================================
    private void setupHardwareTab() {
        // Static values initial
        tvCpuGovernor.setText("CPU Governor: sugov_ext (Active)");
        tvCpuUclamp.setText("Background Clamp: uclamp.max = 25.0%");
        tvDisplayRefresh.setText("Display Refresh: Dynamic (60Hz - 120Hz)");

        setupRefreshCard();
        btnToggleVowifi.setOnClickListener(v -> {
            executor.execute(() -> {
                VoWifiController.Status st = VoWifiController.getStatus(this);
                final boolean targetForce = !st.isForced;
                mainHandler.post(() -> {
                    showAmoledConfirmDialog(
                        targetForce ? "Lock VoWiFi (Wi-Fi Preferred)" : "Restore Cellular Preferred",
                        targetForce 
                            ? "This will lock Airtel & Jio to Wi-Fi Preferred (Mode 2) on " + st.ssid + ".\n\nEliminates roaming fallback loopholes and prevents mid-call handover drops."
                            : "This will restore VoWiFi to Normal (Cellular Preferred / Mode 1).\n\nCellular handover will function normally.",
                        targetForce ? "LOCK VoWIFI" : "RESTORE CELLULAR",
                        () -> {
                            executor.execute(() -> {
                                boolean ok = VoWifiController.toggleVoWifi(targetForce);
                                VoWifiController.Status updated = VoWifiController.getStatus(this);
                                mainHandler.post(() -> {
                                    updateVoWifiUI(updated);
                                    Toast.makeText(this, ok ? "VoWiFi Mode Updated" : "Failed to update VoWiFi", Toast.LENGTH_SHORT).show();
                                });
                            });
                        }
                    );
                });
            });
        });
        refreshVoWifiStatus();
    }

    // ==================== Refresh Rate Control (Phase 0 ground truth) ====================
    // Key maps captured from the HyperOS Display UI on-device (docs/PHASE0_GROUND_TRUTH.md).
    // is_smart_fps is the master switch: without it MIUI's refresh policy overrides
    // the other keys. "Default" = adaptive ceiling 120, never a forced flat 120.

    private static final String REFRESH_SCRIPT =
            "/data/adb/modules/poco_x7pro_optimizer/scripts/04-display-refresh.sh";

    private void setupRefreshCard() {
        btnRefresh60.setOnClickListener(v ->
                showAmoledConfirmDialog(
                        "Switch to 60Hz Power Saver",
                        "Writes the exact HyperOS 60Hz key map (user_refresh_rate=60, is_smart_fps=0, peak=60).\n\nMax SOT. Re-applied automatically at every boot via the saved profile.",
                        "APPLY 60Hz",
                        () -> applyRefreshMode(true)));
        btnRefreshDynamic.setOnClickListener(v ->
                showAmoledConfirmDialog(
                        "Switch to HyperOS Default (Dynamic)",
                        "Writes the exact HyperOS Default key map (user_refresh_rate=120, is_smart_fps=1, peak=120).\n\nAdaptive 60Hz<->120Hz like the HyperOS UI Default option - never a forced flat 120Hz.",
                        "APPLY DEFAULT",
                        () -> applyRefreshMode(false)));
        refreshRefreshCard();
    }

    private void applyRefreshMode(final boolean to60) {
        executor.execute(() -> {
            // Preferred path: the verified module script (readback gate + boot profile sync).
            // Fallback: raw settings writes with the same ground-truth key maps.
            String cmd;
            if (RootShell.run("[ -f " + REFRESH_SCRIPT + " ]").isSuccess()) {
                cmd = "sh " + REFRESH_SCRIPT + (to60 ? " --set-60" : " --set-dynamic");
            } else {
                cmd = "settings put secure user_refresh_rate " + (to60 ? "60" : "120")
                        + " && settings put secure miui_refresh_rate " + (to60 ? "60" : "120")
                        + " && settings put system is_smart_fps " + (to60 ? "0" : "1")
                        + " && settings put system peak_refresh_rate " + (to60 ? "60" : "120")
                        + " && settings put system min_refresh_rate 60.0"
                        + " && settings put secure thermal_limit_refresh_rate 0"
                        + " && echo '" + (to60 ? "60" : "dynamic") + "' > /data/local/tmp/poco_refresh_mode.cfg";
            }
            final boolean ok = RootShell.run(cmd).isSuccess();
            mainHandler.post(() -> {
                Toast.makeText(this, ok ? (to60 ? "60Hz Power Saver applied" : "Dynamic Default applied")
                                       : "Failed to apply refresh mode", Toast.LENGTH_SHORT).show();
                refreshRefreshCard();
            });
        });
    }

    private void refreshRefreshCard() {
        executor.execute(() -> {
            String smart = RootShell.run("settings get system is_smart_fps").stdout.trim();
            String urr = RootShell.run("settings get secure user_refresh_rate").stdout.trim();
            String panel = RootShell.run("dumpsys display 2>/dev/null | grep -m1 'mActiveRenderFrameRate' | tr -d ' \\r'")
                    .stdout.replace("mActiveRenderFrameRate=", "").trim();
            String mode;
            if ("0".equals(smart) && "60".equals(urr)) {
                mode = "60Hz Power Saver";
            } else if ("1".equals(smart) && "120".equals(urr)) {
                mode = "Dynamic 60Hz-120Hz (Default)";
            } else {
                mode = "Custom (smart=" + smart + ", urr=" + urr + ")";
            }
            String status = mode + "  |  Panel: " + (panel.isEmpty() ? "--" : panel + "Hz");
            final String fStatus = status;
            final String fMode = mode;
            mainHandler.post(() -> {
                tvRefreshStatus.setText(fStatus);
                tvDisplayRefresh.setText("Display Refresh: " + fMode);
            });
        });
    }

    private void updateVoWifiUI(VoWifiController.Status status) {
        if (status == null) return;
        tvVowifiSsid.setText("Network: " + status.ssid);
        if (status.isForced) {
            tvVowifiBadge.setText("LOCKED (WIFI-PREF)");
            tvVowifiBadge.setBackgroundResource(R.drawable.badge_active);
            tvVowifiBadge.setTextColor(getColor(R.color.badge_active_text));
            tvVowifiDesc.setText("Airtel & Jio locked to Wi-Fi Calling on " + status.ssid + ". Roaming & cellular fallbacks eliminated.");
            btnToggleVowifi.setText("RESTORE CELLULAR PREFERRED");
        } else {
            tvVowifiBadge.setText("CELLULAR-PREF");
            tvVowifiBadge.setBackgroundResource(R.drawable.badge_neutral);
            tvVowifiBadge.setTextColor(getColor(R.color.badge_neutral_text));
            tvVowifiDesc.setText("Cellular Preferred. Handover to cellular active.");
            btnToggleVowifi.setText("LOCK VoWIFI (WIFI-PREFERRED)");
        }
    }

    private void refreshVoWifiStatus() {
        executor.execute(() -> {
            VoWifiController.Status status = VoWifiController.getStatus(this);
            mainHandler.post(() -> updateVoWifiUI(status));
        });
    }

    private void startHardwareTelemetryLoop() {
        if (isHardwareLoopRunning) return;
        isHardwareLoopRunning = true;

        executor.execute(() -> {
            while (isHardwareLoopRunning) {
                final HardwareTelemetry.HardwareSnapshot snap = HardwareTelemetry.capture();
                mainHandler.post(() -> updateHardwareUI(snap));

                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    break;
                }
            }
        });
    }

    private void updateHardwareUI(HardwareTelemetry.HardwareSnapshot snap) {
        if (snap == null) return;

        // Little Cluster (Cores 0-3)
        tvFreqLittle.setText(snap.freqLittleMhz + " MHz");
        pbFreqLittle.setProgress(snap.freqLittleMhz);

        // Big Cluster (Cores 4-6)
        tvFreqBig.setText(snap.freqBigMhz + " MHz");
        pbFreqBig.setProgress(snap.freqBigMhz);

        // Prime Cluster (Core 7)
        tvFreqPrime.setText(snap.freqPrimeMhz + " MHz");
        pbFreqPrime.setProgress(snap.freqPrimeMhz);

        // Governor & Clamp
        tvCpuGovernor.setText("CPU Governor: " + snap.governor);
        tvCpuUclamp.setText("Background Clamp: uclamp.max = " + snap.uclampMax);
    }

    // =========================================================================
    // TAB 3: STANDBY & BUCKET INSPECTOR
    // =========================================================================
    private void setupStandbyTab() {
        whitelistAdapter = new WhitelistAdapter();
        lvWhitelist.setAdapter(whitelistAdapter);

        appAdapter = new AppAdapter();
        lvApps.setAdapter(appAdapter);

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterApps(s.toString());
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });

        btnApplyStandby.setOnClickListener(v -> {
            showAmoledConfirmDialog(
                "APPLY STANDBY OPTIMIZATION",
                "• Restricts background wake locks for all non-whitelisted apps.\n• Enforces Android Standby Bucket 45 (Restricted).\n• Whitelisted apps (Banking, WhatsApp, Notes, ViMusic, Authenticator) remain completely exempt.\n• Syncs directly to KernelSU module boot script.",
                "APPLY STANDBY",
                () -> {
                    Toast.makeText(MainActivity.this, "Applying Universal Standby...", Toast.LENGTH_SHORT).show();
                    executor.execute(() -> {
                        AppOpsController.applyFullStandbyProfile(MainActivity.this);
                        mainHandler.post(() -> {
                            refreshStandbyView();
                            Toast.makeText(MainActivity.this, "Standby & Bucket Restricted Applied!", Toast.LENGTH_LONG).show();
                        });
                    });
                }
            );
        });

        btnAddWhitelist.setOnClickListener(v -> showAddWhitelistDialog());
    }

    private void refreshStandbyView() {
        executor.execute(() -> {
            final List<AppOpsController.AppItem> wl = AppOpsController.loadWhitelistApps(MainActivity.this);
            final List<AppOpsController.AppItem> apps = AppOpsController.loadInstalledApps(MainActivity.this);
            mainHandler.post(() -> {
                whitelistAppsList = wl;
                whitelistAdapter.notifyDataSetChanged();

                allAppsList = apps;
                filterApps(etSearch.getText().toString());
            });
        });
    }

    private void filterApps(String query) {
        filteredAppsList.clear();
        if (query == null || query.trim().isEmpty()) {
            filteredAppsList.addAll(allAppsList);
        } else {
            String q = query.toLowerCase().trim();
            for (AppOpsController.AppItem item : allAppsList) {
                if (item.appName.toLowerCase().contains(q) || item.packageName.toLowerCase().contains(q)) {
                    filteredAppsList.add(item);
                }
            }
        }
        appAdapter.notifyDataSetChanged();
    }

    // =========================================================================
    // TAB 4: INSIGHTS & ENFORCEMENT
    // =========================================================================
    private void setupInsightsTab() {
        btnRefreshInsights.setOnClickListener(v -> refreshInsightsView());

        btnHardenNow.setOnClickListener(v ->
            showAmoledConfirmDialog(
                "HARDEN APPOPS ENFORCEMENT",
                "• Re-applies the 4 AppOps ignores + RESTRICTED bucket to every non-whitelisted app.\n• Re-neutralizes GMS sensor loops.\n• Syncs the whitelist to the KernelSU module file.\n\nWhitelisted apps are never touched.",
                "HARDEN NOW",
                () -> {
                    Toast.makeText(MainActivity.this, "Hardening enforcement...", Toast.LENGTH_SHORT).show();
                    executor.execute(() -> {
                        AppOpsController.applyFullStandbyProfile(MainActivity.this);
                        mainHandler.post(() -> {
                            Toast.makeText(MainActivity.this, "Enforcement re-asserted!", Toast.LENGTH_LONG).show();
                            refreshInsightsView();
                        });
                    });
                }
            ));

        swNetpolicy.setOnCheckedChangeListener(null);
        swNetpolicy.setChecked(false);
        swNetpolicyListener = (buttonView, isChecked) -> {
            if (isChecked) {
                showAmoledConfirmDialog(
                    "ENABLE CELLULAR BACKGROUND DATA LOCK",
                    "• Enables Android Data Saver (netpolicy restrict-background).\n• Background data is cut on METERED networks (mobile data) for every non-whitelisted app.\n• Foreground use and FCM push notifications are unaffected.\n• WiFi is NOT covered (unmetered) unless you mark it metered manually.\n\nYou can turn this off any time.",
                    "ENABLE LOCK",
                    () -> {
                        executor.execute(() -> {
                            InsightsController.setNetpolicyLock(MainActivity.this, true);
                            mainHandler.post(() -> {
                                Toast.makeText(MainActivity.this, "Cellular background data lock ON", Toast.LENGTH_SHORT).show();
                                refreshInsightsView();
                            });
                        });
                    }
                );
            } else {
                executor.execute(() -> {
                    InsightsController.setNetpolicyLock(MainActivity.this, false);
                    mainHandler.post(() -> {
                        Toast.makeText(MainActivity.this, "Background data lock OFF", Toast.LENGTH_SHORT).show();
                        refreshInsightsView();
                    });
                });
            }
        };
        swNetpolicy.setOnCheckedChangeListener(swNetpolicyListener);

        btnSyncLocks.setOnClickListener(v ->
            showAmoledConfirmDialog(
                "SYNC WHITELIST & KILL-LIST",
                "• Pushes current whitelist UIDs into the netpolicy exemption list.\n• Re-applies kill-list jail rules (RAM-only, gone on reboot).\n• Runs the module's opt-in scripts.",
                "SYNC NOW",
                () -> executor.execute(() -> {
                    AppOpsController.syncModuleFiles(MainActivity.this);
                    InsightsController.setNetpolicyLock(MainActivity.this,
                            RootShell.run("[ -f " + InsightsController.FLAG_NETPOLICY + " ]").isSuccess());
                    InsightsController.reapplyModuleScripts();
                    mainHandler.post(() -> {
                        Toast.makeText(MainActivity.this, "Lists synced & rules re-applied", Toast.LENGTH_SHORT).show();
                        refreshInsightsView();
                    });
                })));

        btnWifiMetered.setOnClickListener(v ->
            showAmoledConfirmDialog(
                "MARK WIFI AS METERED (GUIDED)",
                "Data Saver only restricts METERED networks. To extend the background data lock to WiFi:\n\n1. Open WiFi settings (button below).\n2. Tap your network's gear icon.\n3. Set 'Metered' to ON.\n\nThis is done in the HyperOS UI because the CLI needs your WiFi password. Reversible any time.",
                "OPEN WIFI SETTINGS",
                () -> InsightsController.openWifiSettings(MainActivity.this)));

        btnEditKilllist.setOnClickListener(v -> showKillListDialog());
    }

    private void refreshInsightsView() {
        tvEnforceState.setText("Scanning (5-15s, single root session)...");
        executor.execute(() -> {
            Set<String> whitelist = AppOpsController.getActiveWhitelist(this);
            InsightsController.EnforcementState st = InsightsController.loadState(this);
            final List<InsightsController.DrainEntry> drains = InsightsController.loadTopDrainers(this, whitelist);

            StringBuilder sbState = new StringBuilder();
            sbState.append("Whitelist: ").append(st.whitelistCount).append(" apps\n");
            sbState.append("Drifted apps: ");
            if (st.drifted.isEmpty()) {
                sbState.append("0 (all enforced)");
            } else {
                sbState.append(st.drifted.size()).append("  ->  ");
                int shown = 0;
                for (InsightsController.DriftEntry d : st.drifted) {
                    if (shown++ >= 6) { sbState.append("..."); break; }
                    sbState.append(d.appName).append(" (").append(d.mode).append(") ");
                }
            }
            sbState.append("\nData Saver lock: ").append(st.netpolicyActive ? "ON" : "OFF")
                   .append(" (opt-in flag: ").append(st.netpolicyFlag ? "set" : "unset").append(")\n");
            sbState.append("Network jail rules: ").append(st.jailRules)
                   .append("  |  Kill-list entries: ").append(st.killListEntries).append("\n");
            long last = getSharedPreferences(DriftGuard.PREF, MODE_PRIVATE)
                    .getLong(DriftGuard.KEY_LAST_TIME, 0);
            if (last > 0) {
                sbState.append("Last drift census: ").append(
                        android.text.format.DateUtils.getRelativeTimeSpanString(last));
            }
            final String stateText = sbState.toString();

            StringBuilder sbDrain = new StringBuilder();
            int shown = 0;
            for (InsightsController.DrainEntry e : drains) {
                if (e.totalMah < 3.0) continue;
                if (shown++ >= 12) break;
                sbDrain.append(String.format(Locale.US, "%-4.0fmAh %-22s bgCPU:%-5.1f WL:%-4.1f %s%n",
                        e.totalMah, trim(e.appName, 22), e.bgCpuMah, e.wakelockMah,
                        e.whitelisted ? "[WL]" : ""));
            }
            if (shown == 0) sbDrain.append("No significant drain entries yet.");
            final String drainText = sbDrain.toString();

            StringBuilder sbHogs = new StringBuilder();
            int hogs = 0;
            for (InsightsController.DrainEntry e : drains) {
                if (e.bgCpuMah < 1.0 && e.netRxMb + e.netTxMb < 5.0 && e.radioMah < 0.5) continue;
                if (hogs++ >= 12) break;
                sbHogs.append(String.format(Locale.US, "%-22s bgData:%5.0fMB  wifiBG:%4.1f  radio:%4.1f %s%n",
                        trim(e.appName, 22), e.netRxMb + e.netTxMb, e.wifiBgMah, e.radioMah,
                        e.whitelisted ? "[WL]" : ""));
            }
            if (hogs == 0) sbHogs.append("No significant background data usage.");
            final String hogText = sbHogs.toString();

            mainHandler.post(() -> {
                tvEnforceState.setText(stateText);
                tvDrainers.setText(drainText);
                tvDataHogs.setText(hogText);
                // Reflect actual system state on the toggle without re-triggering
                swNetpolicy.setOnCheckedChangeListener(null);
                swNetpolicy.setChecked(st.netpolicyActive);
                swNetpolicy.setOnCheckedChangeListener(swNetpolicyListener);
                tvLockState.setText(st.netpolicyActive
                        ? "Lock ON - cellular background data cut (WiFi not covered unless metered)"
                        : "Lock OFF - default safe state");
            });
        });
    }

    private android.widget.CompoundButton.OnCheckedChangeListener swNetpolicyListener;

    private String trim(String s, int len) {
        if (s == null) return "?";
        return s.length() <= len ? s : s.substring(0, len - 1) + "~";
    }

    private void showKillListDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundResource(R.drawable.card_background);
        layout.setPadding(40, 40, 40, 40);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("NETWORK KILL-LIST (STATIC JAIL)");
        tvTitle.setTextColor(getColor(R.color.text_white));
        tvTitle.setTextSize(13f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setPadding(0, 0, 0, 10);
        layout.addView(tvTitle);

        TextView tvWarn = new TextView(this);
        tvWarn.setText("One package per line. These apps lose ALL network access (WiFi + cellular) INCLUDING in the foreground, until reboot or removal. Whitelisted apps are refused automatically. Currently EMPTY by default - add nothing unless an app must never talk to the network.");
        tvWarn.setTextColor(getColor(R.color.text_muted));
        tvWarn.setTextSize(10f);
        tvWarn.setPadding(0, 0, 0, 14);
        layout.addView(tvWarn);

        EditText etList = new EditText(this);
        etList.setHint("com.example.bloat");
        etList.setTextColor(getColor(R.color.text_white));
        etList.setTextSize(11f);
        etList.setMinLines(3);
        layout.addView(etList);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(android.view.Gravity.END);
        Button btnCancel = new Button(this);
        btnCancel.setText("CANCEL");
        Button btnSave = new Button(this);
        btnSave.setText("APPLY JAIL LIST");
        btnCancel.setBackgroundResource(R.drawable.pill_button);
        btnSave.setBackgroundResource(R.drawable.pill_button);
        btnCancel.setTextColor(getColor(R.color.text_muted));
        btnSave.setTextColor(getColor(R.color.text_white));
        btnRow.addView(btnCancel); btnRow.addView(btnSave);
        layout.addView(btnRow);

        AlertDialog dialog = new AlertDialog.Builder(this).setView(layout).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        }

        executor.execute(() -> {
            final List<String> current = InsightsController.readKillList();
            mainHandler.post(() -> etList.setText(android.text.TextUtils.join("\n", current)));
        });

        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnSave.setOnClickListener(v -> {
            dialog.dismiss();
            String raw = etList.getText().toString();
            executor.execute(() -> {
                List<String> pkgs = new ArrayList<>();
                for (String p : raw.split("\n")) {
                    String t = p.trim();
                    if (!t.isEmpty()) pkgs.add(t);
                }
                InsightsController.writeKillList(this, pkgs);
                mainHandler.post(() -> {
                    Toast.makeText(this, "Kill-list applied (" + pkgs.size() + " entr" + (pkgs.size() == 1 ? "y" : "ies") + ")", Toast.LENGTH_SHORT).show();
                    refreshInsightsView();
                });
            });
        });
        dialog.show();
    }

    // =========================================================================
    // TAB 5: POWER / DRAIN SWITCHBOARD
    // =========================================================================
    private void setupPowerTab() {
        btnMsgBoost.setOnClickListener(v ->
            showAmoledConfirmDialog(
                "MESSAGING BOOST",
                "Un-idles WhatsApp, WA-Business and Google Messages so their push pipeline is warm during your consultation.\n\nWiFi scanning, doze and the data lock are NOT touched - the phone sleeping while you work is what saves battery.\n\nHarmless to leave on.",
                "BOOST",
                () -> executor.execute(() -> {
                    Switchboard.messagingBoost();
                    mainHandler.post(() -> Toast.makeText(MainActivity.this,
                            "Messaging apps warmed up", Toast.LENGTH_SHORT).show());
                })));

        btnNightDoze.setOnClickListener(v ->
            showAmoledConfirmDialog(
                "NIGHT DOZE (FORCE DEEP IDLE)",
                "Forces the device into deep idle RIGHT NOW - background execution and network stop.\n\nIt exits automatically the moment you wake the screen or plug in the charger - it cannot stick.\n\nBest pressed as the last thing before sleeping.",
                "SLEEP NOW",
                () -> executor.execute(() -> {
                    Switchboard.forceNightDoze();
                    mainHandler.post(() -> {
                        Toast.makeText(MainActivity.this, "Night Doze engaged", Toast.LENGTH_LONG).show();
                        refreshPowerTab();
                    });
                })));

        btnDailySaver.setOnClickListener(v ->
            showAmoledConfirmDialog(
                "DAILY SAVER RESET",
                "Returns everything to the battery-optimal default:\n• WiFi background scan OFF\n• AppOps enforcement re-applied\n• RESTRICTED buckets re-asserted\n\nLeaves Cast, Bluetooth and data as they are - use the switches for those.",
                "RESET",
                () -> executor.execute(() -> {
                    Switchboard.dailySaver(MainActivity.this);
                    mainHandler.post(() -> {
                        Toast.makeText(MainActivity.this, "Daily Saver applied", Toast.LENGTH_SHORT).show();
                        refreshPowerTab();
                    });
                })));

        swWifiScan.setOnCheckedChangeListener((b, on) -> executor.execute(() -> {
            Switchboard.setWifiScan(on);
            mainHandler.post(() -> refreshPowerTab());
        }));
        swCastBlock.setOnCheckedChangeListener((b, on) -> executor.execute(() -> {
            Switchboard.setCastBlocked(on);
            mainHandler.post(() -> refreshPowerTab());
        }));
        swBody.setOnCheckedChangeListener((b, on) -> executor.execute(() -> {
            Switchboard.setBodySensorsAllowed(on);
            mainHandler.post(() -> refreshPowerTab());
        }));
        swLocation.setOnCheckedChangeListener((b, on) -> executor.execute(() -> {
            Switchboard.setLocation(on);
            mainHandler.post(() -> refreshPowerTab());
        }));
        swNfc.setOnCheckedChangeListener((b, on) -> executor.execute(() -> {
            Switchboard.setNfc(on);
            mainHandler.post(() -> refreshPowerTab());
        }));
        swBt.setOnCheckedChangeListener((b, on) -> executor.execute(() -> {
            Switchboard.setBluetooth(on);
            mainHandler.post(() -> refreshPowerTab());
        }));
        swData.setOnCheckedChangeListener((b, on) -> executor.execute(() -> {
            Switchboard.setMobileData(on);
            mainHandler.post(() -> refreshPowerTab());
        }));

        btnProbe.setOnClickListener(v -> {
            tvProbeOut.setText("Poking (writes one GMS op)...");
            executor.execute(() -> {
                final String out = Switchboard.probeHyperOs();
                mainHandler.post(() -> tvProbeOut.setText(out));
            });
        });

        // First-open explainer popup
        android.content.SharedPreferences prefs = getSharedPreferences("power_tab_prefs", MODE_PRIVATE);
        if (!prefs.getBoolean("seen_guide", false)) {
            prefs.edit().putBoolean("seen_guide", true).apply();
            showAmoledConfirmDialog(
                "DRAIN SWITCHBOARD",
                "One place for every setting that can burn battery in the background.\n\n• Daily living: touch nothing.\n• Consultation: MESSAGING BOOST.\n• Sleeping: NIGHT DOZE.\n• Rare Cast use: flip the Cast switch back when done.\n\nEvery switch is instant, reversible and shows its live state.",
                "GOT IT",
                null);
        }
    }

    private void refreshPowerTab() {
        executor.execute(() -> {
            final boolean doze = Switchboard.isDozeEngaged();
            final boolean scan = Switchboard.isWifiScanOn();
            final boolean castBlocked = Switchboard.isCastBlocked();
            final boolean body = Switchboard.isBodySensorsAllowed();
            final boolean loc = Switchboard.isLocationOn();
            final boolean nfc = Switchboard.isNfcOn();
            final boolean bt = Switchboard.isBluetoothOn();
            final boolean data = Switchboard.isMobileDataOn();
            mainHandler.post(() -> {
                tvDozeState.setText("Doze state: " + (doze ? "ENGAGED (deep idle active)" : "not engaged"));
                setSwitchSilently(swWifiScan, scan);
                setSwitchSilently(swCastBlock, castBlocked);
                setSwitchSilently(swBody, body);
                setSwitchSilently(swLocation, loc);
                setSwitchSilently(swNfc, nfc);
                setSwitchSilently(swBt, bt);
                setSwitchSilently(swData, data);
                tvSwitchState.setText(castBlocked
                        ? "Cast discovery blocked at kernel level (NextDNS unaffected)"
                        : "Cast discovery allowed - block it again when done");
            });
        });
    }

    private void setSwitchSilently(Switch sw, boolean checked) {
        sw.setOnCheckedChangeListener(null);
        sw.setChecked(checked);
        if (sw == swWifiScan) sw.setOnCheckedChangeListener(swWifiScanListener);
        else if (sw == swCastBlock) sw.setOnCheckedChangeListener(swCastBlockListener);
        else if (sw == swBody) sw.setOnCheckedChangeListener(swBodyListener);
        else if (sw == swLocation) sw.setOnCheckedChangeListener(swLocationListener);
        else if (sw == swNfc) sw.setOnCheckedChangeListener(swNfcListener);
        else if (sw == swBt) sw.setOnCheckedChangeListener(swBtListener);
        else if (sw == swData) sw.setOnCheckedChangeListener(swDataListener);
    }

    // =========================================================================
    // TAB 6: MAINTAIN
    // =========================================================================
    private void setupMaintainTab() {
        btnStaleScan.setOnClickListener(v -> {
            tvStaleCensus.setText("Scanning (read-only)...");
            executor.execute(() -> {
                final String out = MaintainController.scanStaleText();
                mainHandler.post(() -> tvStaleCensus.setText(out));
            });
        });

        btnStaleClean.setOnClickListener(v ->
                showAmoledConfirmDialog(
                        "CLEAN STALE FILES",
                        "Deletes ONLY files older than 7 days inside the declared cache scopes "
                                + "(Play Store, MediaEditor, Brave, drug.doctor, Flipkart, Mihon, Instagram).\n\n"
                                + "FRESH cache is never touched - deleting it would force re-downloads and UFS wear.\n"
                                + "Affected apps are force-stopped first and stay closed until you reopen them.\n"
                                + "Theme/media apps are excluded entirely.",
                        "CLEAN STALE",
                        () -> executor.execute(() -> {
                            final String out = MaintainController.cleanStale();
                            mainHandler.post(() -> tvStaleResult.setText(out));
                        })));

        btnCacheCensus.setOnClickListener(v -> {
            tvCacheCensus.setText("Measuring (read-only)...");
            executor.execute(() -> {
                final String out = MaintainController.cacheCensus();
                mainHandler.post(() -> tvCacheCensus.setText(out));
            });
        });

        btnCacheTrim.setOnClickListener(v -> showCacheTrimDialog());

        btnUninstallRun.setOnClickListener(v -> showUninstallDialog());

        btnJailApply.setOnClickListener(v ->
                showAmoledConfirmDialog(
                        "APPLY IG ANALYTICS JAIL",
                        "Force-stops Instagram, deletes the disposable analytics journal on disk (1GB+ of "
                                + "UFS-churning FFLogger data), then mounts a 64MB RAM tmpfs over app_analytics.\n\n"
                                + "From now on analytics land in RAM and evaporate - the flash stops churning.\n"
                                + "Instagram reopens normally; it cannot tell the difference.\n"
                                + "A reboot removes the jail harmlessly; re-apply here (or re-root, where the module "
                                + "script re-applies it automatically).",
                        "JAIL IT",
                        () -> executor.execute(() -> {
                            final String out = MaintainController.applyIgJail();
                            mainHandler.post(() -> {
                                tvJailState.setText(out.trim());
                                Toast.makeText(MainActivity.this, "Jail applied", Toast.LENGTH_SHORT).show();
                            });
                        })));

        btnJailFlush.setOnClickListener(v ->
                showAmoledConfirmDialog(
                        "FLUSH JAILED DATA",
                        "Deletes the analytics data Instagram has written INTO RAM since the jail applied. "
                                + "Nothing on disk changes. Instagram keeps running.",
                        "FLUSH",
                        () -> executor.execute(() -> {
                            final String out = MaintainController.flushJail();
                            mainHandler.post(() -> tvJailState.setText(out.trim()));
                        })));

        btnJailRemove.setOnClickListener(v ->
                showAmoledConfirmDialog(
                        "REMOVE JAIL",
                        "Force-stops Instagram and unmounts the tmpfs - analytics writes return to disk "
                                + "(the old UFS churn resumes). Use only if something misbehaves.",
                        "REMOVE",
                        () -> executor.execute(() -> {
                            final String out = MaintainController.removeJail();
                            mainHandler.post(() -> tvJailState.setText(out.trim()));
                        })));

        btnFstrim.setOnClickListener(v ->
                showAmoledConfirmDialog(
                        "FSTRIM",
                        "Hands deleted/free blocks back to the flash controller - usually ~2 seconds, "
                                + "but can take a minute or two right after a big cleanup or with a long queued backlog.\n\n"
                                + "Use weekly at most or right after a big cleanup - the kernel already "
                                + "discards continuously in the background.",
                        "TRIM",
                        () -> executor.execute(() -> {
                            final String out = MaintainController.fstrimNow();
                            mainHandler.post(() -> tvFstrimOut.setText(out.trim()));
                        })));

        btnUfsWriters.setOnClickListener(v -> {
            tvUfsWriters.setText("Reading uid_io stats (read-only)...");
            executor.execute(() -> {
                final String out = MaintainController.topUfsWriters();
                mainHandler.post(() -> tvUfsWriters.setText(out));
            });
        });

        // First-open explainer
        android.content.SharedPreferences mprefs = getSharedPreferences("maintain_tab_prefs", MODE_PRIVATE);
        if (!mprefs.getBoolean("seen_guide", false)) {
            mprefs.edit().putBoolean("seen_guide", true).apply();
            showAmoledConfirmDialog(
                    "MAINTAIN TAB",
                    "Stale cleaning, cache caps, batch uninstall, analytics jails and UFS health - "
                            + "all root-powered, all dry-run first.\n\n"
                            + "Golden rule: stale is the target, fresh cache is sacred - deleting fresh cache "
                            + "causes re-write churn and UFS wear.",
                    "GOT IT",
                    null);
        }
    }

    private void refreshMaintainTab() {
        executor.execute(() -> {
            final boolean jailed = MaintainController.isJailMounted(MaintainController.IG_ANALYTICS_DIR);
            final String health = MaintainController.ufsHealth();
            mainHandler.post(() -> {
                tvJailState.setText(jailed
                        ? "IG analytics jail: ACTIVE (writes land in RAM)"
                        : "IG analytics jail: not mounted");
                tvUfsHealth.setText(health.trim());
            });
        });
    }

    // =========================================================================
    // TAB 7: USAGE
    // =========================================================================
    private void setupUsageTab() {
        // v1.7.5: pill toggle Today <-> Yesterday (user request 2026-11-14).
        btnUsageDay.setOnClickListener(v -> {
            usageDayMode = usageDayMode == 0 ? 1 : 0;
            btnUsageDay.setText(usageDayMode == 0 ? "VIEW: TODAY" : "VIEW: YESTERDAY");
            refreshUsageTab();
        });
        btnUsageSort.setOnClickListener(v -> {
            usageSortByBattery = !usageSortByBattery;
            btnUsageSort.setText(usageSortByBattery ? "SORT: BATTERY" : "SORT: SCREEN");
            sortUsageRows(usageRows); // main thread only - executor never mutates it
            rebuildUsageList();
        });
    }

    private void refreshUsageTab() {
        final boolean yesterday = usageDayMode == 1;
        executor.execute(() -> {
            UsageController.ensureUsageAccess();
            final boolean usageOk = UsageController.usageAccessWorks();

            // v1.7.5 (user request 2026-11-14): the tab follows the CALENDAR
            // DAY like usageDirect - Today = [00:00 -> now], Yesterday =
            // [00:00 -> 24:00]. Battery columns stay charge-cycle-scoped
            // (batterystats has no per-day split) and are labelled; the
            // yesterday view is screen-time-only (yesterday's battery no
            // longer exists once today's charge cycle started).
            final long now = System.currentTimeMillis();
            final long midnight = UsageController.localMidnight();
            final long winStart = yesterday ? midnight - 86400000L : midnight;
            final long winEnd = yesterday ? midnight : now;

            // Denied -> honest "unavailable" summary and battery-only rows;
            // never present screen data we could not honestly query.
            Map<String, Long> screen = usageOk
                    ? UsageEventEngine.screenTimeByPackage(winStart, winEnd)
                    : new HashMap<String, Long>();

            // Battery bundle + per-uid UFS writes: TODAY view only (both are
            // cycle/boot-scoped, not day-scoped).
            List<UsageController.CycleEntry> cycles = new ArrayList<>();
            String cycleLabel = "";
            double cycleTotalMah = 0.0;
            Map<Integer, Long> ufsByUid = new HashMap<>();
            if (!yesterday) {
                // One su pull for the cycle list, the cycle label, the cycle
                // "Computed drain" total and the cycle's realtime ms.
                Object[] bundle = UsageController.loadCycleBundle();
                @SuppressWarnings("unchecked")
                List<UsageController.CycleEntry> pulled =
                        (List<UsageController.CycleEntry>) bundle[0];
                cycles = pulled;
                cycleLabel = (String) bundle[1];
                cycleTotalMah = bundle[2] instanceof Double ? (Double) bundle[2] : 0.0;

                // Per-uid UFS write bytes for the row cards (F4 cols 5+9,
                // since boot - labelled as such on the row): one cat pull.
                RootShell.CommandResult io =
                        RootShell.run("cat /proc/uid_io/stats 2>/dev/null");
                if (io.isSuccess()) {
                    for (String line : io.stdout.split("\n")) {
                        String[] p = line.trim().split("\\s+");
                        if (p.length < 9) continue;
                        try {
                            int uid = Integer.parseInt(p[0]);
                            long w = Long.parseLong(p[4]) + Long.parseLong(p[8]);
                            Long prev = ufsByUid.get(uid);
                            ufsByUid.put(uid, (prev == null ? 0L : prev.longValue()) + w);
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }

            // Merge by packageName - UNION: screen-time-only AND battery-only
            // rows are both kept (uid -1 marks screen-time-only), so no app is
            // dropped or double-counted.
            Map<String, UsageAdapter.UsageRow> byPkg = new HashMap<>();
            for (UsageController.CycleEntry e : cycles) {
                UsageAdapter.UsageRow r = byPkg.get(e.packageName);
                if (r == null) {
                    r = new UsageAdapter.UsageRow();
                    r.pkg = e.packageName;
                    r.appName = e.appName;
                    r.uid = e.uid;
                    byPkg.put(e.packageName, r);
                }
                r.totalMah = e.totalMah;
                r.bgMah = e.bgMah;
                r.fgMah = e.fgMah;
                r.cachedMah = e.cachedMah;
                Long w = r.uid >= 0 ? ufsByUid.get(r.uid) : null;
                if (w != null) {
                    r.ufsBytes = w;
                    r.hasUfs = true;
                }
            }
            for (Map.Entry<String, Long> en : screen.entrySet()) {
                UsageAdapter.UsageRow r = byPkg.get(en.getKey());
                if (r == null) {
                    r = new UsageAdapter.UsageRow();
                    r.pkg = en.getKey();
                    r.appName = MaintainController.appNameFor(en.getKey());
                    r.uid = -1;
                    byPkg.put(en.getKey(), r);
                }
                r.screenMs = en.getValue();
                if (yesterday) r.dayOnly = true;
            }
            // Build + sort a LOCAL list: usageRows is iterated on the main
            // thread (rebuildUsageList / sort button) - mutating it here raced
            // the UI thread (reviewer finding 2026-11-11). The swap into
            // usageRows happens inside mainHandler.post below.
            final List<UsageAdapter.UsageRow> merged =
                    new ArrayList<>(byPkg.values());
            sortUsageRows(merged);

            long totalScreen = 0;
            for (UsageAdapter.UsageRow r : merged) totalScreen += r.screenMs;
            final long totalScreenMs = totalScreen;
            final String cycleLabelF = cycleLabel;
            final double cycleTotalMahF = cycleTotalMah;

            mainHandler.post(() -> {
                usageRows.clear();
                usageRows.addAll(merged);
                usageCycleTotalMah = cycleTotalMahF;
                lastCycleLabel = cycleLabelF;
                sortUsageRows(usageRows);

                lastUsageOk = usageOk;
                lastTotalScreenMs = totalScreenMs;
                updateUsageSummary(usageOk);
                if (usageAdapter == null) usageAdapter = new UsageAdapter(usageRows);
                rebuildUsageList();
            });
        });
    }

    /** Summary line from the last refresh's inputs (v1.7.5: calendar-day
     *  window, pill-toggleable; battery scope stated plainly). */
    private void updateUsageSummary(boolean usageOk) {
        StringBuilder sb = new StringBuilder();
        if (!usageOk) {
            sb.append("Screen time unavailable (usage access denied)");
        } else {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            if (usageDayMode == 1) cal.add(java.util.Calendar.DAY_OF_YEAR, -1);
            String day = new java.text.SimpleDateFormat("d MMM", Locale.US)
                    .format(cal.getTime());
            sb.append(usageDayMode == 1 ? "Yesterday" : "Today")
              .append(" (").append(day).append(")");
            long tm = lastTotalScreenMs / 60000;
            sb.append(" • Screen ")
              .append(tm / 60).append("h ").append(tm % 60).append("m");
            if (usageDayMode == 0) {
                sb.append(" • battery columns = since last charge (")
                  .append(lastCycleLabel == null || lastCycleLabel.isEmpty()
                          ? "n/a" : lastCycleLabel)
                  .append(" cycle)");
            } else {
                sb.append(" • screen time only");
            }
            sb.append(" • ").append(usageRows.size()).append(" apps");
        }
        tvUsageSummary.setText(sb.toString());
    }

    private void sortUsageRows(List<UsageAdapter.UsageRow> rows) {
        // Battery sort only exists in the TODAY view (yesterday rows carry
        // no battery data).
        boolean byBattery = usageSortByBattery && usageDayMode == 0;
        Collections.sort(rows, (a, b) -> byBattery
                ? Double.compare(b.totalMah, a.totalMah)
                : Long.compare(b.screenMs, a.screenMs));
    }

    /** Re-render usage_list_container from usageAdapter (LinearLayout rows
     *  via addView - a ListView breaks inside the tab's ScrollView). */
    private void rebuildUsageList() {
        if (usageAdapter == null) return;
        usageAdapter.notifyDataSetChanged();
        usageListContainer.removeAllViews();
        for (int i = 0; i < usageAdapter.getCount(); i++) {
            View row = usageAdapter.getView(i, null, usageListContainer);
            final UsageAdapter.UsageRow r = (UsageAdapter.UsageRow) usageAdapter.getItem(i);
            // Tap wiring lives here, not in getView: the rebuild loop already
            // holds the exact UsageRow and rows are never recycled, so a
            // direct closure needs no callback field on the adapter.
            row.setOnClickListener(v -> showUsageDetail(r));
            usageListContainer.addView(row);
        }
    }

    /** Drill-down: per-app culprit card in a read-only dialog. uid == -1 rows
     *  still open - the card renders "no data" / em-dash sections. F20: the
     *  window is always the whole charge cycle (no baseline anymore). */
    private void showUsageDetail(UsageAdapter.UsageRow row) {
        final double cycleTotalMah = usageCycleTotalMah;
        final String cycleLabel = lastCycleLabel == null ? "" : lastCycleLabel;
        executor.execute(() -> {
            long t0 = System.currentTimeMillis();
            final UsageController.PkgDetail detail =
                    UsageController.loadPkgDetail(row.pkg, row.uid);
            final long ms = System.currentTimeMillis() - t0;
            mainHandler.post(() -> buildUsageDetailDialog(row, detail,
                    cycleTotalMah, cycleLabel, ms));
        });
    }

    /** Double.parseDouble that returns NaN instead of throwing on dump junk. */
    private static double parseD(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return Double.NaN; }
    }

    /** Culprit-card body text (plain language, coherent window). F20: the
     *  window is always the whole charge cycle - no baseline branches. Em-dash
     *  wherever the dump had no data - never a fake 0.0. */
    private static String buildCulpritReport(UsageAdapter.UsageRow row,
                                             UsageController.PkgDetail d,
                                             double cycleTotalMah,
                                             String cycleLabel, long ms) {
        // The FRESH cycle pull first (loadPkgDetail), the row from the last
        // refresh as fallback.
        double dispT, dispF, dispB;
        if (d.totalMah != null) {
            dispT = parseD(d.totalMah);
        } else if (row.uid >= 0) {
            dispT = row.totalMah;
        } else {
            dispT = Double.NaN;
        }
        if (d.fgMah != null) {
            dispF = parseD(d.fgMah);
        } else if (row.uid >= 0) {
            dispF = row.fgMah;
        } else {
            dispF = Double.NaN;
        }
        if (d.bgMah != null) {
            dispB = parseD(d.bgMah);
        } else if (row.uid >= 0) {
            dispB = row.bgMah;
        } else {
            dispB = Double.NaN;
        }

        StringBuilder sb = new StringBuilder();

        // v1.7.5: yesterday rows carry no battery data (uid -1) - lead with
        // the one number that view actually has.
        if (row.uid < 0) {
            sb.append("Screen time in this view: ")
              .append(UsageAdapter.fmtHm(row.screenMs))
              .append(" (battery numbers are charge-cycle-scoped, TODAY view only)\n\n");
        }

        // Header: what was used, over WHICH window - the answer to "716 mAh
        // for 1h26m?" is that both figures share one span (the cycle).
        String totStr = d.totalMah != null ? d.totalMah
                : (!Double.isNaN(dispT)
                   ? String.format(Locale.US, "%.1f", dispT) : "—");
        sb.append("Since last charge (")
          .append(cycleLabel == null || cycleLabel.isEmpty() ? "n/a" : cycleLabel)
          .append("): ").append(totStr).append(" mAh used\n");
        sb.append("= ").append(pctOf(dispT, cycleTotalMah))
          .append("% of everything the phone used (")
          .append(cycleTotalMah > 0
                  ? String.format(Locale.US, "%.0f", cycleTotalMah) : "—")
          .append(" mAh)\n");

        sb.append("\nWhile you were using it (foreground): ")
          .append(!Double.isNaN(dispF)
                  ? String.format(Locale.US, "%.1f", dispF) : "—")
          .append(" mAh  (").append(pctOf(dispF, dispT)).append("% of its battery)\n");
        sb.append("While it worked unseen (background): ")
          .append(!Double.isNaN(dispB)
                  ? String.format(Locale.US, "%.1f", dispB) : "—")
          .append(" mAh  (").append(pctOf(dispB, dispT)).append("% of its battery)\n");

        sb.append("\n");
        sb.append("CPU time it used: ").append(cpuPart(d.cpuDur, d.cpuMah)).append('\n');
        sb.append("CPU in background: ").append(cpuPart(d.cpuBgDur, d.cpuBgMah)).append('\n');
        sb.append("Time alive in background: ")
          .append(d.bgForDur != null ? d.bgForDur : "—")
          .append("  (parked in RAM, mostly idle — not work time)\n");
        sb.append("\nUFS writes (since boot): ")
          .append(d.ufsTotal != null ? d.ufsTotal : "no data");

        sb.append("\nGenerated in ").append(ms).append(" ms");
        return sb.toString();
    }

    /** "12.3" (part/whole, %) or "—" when not computable - NaN-safe, never
     *  divides by a non-positive whole. */
    private static String pctOf(double part, double whole) {
        if (Double.isNaN(part) || Double.isNaN(whole) || whole <= 0) return "—";
        return String.format(Locale.US, "%.1f", part / whole * 100.0);
    }

    /** "9h 22m → cost 12.3 mAh" with em-dashes for missing halves; a bare
     *  "—" when the dump had neither duration nor mAh. */
    private static String cpuPart(String dur, String mah) {
        if (dur == null && mah == null) return "—";
        return (dur != null ? dur : "—") + " → cost "
                + (mah != null ? mah : "—") + " mAh";
    }

    private void buildUsageDetailDialog(UsageAdapter.UsageRow row,
                                        UsageController.PkgDetail d,
                                        double cycleTotalMah, String cycleLabel,
                                        long ms) {
        int pad = (int) (12 * getResources().getDisplayMetrics().density);

        // Title on black: the framework title strip is grey (AlertDialog
        // default), so the app name is our own TextView inside the panel.
        TextView tvTitle = new TextView(this);
        tvTitle.setText(row.appName != null ? row.appName : d.appName);
        tvTitle.setTextSize(16);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setTextColor(getColor(R.color.text_white));

        TextView tv = new TextView(this);
        tv.setText(buildCulpritReport(row, d, cycleTotalMah, cycleLabel, ms));
        tv.setTextSize(11);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextColor(getColor(R.color.text_white));

        ScrollView sc = new ScrollView(this);
        sc.addView(tv, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Full-black card: one black panel holds title, body and CLOSE button;
        // the dialog window itself is transparent so no grey frame survives.
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        box.setBackgroundColor(getColor(R.color.bg_black));
        box.addView(tvTitle);

        // Cap the report at 500dp; shorter reports shrink to fit.
        int maxH = (int) (500 * getResources().getDisplayMetrics().density);
        tv.measure(
                View.MeasureSpec.makeMeasureSpec(
                        getResources().getDisplayMetrics().widthPixels, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int scH = Math.min(tv.getMeasuredHeight(), maxH);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, scH);
        bodyLp.topMargin = pad / 2;
        box.addView(sc, bodyLp);

        Button btnClose = new Button(this);
        btnClose.setText("CLOSE");
        btnClose.setBackgroundResource(R.drawable.pill_button);
        btnClose.setTextColor(getColor(R.color.text_white));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = pad / 2;
        btnLp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        box.addView(btnClose, btnLp);

        AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        }
        btnClose.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    /** Cache-cap dialog flow: app-select list -> per-app cap summary -> execute. */
    private void showCacheTrimDialog() {
        showAppSelectDialog(SELECT_MODE_CACHE_CAP);
    }

    /** Batch uninstall dialog flow: app-select list -> summary (with sweep
     *  checkbox) -> execute. */
    private void showUninstallDialog() {
        showAppSelectDialog(SELECT_MODE_UNINSTALL);
    }

    private static final int SELECT_MODE_UNINSTALL = 0;
    private static final int SELECT_MODE_CACHE_CAP = 1;

    /** Reusable app picker: search bar + checkbox list (user decision
     *  2026-11-08: no more raw package-name input). */
    private void showAppSelectDialog(int mode) {
        executor.execute(() -> {
            final List<AppOpsController.AppItem> apps =
                    AppOpsController.loadInstalledApps(MainActivity.this);
            mainHandler.post(() -> buildAppSelectDialog(mode, apps));
        });
    }

    private class SelectAdapter extends BaseAdapter {
        private final List<AppOpsController.AppItem> items;
        private final boolean[] checked;
        private final List<Integer> visible = new ArrayList<>();

        SelectAdapter(List<AppOpsController.AppItem> items) {
            this.items = items;
            this.checked = new boolean[items.size()];
            refilter("");
        }

        void refilter(String q) {
            visible.clear();
            String query = q == null ? "" : q.toLowerCase().trim();
            for (int i = 0; i < items.size(); i++) {
                AppOpsController.AppItem it = items.get(i);
                if (query.isEmpty()
                        || it.appName.toLowerCase().contains(query)
                        || it.packageName.toLowerCase().contains(query)) {
                    visible.add(i);
                }
            }
            notifyDataSetChanged();
        }

        List<AppOpsController.AppItem> selected() {
            List<AppOpsController.AppItem> out = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) if (checked[i]) out.add(items.get(i));
            return out;
        }

        @Override public int getCount() { return visible.size(); }
        @Override public Object getItem(int position) { return items.get(visible.get(position)); }
        @Override public long getItemId(int position) { return visible.get(position); }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(8, 12, 8, 12);

            AppOpsController.AppItem it = items.get(visible.get(position));

            CheckBox cb = new CheckBox(MainActivity.this);
            cb.setChecked(checked[visible.get(position)]);
            cb.setFocusable(false);
            cb.setClickable(false);
            cb.setOnCheckedChangeListener((b, on) -> checked[visible.get(position)] = on);
            row.addView(cb);

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView name = new TextView(MainActivity.this);
            name.setText(it.appName);
            name.setTextColor(getColor(R.color.text_white));
            name.setTextSize(13);
            texts.addView(name);
            TextView pkg = new TextView(MainActivity.this);
            pkg.setText(it.packageName);
            pkg.setTextColor(getColor(R.color.text_gray));
            pkg.setTextSize(9);
            texts.addView(pkg);
            row.addView(texts);

            row.setOnClickListener(v -> {
                int idx = visible.get(position);
                checked[idx] = !checked[idx];
                cb.setChecked(checked[idx]);
            });
            return row;
        }
    }

    private void buildAppSelectDialog(int mode, List<AppOpsController.AppItem> apps) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        EditText search = new EditText(this);
        search.setHint("Search app name or package");
        search.setSingleLine(true);
        box.addView(search);

        SelectAdapter adapter = new SelectAdapter(apps);
        ListView lv = new ListView(this);
        lv.setAdapter(adapter);
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { adapter.refilter(s.toString()); }
        });
        box.addView(lv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(mode == SELECT_MODE_UNINSTALL
                        ? "SELECT APPS TO UNINSTALL" : "SELECT APPS FOR CACHE CAP")
                .setView(box)
                .setPositiveButton("NEXT", null)
                .setNegativeButton("CANCEL", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<AppOpsController.AppItem> sel = adapter.selected();
            if (sel.isEmpty()) {
                Toast.makeText(MainActivity.this, "Select at least one app", Toast.LENGTH_SHORT).show();
                return;
            }
            dlg.dismiss();
            if (mode == SELECT_MODE_UNINSTALL) showUninstallSummary(sel);
            else showCacheCapSummary(sel);
        }));
        dlg.show();
    }

    private void showUninstallSummary(List<AppOpsController.AppItem> sel) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        StringBuilder sb = new StringBuilder();
        sb.append("Uninstall ").append(sel.size()).append(" app(s) (~0.3s each):\n\n");
        int shown = 0;
        for (AppOpsController.AppItem it : sel) {
            if (shown++ >= 12) { sb.append("+ ").append(sel.size() - 12).append(" more\n"); break; }
            sb.append("• ").append(it.appName).append(" (").append(it.packageName).append(")\n");
        }
        sb.append("\nSystem apps are refused automatically.\nAppOps re-freeze applies to any updated app.");
        TextView tv = new TextView(this);
        tv.setText(sb.toString());
        tv.setTextSize(11);
        box.addView(tv);

        CheckBox sweep = new CheckBox(this);
        sweep.setText("Sweep leftover data dirs after uninstall");
        sweep.setChecked(true);
        box.addView(sweep);

        new AlertDialog.Builder(this)
                .setTitle("CONFIRM BATCH UNINSTALL")
                .setView(box)
                .setPositiveButton("UNINSTALL", (d, w) -> executor.execute(() -> {
                    String[] pkgs = new String[sel.size()];
                    for (int i = 0; i < sel.size(); i++) pkgs[i] = sel.get(i).packageName;
                    final MaintainController.UninstallReport rep = MaintainController.uninstallBatch(pkgs);
                    if (sweep.isChecked() && !rep.leftovers.isEmpty()) {
                        MaintainController.sweepLeftovers(rep.leftovers);
                    }
                    mainHandler.post(() -> {
                        StringBuilder out = new StringBuilder();
                        for (String l : rep.lines) out.append(l).append("\n");
                        if (sweep.isChecked() && !rep.leftovers.isEmpty()) {
                            out.append("Leftovers swept: ").append(rep.leftovers.size()).append(" dir(s)");
                        } else if (!rep.leftovers.isEmpty()) {
                            out.append("Leftovers KEPT:\n");
                            for (String l : rep.leftovers) out.append("  ").append(l).append("\n");
                        }
                        tvUninstallOut.setText(out.toString().trim());
                    });
                }))
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void showCacheCapSummary(List<AppOpsController.AppItem> sel) {
        tvCacheResult.setText("Measuring selected caches...");
        executor.execute(() -> {
            final List<String> pkgs = new ArrayList<>();
            final Map<String, Long> sizes = new java.util.HashMap<>();
            for (AppOpsController.AppItem it : sel) {
                pkgs.add(it.packageName);
                sizes.put(it.packageName, MaintainController.cacheSizeKb(it.packageName));
            }
            mainHandler.post(() -> buildCacheCapConfirm(pkgs, sizes));
        });
    }

    private void buildCacheCapConfirm(List<String> pkgs, Map<String, Long> sizes) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        TextView hint = new TextView(this);
        hint.setText("Default cap (MB) for all selected apps - override any app below. "
                + "Keep caps ABOVE the app's typical size: a lower cap forces re-downloads (UFS churn). "
                + "Oldest files are trimmed first; apps are force-stopped during the trim.");
        hint.setTextSize(10);
        box.addView(hint);

        EditText etDefault = new EditText(this);
        etDefault.setHint("Default cap MB (e.g. " + MaintainController.DEFAULT_CAP_MB + ")");
        etDefault.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        etDefault.setSingleLine(true);
        box.addView(etDefault);

        Map<String, EditText> overrides = new java.util.HashMap<>();
        for (String p : pkgs) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView label = new TextView(this);
            label.setText(String.format("%s (%s, now %.0f MB)",
                    MaintainController.appNameFor(p), p, sizes.getOrDefault(p, 0L) / 1024.0));
            label.setTextSize(10);
            label.setTextColor(getColor(R.color.text_gray));
            label.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(label);
            EditText et = new EditText(this);
            et.setHint(String.valueOf(MaintainController.DEFAULT_CAP_MB));
            et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            et.setSingleLine(true);
            et.setEms(4);
            overrides.put(p, et);
            row.addView(et);
            box.addView(row);
        }

        java.util.function.BiFunction<String, Integer, Boolean> valid = (s, def) -> {
            try {
                int v = s == null || s.trim().isEmpty() ? def : Integer.parseInt(s.trim());
                return v >= 10 && v <= 8192;
            } catch (NumberFormatException e) { return false; }
        };

        new AlertDialog.Builder(this)
                .setTitle("CONFIRM CACHE CAPS (LRU TRIM)")
                .setView(box)
                .setPositiveButton("TRIM", (d, w) -> {
                    int def;
                    try {
                        def = etDefault.getText().toString().trim().isEmpty()
                                ? MaintainController.DEFAULT_CAP_MB
                                : Integer.parseInt(etDefault.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        tvCacheResult.setText("Rejected: default cap not a number");
                        return;
                    }
                    if (def < 10 || def > 8192) {
                        tvCacheResult.setText("Rejected: default cap out of range (10-8192)");
                        return;
                    }
                    for (String p : pkgs) {
                        String val = overrides.get(p).getText().toString().trim();
                        if (!valid.apply(val, def)) {
                            tvCacheResult.setText("Rejected: cap for " + p + " invalid");
                            return;
                        }
                    }
                    executor.execute(() -> {
                        StringBuilder out = new StringBuilder();
                        for (String p : pkgs) {
                            int cap = overrides.get(p).getText().toString().trim().isEmpty()
                                    ? def : Integer.parseInt(overrides.get(p).getText().toString().trim());
                            out.append(MaintainController.appNameFor(p)).append(": ")
                              .append(MaintainController.trimCache(p, cap, true)).append("\n");
                        }
                        mainHandler.post(() -> tvCacheResult.setText(out.toString().trim()));
                    });
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private android.widget.CompoundButton.OnCheckedChangeListener swWifiScanListener = (b, on) -> executor.execute(() -> {
        Switchboard.setWifiScan(on);
        mainHandler.post(() -> refreshPowerTab());
    });
    private android.widget.CompoundButton.OnCheckedChangeListener swCastBlockListener = (b, on) -> executor.execute(() -> {
        Switchboard.setCastBlocked(on);
        mainHandler.post(() -> refreshPowerTab());
    });
    private android.widget.CompoundButton.OnCheckedChangeListener swBodyListener = (b, on) -> executor.execute(() -> {
        Switchboard.setBodySensorsAllowed(on);
        mainHandler.post(() -> refreshPowerTab());
    });
    private android.widget.CompoundButton.OnCheckedChangeListener swLocationListener = (b, on) -> executor.execute(() -> {
        Switchboard.setLocation(on);
        mainHandler.post(() -> refreshPowerTab());
    });
    private android.widget.CompoundButton.OnCheckedChangeListener swNfcListener = (b, on) -> executor.execute(() -> {
        Switchboard.setNfc(on);
        mainHandler.post(() -> refreshPowerTab());
    });
    private android.widget.CompoundButton.OnCheckedChangeListener swBtListener = (b, on) -> executor.execute(() -> {
        Switchboard.setBluetooth(on);
        mainHandler.post(() -> refreshPowerTab());
    });
    private android.widget.CompoundButton.OnCheckedChangeListener swDataListener = (b, on) -> executor.execute(() -> {
        Switchboard.setMobileData(on);
        mainHandler.post(() -> refreshPowerTab());
    });

    // =========================================================================
    // SEARCHABLE "ADD TO WHITELIST" MODAL (AMOLED STYLED)
    // =========================================================================
    private void showAddWhitelistDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_whitelist, null);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setView(dialogView)
            .create();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        }

        EditText etDialogSearch = dialogView.findViewById(R.id.et_dialog_search);
        ListView lvCandidates = dialogView.findViewById(R.id.lv_candidates);
        Button btnClose = dialogView.findViewById(R.id.btn_dialog_close);

        btnClose.setOnClickListener(v -> dialog.dismiss());

        CandidateAdapter candAdapter = new CandidateAdapter();
        lvCandidates.setAdapter(candAdapter);

        final List<AppOpsController.AppItem> candList = new ArrayList<>();
        final List<AppOpsController.AppItem> filteredCandList = new ArrayList<>();

        executor.execute(() -> {
            List<AppOpsController.AppItem> loaded = AppOpsController.loadCandidateApps(MainActivity.this);
            mainHandler.post(() -> {
                candList.addAll(loaded);
                filteredCandList.addAll(loaded);
                candAdapter.setItems(filteredCandList, dialog);
            });
        });

        etDialogSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filteredCandList.clear();
                String q = s.toString().toLowerCase().trim();
                if (q.isEmpty()) {
                    filteredCandList.addAll(candList);
                } else {
                    for (AppOpsController.AppItem item : candList) {
                        if (item.appName.toLowerCase().contains(q) || item.packageName.toLowerCase().contains(q)) {
                            filteredCandList.add(item);
                        }
                    }
                }
                candAdapter.notifyDataSetChanged();
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });

        dialog.show();
    }

    // =========================================================================
    // INFORMATIVE MONOCHROME CONFIRMATION MODAL
    // =========================================================================
    private void showAmoledConfirmDialog(String title, String message, String confirmText, Runnable onConfirm) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundResource(R.drawable.card_background);
        layout.setPadding(40, 40, 40, 40);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(getColor(R.color.text_white));
        tvTitle.setTextSize(14f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setPadding(0, 0, 0, 20);
        layout.addView(tvTitle);

        TextView tvMsg = new TextView(this);
        tvMsg.setText(message);
        tvMsg.setTextColor(getColor(R.color.text_gray));
        tvMsg.setTextSize(12f);
        tvMsg.setLineSpacing(8f, 1f);
        tvMsg.setPadding(0, 0, 0, 30);
        layout.addView(tvMsg);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(android.view.Gravity.END);

        Button btnCancel = new Button(this);
        btnCancel.setText("CANCEL");
        btnCancel.setBackgroundResource(R.drawable.pill_button);
        btnCancel.setTextColor(getColor(R.color.text_muted));
        btnCancel.setTextSize(10f);
        btnCancel.setPadding(30, 0, 30, 0);

        Button btnConfirm = new Button(this);
        btnConfirm.setText(confirmText);
        btnConfirm.setBackgroundResource(R.drawable.pill_button);
        btnConfirm.setTextColor(getColor(R.color.text_white));
        btnConfirm.setTextSize(10f);
        btnConfirm.setTypeface(null, android.graphics.Typeface.BOLD);
        btnConfirm.setPadding(30, 0, 30, 0);

        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dpToPx(34)
        );
        cancelLp.setMarginEnd(16);
        btnRow.addView(btnCancel, cancelLp);

        LinearLayout.LayoutParams confirmLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dpToPx(34)
        );
        btnRow.addView(btnConfirm, confirmLp);
        layout.addView(btnRow);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setView(layout)
            .create();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        }

        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnConfirm.setOnClickListener(v -> {
            dialog.dismiss();
            if (onConfirm != null) onConfirm.run();
        });

        dialog.show();
    }

    private int dpToPx(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density + 0.5f);
    }

    // =========================================================================
    // ADAPTERS
    // =========================================================================
    private class WhitelistAdapter extends BaseAdapter {
        @Override
        public int getCount() { return whitelistAppsList.size(); }
        @Override
        public Object getItem(int pos) { return whitelistAppsList.get(pos); }
        @Override
        public long getItemId(int pos) { return pos; }
        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            if (cv == null) {
                cv = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_whitelist, parent, false);
            }
            AppOpsController.AppItem item = whitelistAppsList.get(pos);

            TextView tvName = cv.findViewById(R.id.tv_wl_name);
            TextView tvPkg = cv.findViewById(R.id.tv_wl_pkg);
            Button btnRemove = cv.findViewById(R.id.btn_wl_remove);

            tvName.setText(item.appName);
            tvPkg.setText(item.packageName);

            btnRemove.setOnClickListener(v -> {
                showAmoledConfirmDialog(
                    "REMOVE FROM WHITELIST",
                    "• " + item.appName + " will be removed from exemption.\n• AppOps restrictions and Standby Bucket Restricted will be applied immediately.",
                    "REMOVE",
                    () -> {
                        executor.execute(() -> {
                            AppOpsController.removeFromWhitelist(MainActivity.this, item.packageName);
                            mainHandler.post(() -> {
                                refreshStandbyView();
                                Toast.makeText(MainActivity.this, item.appName + " removed from whitelist", Toast.LENGTH_SHORT).show();
                            });
                        });
                    }
                );
            });

            return cv;
        }
    }

    private class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() { return filteredAppsList.size(); }
        @Override
        public Object getItem(int pos) { return filteredAppsList.get(pos); }
        @Override
        public long getItemId(int pos) { return pos; }
        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            if (cv == null) {
                cv = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_app, parent, false);
            }
            AppOpsController.AppItem item = filteredAppsList.get(pos);

            TextView tvName = cv.findViewById(R.id.tv_app_name);
            TextView tvBucketBadge = cv.findViewById(R.id.tv_bucket_badge);
            TextView tvPkg = cv.findViewById(R.id.tv_package_name);
            Switch swRestrict = cv.findViewById(R.id.sw_restrict);

            tvName.setText(item.appName);
            tvPkg.setText(item.packageName);

            if (item.isProtected) {
                tvBucketBadge.setText("EXEMPT");
                tvBucketBadge.setBackgroundResource(R.drawable.badge_active);
                tvBucketBadge.setTextColor(getColor(R.color.pill_green_text));
            } else if (item.isRestricted) {
                tvBucketBadge.setText("RESTRICTED");
                tvBucketBadge.setBackgroundResource(R.drawable.badge_restricted);
                tvBucketBadge.setTextColor(getColor(R.color.pill_red_text));
            } else {
                tvBucketBadge.setText(item.standbyBucket);
                tvBucketBadge.setBackgroundResource(R.drawable.badge_neutral);
                tvBucketBadge.setTextColor(getColor(R.color.text_gray));
            }

            swRestrict.setOnCheckedChangeListener(null);
            swRestrict.setChecked(item.isRestricted);

            swRestrict.setOnCheckedChangeListener((btn, isChecked) -> {
                item.isRestricted = isChecked;
                executor.execute(() -> {
                    AppOpsController.setAppRestricted(item.packageName, isChecked);
                    mainHandler.post(() -> {
                        item.standbyBucket = isChecked ? "RESTRICTED" : "ACTIVE";
                        notifyDataSetChanged();
                    });
                });
            });

            return cv;
        }
    }

    private class CandidateAdapter extends BaseAdapter {
        private List<AppOpsController.AppItem> items = new ArrayList<>();
        private AlertDialog parentDialog;
        private final PackageManager pm = getPackageManager();

        public void setItems(List<AppOpsController.AppItem> items, AlertDialog dialog) {
            this.items = items;
            this.parentDialog = dialog;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() { return items.size(); }
        @Override
        public Object getItem(int pos) { return items.get(pos); }
        @Override
        public long getItemId(int pos) { return pos; }
        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            if (cv == null) {
                cv = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_add_candidate, parent, false);
            }
            AppOpsController.AppItem item = items.get(pos);

            ImageView ivIcon = cv.findViewById(R.id.iv_cand_icon);
            TextView tvName = cv.findViewById(R.id.tv_cand_name);
            TextView tvPkg = cv.findViewById(R.id.tv_cand_pkg);
            Button btnAdd = cv.findViewById(R.id.btn_cand_add);

            tvName.setText(item.appName);
            tvPkg.setText(item.packageName);

            try {
                ApplicationInfo ai = pm.getApplicationInfo(item.packageName, 0);
                ivIcon.setImageDrawable(pm.getApplicationIcon(ai));
            } catch (Exception e) {
                ivIcon.setImageResource(android.R.drawable.sym_def_app_icon);
            }

            btnAdd.setOnClickListener(v -> {
                executor.execute(() -> {
                    AppOpsController.addToWhitelist(MainActivity.this, item.packageName);
                    mainHandler.post(() -> {
                        if (parentDialog != null) parentDialog.dismiss();
                        refreshStandbyView();
                        Toast.makeText(MainActivity.this, item.appName + " added to Whitelist!", Toast.LENGTH_SHORT).show();
                    });
                });
            });

            return cv;
        }
    }

    // =========================================================================
    // USAGE TAB ADAPTER (Task 5) — rows hosted by addView into
    // usage_list_container (LinearLayout inside a ScrollView; a ListView
    // there breaks scroll/wrap). Iterate getView() externally.
    // =========================================================================
    public class UsageAdapter extends BaseAdapter {

        public static class UsageRow {
            public String pkg;
            public String appName;
            public int uid;         // CycleEntry.uid, or -1 for screen-time-only rows
            public long screenMs;
            public double totalMah;
            public double bgMah;
            // Cycle fg/cached drain (batterystats-sourced).
            public double fgMah;
            public double cachedMah;
            // F20: per-uid UFS write bytes (uid_io cols 5+9, since boot);
            // hasUfs = false when the uid had no uid_io row / no uid mapped.
            public long ufsBytes;
            public boolean hasUfs;
            // v1.7.5: true on YESTERDAY rows (screen-time-only - yesterday's
            // battery/UFS data does not exist; the mAh line renders "-").
            public boolean dayOnly;
        }

        private final List<UsageRow> rows;

        public UsageAdapter(List<UsageRow> rows) {
            this.rows = rows != null ? rows : new ArrayList<>();
        }

        @Override
        public int getCount() { return rows.size(); }
        @Override
        public Object getItem(int pos) { return rows.get(pos); }
        @Override
        public long getItemId(int pos) { return pos; }
        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            if (cv == null) {
                cv = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_usage, parent, false);
            }
            UsageRow row = rows.get(pos);

            TextView tvName = cv.findViewById(R.id.tv_usage_name);
            TextView tvPkg = cv.findViewById(R.id.tv_usage_pkg);
            TextView tvScreen = cv.findViewById(R.id.tv_usage_screen);
            TextView tvMah = cv.findViewById(R.id.tv_usage_mah);

            tvName.setText(row.appName);
            String pkgLine = row.pkg != null ? row.pkg : ("uid " + row.uid);
            if (row.uid < 0 && row.pkg == null) pkgLine = "no data";
            tvPkg.setText(pkgLine);
            tvScreen.setText(fmtHm(row.screenMs));

            // row.totalMah is the uid's TOTAL cycle drain (matches Settings) -
            // never label it "fg" (accuracy fix 2026-11-11; real fg/bg/cached
            // split lives in the drill-down). F20: per-app UFS writes appended.
            // v1.7.5: yesterday rows are screen-time-only (no battery exists).
            if (row.dayOnly) {
                tvMah.setText("—");
                tvMah.setTextColor(getColor(R.color.text_muted));
            } else {
                String mahLine = String.format(Locale.US, "%.1f mAh (cycle) • %.1f bg",
                        row.totalMah, row.bgMah);
                if (row.hasUfs) {
                    mahLine += String.format(Locale.US, " • %.1f GB written",
                            row.ufsBytes / 1073741824.0);
                }
                tvMah.setText(mahLine);
                if (row.totalMah >= 100) {
                    tvMah.setTextColor(getColor(R.color.accent_green));
                } else {
                    tvMah.setTextColor(getColor(R.color.text_muted));
                }
            }

            return cv;
        }

        /** "2h 14m" / "8m" / "0m" — also used by the Task 7 drill-down dialog. */
        private static String fmtHm(long ms) {
            long totalMin = ms / 60000;
            long h = totalMin / 60;
            long m = totalMin % 60;
            if (h > 0) return h + "h " + m + "m";
            return m + "m";
        }
    }
}
