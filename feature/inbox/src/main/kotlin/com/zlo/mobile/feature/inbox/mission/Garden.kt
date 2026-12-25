package com.zlo.mobile.feature.inbox.mission

import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.AttentionKind
import com.zlo.mobile.core.model.HeldWord
import com.zlo.mobile.core.model.MapProfile
import com.zlo.mobile.core.model.MapProject
import com.zlo.mobile.core.model.MapProjectState
import com.zlo.mobile.core.model.MapTask
import com.zlo.mobile.core.model.MapTaskState
import com.zlo.mobile.core.model.MissionDate
import com.zlo.mobile.core.model.MissionLedgerRow
import com.zlo.mobile.core.model.MissionMap
import com.zlo.mobile.core.model.MissionPlace
import com.zlo.mobile.core.model.MissionPresentAction
import com.zlo.mobile.core.model.NovaDirective
import com.zlo.mobile.core.model.OutcomeSource
import com.zlo.mobile.core.model.WorkPlan
import com.zlo.mobile.core.model.WorkPulse
import com.zlo.mobile.feature.inbox.domain.ReasonPreview
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What a project, task or profile says at a glance, the strongest first. */
enum class Sign { ASKS, BROKEN, NEWS, WORKING, STILL }

data class Tally(val asks: Int = 0, val broken: Int = 0, val news: Int = 0, val working: Int = 0)

/** Words and what they mean: the colour never says it alone. */
data class Said(val words: String, val sign: Sign)

/** How far work is, by its own steps or else by its tasks. */
data class Far(val done: Int, val total: Int, val tasks: Boolean) {
    val words: String get() = if (tasks) "$done of $total tasks" else "$done of $total"
}

/** The rules the desktop's garden goes by (`tools/ironclaw_blood/app/mission`), told for a phone. */
object Garden {
    /** Nothing from an agent that thinks for this long, or while a tool runs, and it may hang. */
    private const val QUIET_MODEL_MS = 300_000L
    private const val QUIET_TOOL_MS = 1_200_000L
    private const val LONG_STEP_MS = 3_600_000L
    private const val MINUTE = 60_000L

    fun sign(state: MapTaskState): Sign = when (state) {
        MapTaskState.NEEDS_YOU -> Sign.ASKS
        MapTaskState.BROKEN -> Sign.BROKEN
        MapTaskState.NEW_RESULT -> Sign.NEWS
        MapTaskState.WORKING, MapTaskState.QUEUED, MapTaskState.LIMITED -> Sign.WORKING
        MapTaskState.DONE, MapTaskState.UNKNOWN -> Sign.STILL
    }

    fun asksOf(project: MapProject, attention: List<AttentionItem>): List<AttentionItem> {
        val threads = project.tasks.mapTo(hashSetOf(project.projectId, project.leadThreadId)) { it.threadId }
        return attention.filter { it.rootThreadId in threads || it.threadId in threads }
    }

    fun sign(project: MapProject, attention: List<AttentionItem>): Sign {
        val asks = asksOf(project, attention)
        return when {
            asks.any { !it.kind.stopped } -> Sign.ASKS
            asks.isNotEmpty() -> Sign.BROKEN
            project.state == MapProjectState.COMPLETE_UNREAD -> Sign.NEWS
            project.workingSince != null || project.tasks.any { sign(it.state) == Sign.WORKING } -> Sign.WORKING
            project.tasks.any { it.state == MapTaskState.NEW_RESULT } -> Sign.NEWS
            project.state == MapProjectState.PLANNING -> Sign.WORKING
            else -> Sign.STILL
        }
    }

    fun tally(profile: MapProfile, attention: List<AttentionItem>): Tally {
        val mine = attention.filter { it.profileId == profile.profileId }
        val signs = profile.projects.map { sign(it, attention) }
        return Tally(
            asks = mine.count { !it.kind.stopped },
            broken = mine.count { it.kind.stopped },
            news = signs.count { it == Sign.NEWS },
            working = signs.count { it == Sign.WORKING },
        )
    }

    /** The line under a profile's name: at most two things it has to say. */
    fun status(profile: MapProfile, attention: List<AttentionItem>): List<Said> {
        val t = tally(profile, attention)
        val out = buildList {
            if (t.asks == 1) add(Said("1 waits on you", Sign.ASKS))
            if (t.asks > 1) add(Said("${t.asks} wait on you", Sign.ASKS))
            if (t.broken > 0) add(Said("${t.broken} stopped", Sign.BROKEN))
            if (t.news > 0) add(Said("${t.news} new", Sign.NEWS))
            if (t.working > 0) add(Said("${t.working} working", Sign.WORKING))
        }.take(2)
        if (out.isNotEmpty()) return out
        val words = when {
            profile.projects.isNotEmpty() -> "All read"
            profile.settledCount == 0L && profile.parkedProjects.isEmpty() -> "No projects yet"
            else -> "Quiet"
        }
        return listOf(Said(words, Sign.STILL))
    }

    /** The projects of a profile as they are listed: what needs the person first, then the latest. */
    fun ordered(profile: MapProfile, attention: List<AttentionItem>): List<Pair<MapProject, Sign>> =
        profile.projects.map { it to sign(it, attention) }
            .sortedWith(compareBy<Pair<MapProject, Sign>> { it.second }.thenByDescending { it.first.lastActivityAt })

    fun far(plan: WorkPlan?, tasks: List<MapTask> = emptyList()): Far? = when {
        plan != null && plan.total > 0 -> Far(plan.done, plan.total, tasks = false)
        tasks.size > 1 -> Far(tasks.count { it.state == MapTaskState.DONE || it.state == MapTaskState.NEW_RESULT }, tasks.size, tasks = true)
        else -> null
    }

    /** Why work that runs may hang, or null while it gets on. */
    fun snag(verb: String?, pulse: WorkPulse?, plan: WorkPlan?, now: Long): String? {
        val does = verb.orEmpty()
        if (does.startsWith("Waiting")) return null // for somebody else, on purpose
        if (pulse != null && pulse.heardAt > 0) {
            val thinks = does.isEmpty() || does in setOf("Thinking", "Writing to you", "Working", "Starting")
            if (now - pulse.heardAt >= (if (thinks) QUIET_MODEL_MS else QUIET_TOOL_MS)) return "Silent for ${span(pulse.heardAt, now)}"
            if (pulse.again > 0) return "Going in circles"
        }
        val since = plan?.since
        if (since != null && now - since >= LONG_STEP_MS) return "One step for ${span(since, now)}"
        return null
    }

    private fun doing(far: Far?, verb: String?, snag: String?, since: Long?, now: Long): String {
        val words = snag ?: verb?.trim()?.takeIf { it.isNotEmpty() } ?: since?.let { "Working for ${span(it, now)}" } ?: "Working"
        return if (far == null) words else "${far.words} · $words"
    }

    fun taskLine(task: MapTask, attention: List<AttentionItem>, now: Long): String {
        val away = task.runsOn?.reachable == false
        return when (task.state) {
            MapTaskState.WORKING ->
                doing(far(task.plan), task.liveVerb, snag(task.liveVerb, task.pulse, task.plan, now), task.workingSince, now)
            MapTaskState.NEEDS_YOU -> attention.firstOrNull { it.threadId == task.threadId }?.question ?: "Waiting on you"
            MapTaskState.QUEUED -> if (away) "Last heard of ${ago(task.lastActivityAt, now)}" else "Not started yet"
            MapTaskState.LIMITED -> limited(task.limitResetAt, now)
            MapTaskState.BROKEN -> result(task.outcome, task.outcomeSource) ?: "Stopped on an error"
            MapTaskState.NEW_RESULT, MapTaskState.DONE, MapTaskState.UNKNOWN ->
                result(task.outcome, task.outcomeSource) ?: "Finished ${ago(task.lastActivityAt, now)}"
        }
    }

    /** The one thing that matters now: what it asks, what it is doing, or what came of it. */
    fun projectLine(project: MapProject, attention: List<AttentionItem>, now: Long): String {
        val asks = asksOf(project, attention)
        return when (sign(project, attention)) {
            Sign.ASKS -> asks.first { !it.kind.stopped }.question
            Sign.BROKEN -> asks.first().let { a -> a.why?.let(ReasonPreview::firstProse) ?: a.question }
            Sign.WORKING -> {
                val busiest = project.tasks.filter { it.state == MapTaskState.WORKING }.maxByOrNull { it.activitySeq }
                val waiting = project.tasks.firstOrNull { it.state == MapTaskState.LIMITED }
                val snag = project.takeIf { it.workingSince != null }?.let { snag(it.liveVerb, it.pulse, it.plan, now) }
                    ?: project.tasks.firstNotNullOfOrNull { t -> if (t.state == MapTaskState.WORKING) snag(t.liveVerb, t.pulse, t.plan, now) else null }
                when {
                    project.workingSince == null && busiest == null && waiting != null -> limited(waiting.limitResetAt, now)
                    project.runsOn?.reachable == false -> "${project.runsOn!!.label.ifBlank { "Its computer" }} is away"
                    else -> doing(far(project.plan, project.tasks), project.liveVerb ?: busiest?.liveVerb, snag,
                        project.workingSince ?: busiest?.workingSince, now)
                }
            }
            Sign.NEWS -> result(project.outcome, project.outcomeSource)
                ?: project.tasks.firstOrNull { it.state == MapTaskState.NEW_RESULT }?.let { result(it.outcome, it.outcomeSource) }
                ?: "Finished ${ago(project.lastActivityAt, now)}"
            Sign.STILL -> result(project.outcome, project.outcomeSource)
                ?: if (project.state == MapProjectState.PARKED) "Idle for ${span(project.lastActivityAt, now)}" else "Nothing is running"
        }
    }

    private fun limited(resetAt: Long?, now: Long): String =
        if (resetAt != null && resetAt > now) "Waiting for the provider, ${span(now, resetAt)} more" else "Waiting for the provider"

    fun result(outcome: String?, source: OutcomeSource?): String? {
        val said = outcome?.let(ReasonPreview::firstProse) ?: return null
        return if (source == OutcomeSource.ERROR) "Stopped: $said" else said
    }

    /** "14 min", "1 h 36 min", "3 days". */
    fun span(since: Long, now: Long): String {
        val all = ((now - since).coerceAtLeast(0) / MINUTE)
        val d = all / 1440
        val h = all / 60
        val m = all % 60
        return when {
            d > 1 -> "$d days"
            d == 1L -> "a day"
            h == 0L -> if (m == 0L) "under a minute" else "$m min"
            m == 0L || h >= 6 -> "$h h"
            else -> "$h h $m min"
        }
    }

    fun ago(at: Long, now: Long): String = if (now - at < 2 * MINUTE) "just now" else "${span(at, now)} ago"

    // ------------------------------------------------------------------ days

    data class Ahead(val date: MissionDate, val day: LocalDate, val profile: MapProfile)

    /** The days ahead, the soonest first. One that has passed is not ahead, and one that can't be read is not guessed. */
    fun ahead(profiles: List<MapProfile>, today: LocalDate): List<Ahead> = profiles
        .flatMap { p -> p.dates.mapNotNull { d -> runCatching { LocalDate.parse(d.day) }.getOrNull()?.let { Ahead(d, it, p) } } }
        .filter { !it.day.isBefore(today) }
        .sortedBy { it.day }

    /** "Today", "Tomorrow", "Yesterday", "Monday" within a week ahead, else "14 January". */
    fun dayLabel(day: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String {
        val days = ChronoUnit.DAYS.between(today, day)
        return when {
            days == 0L -> "Today"
            days == 1L -> "Tomorrow"
            days == -1L -> "Yesterday"
            days in 2..6 -> day.format(DateTimeFormatter.ofPattern("EEEE", locale))
            day.year == today.year -> day.format(DateTimeFormatter.ofPattern("d MMMM", locale))
            else -> day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", locale))
        }
    }

    // ------------------------------------------------------------------ the desk

    /** A result the person has not read: a project's own, or one of its tasks'. */
    data class News(val profile: MapProfile, val project: MapProject, val task: MapTask?) {
        val threadId: String get() = task?.threadId ?: project.leadThreadId
        val title: String get() = task?.title?.ifBlank { null } ?: project.displayTitle
        val at: Long get() = task?.lastActivityAt ?: project.lastEndedAt ?: project.lastActivityAt
        val said: String? get() = if (task != null) result(task.outcome, task.outcomeSource) else result(project.outcome, project.outcomeSource)
    }

    fun news(map: MissionMap): List<News> = map.profiles.flatMap { profile ->
        profile.projects.flatMap { p ->
            // A project's own result speaks for its tasks.
            if (p.state == MapProjectState.COMPLETE_UNREAD) listOf(News(profile, p, null))
            else p.tasks.filter { it.state == MapTaskState.NEW_RESULT }.map { News(profile, p, it) }
        }
    }.sortedByDescending { it.at }

    fun working(map: MissionMap): List<Pair<MapProfile, MapProject>> = map.profiles
        .flatMap { f -> f.projects.filter { sign(it, map.attention) == Sign.WORKING }.map { f to it } }
        .sortedByDescending { it.second.workingSince ?: it.second.lastActivityAt }

    /** What waits for a decision before what has stopped; in each the computer's own order (what blocks others first). */
    fun waiting(attention: List<AttentionItem>): List<AttentionItem> = attention.sortedBy { it.kind.stopped }

    // ------------------------------------------------------------------ the history

    /** One thing that came in: settled work, or a result that is still in the garden. */
    data class Came(val row: MissionLedgerRow, val at: Long, val settled: Boolean, val fresh: Boolean = false)

    /** What is still in the garden and has a result, as history rows. */
    fun stillHere(map: MissionMap, profileId: String?): List<Came> = map.profiles
        .filter { profileId == null || it.profileId == profileId }
        .flatMap { f ->
            f.projects.filter {
                (it.state == MapProjectState.COMPLETE_UNREAD || it.state == MapProjectState.COMPLETE_READ) && !it.outcome.isNullOrBlank()
            }.map { p ->
                Came(
                    MissionLedgerRow(p.leadThreadId, f.profileId, p.displayTitle, p.goal?.objective, p.outcome, p.outcomeSource,
                        p.made, p.changed, 0L, p.lastActivityAt, p.tasks.size),
                    at = p.lastEndedAt ?: p.lastActivityAt,
                    settled = false,
                    fresh = p.state == MapProjectState.COMPLETE_UNREAD,
                )
            }
        }

    /** Both as one list, newest first, by day. While there is [more] settled work to read, nothing older than the last read is told. */
    fun timeline(
        settled: List<MissionLedgerRow>,
        here: List<Came>,
        more: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Pair<LocalDate, List<Came>>> {
        val past = settled.map { Came(it, it.settledAt, settled = true) }
        val known = past.mapTo(hashSetOf()) { it.row.threadId }
        val edge = if (more) past.minOfOrNull { it.at } ?: Long.MAX_VALUE else Long.MIN_VALUE
        return (past + here.filter { it.row.threadId !in known && it.at >= edge })
            .sortedByDescending { it.at }
            .groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }
            .toList()
    }

    /** What holds here, what the person said before what follows from an answer. */
    fun holds(profile: MapProfile): List<HeldWord> = profile.holds.sortedBy { it.question != null }

    fun kindLabel(kind: AttentionKind): String = when (kind) {
        AttentionKind.APPROVAL, AttentionKind.CLI_APPROVAL -> "Approval"
        AttentionKind.SIGN_IN -> "Sign-in"
        AttentionKind.QUESTION -> "Question"
        AttentionKind.SECRET -> "Secret"
        AttentionKind.LINK_COMPUTER -> "Link a computer"
        AttentionKind.CHECK_FAILED -> "Goal check"
        AttentionKind.BROKEN -> "Stopped"
        AttentionKind.UNKNOWN -> "Needs you"
    }
}

/** What a phone makes of something Nova asked an open app to do. */
sealed interface NovaCue {
    /** Nova proposes a project: it starts on the person's yes and on nothing else. */
    data class Start(val profileId: String, val prompt: String, val goal: String?, val profileName: String, val elsewhere: Boolean) : NovaCue
    data class Go(val label: String, val to: Way) : NovaCue
    data class Note(val text: String) : NovaCue

    sealed interface Way {
        data class Profile(val profileId: String) : Way
        data class Project(val threadId: String) : Way
        data class Thread(val threadId: String) : Way
        data object Desk : Way
        data class History(val profileId: String?) : Way
        data object Computers : Way
    }

    companion object {
        /**
         * Every open app hears a directive. Only a proposal is for whoever is there; the rest
         * answers what was just said to Nova, so it counts only [withNova], in her conversation.
         */
        fun of(d: NovaDirective, map: MissionMap?, withNova: Boolean): NovaCue? {
            val x = d.directive
            if (x.action == MissionPresentAction.CONFIRM_START) {
                d.matchingProjectId?.let { return Go("Open the new project with this goal", Way.Project(it)) }
                val start = x.pendingStart?.takeIf { it.prompt.isNotBlank() } ?: return null
                return Start(start.profileId, start.prompt, start.goal, map?.profile(start.profileId)?.displayName ?: start.profileId,
                    elsewhere = start.computer != null && start.computer != d.environmentId)
            }
            if (!withNova) return null
            fun profile(): NovaCue? = x.profileId?.let { id -> map?.profile(id)?.let { Go("Open ${it.displayName}", Way.Profile(id)) } }
            fun work(): NovaCue? {
                val id = x.threadId ?: return null
                val project = map?.locate(id)?.second ?: return Go("Open the conversation", Way.Thread(id))
                return Go("Open “${project.displayTitle}”", Way.Project(project.projectId))
            }
            return when (x.action) {
                MissionPresentAction.FLY_TO_PROFILE -> profile()
                MissionPresentAction.FLY_TO_PROJECT, MissionPresentAction.OPEN_SHEET,
                MissionPresentAction.OPEN_FILE, MissionPresentAction.OPEN_CHANGE -> work() ?: profile()
                MissionPresentAction.SURFACE_DECISION -> Go("Decide on the Desk", Way.Desk)
                MissionPresentAction.CATCH_UP -> Go("Catch up on the Desk", Way.Desk)
                MissionPresentAction.OPEN_HISTORY -> Go("Open the history", Way.History(x.profileId))
                MissionPresentAction.OPEN_PLACE -> when (x.place) {
                    MissionPlace.COMPUTERS -> Go("Open Computers", Way.Computers)
                    MissionPlace.ACTIVITY, MissionPlace.AGENTS -> Go("Open the Desk", Way.Desk)
                    else -> null
                }
                // Only the desktop app keeps these until the other computer answers.
                MissionPresentAction.HOLD_WORDS, MissionPresentAction.HOLD_START ->
                    Note("This phone can't keep that until the other computer is back. Unless ZLO is open on a computer, ask again then.")
                MissionPresentAction.CONFIRM_START, MissionPresentAction.UNKNOWN -> null
            }
        }
    }
}
