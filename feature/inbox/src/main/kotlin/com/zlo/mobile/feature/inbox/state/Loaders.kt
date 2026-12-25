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

/** Only composed rows load previews. Leaving the viewport cancels queued work. */
class ReasonPreviewLoader(private val repository: ZloRepository) {
    private val semaphore = Semaphore(3)

    suspend fun load(row: InboxRow): String? = semaphore.withPermit {
        withContext(Dispatchers.IO) {
            if (row.isLiveWorking) {
                repository.getThreadTasks(row.threadId).getOrNull()?.let { tasks ->
                    ReasonPreview.fromTasks(tasks.tasks)?.let { return@withContext it }
                }
            }
            val page = repository.fetchTimeline(row.threadId, limit = 12).getOrNull()
            val text = page?.let { ReasonPreview.fromTimeline(it.messages, preferQuestion = row.isNeedsInput) }
            if (text != null || !row.isNeedsInput) text
            else repository.getThreadTasks(row.threadId).getOrNull()?.let { ReasonPreview.fromTasks(it.tasks) }
        }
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

    /** Another computer's profiles may carry the same ids. */
    fun clear() {
        synchronized(attempted) { attempted.clear() }
        _icons.value = emptyMap()
    }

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
