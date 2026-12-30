package com.poco.opthelper.next.core.receivers

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.poco.opthelper.next.MainActivity
import com.poco.opthelper.next.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Receives com.poco.opthelper.next.ENGINE_UPDATED from harden.sh so the UI can refresh
 * live AND post a single clean summary notification when AppOps/boot enforcement completes.
 * Zero background service, zero alarms.
 */
class EngineUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ENGINE_UPDATED) return
        val phase = intent.getStringExtra("phase") ?: "UPDATED"
        _lastPhase.value = phase
        _eventSeq.value += 1

        if (phase == "STATUS_ONLY") return
        val applied = intent.getIntExtra("applied", -1)
        val drifted = intent.getIntExtra("drifted", -1)
        val halOwned = intent.getIntExtra("hal_owned", 0)
        val elapsedSec = intent.getIntExtra("elapsed_sec", 0)
        postEngineNotification(context, phase, applied, drifted, halOwned, elapsedSec)
    }

    private fun postEngineNotification(
        context: Context,
        phase: String,
        applied: Int,
        drifted: Int,
        halOwned: Int,
        elapsedSec: Int
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "AppOps & Boot Status",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Summary when module-led AppOps/boot enforcement finishes"
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)

        val title = when (phase) {
            "BOOT_SETTLED" -> "Doc Optimizer — Boot Settled"
            "NOW_COMPLETE" -> "Doc Optimizer — AppOps Applied"
            "DELTA_COMPLETE" -> "Doc Optimizer — Drift Re-asserted"
            else -> "Doc Optimizer — Engine Updated"
        }
        val body = buildString {
            if (applied >= 0 && drifted >= 0) {
                append("$applied applied • $drifted drifted")
                if (halOwned > 0) append(" • $halOwned HAL-owned")
            } else {
                append("Phase: $phase")
            }
            if (elapsedSec > 0) append(" (${elapsedSec}s)")
            if (phase == "BOOT_SETTLED") append(" — ready to scan")
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_night_doze_moon)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        nm.notify(NOTIF_ID, notif)
    }

    companion object {
        const val ACTION_ENGINE_UPDATED = "com.poco.opthelper.next.ENGINE_UPDATED"
        private const val CHANNEL_ID = "doc_optimizer_engine"
        private const val NOTIF_ID = 4101
        private val _lastPhase = MutableStateFlow<String?>(null)
        val lastPhase: StateFlow<String?> = _lastPhase.asStateFlow()
        private val _eventSeq = MutableStateFlow(0L)
        val eventSeq: StateFlow<Long> = _eventSeq.asStateFlow()
    }
}
