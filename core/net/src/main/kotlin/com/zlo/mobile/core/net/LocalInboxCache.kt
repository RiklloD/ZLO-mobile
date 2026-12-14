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

/**
 * The last `/api/webchat/v2/inbox` JSON per environment, at `filesDir/inbox_cache_<envId>.json`,
 * so a cold start renders threads before the network answers. All I/O on [Dispatchers.IO];
 * writes go through a temp file + rename so a crash never leaves half a snapshot.
 */
class LocalInboxCache(private val directory: File) {
    private fun fileFor(environmentId: String): File {
        val safe = environmentId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(directory, "inbox_cache_$safe.json")
    }

    suspend fun read(environmentId: String): InboxListResponse? = withContext(Dispatchers.IO) {
        val file = fileFor(environmentId)
        if (!file.exists()) return@withContext null
        runCatching {
            ZloJson.instance.decodeFromString(InboxListResponse.serializer(), file.readText())
        }.getOrNull()
    }

    suspend fun writeRaw(environmentId: String, rawJson: String) = withContext(Dispatchers.IO) {
        runCatching {
            directory.mkdirs()
            val target = fileFor(environmentId)
            val tmp = File(directory, target.name + ".tmp")
            tmp.writeText(rawJson)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        }
        Unit
    }

    suspend fun write(environmentId: String, inbox: InboxListResponse) =
        writeRaw(environmentId, ZloJson.instance.encodeToString(InboxListResponse.serializer(), inbox))

    suspend fun delete(environmentId: String) = withContext(Dispatchers.IO) {
        fileFor(environmentId).delete()
        Unit
    }
}
