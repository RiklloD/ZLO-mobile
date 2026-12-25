package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.DraftStore
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.MonitorPreferences
import com.zlo.mobile.core.model.MonitorPreferencesStore
import com.zlo.mobile.core.model.NewThreadDraft
import com.zlo.mobile.core.model.ZloJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File

/** Background-monitor and notification switches. */
class LocalMonitorPrefsStore(
    private val prefs: PrefsFile,
) : MonitorPreferencesStore {
    private val _preferences = MutableStateFlow(read(prefs))
    override val preferences: StateFlow<MonitorPreferences> = _preferences.asStateFlow()
    private val mutex = Mutex()

    override suspend fun update(transform: (MonitorPreferences) -> MonitorPreferences) {
        mutex.withLock {
            val next = transform(_preferences.value)
            _preferences.value = next
            prefs.edit {
                it[MONITOR_ENABLED] = next.backgroundMonitorEnabled
                it[NOTIFY_NEEDS_INPUT] = next.notifyNeedsInput
                it[NOTIFY_DONE] = next.notifyDone
                it[NOTIFY_FAILED] = next.notifyFailed
            }
        }
    }

    private companion object {
        val MONITOR_ENABLED = "monitor_background_enabled"
        val NOTIFY_NEEDS_INPUT = "monitor_notify_needs_input"
        val NOTIFY_DONE = "monitor_notify_done"
        val NOTIFY_FAILED = "monitor_notify_failed"

        fun read(p: PrefsFile) = MonitorPreferences(
            backgroundMonitorEnabled = p.boolean(MONITOR_ENABLED) ?: false,
            notifyNeedsInput = p.boolean(NOTIFY_NEEDS_INPUT) ?: true,
            notifyDone = p.boolean(NOTIFY_DONE) ?: true,
            notifyFailed = p.boolean(NOTIFY_FAILED) ?: true,
        )
    }
}
