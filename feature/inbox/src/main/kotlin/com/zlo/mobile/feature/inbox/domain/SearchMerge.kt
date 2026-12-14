package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.HistorySearchHit
import com.zlo.mobile.core.model.InboxRow

data class SearchResultItem(
    val threadId: String,
    val title: String,
    /** Full-text snippet from the backend, when it matched message content. */
    val snippet: String?,
    val profileId: String?,
    /** The cached inbox row, when the thread is in the local snapshot. */
    val row: InboxRow?,
    val fromBackend: Boolean,
)

object SearchMerge {

    /**
     * Local title matches first (instant), then backend full-text hits that add new
     * threads. Backend hits for threads already listed only contribute their snippet.
     * Hits for threads that aren't cached can't be classified, so they're dropped
     * when a state filter (Pinned, Snoozed, ...) is active.
     */
    fun merge(
        local: List<InboxRow>,
        remote: List<HistorySearchHit>,
        rowsById: Map<String, InboxRow>,
        filter: ArchiveFilter,
        profileFilter: String?,
    ): List<SearchResultItem> {
        val snippets = HashMap<String, String>()
        for (hit in remote) {
            val s = hit.snippet?.trim()
            if (hit.threadId.isNotBlank() && !s.isNullOrEmpty()) snippets.putIfAbsent(hit.threadId, s)
        }
        val out = ArrayList<SearchResultItem>(local.size + remote.size)
        val seen = HashSet<String>(local.size * 2)
        for (row in local) {
            if (!seen.add(row.threadId)) continue
            out += SearchResultItem(
                threadId = row.threadId,
                title = row.displayTitle,
                snippet = snippets[row.threadId],
                profileId = row.profileId,
                row = row,
                fromBackend = false,
            )
        }
        for (hit in remote) {
            if (hit.threadId.isBlank() || !seen.add(hit.threadId)) continue
            val row = rowsById[hit.threadId]
            if (row != null) {
                if (!InboxOrganizer.matchesArchiveFilter(row, filter)) continue
                if (profileFilter != null && row.profileId != profileFilter) continue
            } else {
                if (filter != ArchiveFilter.ALL) continue
                if (profileFilter != null && hit.profileId != profileFilter) continue
            }
            out += SearchResultItem(
                threadId = hit.threadId,
                title = row?.displayTitle ?: hit.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled thread",
                snippet = hit.snippet?.trim()?.takeIf { it.isNotEmpty() },
                profileId = row?.profileId ?: hit.profileId,
                row = row,
                fromBackend = true,
            )
        }
        return out
    }
}
