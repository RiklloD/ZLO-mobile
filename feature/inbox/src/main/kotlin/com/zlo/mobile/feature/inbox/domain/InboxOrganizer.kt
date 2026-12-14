package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxProfile
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.InboxStatus

/**
 * One thread in the inbox plus the subagent threads folded under it.
 *
 * [needsInputChildCount] and [runningChildCount] count all descendants (not just
 * direct children), so a collapsed parent can say "3 subagents · 1 needs you"
 * even when the waiting thread is a grandchild.
 */
data class InboxThreadNode(
    val row: InboxRow,
    val children: List<InboxThreadNode> = emptyList(),
    val needsInputChildCount: Int = 0,
    val runningChildCount: Int = 0,
    /** True when the row has a parent that isn't visible here, so it was promoted to the top level. */
    val isOrphanedSubagent: Boolean = false,
) {
    val threadId: String get() = row.threadId
    val hasChildren: Boolean get() = children.isNotEmpty()

    /** Total number of descendants. */
    val descendantCount: Int
        get() = children.sumOf { 1 + it.descendantCount }

    /** "2 subagents · 1 needs you", or null when there are no children. */
    val subagentSummary: String?
        get() {
            val total = descendantCount
            if (total == 0) return null
            val parts = mutableListOf(if (total == 1) "1 subagent" else "$total subagents")
            if (needsInputChildCount > 0) parts += "$needsInputChildCount needs you"
            if (runningChildCount > 0) parts += "$runningChildCount running"
            return parts.joinToString(" · ")
        }
}

/**
 * A card in the Needs You section. A card is either a thread (possibly a subagent,
 * shown with its parent's title as a breadcrumb) or an agent request with no visible thread.
 */
data class NeedsYouItem(
    val key: String,
    val row: InboxRow?,
    val node: InboxThreadNode?,
    val parentTitle: String?,
    val requests: List<AgentRequestItem>,
) {
    val threadId: String? get() = row?.threadId ?: requests.firstOrNull()?.threadId
    val isSubagent: Boolean get() = row?.parentThreadId != null
}

data class ProfileChip(
    val profileId: String,
    val displayName: String,
    val needsInputCount: Int,
    val runningCount: Int,
    val unreadCount: Int,
)

data class InboxSections(
    val needsYou: List<NeedsYouItem> = emptyList(),
    val pinned: List<InboxThreadNode> = emptyList(),
    val running: List<InboxThreadNode> = emptyList(),
    /** Ready & Active, already narrowed by the profile filter. */
    val ready: List<InboxThreadNode> = emptyList(),
    val profileChips: List<ProfileChip> = emptyList(),
    val profileFilter: String? = null,
    val profileNames: Map<String, String> = emptyMap(),
    /** Rows that aren't settled or snoozed, before the profile filter. */
    val activeCount: Int = 0,
    val snoozedCount: Int = 0,
    /** Visible rows (any depth) that are WORKING or BACKGROUND; drives the 1s elapsed ticker. */
    val liveCount: Int = 0,
) {
    val isEmpty: Boolean
        get() = needsYou.isEmpty() && pinned.isEmpty() && running.isEmpty() && ready.isEmpty()

    val hasRunning: Boolean get() = liveCount > 0
}

/** Optimistic local edit applied on top of the server snapshot until the server catches up. */
data class RowPatch(
    val state: InboxState? = null,
    val snoozeUntil: Long? = null,
    val deleted: Boolean = false,
    /** Clears a DONE/WOKE "unread" status after a VISIT. */
    val markRead: Boolean = false,
)

enum class ArchiveFilter(val label: String) {
    ALL("All"),
    PINNED("Pinned"),
    SNOOZED("Snoozed"),
    SETTLED("Settled"),
    AUTOMATIONS("Automations"),
}

enum class ProfileSegment(val label: String) {
    ACTIVE("Active"),
    PINNED("Pinned"),
    SETTLED("Settled"),
}

/**
 * Pure, allocation-conscious inbox organizer. Nothing here touches Android, so it is
 * unit-tested directly and is safe to call from [kotlinx.coroutines.Dispatchers.Default].
 */
object InboxOrganizer {

    const val MAX_PROFILE_CHIPS = 8

    private val READY_STATUSES = setOf(
        InboxStatus.DONE,
        InboxStatus.WOKE,
        InboxStatus.FAILED,
        InboxStatus.INTERRUPTED,
        InboxStatus.LIMITED,
    )

    fun isSettled(row: InboxRow): Boolean = row.state == InboxState.SETTLED
    fun isSnoozed(row: InboxRow): Boolean = row.state == InboxState.SNOOZED
    fun isPinned(row: InboxRow): Boolean = row.state == InboxState.PINNED
    fun isUnread(row: InboxRow): Boolean = row.status == InboxStatus.DONE || row.status == InboxStatus.WOKE

    fun isPendingRequest(request: AgentRequestItem): Boolean =
        request.status.isBlank() || request.status.equals("pending", ignoreCase = true)

    /** Applies optimistic [patches] to [rows]. Returns [rows] itself when there's nothing to apply. */
    fun applyPatches(rows: List<InboxRow>, patches: Map<String, RowPatch>): List<InboxRow> {
        if (patches.isEmpty()) return rows
        val out = ArrayList<InboxRow>(rows.size)
        for (row in rows) {
            val patch = patches[row.threadId]
            if (patch == null) {
                out += row
                continue
            }
            if (patch.deleted) continue
            var next = row
            if (patch.state != null) {
                next = next.copy(
                    state = patch.state,
                    snoozeUntil = if (patch.state == InboxState.SNOOZED) patch.snoozeUntil else null,
                    settledAt = if (patch.state == InboxState.SETTLED) {
                        next.settledAt ?: System.currentTimeMillis()
                    } else {
                        null
                    },
                )
            }
            if (patch.markRead && isUnread(next)) next = next.copy(status = null)
            out += next
        }
        return out
    }

    /**
     * Drops patches the server snapshot already reflects, so a later server change
     * isn't masked by a stale optimistic edit.
     */
    fun prunePatches(rows: List<InboxRow>, patches: Map<String, RowPatch>): Map<String, RowPatch> {
        if (patches.isEmpty()) return patches
        val byId = HashMap<String, InboxRow>(patches.size * 2)
        for (row in rows) if (row.threadId in patches) byId[row.threadId] = row
        return patches.filter { (id, patch) ->
            val row = byId[id]
            when {
                patch.deleted -> row != null
                row == null -> false
                patch.state != null && row.state != patch.state -> true
                patch.markRead && isUnread(row) -> true
                else -> false
            }
        }
    }

    /**
     * Builds a parent→children forest from [rows]. A row folds under its parent only
     * when the parent is also in [rows]; otherwise it's promoted to a root and flagged
     * [InboxThreadNode.isOrphanedSubagent]. Parent cycles are broken by promoting
     * every member of the cycle.
     */
    fun buildForest(rows: List<InboxRow>): List<InboxThreadNode> {
        if (rows.isEmpty()) return emptyList()
        val byId = HashMap<String, InboxRow>(rows.size * 2)
        for (row in rows) byId[row.threadId] = row

        // Effective parent: only when the parent is present and isn't the row itself.
        val effectiveParent = HashMap<String, String>()
        for (row in rows) {
            val pid = row.parentThreadId ?: continue
            if (pid != row.threadId && byId.containsKey(pid)) effectiveParent[row.threadId] = pid
        }
        breakCycles(effectiveParent)

        val childrenOf = HashMap<String, MutableList<InboxRow>>()
        val roots = ArrayList<InboxRow>()
        for (row in rows) {
            val pid = effectiveParent[row.threadId]
            if (pid == null) roots += row else childrenOf.getOrPut(pid) { ArrayList(2) } += row
        }

        fun build(row: InboxRow, isRoot: Boolean): InboxThreadNode {
            val kids = childrenOf[row.threadId]
            if (kids.isNullOrEmpty()) {
                return InboxThreadNode(
                    row = row,
                    isOrphanedSubagent = isRoot && row.parentThreadId != null,
                )
            }
            val childNodes = kids.sortedWith(CHILD_ORDER).map { build(it, isRoot = false) }
            var needs = 0
            var running = 0
            for (child in childNodes) {
                if (child.row.isNeedsInput) needs++
                if (child.row.isLiveWorking) running++
                needs += child.needsInputChildCount
                running += child.runningChildCount
            }
            return InboxThreadNode(
                row = row,
                children = childNodes,
                needsInputChildCount = needs,
                runningChildCount = running,
                isOrphanedSubagent = isRoot && row.parentThreadId != null,
            )
        }
        return roots.map { build(it, isRoot = true) }
    }

    private fun breakCycles(parent: HashMap<String, String>) {
        // 0 = unvisited, 1 = on current path, 2 = done
        val mark = HashMap<String, Int>(parent.size * 2)
        val inCycle = HashSet<String>()
        for (start in parent.keys.toList()) {
            if (mark[start] == 2) continue
            val path = ArrayList<String>()
            var cur: String? = start
            while (cur != null && mark[cur] != 2) {
                if (mark[cur] == 1) {
                    val idx = path.indexOf(cur)
                    inCycle.addAll(path.subList(idx, path.size))
                    break
                }
                mark[cur] = 1
                path += cur
                cur = parent[cur]
            }
            for (p in path) mark[p] = 2
        }
        for (id in inCycle) parent.remove(id)
    }

    /** Needs input first, then running, then most recent. */
    private val CHILD_ORDER: Comparator<InboxRow> = compareBy<InboxRow> {
        when {
            it.isNeedsInput -> 0
            it.isLiveWorking -> 1
            else -> 2
        }
    }.thenByDescending { it.lastActivityAt }

    private val RECENT_FIRST: Comparator<InboxThreadNode> =
        compareByDescending<InboxThreadNode> { it.row.lastActivityAt }.thenBy { it.row.threadId }

    /**
     * Splits the inbox into Needs You / Pinned / Running Now / Ready & Active.
     *
     * - Settled rows never appear. Snoozed rows appear only when they need input.
     * - Every non-settled NEEDS_INPUT row is in Needs You, including subagents folded
     *   under a parent (which also count toward the parent's badge).
     * - A pending agent request pulls its thread into Needs You. Requests with no
     *   visible thread get their own card.
     * - [profileFilter] narrows only Ready & Active. Needs You is never filtered.
     */
    fun organize(
        inbox: InboxListResponse,
        requests: List<AgentRequestItem> = emptyList(),
        profileFilter: String? = null,
        patches: Map<String, RowPatch> = emptyMap(),
    ): InboxSections {
        val rows = applyPatches(inbox.rows, patches)
        val profileNames = profileNameMap(inbox.profiles)

        val visible = ArrayList<InboxRow>(rows.size)
        var snoozed = 0
        var live = 0
        for (row in rows) {
            when {
                isSettled(row) -> Unit
                isSnoozed(row) -> snoozed++
                else -> {
                    visible += row
                    if (row.isLiveWorking) live++
                }
            }
        }
        val forest = buildForest(visible)
        val byId = HashMap<String, InboxRow>(rows.size * 2)
        for (row in rows) byId[row.threadId] = row

        val pendingRequests = requests.filter(::isPendingRequest)
        val requestsByThread = HashMap<String, MutableList<AgentRequestItem>>()
        val unmatchedRequests = ArrayList<AgentRequestItem>()
        for (req in pendingRequests) {
            val tid = req.threadId
            val row = tid?.let { byId[it] }
            if (row == null || isSettled(row)) {
                unmatchedRequests += req
            } else {
                requestsByThread.getOrPut(tid) { ArrayList(1) } += req
            }
        }

        // Needs You: every node in the forest (any depth) that needs input or has a request,
        // plus snoozed rows that need input.
        val needsYou = ArrayList<NeedsYouItem>()
        val nodeById = HashMap<String, InboxThreadNode>(visible.size * 2)
        fun index(node: InboxThreadNode) {
            nodeById[node.threadId] = node
            node.children.forEach(::index)
        }
        forest.forEach(::index)

        fun needsYouItemFor(row: InboxRow, node: InboxThreadNode?): NeedsYouItem {
            val parentTitle = row.parentThreadId?.let { byId[it]?.displayTitle }
            return NeedsYouItem(
                key = "needs:${row.threadId}",
                row = row,
                node = node,
                parentTitle = parentTitle,
                requests = requestsByThread[row.threadId].orEmpty(),
            )
        }
        for (row in visible) {
            if (row.isNeedsInput || requestsByThread.containsKey(row.threadId)) {
                needsYou += needsYouItemFor(row, nodeById[row.threadId])
            }
        }
        for (row in rows) {
            if (isSnoozed(row) && (row.isNeedsInput || requestsByThread.containsKey(row.threadId))) {
                needsYou += needsYouItemFor(row, InboxThreadNode(row))
            }
        }
        needsYou.sortWith(compareByDescending<NeedsYouItem> { it.row?.lastActivityAt ?: 0L }.thenBy { it.key })
        for (req in unmatchedRequests) {
            needsYou += NeedsYouItem(
                key = "request:${req.id}",
                row = null,
                node = null,
                parentTitle = null,
                requests = listOf(req),
            )
        }

        val pinned = ArrayList<InboxThreadNode>()
        val running = ArrayList<InboxThreadNode>()
        val readyAll = ArrayList<InboxThreadNode>()
        for (node in forest) {
            val row = node.row
            when {
                isPinned(row) -> pinned += node
                row.isNeedsInput || requestsByThread.containsKey(row.threadId) -> Unit // lives in Needs You
                row.isLiveWorking -> running += node
                else -> readyAll += node
            }
        }
        pinned.sortWith(RECENT_FIRST)
        running.sortWith(
            compareBy<InboxThreadNode> { it.row.workingSince ?: Long.MAX_VALUE }
                .thenByDescending { it.row.lastActivityAt }
                .thenBy { it.row.threadId },
        )
        readyAll.sortWith(RECENT_FIRST)

        val chips = profileChips(visible, inbox.profiles, profileNames, profileFilter)
        val ready = if (profileFilter == null) readyAll else readyAll.filter { it.row.profileId == profileFilter }

        return InboxSections(
            needsYou = needsYou,
            pinned = pinned,
            running = running,
            ready = ready,
            profileChips = chips,
            profileFilter = profileFilter,
            profileNames = profileNames,
            activeCount = visible.size,
            snoozedCount = snoozed,
            liveCount = live,
        )
    }

    /** True for statuses the Ready section treats as "finished, look at me". */
    fun isReadyStatus(status: InboxStatus?): Boolean = status in READY_STATUSES

    fun profileNameMap(profiles: List<InboxProfile>): Map<String, String> {
        val map = HashMap<String, String>(profiles.size * 2)
        for (p in profiles) map[p.profileId] = p.displayName
        return map
    }

    /**
     * Profiles that have visible threads, most recently used first, capped at
     * [MAX_PROFILE_CHIPS]. The selected profile is always kept.
     */
    fun profileChips(
        visible: List<InboxRow>,
        profiles: List<InboxProfile>,
        names: Map<String, String> = profileNameMap(profiles),
        selected: String? = null,
    ): List<ProfileChip> {
        class Acc(var needs: Int = 0, var running: Int = 0, var unread: Int = 0, var latest: Long = 0L)
        val acc = LinkedHashMap<String, Acc>()
        for (row in visible) {
            val a = acc.getOrPut(row.profileId) { Acc() }
            if (row.isNeedsInput) a.needs++
            if (row.isLiveWorking) a.running++
            if (isUnread(row)) a.unread++
            if (row.lastActivityAt > a.latest) a.latest = row.lastActivityAt
        }
        val lastUsed = HashMap<String, Long>()
        for (p in profiles) p.lastUsedAt?.let { lastUsed[p.profileId] = it }
        val ordered = acc.entries.sortedWith(
            compareByDescending<Map.Entry<String, Acc>> { maxOf(lastUsed[it.key] ?: 0L, it.value.latest) }
                .thenBy { it.key },
        )
        val chosen = ordered.take(MAX_PROFILE_CHIPS).toMutableList()
        if (selected != null && chosen.none { it.key == selected }) {
            ordered.firstOrNull { it.key == selected }?.let { chosen += it }
        }
        val chips = chosen.map { (id, a) ->
            ProfileChip(
                profileId = id,
                displayName = names[id] ?: id,
                needsInputCount = a.needs,
                runningCount = a.running,
                unreadCount = a.unread,
            )
        }
        if (selected != null && chips.none { it.profileId == selected }) {
            return chips + ProfileChip(selected, names[selected] ?: selected, 0, 0, 0)
        }
        return chips
    }

    /**
     * A profile's own threads for one [segment], with the same subagent folding as
     * the inbox. Active is sorted needs-input first, then running, then most recent.
     * Settled is sorted by most recently settled.
     */
    fun organizeProfile(
        rows: List<InboxRow>,
        profileId: String,
        segment: ProfileSegment,
        patches: Map<String, RowPatch> = emptyMap(),
    ): List<InboxThreadNode> {
        val patched = applyPatches(rows, patches)
        val mine = patched.filter { it.profileId == profileId }
        val inSegment = mine.filter {
            when (segment) {
                ProfileSegment.ACTIVE -> !isSettled(it) && !isPinned(it)
                ProfileSegment.PINNED -> isPinned(it)
                ProfileSegment.SETTLED -> isSettled(it)
            }
        }
        val forest = buildForest(inSegment)
        return when (segment) {
            ProfileSegment.SETTLED -> forest.sortedWith(
                compareByDescending<InboxThreadNode> { it.row.settledAt ?: it.row.lastActivityAt }
                    .thenBy { it.row.threadId },
            )
            else -> forest.sortedWith(
                compareBy<InboxThreadNode> {
                    when {
                        it.row.isNeedsInput || it.needsInputChildCount > 0 -> 0
                        it.row.isLiveWorking -> 1
                        else -> 2
                    }
                }.then(RECENT_FIRST),
            )
        }
    }

    /** Segment counts for one profile, for the segmented control labels. */
    fun profileSegmentCounts(
        rows: List<InboxRow>,
        profileId: String,
        patches: Map<String, RowPatch> = emptyMap(),
    ): Map<ProfileSegment, Int> {
        var active = 0
        var pinned = 0
        var settled = 0
        for (row in applyPatches(rows, patches)) {
            if (row.profileId != profileId) continue
            when {
                isSettled(row) -> settled++
                isPinned(row) -> pinned++
                else -> active++
            }
        }
        return mapOf(
            ProfileSegment.ACTIVE to active,
            ProfileSegment.PINNED to pinned,
            ProfileSegment.SETTLED to settled,
        )
    }

    fun matchesArchiveFilter(row: InboxRow, filter: ArchiveFilter): Boolean = when (filter) {
        ArchiveFilter.ALL -> true
        ArchiveFilter.PINNED -> isPinned(row)
        ArchiveFilter.SNOOZED -> isSnoozed(row)
        ArchiveFilter.SETTLED -> isSettled(row)
        ArchiveFilter.AUTOMATIONS -> row.automation
    }

    /**
     * Instant local search over every cached row, settled ones included. Every
     * whitespace-separated term must appear in the title or worktree branch
     * (case-insensitive). A blank query lists everything that passes the filters.
     */
    fun searchLocal(
        rows: List<InboxRow>,
        query: String,
        filter: ArchiveFilter = ArchiveFilter.ALL,
        profileFilter: String? = null,
        patches: Map<String, RowPatch> = emptyMap(),
    ): List<InboxRow> {
        val terms = query.trim().lowercase().split(WHITESPACE).filter { it.isNotEmpty() }
        val out = ArrayList<InboxRow>()
        for (row in applyPatches(rows, patches)) {
            if (profileFilter != null && row.profileId != profileFilter) continue
            if (!matchesArchiveFilter(row, filter)) continue
            if (terms.isNotEmpty()) {
                val haystack = buildString {
                    append(row.displayTitle.lowercase())
                    row.worktreeBranch?.let { append(' ').append(it.lowercase()) }
                }
                if (terms.any { it !in haystack }) continue
            }
            out += row
        }
        out.sortWith(compareByDescending<InboxRow> { it.lastActivityAt }.thenBy { it.threadId })
        return out
    }

    private val WHITESPACE = Regex("\\s+")
}
