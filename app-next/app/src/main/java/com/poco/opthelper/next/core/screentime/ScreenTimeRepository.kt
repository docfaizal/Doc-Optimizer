package com.poco.opthelper.next.core.screentime

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Process
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.poco.opthelper.next.core.hardware.ApplyResult
import com.poco.opthelper.next.core.hardware.HardwareControlArbiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.ZoneId

/**
 * Zero-drain, on-demand Screen Time repository.
 * - Zero background services, daemons, or accessibility listeners.
 * - Uses coroutines with bounded parallelism (no fresh thread pools per load).
 * - Bounded LruCache for small 96px icon bitmaps (never retains raw Drawables).
 * - All freeze/unfreeze actions routed strictly through HardwareControlArbiter.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenTimeRepository(
    private val context: Context,
    private val arbiter: HardwareControlArbiter? = null
) {
    private data class AppMeta(val label: String, val isSystemApp: Boolean)

    private val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private val packageManager = context.packageManager
    private val ioLimited = Dispatchers.IO.limitedParallelism(4)

    private val metaCache = LruCache<String, AppMeta>(256)
    private val iconCache = LruCache<String, ImageBitmap>(128)

    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun usageAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun cachedIcon(packageName: String): ImageBitmap? = iconCache.get(packageName)

    private fun resolveHomeLauncherPackage(): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return try {
            packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
        } catch (_: Exception) {
            null
        }
    }

    private fun transitionPackages(): Set<String> {
        val home = resolveHomeLauncherPackage()
        return if (home != null) {
            ScreenTimeInsightsCalculator.DEFAULT_TRANSITION_PACKAGES + home
        } else {
            ScreenTimeInsightsCalculator.DEFAULT_TRANSITION_PACKAGES
        }
    }

    fun resolveProtectedPackages(): Set<String> {
        val extras = mutableSetOf<String>()
        resolveHomeLauncherPackage()?.let { extras.add(it) }
        try {
            val sms = android.provider.Telephony.Sms.getDefaultSmsPackage(context)
            if (!sms.isNullOrBlank()) extras.add(sms)
        } catch (_: Exception) {}
        try {
            val dialIntent = Intent(Intent.ACTION_DIAL)
            packageManager.resolveActivity(dialIntent, 0)?.activityInfo?.packageName?.let { extras.add(it) }
        } catch (_: Exception) {}
        try {
            val ime = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            val imePkg = ime?.substringBefore('/')?.trim()
            if (!imePkg.isNullOrBlank()) extras.add(imePkg)
        } catch (_: Exception) {}
        return extras
    }

    suspend fun loadDashboard(range: ScreenTimeRange): ScreenTimeUiState = withContext(Dispatchers.IO) {
        if (!hasUsageAccess()) return@withContext ScreenTimeUiState.NeedsUsageAccess

        try {
            val zone = ZoneId.systemDefault()
            val excluded = buildSet {
                addAll(ScreenTimeAccumulator.DEFAULT_EXCLUDED)
                resolveHomeLauncherPackage()?.let { add(it) }
            }
            val acc = ScreenTimeAccumulator(range.startMs, range.endMs, zone, excluded)
            // Small lookback (6h) catches a session started before midnight without bleeding full days
            val events = usageStatsManager.queryEvents(range.startMs - 6L * 3_600_000L, range.endMs)
            if (events != null) {
                val ev = UsageEvents.Event()
                while (events.hasNextEvent()) {
                    events.getNextEvent(ev)
                    acc.onEvent(ev.eventType, ev.packageName ?: "", ev.timeStamp, ev.className ?: "")
                }
            }
            acc.finish()

            var dataSource = DataSource.USAGE_EVENTS
            val durations = HashMap<String, Long>()
            // Exact to the last second: keep every positive foreground duration so
            // totalScreenTimeMs matches the sum of hourly buckets with zero drift.
            for ((pkg, ms) in acc.appDurationsMs) {
                if (ms > 0L) durations[pkg] = ms
            }

            // Fallback ONLY when UsageEvents returned nothing at all (honestly flagged ESTIMATED)
            if (durations.isEmpty()) {
                val fallback = usageStatsManager.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY,
                    range.startMs,
                    range.endMs
                ) ?: emptyList()
                for (stat in fallback) {
                    val pkg = stat.packageName ?: continue
                    if (pkg in excluded) continue
                    val ms = stat.totalTimeInForeground
                    if (ms > 0L && stat.lastTimeStamp >= range.startMs && stat.firstTimeStamp <= range.endMs) {
                        durations[pkg] = (durations[pkg] ?: 0L) + ms
                    }
                }
                if (durations.isNotEmpty()) dataSource = DataSource.USAGE_STATS_ESTIMATED
            }

            val allPkgs = durations.keys
            preloadMetaAndIcons(allPkgs)

            val totalMs = durations.values.sum()
            val suspendCache = HashMap<String, Boolean>(allPkgs.size)
            for (pkg in allPkgs) {
                suspendCache[pkg] = try {
                    packageManager.isPackageSuspended(pkg)
                } catch (_: Exception) {
                    false
                }
            }

            val apps = durations.entries
                .sortedByDescending { it.value }
                .map { (pkg, ms) ->
                    val meta = metaCache.get(pkg) ?: AppMeta(pkg, false)
                    AppUsageEntry(
                        packageName = pkg,
                        appName = meta.label,
                        durationMs = ms,
                        share = if (totalMs > 0L) (ms.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f,
                        launchCount = acc.appLaunchCounts[pkg] ?: 0,
                        isSystemApp = meta.isSystemApp,
                        isSuspended = suspendCache[pkg] ?: false
                    )
                }

            val maxHour = acc.hourlyDurationsMs.maxOrNull()?.coerceAtLeast(1L) ?: 1L
            val hourlyBuckets = (0..23).map { h ->
                val hTotal = acc.hourlyDurationsMs[h]
                val hApps = acc.hourlyAppDurationsMs[h].entries
                    .sortedByDescending { it.value }
                    .map { (pkg, ms) ->
                        val meta = metaCache.get(pkg) ?: AppMeta(pkg, false)
                        AppUsageEntry(
                            packageName = pkg,
                            appName = meta.label,
                            durationMs = ms,
                            share = if (hTotal > 0L) (ms.toFloat() / hTotal.toFloat()).coerceIn(0f, 1f) else 0f,
                            // Accurate PER-HOUR launch count (fixes FrostTime whole-day count bug)
                            launchCount = acc.hourlyAppLaunches[h][pkg] ?: 0,
                            isSystemApp = meta.isSystemApp,
                            isSuspended = suspendCache[pkg] ?: false
                        )
                    }
                HourlyBucket(
                    hour = h,
                    durationMs = hTotal,
                    barFraction = (hTotal.toFloat() / maxHour.toFloat()).coerceIn(0f, 1f),
                    unlockCount = acc.hourlyUnlocks[h],
                    topApps = hApps
                )
            }

            val insights = ScreenTimeInsightsCalculator.compute(
                intervals = acc.intervals,
                hourlyDurationsMs = acc.hourlyDurationsMs,
                totalScreenTimeMs = totalMs,
                apps = apps,
                transitionPackages = transitionPackages()
            )

            ScreenTimeUiState.Ready(
                ScreenTimeDashboard(
                    range = range,
                    dataSource = dataSource,
                    totalScreenTimeMs = totalMs,
                    unlockCount = acc.unlockCount,
                    appOpenCount = acc.appOpenCount,
                    hourlyBuckets = hourlyBuckets,
                    apps = apps,
                    insights = insights
                )
            )
        } catch (e: Exception) {
            ScreenTimeUiState.Error(e.message ?: "Failed to read usage events")
        }
    }

    suspend fun setAppSuspended(
        packageName: String,
        suspend: Boolean,
        protectedExtras: Set<String> = emptySet()
    ): ApplyResult {
        val arb = arbiter ?: return ApplyResult.Error(packageName, "HardwareControlArbiter unavailable")
        val dynamicProtected = resolveProtectedPackages() + protectedExtras
        return arb.setPackageSuspended(packageName, suspend, dynamicProtected)
    }

    private suspend fun preloadMetaAndIcons(packages: Collection<String>) = coroutineScope {
        packages.map { pkg ->
            async(ioLimited) {
                if (metaCache.get(pkg) == null) {
                    try {
                        val info = packageManager.getApplicationInfo(pkg, 0)
                        val label = packageManager.getApplicationLabel(info).toString()
                        val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                        metaCache.put(pkg, AppMeta(label, isSys))
                        if (iconCache.get(pkg) == null) {
                            val bmp = packageManager.getApplicationIcon(info).toBitmap(96, 96).asImageBitmap()
                            iconCache.put(pkg, bmp)
                        }
                    } catch (_: Exception) {
                        // Safe default: treat unknown/unresolvable packages as system so Freeze is hidden
                        metaCache.put(pkg, AppMeta(pkg, true))
                    }
                }
            }
        }.awaitAll()
    }
}
