package com.poco.opthelper.next.core.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Receives com.poco.opthelper.next.ENGINE_UPDATED from harden.sh so the UI can refresh
 * live when the module completes a boot or settle re-check.
 */
class EngineUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_ENGINE_UPDATED) {
            _lastPhase.value = intent.getStringExtra("phase") ?: "UPDATED"
            _eventSeq.value += 1
        }
    }

    companion object {
        const val ACTION_ENGINE_UPDATED = "com.poco.opthelper.next.ENGINE_UPDATED"
        private val _lastPhase = MutableStateFlow<String?>(null)
        val lastPhase: StateFlow<String?> = _lastPhase.asStateFlow()
        private val _eventSeq = MutableStateFlow(0L)
        val eventSeq: StateFlow<Long> = _eventSeq.asStateFlow()
    }
}
