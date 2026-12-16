package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.HistorySearchHit
import com.zlo.mobile.core.model.InboxEngine
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxMovedTo
import com.zlo.mobile.core.model.InboxProfile
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.InboxStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class InboxOrganizerTest {

    private val now = 1_800_000_000_000L

    private fun row(
        id: String,
        status: InboxStatus? = null,
        state: InboxState = InboxState.INBOX,
        parent: String? = null,
        profile: String = "dev",
        at: Long = now,
        title: String? = "Thread $id",
        automation: Boolean = false,
        workingSince: Long? = null,
        branch: String? = null,
    ) = InboxRow(
        threadId = id,
        title = title,
        profileId = profile,
        state = state,
        status = status,
        lastActivityAt = at,
        parentThreadId = parent,
        automation = automation,
        workingSince = workingSince,
        worktreeBranch = branch,
        engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
    )

    private fun inbox(vararg rows: InboxRow, profiles: List<InboxProfile> = emptyList()) =
        InboxListResponse(rows = rows.toList(), profiles = profiles)

    // ---- The shelving rule ------------------------------------------------------------

    private fun side(id: String, of: String, status: InboxStatus? = null, state: InboxState = InboxState.INBOX) =
        row(id, status, state, title = "Side chat").copy(sideChatOf = of)

    private fun ids(nodes: List<InboxThreadNode>) = nodes.map { it.threadId }

    private fun everyId(nodes: List<InboxThreadNode>): List<String> =
        nodes.flatMap { listOf(it.threadId) + everyId(it.children) }

    /** One of everything the server can send. */
    private val mixed = listOf(
        row("pin", InboxStatus.DONE, InboxState.PINNED),
        row("in1", null),
        row("in2", InboxStatus.FAILED, at = now - 10),
        row("in2-sub", InboxStatus.DONE, parent = "in2"),
        row("in2-sub-settled", null, InboxState.SETTLED, parent = "in2"),
        row("work1", InboxStatus.WORKING, InboxState.WORKING, workingSince = now - 60_000),
        row("work1-sub", InboxStatus.NEEDS_INPUT, InboxState.WORKING, parent = "work1"),
        row("work2", InboxStatus.BACKGROUND, InboxState.WORKING, workingSince = now - 5_000),
        row("snz", InboxStatus.NEEDS_INPUT, InboxState.SNOOZED).copy(snoozeUntil = now + 3_600_000),
        row("set1", InboxStatus.DONE, InboxState.SETTLED).copy(settledAt = now - 50),
        row("set2", InboxStatus.NEEDS_INPUT, InboxState.SETTLED).copy(settledAt = now - 5),
        row("set2-sub", null, InboxState.SETTLED, parent = "set2"),
        side("side-open", of = "in1", status = InboxStatus.NEEDS_INPUT),
        side("side-working", of = "pin", status = InboxStatus.WORKING, state = InboxState.WORKING),
        side("side-settled", of = "in1", state = InboxState.SETTLED),
    )

    @Test
    fun `the inbox is exactly the pinned and inbox top-level rows that are not side chats`() {
        val s = InboxOrganizer.organize(inbox(*mixed.toTypedArray()))
        assertEquals(listOf("pin"), ids(s.pinned))
        assertEquals(listOf("in1", "in2"), ids(s.inbox))
        assertEquals(listOf("work1", "work2"), ids(s.working))
        assertEquals(listOf("snz"), ids(s.snoozed))
        assertEquals(listOf("set2", "set1"), ids(s.settled)) // most recently settled first
        assertEquals(3, s.inboxCount)
        assertEquals(3, s.count(Shelf.INBOX))
        assertEquals(2, s.count(Shelf.WORKING))
        assertEquals(1, s.count(Shelf.SNOOZED))
        assertEquals(2, s.count(Shelf.SETTLED))

        // Every row that is not a side chat is listed exactly once: on a shelf or under its parent.
        val all = everyId(s.pinned + s.inbox + s.working + s.snoozed + s.settled)
        assertEquals(mixed.filter { it.sideChatOf == null }.map { it.threadId }.sorted(), all.sorted())
        assertTrue(all.none { it.startsWith("side") })
    }

    @Test
    fun `needs you is drawn only from the open shelves`() {
        val s = InboxOrganizer.organize(inbox(*mixed.toTypedArray()))
        // The working subagent waits on the person. The snoozed, settled and side-chat rows that
        // also say needs_input stay where they are.
        val item = s.needsYou.single()
        assertEquals("work1-sub", item.row?.threadId)
        assertEquals("Thread work1", item.parentTitle)
        assertTrue(item.isSubagent)
        assertEquals(1, s.working.first().needsInputChildCount)
        // The counted inbox rows are each drawn once: under Needs you or below it.
        val drawn = s.needsYou.mapNotNull { it.row?.threadId }.filter { id -> (s.pinned + s.inbox).any { it.threadId == id } } +
            ids(s.pinnedBelow) + ids(s.inboxBelow)
        assertEquals(s.inboxCount, drawn.size)
        assertEquals(drawn.toSet().size, drawn.size)
        assertEquals(2, s.liveCount) // work1 and work2; the working side chat does not count
    }

    @Test
    fun `an inbox row that needs you moves up and is not listed twice`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("ask", InboxStatus.NEEDS_INPUT),
                row("pin-ask", InboxStatus.NEEDS_INPUT, InboxState.PINNED),
                row("plain", null),
            ),
        )
        assertEquals(setOf("ask", "pin-ask"), s.needsYou.mapNotNull { it.row?.threadId }.toSet())
        assertEquals(listOf("plain"), ids(s.inboxBelow))
        assertTrue(s.pinnedBelow.isEmpty())
        assertEquals(3, s.inboxCount)
    }

    // ---- Subagent nesting -------------------------------------------------------------

    @Test
    fun `subagents nest under their parent with badge counts`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("p", InboxStatus.WORKING, InboxState.WORKING, workingSince = now - 60_000),
                row("c1", InboxStatus.WORKING, InboxState.WORKING, parent = "p"),
                row("c2", InboxStatus.NEEDS_INPUT, InboxState.WORKING, parent = "p"),
                row("c3", null, InboxState.SETTLED, parent = "p"),
            ),
        )
        val parent = s.working.single()
        assertEquals(listOf("c2", "c1", "c3"), ids(parent.children)) // needs you, running, settled last
        assertEquals(1, parent.needsInputChildCount)
        assertEquals(1, parent.runningChildCount)
        assertEquals("3 subagents · 1 needs you · 1 running", parent.subagentSummary)
        assertTrue(s.inbox.isEmpty() && s.settled.isEmpty())
    }

    @Test
    fun `deeply nested needs-input grandchild is counted on the root and surfaced`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("root", InboxStatus.DONE),
                row("mid", InboxStatus.BACKGROUND, parent = "root"),
                row("leaf", InboxStatus.NEEDS_INPUT, parent = "mid", title = "Leaf"),
            ),
        )
        val root = s.inbox.single()
        assertEquals(1, root.needsInputChildCount)
        assertEquals(1, root.runningChildCount)
        assertEquals(2, root.descendantCount)
        val needs = s.needsYou.single()
        assertEquals("leaf", needs.row?.threadId)
        assertEquals("Thread mid", needs.parentTitle)
    }

    @Test
    fun `an open subagent never hides under a parked parent, a parked one does`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("settledParent", InboxStatus.DONE, InboxState.SETTLED),
                row("snoozedParent", InboxStatus.DONE, InboxState.SNOOZED),
                row("open1", InboxStatus.DONE, parent = "settledParent"),
                row("open2", InboxStatus.WORKING, InboxState.WORKING, parent = "snoozedParent"),
                row("parked", null, InboxState.SETTLED, parent = "settledParent"),
                row("lost", InboxStatus.FAILED, parent = "missing"),
            ),
        )
        assertEquals(listOf("open1", "lost"), ids(s.inbox))
        assertTrue(s.inbox.all { it.isOrphanedSubagent })
        assertEquals(listOf("open2"), ids(s.working))
        assertEquals(listOf("parked"), ids(s.settled.single().children))
        assertEquals(listOf("snoozedParent"), ids(s.snoozed))
    }

    @Test
    fun `parent cycles do not hang or drop rows`() {
        val shelved = InboxOrganizer.shelve(
            listOf(
                row("a", parent = "b"),
                row("b", parent = "a"),
                row("c", parent = "c"),
                row("d", parent = "a"),
            ),
        )
        assertEquals(listOf("a", "b", "c"), ids(shelved.inbox))
        assertEquals(listOf("d"), ids(shelved.inbox.first().children))
    }

    // ---- Requests, filter, chips ------------------------------------------------------

    @Test
    fun `a pending request marks an open thread, any other pending request gets its own card`() {
        val requests = listOf(
            AgentRequestItem(id = "r1", threadId = "run", title = "Auth key", label = "TS_KEY"),
            AgentRequestItem(id = "r2", threadId = "needs", title = "Token"),
            AgentRequestItem(id = "r3", threadId = "gone", title = "Machine link", kind = "machine_link"),
            AgentRequestItem(id = "r4", threadId = null, title = "Global secret"),
            AgentRequestItem(id = "r5", threadId = "needs", status = "answered"),
            AgentRequestItem(id = "r6", threadId = "settled", title = "Old"),
            AgentRequestItem(id = "r7", threadId = "side", title = "Side"),
        )
        val s = InboxOrganizer.organize(
            inbox(
                row("run", InboxStatus.WORKING, InboxState.WORKING, at = now),
                row("needs", InboxStatus.NEEDS_INPUT, at = now - 1),
                row("settled", null, InboxState.SETTLED),
                side("side", of = "needs"),
            ),
            requests,
        )
        val byThread = s.needsYou.filter { it.row != null }.associateBy { it.row!!.threadId }
        assertEquals(setOf("run", "needs"), byThread.keys)
        assertEquals(listOf("r1"), byThread.getValue("run").requests.map { it.id })
        assertEquals(listOf("r2"), byThread.getValue("needs").requests.map { it.id })
        // The working thread stays on its shelf; the request only lifts it into Needs you.
        assertEquals(listOf("run"), ids(s.working))
        val cards = s.needsYou.filter { it.row == null }
        assertEquals(listOf("request:r3", "request:r4", "request:r6", "request:r7"), cards.map { it.key })
        assertEquals(2, s.needsYou.indexOfFirst { it.row == null })
    }

    @Test
    fun `profile filter narrows every shelf and never hides Needs you`() {
        val profiles = listOf(
            InboxProfile("dev", "Dev", lastUsedAt = now),
            InboxProfile("research", "Research", lastUsedAt = now - 1_000),
        )
        val s = InboxOrganizer.organize(
            InboxListResponse(
                rows = listOf(
                    row("dev-done", InboxStatus.DONE, profile = "dev"),
                    row("dev-settled", null, InboxState.SETTLED, profile = "dev"),
                    row("res-done", InboxStatus.DONE, profile = "research"),
                    row("res-needs", InboxStatus.NEEDS_INPUT, profile = "research"),
                    row("res-run", InboxStatus.WORKING, InboxState.WORKING, profile = "research"),
                    row("res-settled", null, InboxState.SETTLED, profile = "research"),
                    side("hidden", of = "dev-done").copy(profileId = "notes"),
                ),
                profiles = profiles,
            ),
            profileFilter = "dev",
        )
        assertEquals(listOf("dev-done"), ids(s.inbox))
        assertEquals(listOf("dev-settled"), ids(s.settled))
        assertTrue(s.working.isEmpty())
        assertEquals("res-needs", s.needsYou.single().row?.threadId)
        assertEquals("dev", s.profileFilter)
        // A profile that only holds side chats offers no chip.
        assertEquals(listOf("dev", "research"), s.profileChips.map { it.profileId })
        assertEquals("Research", s.profileChips.last().displayName)
    }

    @Test
    fun `profile chips are capped but always keep the selected profile`() {
        val rows = (0 until 12).map { i -> row("t$i", InboxStatus.DONE, profile = "p$i", at = now - i * 1_000L) }
        val chips = InboxOrganizer.profileChips(rows, emptyList(), selected = "p11")
        assertEquals(InboxOrganizer.MAX_PROFILE_CHIPS + 1, chips.size)
        assertEquals("p0", chips.first().profileId)
        assertEquals("p11", chips.last().profileId)
    }

    // ---- Scale ------------------------------------------------------------------------

    @Test
    fun `1600 mostly settled rows organize correctly and fast`() {
        val rnd = Random(42)
        val rows = ArrayList<InboxRow>()
        for (i in 0 until 1_560) {
            rows += row("s$i", null, InboxState.SETTLED, profile = "profile${i % 17}",
                parent = if (i % 30 == 1) "s${i - 1}" else null).copy(settledAt = now - rnd.nextLong(1, 90L * 86_400_000L))
        }
        for (i in 0 until 24) {
            rows += if (i < 4) row("in$i", null, at = now - i) else side("side$i", of = "in${i % 4}")
        }
        rows += row("w", InboxStatus.WORKING, InboxState.WORKING)
        repeat(3) { rows += row("z$it", null, InboxState.SNOOZED) }
        while (rows.size < 1_600) rows += row("p${rows.size}", null, InboxState.PINNED)
        val data = InboxListResponse(rows = rows.shuffled(rnd))

        repeat(3) { InboxOrganizer.organize(data) }
        val start = System.nanoTime()
        val runs = 10
        var s: InboxShelves? = null
        repeat(runs) { s = InboxOrganizer.organize(data) }
        val avgMs = (System.nanoTime() - start) / 1_000_000.0 / runs
        val shelves = s!!
        assertTrue("organize took ${"%.1f".format(avgMs)} ms on average", avgMs < 100.0)

        assertEquals(setOf("in0", "in1", "in2", "in3"), ids(shelves.inbox).toSet())
        assertEquals(1_600 - 1_560 - 24 - 1 - 3, shelves.pinned.size)
        assertEquals(1_560 - 52, shelves.settled.size) // 52 settled subagents nest under settled parents
        assertEquals(1_560, everyId(shelves.settled).size)
        val settledAt = shelves.settled.map { it.row.settledAt!! }
        assertEquals(settledAt.sortedDescending(), settledAt)
        assertEquals(rows.size - 20, everyId(shelves.pinned + shelves.inbox + shelves.working + shelves.snoozed + shelves.settled).size)
    }

    // ---- Patches ----------------------------------------------------------------------

    @Test
    fun `optimistic settle hides the row until the server snapshot agrees`() {
        val rows = listOf(row("a", InboxStatus.DONE), row("b", InboxStatus.DONE))
        val patches = mapOf("a" to RowPatch(state = InboxState.SETTLED))
        val s = InboxOrganizer.organize(InboxListResponse(rows), patches = patches)
        assertEquals(listOf("b"), s.inbox.map { it.threadId })
        assertEquals(listOf("a"), s.settled.map { it.threadId })

        // Server hasn't caught up → keep; server settled → drop.
        assertEquals(patches, InboxOrganizer.prunePatches(rows, patches))
        val serverSettled = listOf(row("a", InboxStatus.DONE, InboxState.SETTLED), rows[1])
        assertTrue(InboxOrganizer.prunePatches(serverSettled, patches).isEmpty())
    }

    @Test
    fun `an optimistic settle takes the subagents with it, as the server does`() {
        val rows = listOf(
            row("p", InboxStatus.DONE),
            row("c", InboxStatus.DONE, parent = "p"),
            row("g", null, parent = "c"),
            row("other", null),
        )
        val s = InboxOrganizer.organize(InboxListResponse(rows), patches = mapOf("p" to RowPatch(state = InboxState.SETTLED)))
        // Without this the open subagents would flash into the inbox until the server answered.
        assertEquals(listOf("other"), s.inbox.map { it.threadId })
        assertEquals(listOf("p", "c", "g"), everyId(s.settled))
    }

    @Test
    fun `delete and mark read patches`() {
        val rows = listOf(row("a", InboxStatus.DONE), row("b", InboxStatus.WOKE))
        val patched = InboxOrganizer.applyPatches(
            rows,
            mapOf("a" to RowPatch(deleted = true), "b" to RowPatch(markRead = true)),
        )
        assertEquals(listOf("b"), patched.map { it.threadId })
        assertNull(patched.single().status)
        val pruned = InboxOrganizer.prunePatches(listOf(row("b", null)), mapOf("a" to RowPatch(deleted = true), "b" to RowPatch(markRead = true)))
        assertTrue(pruned.isEmpty())
        assertTrue(InboxOrganizer.applyPatches(rows, emptyMap()) === rows)
    }

    // ---- Profile view -----------------------------------------------------------------

    @Test
    fun `profile segments show only that profile with nesting`() {
        val rows = listOf(
            row("a", InboxStatus.DONE, profile = "dev", at = now - 10),
            row("a-c", InboxStatus.NEEDS_INPUT, parent = "a", profile = "dev"),
            row("b", InboxStatus.WORKING, InboxState.WORKING, profile = "dev", at = now - 20),
            row("pin", InboxStatus.DONE, InboxState.PINNED, profile = "dev"),
            row("s1", InboxStatus.DONE, InboxState.SETTLED, profile = "dev").copy(settledAt = now - 5),
            row("s2", InboxStatus.DONE, InboxState.SETTLED, profile = "dev").copy(settledAt = now - 1),
            row("other", InboxStatus.DONE, profile = "research"),
            side("side", of = "a"),
        )
        val active = InboxOrganizer.organizeProfile(rows, "dev", ProfileSegment.ACTIVE)
        // a has a waiting child so it sorts before the running thread.
        assertEquals(listOf("a", "b"), active.map { it.threadId })
        assertEquals(1, active.first().needsInputChildCount)
        assertEquals(listOf("pin"), InboxOrganizer.organizeProfile(rows, "dev", ProfileSegment.PINNED).map { it.threadId })
        assertEquals(listOf("s2", "s1"), InboxOrganizer.organizeProfile(rows, "dev", ProfileSegment.SETTLED).map { it.threadId })
        val counts = InboxOrganizer.profileSegmentCounts(rows, "dev")
        // Counts are the rows each segment lists: the nested subagent is not a row of its own.
        assertEquals(active.size, counts[ProfileSegment.ACTIVE])
        assertEquals(1, counts[ProfileSegment.PINNED])
        assertEquals(2, counts[ProfileSegment.SETTLED])
    }

    // ---- Search & archive -------------------------------------------------------------

    private val archive = listOf(
        row("pinned", InboxStatus.DONE, InboxState.PINNED, title = "Release checklist", at = now - 1),
        row("snoozed", InboxStatus.DONE, InboxState.SNOOZED, title = "Release notes draft", at = now - 2),
        row("settled", InboxStatus.DONE, InboxState.SETTLED, title = "Old release fix", profile = "ops", at = now - 3),
        row("auto", InboxStatus.DONE, title = "Nightly release automation", automation = true, at = now - 4),
        row("other", InboxStatus.DONE, title = "Tailscale setup", branch = "zlo/release-prep", at = now - 5),
    )

    @Test
    fun `archive chip filters`() {
        fun ids(f: ArchiveFilter, q: String = "", p: String? = null) =
            InboxOrganizer.searchLocal(archive, q, f, p).map { it.threadId }
        assertEquals(listOf("pinned", "snoozed", "settled", "auto", "other"), ids(ArchiveFilter.ALL))
        assertEquals(listOf("pinned"), ids(ArchiveFilter.PINNED))
        assertEquals(listOf("snoozed"), ids(ArchiveFilter.SNOOZED))
        assertEquals(listOf("settled"), ids(ArchiveFilter.SETTLED))
        assertEquals(listOf("auto"), ids(ArchiveFilter.AUTOMATIONS))
        assertEquals(listOf("settled"), ids(ArchiveFilter.ALL, p = "ops"))
    }

    @Test
    fun `a thread that moved to another computer is off every shelf and found by searching`() {
        val moved = row("gone", state = InboxState.SETTLED, title = "Port the parser")
            .copy(movedTo = InboxMovedTo("env-laptop", "Laptop", "t9"))
        val rows = listOf(row("here"), moved)
        val s = InboxOrganizer.organize(InboxListResponse(rows = rows))
        assertEquals(listOf("here"), s.inbox.map { it.threadId })
        assertTrue(s.settled.isEmpty())
        assertTrue(InboxOrganizer.organizeProfile(rows, "dev", ProfileSegment.SETTLED).isEmpty())
        assertEquals(listOf("here"), InboxOrganizer.searchLocal(rows, "").map { it.threadId })
        assertEquals(listOf("gone"), InboxOrganizer.searchLocal(rows, "parser").map { it.threadId })
    }

    @Test
    fun `a side chat is found by searching, never by browsing`() {
        val rows = archive + side("side", of = "pinned")
        assertTrue(InboxOrganizer.searchLocal(rows, "").none { it.threadId == "side" })
        assertEquals(listOf("side"), InboxOrganizer.searchLocal(rows, "side chat").map { it.threadId })
    }

    @Test
    fun `local search matches every term across title and branch, case-insensitively`() {
        fun ids(q: String) = InboxOrganizer.searchLocal(archive, q).map { it.threadId }
        assertEquals(listOf("pinned", "snoozed", "settled", "auto", "other"), ids("RELEASE"))
        assertEquals(listOf("snoozed"), ids("release   draft"))
        assertEquals(listOf("other"), ids("release-prep"))
        assertTrue(ids("nothing-like-this").isEmpty())
    }

    @Test
    fun `search merge keeps local first, adds backend-only hits, respects filters`() {
        val local = InboxOrganizer.searchLocal(archive, "release")
        val remote = listOf(
            HistorySearchHit(threadId = "pinned", snippet = "…checklist item 4…"),
            HistorySearchHit(threadId = "remote-only", title = "Archived design doc", snippet = "release train", profileId = "dev"),
            HistorySearchHit(threadId = "remote-ops", title = "Ops", profileId = "ops"),
            HistorySearchHit(threadId = "", title = "blank id"),
        )
        val byId = archive.associateBy { it.threadId }
        val merged = SearchMerge.merge(local, remote, byId, ArchiveFilter.ALL, null)
        assertEquals(listOf("pinned", "snoozed", "settled", "auto", "other", "remote-only", "remote-ops"), merged.map { it.threadId })
        assertEquals("…checklist item 4…", merged.first().snippet)
        assertFalse(merged.first().fromBackend)
        assertTrue(merged.first { it.threadId == "remote-only" }.fromBackend)

        // State filters can't classify uncached hits → dropped.
        val pinnedOnly = SearchMerge.merge(InboxOrganizer.searchLocal(archive, "release", ArchiveFilter.PINNED), remote, byId, ArchiveFilter.PINNED, null)
        assertEquals(listOf("pinned"), pinnedOnly.map { it.threadId })

        // Profile filter applies to backend hits by their profile id.
        val ops = SearchMerge.merge(InboxOrganizer.searchLocal(archive, "release", profileFilter = "ops"), remote, byId, ArchiveFilter.ALL, "ops")
        assertEquals(listOf("settled", "remote-ops"), ops.map { it.threadId })
    }

    // ---- Profiles directory -----------------------------------------------------------

    @Test
    fun `profile directory groups by section, recency first, Other last`() {
        val data = InboxListResponse(
            rows = listOf(
                row("a", InboxStatus.NEEDS_INPUT, profile = "zlo"),
                row("b", InboxStatus.WORKING, InboxState.WORKING, profile = "zlo"),
                row("c", InboxStatus.DONE, InboxState.SETTLED, profile = "zlo"),
                row("d", InboxStatus.DONE, profile = "loose", at = now - 99_999),
                row("e", InboxStatus.DONE, profile = "unlisted", at = 1),
            ),
            profiles = listOf(
                InboxProfile("thesis", "Thesis", lastUsedAt = now - 3_600_000, section = "Research", folder = "/Users/me/Documents/Thesis"),
                InboxProfile("zlo", "ZLO Mobile", lastUsedAt = now - 60_000, section = "Dev", folder = "/Users/me/Dev/ZLO mobile", gitBranch = "main"),
                InboxProfile("iron", "IronClaw", lastUsedAt = now - 600_000, section = "Dev"),
                InboxProfile("loose", "Loose", lastUsedAt = null, section = null),
            ),
        )
        val sections = ProfileDirectory.build(data)
        assertEquals(listOf("Dev", "Research", "Other"), sections.map { it.title })
        assertEquals(listOf("zlo", "iron"), sections[0].profiles.map { it.profileId })
        assertEquals(listOf("loose", "unlisted"), sections[2].profiles.map { it.profileId })
        val zlo = sections[0].profiles[0]
        assertEquals(1, zlo.needsInputCount)
        assertEquals(1, zlo.runningCount)
        assertEquals(3L, zlo.threadCount)
        assertEquals("~/Dev/ZLO mobile", zlo.shortFolder)
        assertEquals("main", zlo.gitBranch)
    }

    @Test
    fun `short path keeps the tail of long paths`() {
        assertEquals("~/a/b", ProfileDirectory.shortenPath("/Users/me/a/b/"))
        assertEquals("…/c/d", ProfileDirectory.shortenPath("/Users/me/a/b/c/d"))
        assertEquals("/srv/app", ProfileDirectory.shortenPath("/srv/app"))
    }

    // ---- Misc helpers -----------------------------------------------------------------

    @Test
    fun `snooze tomorrow lands at 9am local next day`() {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        val base = java.time.ZonedDateTime.of(2026, 12, 14, 22, 30, 0, 0, zone).toInstant().toEpochMilli()
        val wake = java.time.Instant.ofEpochMilli(SnoozeTimes.wakeAt(SnoozeOption.TOMORROW_MORNING, base, zone)).atZone(zone)
        assertEquals(15, wake.dayOfMonth)
        assertEquals(9, wake.hour)
        assertEquals(0, wake.minute)
        assertEquals(base + 3_600_000, SnoozeTimes.wakeAt(SnoozeOption.ONE_HOUR, base, zone))
        assertEquals(base + 4 * 3_600_000, SnoozeTimes.wakeAt(SnoozeOption.LATER_TODAY, base, zone))
    }

    @Test
    fun `wake label names the day the way a person would`() {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        fun at(day: Int, hour: Int) = java.time.ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()
        fun label(until: Long) = SnoozeTimes.wakeLabel(until, at(14, 22), zone, java.util.Locale.UK)
        assertEquals("Wakes today 23:00", label(at(14, 23)))
        assertEquals("Wakes tomorrow 09:00", label(at(15, 9)))
        assertEquals("Wakes Fri 09:00", label(at(18, 9)))
        assertEquals("Wakes 28 Dec 09:00", label(at(28, 9)))
        assertEquals("Waking now", label(at(13, 9)))
    }

    @Test
    fun `reason preview prefers the question line of the latest assistant message`() {
        val msgs = listOf(
            com.zlo.mobile.core.model.TimelineMessage(
                messageId = "1",
                kind = com.zlo.mobile.core.model.MessageKind.ASSISTANT,
                content = "Old message?",
            ),
            com.zlo.mobile.core.model.TimelineMessage(
                messageId = "2",
                kind = com.zlo.mobile.core.model.MessageKind.ASSISTANT,
                content = "## Plan ready\n\n```bash\nrm -rf?\n```\n**Should I** apply the migration to `prod`?\nThanks.",
            ),
            com.zlo.mobile.core.model.TimelineMessage(
                messageId = "3",
                kind = com.zlo.mobile.core.model.MessageKind.ASSISTANT,
                commentary = true,
                content = "thinking…",
            ),
        )
        assertEquals("Should I apply the migration to prod?", ReasonPreview.fromTimeline(msgs))
        assertEquals("Thanks.", ReasonPreview.fromTimeline(msgs, preferQuestion = false))
        assertNull(ReasonPreview.fromTimeline(emptyList()))
    }

    @Test
    fun `model catalog hides unauthenticated and hidden providers and models`() {
        val catalog = com.zlo.mobile.core.model.ProviderCatalogResponse(
            providers = listOf(
                com.zlo.mobile.core.model.ProviderInfo("claude", authenticated = true, models = listOf("opus", "sonnet"), worktrees = true),
                com.zlo.mobile.core.model.ProviderInfo("codex", authenticated = false, models = listOf("gpt")),
                com.zlo.mobile.core.model.ProviderInfo("gemini", authenticated = true, models = listOf("neon")),
            ),
            picker = com.zlo.mobile.core.model.ModelPickerPrefs(
                hiddenModels = listOf(com.zlo.mobile.core.model.HiddenModelRef("claude", "sonnet")),
                hiddenProviders = listOf("gemini"),
            ),
        )
        val visible = ModelCatalog.visibleProviders(catalog)
        assertEquals(listOf("claude"), visible.map { it.provider })
        assertEquals(listOf("opus"), visible.single().models)
        val sel = ModelCatalog.defaultSelection(visible, "claude", "sonnet")
        assertEquals(RouteSelection("claude", "opus", null), sel)
        assertTrue(ModelCatalog.isOverride(sel, "claude", "sonnet"))
        assertFalse(ModelCatalog.isOverride(RouteSelection("claude", "opus"), "claude", "opus"))
        assertTrue(ModelCatalog.supportsWorktrees(visible, "claude"))
        assertNotNull(ModelCatalog.defaultSelection(emptyList(), "x", "y").provider)
    }
}
