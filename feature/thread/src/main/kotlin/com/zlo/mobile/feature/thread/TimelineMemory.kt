package com.zlo.mobile.feature.thread

import com.zlo.mobile.core.model.TimelineMessage
import com.zlo.mobile.core.model.TimelineSteerMark

/**
 * The last transcript each recently opened thread showed, kept in memory so reopening a
 * thread paints at once while the network catches up. A cache only: the server's answer
 * always replaces it, and it never outlives the process.
 */
internal object TimelineMemory {
    data class Snapshot(
        val title: String?,
        val messages: List<TimelineMessage>,
        val steerMarks: List<TimelineSteerMark>,
        val olderCursor: String?,
    )

    private const val MAX_THREADS = 24

    private val entries = object : LinkedHashMap<String, Snapshot>(MAX_THREADS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Snapshot>?): Boolean =
            size > MAX_THREADS
    }

    fun get(threadId: String): Snapshot? = synchronized(entries) { entries[threadId] }

    fun put(threadId: String, data: ThreadData) {
        if (!data.loaded || data.messages.isEmpty()) return
        synchronized(entries) {
            entries[threadId] = Snapshot(data.title, data.messages, data.steerMarks, data.olderCursor)
        }
    }

    fun clear() = synchronized(entries) { entries.clear() }
}
