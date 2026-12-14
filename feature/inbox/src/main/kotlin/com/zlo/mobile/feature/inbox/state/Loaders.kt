package com.zlo.mobile.feature.inbox.state

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.ZloRepository
import com.zlo.mobile.feature.inbox.domain.ReasonPreview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Lazily fetches a one-line "why it needs you" preview for NEEDS_INPUT threads that
 * have no agent request. At most [maxConcurrent] fetches run at once, and each
 * thread is fetched once per `lastActivityAt` (so a new question refreshes it).
 */
class ReasonPreviewLoader(
    private val scope: CoroutineScope,
    private val repository: ZloRepository,
    maxConcurrent: Int = 3,
) {
    private val semaphore = Semaphore(maxConcurrent)
    private val attempted = HashMap<String, Long>()
    private val _previews = MutableStateFlow<Map<String, String>>(emptyMap())
    val previews: StateFlow<Map<String, String>> = _previews.asStateFlow()

    fun request(rows: List<InboxRow>) {
        for (row in rows) {
            val id = row.threadId
            val isNew = synchronized(attempted) {
                attempted.put(id, row.lastActivityAt) != row.lastActivityAt
            }
            if (!isNew) continue
            scope.launch {
                semaphore.withPermit {
                    val text = withContext(Dispatchers.IO) { load(id) }
                    if (text != null) _previews.update { it + (id to text) }
                }
            }
        }
    }

    private suspend fun load(threadId: String): String? {
        repository.fetchTimeline(threadId, limit = 12).getOrNull()?.let { page ->
            ReasonPreview.fromTimeline(page.messages)?.let { return it }
        }
        return repository.getThreadTasks(threadId).getOrNull()?.let { ReasonPreview.fromTasks(it.tasks) }
    }
}

/** Fetches and decodes profile icons once per (profile, revision). */
class ProfileIconLoader(
    private val scope: CoroutineScope,
    private val repository: ZloRepository,
) {
    private val attempted = HashSet<String>()
    private val _icons = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    val icons: StateFlow<Map<String, ImageBitmap>> = _icons.asStateFlow()

    fun request(profileId: String, revision: String?) {
        if (revision.isNullOrBlank()) return
        val key = "$profileId@$revision"
        synchronized(attempted) { if (!attempted.add(key)) return }
        scope.launch {
            val icon = repository.fetchProfileIcon(profileId).getOrNull() ?: return@launch
            if (!icon.mime.startsWith("image/") || icon.mime.contains("svg")) return@launch
            val bitmap = withContext(Dispatchers.Default) {
                runCatching {
                    val bytes = Base64.decode(icon.dataBase64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            } ?: return@launch
            _icons.update { it + (profileId to bitmap) }
        }
    }
}
