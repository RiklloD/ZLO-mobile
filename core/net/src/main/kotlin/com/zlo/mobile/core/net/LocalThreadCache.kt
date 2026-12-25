package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.TimelinePage
import com.zlo.mobile.core.model.ZloJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The newest page of the conversations the person is likely to open, so that one is there the moment
 * it is tapped. A copy only: the computer's answer always takes its place. The latest [KEEP] of each
 * computer, in `cacheDir`, where Android may take them back.
 */
class LocalThreadCache(private val directory: File) {
    private fun String.safe() = replace(UNSAFE, "_").take(120)
    private fun folder(environmentId: String) = File(directory, "threads/${environmentId.safe()}")

    suspend fun read(environmentId: String, threadId: String): TimelinePage? = withContext(Dispatchers.IO) {
        val file = File(folder(environmentId), threadId.safe())
        if (!file.exists()) null
        else runCatching { ZloJson.instance.decodeFromString(TimelinePage.serializer(), file.readText()) }.getOrNull()
    }

    /** When it was last kept, or 0. */
    fun keptAt(environmentId: String, threadId: String): Long = File(folder(environmentId), threadId.safe()).lastModified()

    suspend fun write(environmentId: String, threadId: String, page: TimelinePage) = withContext(Dispatchers.IO) {
        runCatching {
            val folder = folder(environmentId).apply { mkdirs() }
            val text = ZloJson.instance.encodeToString(TimelinePage.serializer(), page)
            if (text.length > MOST) return@runCatching
            val fresh = File(folder, threadId.safe() + ".tmp")
            fresh.writeText(text)
            fresh.renameTo(File(folder, threadId.safe()))
            folder.listFiles()?.takeIf { it.size > KEEP }?.sortedBy { it.lastModified() }?.dropLast(KEEP)?.forEach { it.delete() }
        }
        Unit
    }

    suspend fun forget(environmentId: String, threadId: String? = null) = withContext(Dispatchers.IO) {
        val folder = folder(environmentId)
        if (threadId == null) folder.deleteRecursively() else File(folder, threadId.safe()).delete()
        Unit
    }

    private companion object {
        const val KEEP = 40
        const val MOST = 1_500_000
        val UNSAFE = Regex("[^A-Za-z0-9._-]")
    }
}
