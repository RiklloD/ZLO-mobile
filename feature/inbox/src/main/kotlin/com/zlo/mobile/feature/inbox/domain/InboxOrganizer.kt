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
)

/** The lists the inbox screen can show. Working, snoozed and settled never sit in [INBOX]. */
enum class Shelf(val label: String) {
    INBOX("Inbox"),
    WORKING("Working"),
    SNOOZED("Snoozed"),
    SETTLED("Settled"),
}

/**
 * Every thread dealt onto one shelf by the state the server gave it, as the desktop
 * sidebar does. A thread is on exactly one of [pinned], [inbox], [working], [snoozed],
 * [settled], or nested under its parent, or hidden as a side chat.
 */
data class InboxShelves(
    val pinned: List<InboxThreadNode> = emptyList(),
    val inbox: List<InboxThreadNode> = emptyList(),
    val working: List<InboxThreadNode> = emptyList(),
    val snoozed: List<InboxThreadNode> = emptyList(),
    val settled: List<InboxThreadNode> = emptyList(),
    /** Rows that wait on the person, drawn from [pinned], [inbox], [working] and their subagents only. */
    val needsYou: List<NeedsYouItem> = emptyList(),
    /** [pinned] and [inbox] without the rows already drawn under Needs you. */
    val pinnedBelow: List<InboxThreadNode> = emptyList(),
    val inboxBelow: List<InboxThreadNode> = emptyList(),
    val profileChips: List<ProfileChip> = emptyList(),
    val profileFilter: String? = null,
    val profileNames: Map<String, String> = emptyMap(),
    /** Rows on the open shelves (any depth) that are WORKING or BACKGROUND; drives the 1s elapsed ticker. */
    val liveCount: Int = 0,
) {
    /** The inbox is the pinned and inbox threads; this is the number the desktop's main list shows. */
    val inboxCount: Int get() = pinned.size + inbox.size

    fun count(shelf: Shelf): Int = when (shelf) {
        Shelf.INBOX -> inboxCount
        Shelf.WORKING -> working.size
        Shelf.SNOOZED -> snoozed.size
        Shelf.SETTLED -> settled.size
    }

    /** Nothing at all to draw on the Inbox shelf (request cards included). */
    val isInboxEmpty: Boolean get() = needsYou.isEmpty() && inboxCount == 0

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

    fun isSettled(row: InboxRow): Boolean = row.state == InboxState.SETTLED
    fun isSnoozed(row: InboxRow): Boolean = row.state == InboxState.SNOOZED
    fun isPinned(row: InboxRow): Boolean = row.state == InboxState.PINNED
    fun isUnread(row: InboxRow): Boolean = row.status == InboxStatus.DONE || row.status == InboxStatus.WOKE

    fun isPendingRequest(request: AgentRequestItem): Boolean =
        request.status.isBlank() || request.status.equals("pending", ignoreCase = true)

    /**
     * Applies optimistic [patches] to [rows]. Returns [rows] itself when there's nothing
     * to apply. A settle also settles the row's subagents, as the server does, so they
     * don't flash into the inbox while the call is in flight.
     */
    fun applyPatches(rows: List<InboxRow>, patches: Map<String, RowPatch>): List<InboxRow> {
        if (patches.isEmpty()) return rows
        val settledWith = settledDescendants(rows, patches)
        val now = System.currentTimeMillis()
        val out = ArrayList<InboxRow>(rows.size)
        for (row in rows) {
            val patch = patches[row.threadId]
            if (patch == null) {
                out += if (row.threadId in settledWith && !isSettled(row)) {
                    row.copy(state = InboxState.SETTLED, snoozeUntil = null, settledAt = now)
                } else {
                    row
                }
                continue
            }
            if (patch.deleted) continue
            var next = row
            if (patch.state != null) {
                next = next.copy(
                    state = patch.state,
                    snoozeUntil = if (patch.state == InboxState.SNOOZED) patch.snoozeUntil else null,
                    settledAt = if (patch.state == InboxState.SETTLED) next.settledAt ?: now else null,
                )
            }
            if (patch.markRead && isUnread(next)) next = next.copy(status = null)
            out += next
        }
        return out
    }

    /** Ids of every subagent, at any depth, under a row with a pending settle. */
    private fun settledDescendants(rows: List<InboxRow>, patches: Map<String, RowPatch>): Set<String> {
        if (patches.values.none { it.state == InboxState.SETTLED }) return emptySet()
        val childrenOf = HashMap<String, MutableList<String>>()
        for (row in rows) {
            val pid = row.parentThreadId ?: continue
            childrenOf.getOrPut(pid) { ArrayList(2) } += row.threadId
        }
        val out = HashSet<String>()
        val stack = ArrayDeque<String>()
        for ((id, patch) in patches) if (patch.state == InboxState.SETTLED) stack += id
        while (stack.isNotEmpty()) {
            for (child in childrenOf[stack.removeLast()].orEmpty()) {
                if (out.add(child)) stack += child
            }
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

    /** Live work is not settled, as on the desktop: a running thread would vanish mid-run. */
    fun canSettle(row: InboxRow): Boolean = !row.isLiveWorking && !row.isNeedsInput

    /** Settled or snoozed: off the main list until asked for. */
    fun isParked(row: InboxRow): Boolean = isSettled(row) || isSnoozed(row)

    /** A fork opened beside its parent on the desktop. Never a thread of its own; search still finds it. */
    fun isSideChat(row: InboxRow): Boolean = row.sideChatOf != null

    /** Sent to another computer, where it continues. Off every shelf here; search still finds it. */
    fun isMoved(row: InboxRow): Boolean = row.movedTo != null

    /**
     * The one rule for which rows are threads of their own and where they go.
     *
     * 1. Side chats and threads that moved to another computer are dropped.
     * 2. A subagent nests under its parent when the parent is on the list, unless the
     *    parent is parked and the subagent is not (an open subagent never hides on a
     *    closed shelf). Members of a parent cycle stand on their own.
     * 3. Every remaining row goes on the shelf named by `row.state`, exactly as the
     *    server sent it. Settled is ordered by most recently settled; the other
     *    shelves keep the server's order.
     */
    fun shelve(rows: List<InboxRow>): Shelved {
        val listed = ArrayList<InboxRow>(rows.size)
        val byId = HashMap<String, InboxRow>(rows.size * 2)
        for (row in rows) {
            if (isSideChat(row) || isMoved(row)) continue
            listed += row
            byId[row.threadId] = row
        }
        val parentOf = HashMap<String, String>()
        for (row in listed) {
            val pid = row.parentThreadId ?: continue
            val parent = byId[pid] ?: continue
            if (pid == row.threadId) continue
            if (isParked(parent) && !isParked(row)) continue
            parentOf[row.threadId] = pid
        }
        breakCycles(parentOf)

        val childrenOf = HashMap<String, MutableList<InboxRow>>()
        for (row in listed) {
            val pid = parentOf[row.threadId] ?: continue
            childrenOf.getOrPut(pid) { ArrayList(2) } += row
        }
        fun build(row: InboxRow, isRoot: Boolean): InboxThreadNode {
            val kids = childrenOf[row.threadId]
            if (kids.isNullOrEmpty()) {
                return InboxThreadNode(row = row, isOrphanedSubagent = isRoot && row.parentThreadId != null)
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

        val pinned = ArrayList<InboxThreadNode>()
        val inbox = ArrayList<InboxThreadNode>()
        val working = ArrayList<InboxThreadNode>()
        val snoozed = ArrayList<InboxThreadNode>()
        val settled = ArrayList<InboxThreadNode>()
        for (row in listed) {
            if (parentOf.containsKey(row.threadId)) continue
            val node = build(row, isRoot = true)
            when (row.state) {
                InboxState.PINNED -> pinned += node
                InboxState.WORKING -> working += node
                InboxState.SNOOZED -> snoozed += node
                InboxState.SETTLED -> settled += node
                InboxState.INBOX, InboxState.UNKNOWN -> inbox += node
            }
        }
        settled.sortWith(SETTLED_ORDER)
        return Shelved(pinned, inbox, working, snoozed, settled)
    }

    /** The result of [shelve]: top-level threads per shelf, subagents nested inside. */
    data class Shelved(
        val pinned: List<InboxThreadNode>,
        val inbox: List<InboxThreadNode>,
        val working: List<InboxThreadNode>,
        val snoozed: List<InboxThreadNode>,
        val settled: List<InboxThreadNode>,
    )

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

    /** Needs input first, then running, then open, then settled; most recent first in each. */
    private val CHILD_ORDER: Comparator<InboxRow> = compareBy<InboxRow> {
        when {
            it.isNeedsInput -> 0
            it.isLiveWorking -> 1
            isSettled(it) -> 3
            else -> 2
        }
    }.thenByDescending { it.lastActivityAt }

    private val SETTLED_ORDER: Comparator<InboxThreadNode> =
        compareByDescending<InboxThreadNode> { it.row.settledAt ?: it.row.lastActivityAt }.thenBy { it.row.threadId }

    /**
     * The inbox screen's shelves, from [shelve].
     *
     * - Needs you is drawn from the pinned, inbox and working shelves and their open
     *   subagents; a settled, snoozed or side-chat row never reaches it.
     * - A pending agent request marks its thread as needing the person when that thread
     *   is on one of those shelves. Any other pending request gets a card of its own.
     * - [profileFilter] narrows every shelf. Needs you is never filtered.
     */
    fun organize(
        inbox: InboxListResponse,
        requests: List<AgentRequestItem> = emptyList(),
        profileFilter: String? = null,
        patches: Map<String, RowPatch> = emptyMap(),
    ): InboxShelves {
        val rows = applyPatches(inbox.rows, patches)
        val profileNames = profileNameMap(inbox.profiles)
        val shelved = shelve(rows)

        // Every row on an open shelf, subagents included, with its parent's title.
        val openNodes = LinkedHashMap<String, InboxThreadNode>()
        val parentTitle = HashMap<String, String>()
        var live = 0
        fun index(node: InboxThreadNode) {
            if (isParked(node.row)) return
            openNodes[node.threadId] = node
            if (node.row.isLiveWorking) live++
            for (child in node.children) {
                parentTitle[child.threadId] = node.row.displayTitle
                index(child)
            }
        }
        shelved.pinned.forEach(::index)
        shelved.inbox.forEach(::index)
        shelved.working.forEach(::index)

        val requestsByThread = HashMap<String, MutableList<AgentRequestItem>>()
        val unmatchedRequests = ArrayList<AgentRequestItem>()
        for (req in requests) {
            if (!isPendingRequest(req)) continue
            val tid = req.threadId
            if (tid != null && openNodes.containsKey(tid)) {
                requestsByThread.getOrPut(tid) { ArrayList(1) } += req
            } else {
                unmatchedRequests += req
            }
        }

        val needsYou = ArrayList<NeedsYouItem>()
        val needsIds = HashSet<String>()
        for (node in openNodes.values) {
            val row = node.row
            if (!row.isNeedsInput && !requestsByThread.containsKey(row.threadId)) continue
            needsIds += row.threadId
            needsYou += NeedsYouItem(
                key = "needs:${row.threadId}",
                row = row,
                node = node,
                parentTitle = parentTitle[row.threadId],
                requests = requestsByThread[row.threadId].orEmpty(),
            )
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

        fun mine(nodes: List<InboxThreadNode>): List<InboxThreadNode> =
            if (profileFilter == null) nodes else nodes.filter { it.row.profileId == profileFilter }
        val pinned = mine(shelved.pinned)
        val main = mine(shelved.inbox)

        return InboxShelves(
            pinned = pinned,
            inbox = main,
            working = mine(shelved.working),
            snoozed = mine(shelved.snoozed),
            settled = mine(shelved.settled),
            needsYou = needsYou,
            pinnedBelow = if (needsIds.isEmpty()) pinned else pinned.filterNot { it.threadId in needsIds },
            inboxBelow = if (needsIds.isEmpty()) main else main.filterNot { it.threadId in needsIds },
            profileChips = profileChips(rows, inbox.profiles, profileNames, profileFilter),
            profileFilter = profileFilter,
            profileNames = profileNames,
            liveCount = live,
        )
    }

    fun profileNameMap(profiles: List<InboxProfile>): Map<String, String> {
        val map = HashMap<String, String>(profiles.size * 2)
        for (p in profiles) map[p.profileId] = p.displayName
        return map
    }

    /**
     * Profiles that have threads (side chats aside), most recently used first, capped
     * at [MAX_PROFILE_CHIPS]. The selected profile is always kept.
     */
    fun profileChips(
        rows: List<InboxRow>,
        profiles: List<InboxProfile>,
        names: Map<String, String> = profileNameMap(profiles),
        selected: String? = null,
    ): List<ProfileChip> {
        val latest = LinkedHashMap<String, Long>()
        for (row in rows) {
            if (isSideChat(row)) continue
            val seen = latest[row.profileId]
            if (seen == null || row.lastActivityAt > seen) latest[row.profileId] = row.lastActivityAt
        }
        for (p in profiles) {
            val used = p.lastUsedAt ?: continue
            val seen = latest[p.profileId] ?: continue
            if (used > seen) latest[p.profileId] = used
        }
        val ordered = latest.entries.sortedWith(
            compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key },
        ).map { it.key }
        val chosen = ordered.take(MAX_PROFILE_CHIPS).toMutableList()
        if (selected != null && selected !in chosen) chosen += selected
        return chosen.map { ProfileChip(it, names[it] ?: it) }
    }

    /**
     * A profile's own threads for one [segment], dealt by [shelve] like the inbox:
     * side chats hidden, subagents nested. Active is everything not settled and not
     * pinned (snoozed rows carry their label), needs-input first, then running, then
     * most recent. Settled is sorted by most recently settled.
     */
    fun organizeProfile(
        rows: List<InboxRow>,
        profileId: String,
        segment: ProfileSegment,
        patches: Map<String, RowPatch> = emptyMap(),
    ): List<InboxThreadNode> {
        val shelved = shelve(applyPatches(rows, patches))
        fun mine(nodes: List<InboxThreadNode>) = nodes.filter { it.row.profileId == profileId }
        return when (segment) {
            ProfileSegment.SETTLED -> mine(shelved.settled)
            ProfileSegment.PINNED -> mine(shelved.pinned).sortedWith(ACTIVE_ORDER)
            ProfileSegment.ACTIVE ->
                (mine(shelved.inbox) + mine(shelved.working) + mine(shelved.snoozed)).sortedWith(ACTIVE_ORDER)
        }
    }

    private val ACTIVE_ORDER: Comparator<InboxThreadNode> = compareBy<InboxThreadNode> {
        when {
            it.row.isNeedsInput || it.needsInputChildCount > 0 -> 0
            it.row.isLiveWorking -> 1
            else -> 2
        }
    }.thenByDescending { it.row.lastActivityAt }.thenBy { it.row.threadId }

    /** Segment counts for one profile: the number of rows each segment lists. */
    fun profileSegmentCounts(
        rows: List<InboxRow>,
        profileId: String,
        patches: Map<String, RowPatch> = emptyMap(),
    ): Map<ProfileSegment, Int> {
        val shelved = shelve(applyPatches(rows, patches))
        fun mine(nodes: List<InboxThreadNode>) = nodes.count { it.row.profileId == profileId }
        return mapOf(
            ProfileSegment.ACTIVE to mine(shelved.inbox) + mine(shelved.working) + mine(shelved.snoozed),
            ProfileSegment.PINNED to mine(shelved.pinned),
            ProfileSegment.SETTLED to mine(shelved.settled),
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
     * Instant local search over every cached row, settled ones and side chats included. Every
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
            // A side chat or a moved thread is found by searching for it, never by browsing.
            if (terms.isEmpty() && (isSideChat(row) || isMoved(row))) continue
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
