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

/** The new-thread draft saga's local copy, saved before any network call. */
class LocalDraftStore(
    private val dataStore: DataStore<Preferences>,
    initial: Preferences?,
) : DraftStore {
    private val _pendingDraft = MutableStateFlow(initial?.get(DRAFT_KEY)?.let(::decode))
    override val pendingDraft: StateFlow<NewThreadDraft?> = _pendingDraft.asStateFlow()

    override suspend fun saveDraft(draft: NewThreadDraft) {
        _pendingDraft.value = draft
        dataStore.edit { it[DRAFT_KEY] = encode(draft).toString() }
    }

    override suspend fun clearDraft() {
        _pendingDraft.value = null
        dataStore.edit { it.remove(DRAFT_KEY) }
    }

    companion object {
        private val DRAFT_KEY = stringPreferencesKey("new_thread_draft_v1")

        internal fun encode(d: NewThreadDraft): JsonObject = buildJsonObject {
            put("profileId", d.profileId)
            put("prompt", d.prompt)
            d.provider?.let { put("provider", it) }
            d.model?.let { put("model", it) }
            d.effort?.let { put("effort", it) }
            put("useWorktree", d.useWorktree)
            put("goalObjective", d.goalObjective)
            put("clientActionId", d.clientActionId)
            d.createdThreadId?.let { put("createdThreadId", it) }
        }

        internal fun decode(raw: String): NewThreadDraft? = runCatching {
            val o = ZloJson.instance.parseToJsonElement(raw) as JsonObject
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            NewThreadDraft(
                profileId = s("profileId") ?: "default",
                prompt = s("prompt").orEmpty(),
                provider = s("provider"),
                model = s("model"),
                effort = s("effort"),
                useWorktree = (o["useWorktree"] as? JsonPrimitive)?.booleanOrNull ?: false,
                goalObjective = s("goalObjective").orEmpty(),
                clientActionId = s("clientActionId").orEmpty(),
                createdThreadId = s("createdThreadId"),
            )
        }.getOrNull()
    }
}
