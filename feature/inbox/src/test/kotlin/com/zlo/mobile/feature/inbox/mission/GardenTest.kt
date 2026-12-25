package com.zlo.mobile.feature.inbox.mission

import com.zlo.mobile.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class GardenTest {
    private val now = 1_800_000_000_000L
    private val min = 60_000L

    private fun asks(kind: AttentionKind, thread: String = "p", root: String = "p", ref: String = "r-$thread-$kind") =
        AttentionItem(kind, ref, thread, root, "dev", question = "Which one?", why = "## Oops\nIt **timed** out.")

    private fun profile(vararg projects: MapProject) = MapProfile("dev", "Dev", projects = projects.toList())

    @Test
    fun `what needs the person outweighs everything, and what stopped outweighs news`() {
        val p = MapProject("p", state = MapProjectState.COMPLETE_UNREAD, tasks = listOf(MapTask("c", state = MapTaskState.WORKING)))
        assertEquals(Sign.NEWS, Garden.sign(p, emptyList()))
        assertEquals(Sign.BROKEN, Garden.sign(p, listOf(asks(AttentionKind.BROKEN))))
        assertEquals(Sign.ASKS, Garden.sign(p, listOf(asks(AttentionKind.BROKEN), asks(AttentionKind.APPROVAL, thread = "c"))))
        assertEquals(Sign.WORKING, Garden.sign(p.copy(state = MapProjectState.OPEN), emptyList()))
        assertEquals(Sign.STILL, Garden.sign(MapProject("p", state = MapProjectState.COMPLETE_READ), emptyList()))
        // A subagent's question belongs to the project it works under.
        assertEquals(Sign.ASKS, Garden.sign(p, listOf(asks(AttentionKind.QUESTION, thread = "deep", root = "p"))))
    }

    @Test
    fun `a profile says at most two things`() {
        val f = profile(MapProject("p"), MapProject("q", workingSince = 1), MapProject("n", state = MapProjectState.COMPLETE_UNREAD))
        assertEquals(listOf("1 waits on you", "1 new"), Garden.status(f, listOf(asks(AttentionKind.QUESTION))).map { it.words })
        assertEquals("No projects yet", Garden.status(profile(), emptyList()).single().words)
        assertEquals("Quiet", Garden.status(profile().copy(settledCount = 2), emptyList()).single().words)
        assertEquals("All read", Garden.status(profile(MapProject("p", state = MapProjectState.COMPLETE_READ)), emptyList()).single().words)
    }

    @Test
    fun `projects stand by need, then by what is latest`() {
        val f = profile(
            MapProject("old", state = MapProjectState.COMPLETE_READ, lastActivityAt = 1),
            MapProject("new", state = MapProjectState.COMPLETE_READ, lastActivityAt = 9),
            MapProject("p", lastActivityAt = 0),
        )
        assertEquals(listOf("p", "new", "old"), Garden.ordered(f, listOf(asks(AttentionKind.QUESTION))).map { it.first.projectId })
    }

    @Test
    fun `the line says the one thing that matters now`() {
        fun line(p: MapProject, vararg a: AttentionItem) = Garden.projectLine(p, a.toList(), now)
        assertEquals("Which one?", line(MapProject("p"), asks(AttentionKind.QUESTION)))
        assertEquals("It timed out.", line(MapProject("p"), asks(AttentionKind.BROKEN).copy(why = "It **timed** out.")))
        assertEquals("2 of 5 · Running tests", line(MapProject("p", workingSince = now - min, liveVerb = "Running tests", plan = WorkPlan(2, 5), pulse = WorkPulse(now))))
        assertEquals("1 of 2 tasks · Reading", line(MapProject("p", tasks = listOf(
            MapTask("a", state = MapTaskState.DONE), MapTask("b", state = MapTaskState.WORKING, liveVerb = "Reading")))))
        assertEquals("The build is green.", line(MapProject("p", state = MapProjectState.COMPLETE_UNREAD, outcome = "The **build** is green.\n\n- a")))
        assertEquals("Waiting for the provider, 30 min more", line(MapProject("p", tasks = listOf(
            MapTask("a", state = MapTaskState.LIMITED, limitResetAt = now + 30 * min)))))
    }

    @Test
    fun `work that hangs says so, and work that waits for somebody does not`() {
        assertEquals("Silent for 6 min", Garden.snag("Thinking", WorkPulse(now - 6 * min), null, now))
        assertNull("a tool may take longer", Garden.snag("Running tests", WorkPulse(now - 6 * min), null, now))
        assertNull(Garden.snag("Waiting for approval", WorkPulse(now - 600 * min), null, now))
        assertEquals("Going in circles", Garden.snag("Reading", WorkPulse(now, again = 12), null, now))
        assertEquals("One step for 1 h 1 min", Garden.snag("Reading", WorkPulse(now), WorkPlan(1, 2, since = now - 61 * min), now))
        assertNull(Garden.snag("Reading", null, null, now))
    }

    @Test
    fun `the days ahead leave out what has passed or can't be read`() {
        val today = LocalDate.of(2026, 12, 24)
        val f = profile().copy(dates = listOf(
            MissionDate("b", "2027-01-14", "Demo"), MissionDate("x", "soon", "?"), MissionDate("p", "2026-12-23", "Gone"), MissionDate("a", "2026-12-24", "Call")))
        assertEquals(listOf("Call", "Demo"), Garden.ahead(listOf(f), today).map { it.date.what })
        fun label(y: Int, m: Int, d: Int) = Garden.dayLabel(LocalDate.of(y, m, d), today, Locale.ENGLISH)
        assertEquals(listOf("Today", "Tomorrow", "Yesterday", "Monday", "1 December", "14 January 2027"),
            listOf(label(2026, 12, 24), label(2026, 12, 25), label(2026, 12, 23), label(2026, 12, 28), label(2026, 12, 1), label(2027, 1, 14)))
    }

    @Test
    fun `news is a project's own result, or else its tasks'`() {
        val done = MapTask("c", "Child", MapTaskState.NEW_RESULT, lastActivityAt = 5, outcome = "Found it")
        val map = MissionMap(1, listOf(profile(
            MapProject("p", title = "P", state = MapProjectState.COMPLETE_UNREAD, lastEndedAt = 3, tasks = listOf(done)),
            MapProject("q", title = "Q", state = MapProjectState.OPEN, workingSince = 1, tasks = listOf(done.copy(threadId = "d"))))))
        assertEquals(listOf("d", "p"), Garden.news(map).map { it.threadId })
        assertEquals("Found it", Garden.news(map).first().said)
        assertEquals(listOf("q"), Garden.working(map).map { it.second.projectId })
    }

    @Test
    fun `the timeline tells nothing older than what was read while there is more`() {
        val day = 86_400_000L
        fun row(id: String, at: Long) = MissionLedgerRow(id, "dev", id, settledAt = at)
        val map = MissionMap(1, listOf(profile(
            MapProject("here", state = MapProjectState.COMPLETE_UNREAD, outcome = "x", lastEndedAt = 10 * day),
            MapProject("ancient", state = MapProjectState.COMPLETE_READ, outcome = "x", lastEndedAt = 1 * day),
            MapProject("busy", state = MapProjectState.OPEN, outcome = "x", lastEndedAt = 10 * day))))
        val here = Garden.stillHere(map, null)
        val settled = listOf(row("a", 10 * day + 1), row("b", 5 * day))
        fun ids(more: Boolean) = Garden.timeline(settled, here, more, ZoneOffset.UTC).map { (_, rows) -> rows.map { it.row.threadId } }
        assertEquals(listOf(listOf("a", "here"), listOf("b")), ids(more = true))
        assertEquals(listOf(listOf("a", "here"), listOf("b"), listOf("ancient")), ids(more = false))
        assertTrue(Garden.stillHere(map, "other").isEmpty())
    }

    @Test
    fun `only a proposal reaches whoever is there, the rest belongs to Nova's conversation`() {
        val map = MissionMap(1, listOf(profile(MapProject("p", title = "Release", tasks = listOf(MapTask("c"))))))
        fun cue(d: MissionPresentDirective, withNova: Boolean = true) = NovaCue.of(NovaDirective(1, "env", d), map, withNova)
        val start = MissionPresentDirective(MissionPresentAction.CONFIRM_START, pendingStart = MissionPendingStart("dev", "Tidy"))
        assertEquals(NovaCue.Start("dev", "Tidy", null, "Dev", elsewhere = false), cue(start, withNova = false))
        assertTrue((cue(start.copy(pendingStart = MissionPendingStart("dev", "Tidy", computer = "mac"))) as NovaCue.Start).elsewhere)
        assertNull(cue(start.copy(pendingStart = null)))
        val proposal = NovaDirective(2, "env", start.copy(pendingStart = MissionPendingStart("dev", "Tidy", goal = "Clean up")))
        val updated = MissionMap(2, listOf(profile(MapProject("q", goal = GoalRecord("Clean up")))))
        val matched = proposal.reconcile(map, updated)
        assertEquals(NovaCue.Way.Project("q"), (NovaCue.of(matched, updated, withNova = false) as NovaCue.Go).to)
        assertEquals(proposal, proposal.reconcile(updated, updated))
        val sheet = MissionPresentDirective(MissionPresentAction.OPEN_SHEET, threadId = "c")
        assertNull(cue(sheet, withNova = false))
        assertEquals(NovaCue.Go("Open “Release”", NovaCue.Way.Project("p")), cue(sheet))
        assertEquals(NovaCue.Way.Thread("far"), (cue(sheet.copy(threadId = "far")) as NovaCue.Go).to)
        assertTrue(cue(MissionPresentDirective(MissionPresentAction.HOLD_WORDS)) is NovaCue.Note)
        assertNull(cue(MissionPresentDirective(MissionPresentAction.UNKNOWN)))
        assertNull(cue(MissionPresentDirective(MissionPresentAction.OPEN_PLACE, place = MissionPlace.BROWSER)))
    }
}
