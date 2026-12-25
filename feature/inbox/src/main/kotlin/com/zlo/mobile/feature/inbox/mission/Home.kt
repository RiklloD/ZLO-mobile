package com.zlo.mobile.feature.inbox.mission

import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.CodeChange
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.MapProfile
import com.zlo.mobile.core.model.MapProject
import com.zlo.mobile.core.model.MapTaskState
import com.zlo.mobile.core.model.MissionLedgerRow
import com.zlo.mobile.core.model.MissionMap
import com.zlo.mobile.core.ui.components.Mark
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.InboxShelves
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.domain.NeedsYouItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Work handed to another agent, as one line under its project. */
data class SubLine(val threadId: String, val title: String, val mark: Mark, val line: String?, val provider: String?)

/**
 * One row of the inbox: a thread, and what Mission Control knows of the project it leads. Every word
 * is chosen here, off the UI thread, so that drawing a row is only drawing it.
 */
data class HomeRow(
    val row: InboxRow,
    val node: InboxThreadNode?,
    val mark: Mark,
    val profileName: String?,
    /** What it is doing, or what came of it. */
    val line: String?,
    val far: Far? = null,
    val changed: CodeChange? = null,
    val file: String? = null,
    val subs: List<SubLine> = emptyList(),
    /** True where nothing but the thread itself can say what it is about (an older computer). */
    val readsItself: Boolean = false,
) {
    val threadId get() = row.threadId
    val pinned get() = InboxOrganizer.isPinned(row)
}

/** Something that waits for the person. */
sealed interface Ask {
    val key: String

    /** It can be answered where it stands. */
    data class Decision(val item: AttentionItem, val profileName: String?) : Ask {
        override val key get() = "ask:${item.sourceRef}"
    }

    /** A thread that waits in a way only its conversation can answer. */
    data class Waiting(val item: NeedsYouItem, val row: HomeRow?, val profileName: String?) : Ask {
        override val key get() = item.key
    }
}

data class Home(
    val asks: List<Ask> = emptyList(),
    val news: List<HomeRow> = emptyList(),
    val working: List<HomeRow> = emptyList(),
    val pinned: List<HomeRow> = emptyList(),
    val earlier: List<HomeRow> = emptyList(),
    /** Today's and tomorrow's dates. */
    val near: List<Work.Ahead> = emptyList(),
    /** Whether an answer given now reaches a computer that still stands by its question. */
    val fresh: Boolean = false,
) {
    val isClear get() = asks.isEmpty() && news.isEmpty() && pinned.isEmpty() && earlier.isEmpty()

    companion object {
        /**
         * The one order of the inbox: what waits for the person, what came in, what is at work, what
         * they pinned, and the rest. A thread is in one of them only, except that work which goes on
         * while a part of it asks is under both.
         */
        fun arrange(shelves: InboxShelves, map: MissionMap?, fresh: Boolean, now: Long, today: LocalDate = LocalDate.now()): Home {
            val names = shelves.profileNames
            val attention = map?.attention.orEmpty()
            val projects = projects(map)
            val alone = shelves.profileFilter != null
            fun name(id: String) = if (alone) null else names[id] ?: map?.profile(id)?.displayName ?: id
            fun row(node: InboxThreadNode) = row(node, projects[node.threadId], attention, name(node.row.profileId), map != null, now)

            val told = attention.mapTo(hashSetOf()) { it.threadId }
            val asks = Work.waiting(attention).map { Ask.Decision(it, names[it.profileId] ?: map?.profile(it.profileId)?.displayName) } +
                shelves.needsYou.filter { it.threadId !in told }.map { n ->
                    Ask.Waiting(n, n.node?.let(::row), n.row?.let { names[it.profileId] ?: it.profileId })
                }
            // What stopped is told of above, and is nowhere else until it goes on.
            val stopped = attention.filter { it.kind.stopped }.mapTo(hashSetOf()) { it.rootThreadId }
            val pinned = shelves.pinnedBelow.filter { it.threadId !in stopped }.map(::row)
            val inbox = shelves.inboxBelow.filter { it.threadId !in stopped }.map(::row)
            return Home(
                asks = asks,
                news = (pinned + inbox).filter { it.mark == Mark.NEW || it.mark == Mark.AWAKE }.sortedByDescending { it.row.lastActivityAt },
                working = shelves.working.map(::row),
                pinned = pinned.filterNot { it.mark == Mark.NEW || it.mark == Mark.AWAKE },
                earlier = inbox.filterNot { it.mark == Mark.NEW || it.mark == Mark.AWAKE },
                near = Work.ahead(map?.profiles.orEmpty(), today).filter { !it.day.isAfter(today.plusDays(1)) },
                fresh = fresh,
            )
        }

        fun projects(map: MissionMap?): Map<String, MapProject> {
            if (map == null) return emptyMap()
            val out = HashMap<String, MapProject>()
            for (profile in map.profiles) for (p in profile.projects + profile.parkedProjects) out[p.leadThreadId] = p
            return out
        }

        fun row(node: InboxThreadNode, project: MapProject?, attention: List<AttentionItem>, profileName: String?, hasMap: Boolean, now: Long): HomeRow {
            val row = node.row
            val mark = Mark.of(row.status)
            if (project == null) return HomeRow(row, node, mark, profileName, null, subs = node.children.map(::sub), readsItself = !hasMap || row.parentThreadId != null)
            val working = mark == Mark.WORKING
            return HomeRow(
                row, node, mark, profileName,
                line = if (working) Work.doingLine(project, now) else Work.projectLine(project, attention, now),
                far = if (working) Work.far(project.plan, project.tasks) else null,
                changed = project.changed?.takeIf { it.files > 0 && !it.undone && !working },
                file = project.made.firstOrNull()?.name?.takeIf { !working && it.isNotBlank() },
                subs = if (project.tasks.isEmpty()) node.children.map(::sub) else project.tasks.map { t ->
                    SubLine(t.threadId, t.title.ifBlank { "Untitled task" }, mark(t.state), Work.taskLine(t, attention, now), t.engine.provider ?: t.engine.runtimeId.ifBlank { null })
                },
            )
        }

        private fun sub(node: InboxThreadNode) = SubLine(node.threadId, node.row.displayTitle, Mark.of(node.row.status), null,
            node.row.engines.firstOrNull()?.let { it.provider ?: it.runtimeId })

        fun mark(state: MapTaskState): Mark = when (state) {
            MapTaskState.NEEDS_YOU -> Mark.ASKS
            MapTaskState.BROKEN -> Mark.STOPPED
            MapTaskState.NEW_RESULT -> Mark.NEW
            MapTaskState.WORKING -> Mark.WORKING
            MapTaskState.QUEUED, MapTaskState.LIMITED -> Mark.WAITING
            MapTaskState.DONE, MapTaskState.UNKNOWN -> Mark.READ
        }

        /** Settled threads by the day they were settled, with what came of each where the computer has told. */
        fun settled(nodes: List<InboxThreadNode>, told: Map<String, MissionLedgerRow>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<Pair<InboxThreadNode, MissionLedgerRow?>>>> =
            nodes.groupBy { Instant.ofEpochMilli(it.row.settledAt ?: it.row.lastActivityAt).atZone(zone).toLocalDate() }
                .map { (day, all) -> day to all.map { it to told[it.threadId] } }
    }
}

/** What a profile's row says under its name, and in what tone. */
fun MapProfile.said(attention: List<AttentionItem>): List<Said> = Work.status(this, attention)
