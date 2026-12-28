package com.poco.opthelper;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AppOpsController {

    public static class AppItem {
        public final String packageName;
        public final String appName;
        public boolean isProtected;
        public boolean isRestricted;
        public String standbyBucket;

        public AppItem(String packageName, String appName, boolean isProtected, boolean isRestricted, String standbyBucket) {
            this.packageName = packageName;
            this.appName = appName;
            this.isProtected = isProtected;
            this.isRestricted = isRestricted;
            this.standbyBucket = standbyBucket;
        }
    }

    private static final String PREF_NAME = "poco_appops_prefs";
    private static final String PREF_USER_WHITELIST = "user_whitelist";
    private static final String PREF_USER_BLACKLIST = "user_blacklist";

    private static final Set<String> DEFAULT_WHITELIST = new HashSet<>();
    static {
        // Banking & UPI Payments
        DEFAULT_WHITELIST.add("com.kotak811mobilebankingapp.instantsavingsupiscanandpayrecharge");
        DEFAULT_WHITELIST.add("com.google.android.apps.nbu.paisa.user");
        DEFAULT_WHITELIST.add("in.org.npci.upiapp");

        // Messaging & Communication
        DEFAULT_WHITELIST.add("com.google.android.apps.messaging");
        DEFAULT_WHITELIST.add("com.brave.browser");
        DEFAULT_WHITELIST.add("org.telegram.plus");
        DEFAULT_WHITELIST.add("com.c3r5b8.telegram_monet");

        // Authenticators (2FA)
        DEFAULT_WHITELIST.add("com.google.android.apps.authenticator2");
        DEFAULT_WHITELIST.add("com.azure.authenticator");

        // Background Music & File Sync
        DEFAULT_WHITELIST.add("app.morphe.android.youtube");
        DEFAULT_WHITELIST.add("app.revanced.android.gms");
        DEFAULT_WHITELIST.add("com.vivi.vivimusic");
        DEFAULT_WHITELIST.add("com.github.catfriend1.syncthingfork");

        // Critical System Services
        DEFAULT_WHITELIST.add("app.mihon");
        DEFAULT_WHITELIST.add("com.android.deskclock");
        DEFAULT_WHITELIST.add("com.android.phone");
        DEFAULT_WHITELIST.add("com.android.dialer");
        DEFAULT_WHITELIST.add("com.android.contacts");
        DEFAULT_WHITELIST.add("com.google.android.contacts");
        DEFAULT_WHITELIST.add("com.android.server.telecom");
        DEFAULT_WHITELIST.add("com.poco.opthelper");
        DEFAULT_WHITELIST.add("com.miui.notes");
    }

    /** Mihon source extensions are in-process libraries - never freeze them. */
    public static boolean isExempt(String pkg) {
        return pkg != null && pkg.startsWith("eu.kanade.tachiyomi.extension.");
    }

    /**
     * Re-asserts RESTRICTED (45) standby buckets for every non-whitelisted
     * third-party app in ONE root session. AppOps modes are durable, but MIUI
     * PowerKeeper demotes buckets (verified on-device) - this runs at boot
     * (module enforcer) and at the 12h drift census (user-approved).
     */
    public static void reassertRestrictedBuckets(Context context) {
        Set<String> whitelist = getActiveWhitelist(context);
        StringBuilder sb = new StringBuilder();
        try {
            List<PackageInfo> installed = context.getPackageManager().getInstalledPackages(0);
            for (PackageInfo pi : installed) {
                ApplicationInfo ai = pi.applicationInfo;
                if (ai == null) continue;
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                if (isExempt(ai.packageName) || whitelist.contains(ai.packageName)) continue;
                sb.append("am set-standby-bucket ").append(ai.packageName)
                  .append(" restricted 2>/dev/null; ");
            }
        } catch (Exception ignored) {}
        if (sb.length() > 0) {
            RootShell.run(sb.toString());
        }
    }

    public static void syncModuleFiles(Context context) {
        Set<String> whitelist = getActiveWhitelist(context);
        StringBuilder sb = new StringBuilder();
        for (String pkg : whitelist) {
            sb.append(pkg).append("\n");
        }
        String listContent = sb.toString();

        // F9 (2026-11-13): multiline shell MUST go through runScript
        // (base64 -> temp file -> sh) - inline heredocs through su stdin are
        // a documented silent-failure hazard on this device (AGENTS.md 5.1).
        StringBuilder script = new StringBuilder();
        // 1. Write to /data/local/tmp/poco_whitelist.txt
        script.append("cat << 'EOF' > /data/local/tmp/poco_whitelist.txt\n")
              .append(listContent)
              .append("EOF\nchmod 0644 /data/local/tmp/poco_whitelist.txt\n");
        // 2. If KernelSU module directory exists, directly update whitelist
        script.append("if [ -d /data/adb/modules/poco_appops_standby ]; then\n")
              .append("cat << 'EOF' > /data/adb/modules/poco_appops_standby/whitelist.txt\n")
              .append(listContent)
              .append("EOF\nchmod 0644 /data/adb/modules/poco_appops_standby/whitelist.txt\n")
              .append("fi\n");
        RootShell.runScript(script.toString());
    }

    public static Set<String> getActiveWhitelist(Context context) {
        Set<String> set = new HashSet<>(DEFAULT_WHITELIST);

        // F11 (2026-11-13): the old "bi-directional sync" Java File read of
        // /data/adb/modules/.../whitelist.txt could never work - /data/adb is
        // drwx------ root root, so the app-uid read always failed with EACCES
        // and exists() silently false. App -> module (root shell) is the only
        // sync direction.

        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);

        Set<String> userAdded = prefs.getStringSet(PREF_USER_WHITELIST, null);
        if (userAdded != null) {
            set.addAll(userAdded);
        }

        Set<String> userRemoved = prefs.getStringSet(PREF_USER_BLACKLIST, null);
        if (userRemoved != null) {
            set.removeAll(userRemoved);
        }

        return set;
    }

    public static boolean isWhitelisted(Context context, String pkg) {
        return getActiveWhitelist(context).contains(pkg);
    }

    public static void addToWhitelist(Context context, String pkg) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        Set<String> userAdded = new HashSet<>(prefs.getStringSet(PREF_USER_WHITELIST, new HashSet<>()));
        Set<String> userRemoved = new HashSet<>(prefs.getStringSet(PREF_USER_BLACKLIST, new HashSet<>()));

        userAdded.add(pkg);
        userRemoved.remove(pkg);

        prefs.edit()
             .putStringSet(PREF_USER_WHITELIST, userAdded)
             .putStringSet(PREF_USER_BLACKLIST, userRemoved)
             .apply();

        // Immediately unrestrict app and promote to active standby bucket
        setAppRestricted(pkg, false);
        RootShell.run("dumpsys deviceidle whitelist +" + pkg);
        syncModuleFiles(context);
    }

    public static void removeFromWhitelist(Context context, String pkg) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        Set<String> userAdded = new HashSet<>(prefs.getStringSet(PREF_USER_WHITELIST, new HashSet<>()));
        Set<String> userRemoved = new HashSet<>(prefs.getStringSet(PREF_USER_BLACKLIST, new HashSet<>()));

        userAdded.remove(pkg);
        userRemoved.add(pkg);

        prefs.edit()
             .putStringSet(PREF_USER_WHITELIST, userAdded)
             .putStringSet(PREF_USER_BLACKLIST, userRemoved)
             .apply();

        // Immediately restrict app and demote to restricted standby bucket
        setAppRestricted(pkg, true);
        RootShell.run("dumpsys deviceidle whitelist -" + pkg);
        syncModuleFiles(context);
    }

    public static List<AppItem> loadInstalledApps(Context context) {
        List<AppItem> list = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        Set<String> whitelist = getActiveWhitelist(context);

        try {
            // High-speed single query for restricted packages
            Set<String> restrictedSet = new HashSet<>();
            RootShell.CommandResult queryRes = RootShell.run("cmd appops query-op WAKE_LOCK ignore");
            if (queryRes.isSuccess() && !queryRes.stdout.isEmpty()) {
                String[] lines = queryRes.stdout.split("\n");
                for (String line : lines) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        restrictedSet.add(trimmed);
                    }
                }
            }

            List<PackageInfo> installed = pm.getInstalledPackages(0);
            for (PackageInfo pi : installed) {
                ApplicationInfo ai = pi.applicationInfo;
                if (ai == null) continue;

                boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                boolean isKeyTelemetry = ai.packageName.contains("miui.msa") ||
                                         ai.packageName.contains("miui.analytics") ||
                                         ai.packageName.contains("xiaomi.xmsf") ||
                                         ai.packageName.contains("xiaomi.discover") ||
                                         ai.packageName.contains("revanced") ||
                                         ai.packageName.contains("morphe");

                if (!isSystem || isKeyTelemetry || whitelist.contains(ai.packageName)) {
                    String label = pm.getApplicationLabel(ai).toString();
                    boolean prot = whitelist.contains(ai.packageName);
                    boolean restr = restrictedSet.contains(ai.packageName);
                    String bucket = prot ? "ACTIVE" : (restr ? "RESTRICTED" : "WORKING SET");

                    list.add(new AppItem(ai.packageName, label, prot, restr, bucket));
                }
            }

            Collections.sort(list, new Comparator<AppItem>() {
                @Override
                public int compare(AppItem a, AppItem b) {
                    if (a.isProtected != b.isProtected) {
                        return a.isProtected ? -1 : 1;
                    }
                    return a.appName.compareToIgnoreCase(b.appName);
                }
            });
        } catch (Exception ignored) {}

        return list;
    }

    public static List<AppItem> loadWhitelistApps(Context context) {
        List<AppItem> list = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        Set<String> whitelist = getActiveWhitelist(context);

        for (String pkg : whitelist) {
            String label = pkg;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                label = pm.getApplicationLabel(ai).toString();
            } catch (Exception ignored) {}
            list.add(new AppItem(pkg, label, true, false, "EXEMPT"));
        }

        Collections.sort(list, (a, b) -> a.appName.compareToIgnoreCase(b.appName));
        return list;
    }

    public static List<AppItem> loadCandidateApps(Context context) {
        List<AppItem> list = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        Set<String> whitelist = getActiveWhitelist(context);

        try {
            List<PackageInfo> installed = pm.getInstalledPackages(0);
            for (PackageInfo pi : installed) {
                ApplicationInfo ai = pi.applicationInfo;
                if (ai == null) continue;
                if (whitelist.contains(ai.packageName) || isExempt(ai.packageName)) continue;

                boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                boolean isKeyTelemetry = ai.packageName.contains("miui.msa") ||
                                         ai.packageName.contains("miui.analytics") ||
                                         ai.packageName.contains("xiaomi.xmsf") ||
                                         ai.packageName.contains("xiaomi.discover");

                if (!isSystem || isKeyTelemetry) {
                    String label = pm.getApplicationLabel(ai).toString();
                    list.add(new AppItem(ai.packageName, label, false, true, "RESTRICTED"));
                }
            }

            Collections.sort(list, (a, b) -> a.appName.compareToIgnoreCase(b.appName));
        } catch (Exception ignored) {}

        return list;
    }

    public static void setAppRestricted(String pkg, boolean restrict) {
        String mode = restrict ? "ignore" : "allow";
        RootShell.run("cmd appops set " + pkg + " WAKE_LOCK " + mode);
        RootShell.run("cmd appops set " + pkg + " RUN_IN_BACKGROUND " + mode);
        RootShell.run("cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND " + mode);
        RootShell.run("cmd appops set " + pkg + " BOOT_COMPLETED " + mode);
        if (restrict) {
            RootShell.run("am set-standby-bucket " + pkg + " restricted 2>/dev/null");
            RootShell.run("am set-inactive " + pkg + " true");
        } else {
            RootShell.run("am set-standby-bucket " + pkg + " active 2>/dev/null");
            RootShell.run("am set-inactive " + pkg + " false");
        }
    }

    public static void applyFullStandbyProfile(Context context) {
        Set<String> whitelist = getActiveWhitelist(context);

        // BATCHED (2026-11-10): the old version spawned ~1,140 su sessions
        // (6 per app); under boot-time system load each spawn stalled and the
        // whole harden hung for 15+ minutes. ONE runScript session does the
        // same work in seconds (AGENTS.md section 5.1).
        StringBuilder sb = new StringBuilder();

        // 1. Google Play Services Sensor and Background wakelock neutralization
        sb.append("cmd appops set com.google.android.gms ACTIVITY_RECOGNITION ignore\n");
        sb.append("cmd appops set com.google.android.gms BODY_SENSORS ignore\n");
        sb.append("cmd appops set com.google.android.gms WAKE_LOCK ignore\n");
        sb.append("cmd appops set com.google.android.gms RUN_IN_BACKGROUND ignore\n");

        // 2. Fetch all installed third-party apps
        PackageManager pm = context.getPackageManager();
        List<PackageInfo> installed = pm.getInstalledPackages(0);

        for (PackageInfo pi : installed) {
            ApplicationInfo ai = pi.applicationInfo;
            if (ai == null) continue;
            boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            boolean isKeyTelemetry = ai.packageName.contains("miui.msa") ||
                                     ai.packageName.contains("miui.analytics") ||
                                     ai.packageName.contains("xiaomi.xmsf") ||
                                     ai.packageName.contains("xiaomi.discover");

            if (!isSystem || isKeyTelemetry) {
                String pkg = ai.packageName;
                if (isExempt(pkg) || !MaintainController.isSafePkg(pkg)) continue;
                boolean wl = whitelist.contains(pkg);
                String mode = wl ? "allow" : "ignore";
                String bucket = wl ? "active" : "restricted";
                String inact = wl ? "false" : "true";
                sb.append("cmd appops set ").append(pkg).append(" WAKE_LOCK ").append(mode).append('\n');
                sb.append("cmd appops set ").append(pkg).append(" RUN_IN_BACKGROUND ").append(mode).append('\n');
                sb.append("cmd appops set ").append(pkg).append(" RUN_ANY_IN_BACKGROUND ").append(mode).append('\n');
                sb.append("cmd appops set ").append(pkg).append(" BOOT_COMPLETED ").append(mode).append('\n');
                sb.append("am set-standby-bucket ").append(pkg).append(' ').append(bucket).append(" 2>/dev/null\n");
                sb.append("am set-inactive ").append(pkg).append(' ').append(inact).append(" 2>/dev/null\n");
            }
        }

        RootShell.runScript(sb.toString());

        // Clean Doze whitelist as part of standby profile
        cleanDozeWhitelist(context);

        // Sync module files so boot enforcer matches app state
        syncModuleFiles(context);
    }

    public static void cleanDozeWhitelist(Context context) {
        Set<String> whitelist = getActiveWhitelist(context);

        // Query current user-whitelisted apps in Doze
        RootShell.CommandResult wlRes = RootShell.run("dumpsys deviceidle whitelist");

        // F17 (2026-11-13): every removal + registration in ONE script - the
        // old loops spawned one su session per package per side.
        StringBuilder sb = new StringBuilder();
        if (wlRes.isSuccess() && !wlRes.stdout.isEmpty()) {
            String[] lines = wlRes.stdout.split("\n");
            for (String line : lines) {
                if (line.startsWith("user,")) {
                    String[] parts = line.split(",");
                    if (parts.length >= 2) {
                        String pkg = parts[1].trim();
                        if (!whitelist.contains(pkg)) {
                            sb.append("dumpsys deviceidle whitelist -")
                              .append(pkg).append("\n");
                        }
                    }
                }
            }
        }

        // Ensure whitelisted apps are registered in Doze
        for (String pkg : whitelist) {
            sb.append("dumpsys deviceidle whitelist +").append(pkg).append("\n");
        }
        if (sb.length() > 0) RootShell.runScript(sb.toString());
    }

    public static void forceDeepDoze() {
        // Night-drain anchor (v1.7.5): same snapshot as the QS tile path.
        NightDrainAnchor.record();
        RootShell.run("dumpsys deviceidle force-idle deep");
    }

    /**
     * Best-effort re-assert of GMS targeted ops at census cadence. Verified
     * on-device: something re-grants GMS ops in real time (mode flips back to
     * allow within seconds) - this keeps fighting; the HyperOS probe in the
     * Switchboard tab exists to name the re-granter.
     */
    public static void reassertGmsOps() {
        RootShell.run("cmd appops set com.google.android.gms ACTIVITY_RECOGNITION ignore; "
                + "cmd appops set com.google.android.gms BODY_SENSORS ignore; "
                + "cmd appops set com.google.android.gms WAKE_LOCK ignore; "
                + "cmd appops set com.google.android.gms WIFI_SCAN ignore");
    }

    // F13 (2026-11-13): enforceScreenOffStandby deleted - ACTION_SCREEN_OFF
    // can never reach a manifest-declared receiver (it is a runtime-
    // registered-only broadcast), and if it ever were wired it would spawn
    // ~190 su sessions per screen-off against the documented "NO screen-off
    // re-apply" design (user must never be disturbed mid-consultation).
}
