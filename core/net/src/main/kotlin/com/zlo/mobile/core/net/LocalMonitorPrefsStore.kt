package com.zlo.mobile.core.net

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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
    private val dataStore: DataStore<Preferences>,
    initial: Preferences?,
) : MonitorPreferencesStore {
    private val _preferences = MutableStateFlow(initial?.let(::read) ?: MonitorPreferences())
    override val preferences: StateFlow<MonitorPreferences> = _preferences.asStateFlow()
    private val mutex = Mutex()

    override suspend fun update(transform: (MonitorPreferences) -> MonitorPreferences) {
        mutex.withLock {
            val next = transform(_preferences.value)
            _preferences.value = next
            dataStore.edit {
                it[MONITOR_ENABLED] = next.backgroundMonitorEnabled
                it[NOTIFY_NEEDS_INPUT] = next.notifyNeedsInput
                it[NOTIFY_DONE] = next.notifyDone
                it[NOTIFY_FAILED] = next.notifyFailed
            }
        }
    }

    private companion object {
        val MONITOR_ENABLED = booleanPreferencesKey("monitor_background_enabled")
        val NOTIFY_NEEDS_INPUT = booleanPreferencesKey("monitor_notify_needs_input")
        val NOTIFY_DONE = booleanPreferencesKey("monitor_notify_done")
        val NOTIFY_FAILED = booleanPreferencesKey("monitor_notify_failed")

        fun read(p: Preferences) = MonitorPreferences(
            backgroundMonitorEnabled = p[MONITOR_ENABLED] ?: false,
            notifyNeedsInput = p[NOTIFY_NEEDS_INPUT] ?: true,
            notifyDone = p[NOTIFY_DONE] ?: true,
            notifyFailed = p[NOTIFY_FAILED] ?: true,
        )
    }
}
