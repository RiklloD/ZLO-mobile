package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.HistorySearchHit
import com.zlo.mobile.core.model.InboxEngine
import com.zlo.mobile.core.model.InboxListResponse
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

    // ---- Subagent folding -------------------------------------------------------------

    @Test
    fun `active children fold under a visible parent with badge counts`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("p", InboxStatus.WORKING, InboxState.WORKING, workingSince = now - 60_000),
                row("c1", InboxStatus.WORKING, InboxState.WORKING, parent = "p"),
                row("c2", InboxStatus.NEEDS_INPUT, InboxState.WORKING, parent = "p"),
            ),
        )
        assertEquals(listOf("p"), s.running.map { it.threadId })
        val parent = s.running.single()
        assertEquals(setOf("c1", "c2"), parent.children.map { it.threadId }.toSet())
        assertEquals(1, parent.needsInputChildCount)
        assertEquals(1, parent.runningChildCount)
        assertEquals("2 subagents · 1 needs you · 1 running", parent.subagentSummary)
        // Needs-input child is ordered first under its parent.
        assertEquals("c2", parent.children.first().threadId)
        // Children never appear as top-level cards.
        assertTrue(s.ready.none { it.threadId.startsWith("c") })
    }

    @Test
    fun `needs-input child surfaces in Needs You with parent breadcrumb and stays folded`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("p", InboxStatus.WORKING, InboxState.WORKING, title = "Build Android app"),
                row("child", InboxStatus.NEEDS_INPUT, InboxState.WORKING, parent = "p", title = "Worker A"),
            ),
        )
        val item = s.needsYou.single()
        assertEquals("child", item.row?.threadId)
        assertEquals("Build Android app", item.parentTitle)
        assertTrue(item.isSubagent)
        // Also still counted on the parent card.
        val parent = s.running.single()
        assertEquals(1, parent.needsInputChildCount)
        assertEquals("child", parent.children.single().threadId)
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
        val root = s.ready.single()
        assertEquals("root", root.threadId)
        assertEquals(1, root.needsInputChildCount)
        assertEquals(1, root.runningChildCount)
        assertEquals(2, root.descendantCount)
        val needs = s.needsYou.single()
        assertEquals("leaf", needs.row?.threadId)
        assertEquals("Thread mid", needs.parentTitle)
    }

    @Test
    fun `orphans of settled, missing or snoozed parents are promoted with subagent flag`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("settledParent", InboxStatus.DONE, InboxState.SETTLED),
                row("snoozedParent", InboxStatus.DONE, InboxState.SNOOZED),
                row("o1", InboxStatus.DONE, parent = "settledParent", at = now - 1),
                row("o2", InboxStatus.WORKING, InboxState.WORKING, parent = "missing"),
                row("o3", InboxStatus.FAILED, parent = "snoozedParent", at = now - 2),
            ),
        )
        val o1 = s.ready.first { it.threadId == "o1" }
        val o3 = s.ready.first { it.threadId == "o3" }
        val o2 = s.running.single()
        assertTrue(o1.isOrphanedSubagent)
        assertTrue(o2.isOrphanedSubagent)
        assertTrue(o3.isOrphanedSubagent)
        assertEquals("o2", o2.threadId)
        // Settled parent stays hidden; snoozed parent only counted.
        assertTrue(s.ready.none { it.threadId == "settledParent" || it.threadId == "snoozedParent" })
        assertEquals(1, s.snoozedCount)
    }

    @Test
    fun `settled children are not shown under an active parent`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("p", InboxStatus.DONE),
                row("c", InboxStatus.DONE, InboxState.SETTLED, parent = "p"),
            ),
        )
        val p = s.ready.single()
        assertFalse(p.hasChildren)
        assertNull(p.subagentSummary)
        assertFalse(p.isOrphanedSubagent)
    }

    @Test
    fun `parent cycles do not hang or drop rows`() {
        val forest = InboxOrganizer.buildForest(
            listOf(
                row("a", parent = "b"),
                row("b", parent = "a"),
                row("c", parent = "c"),
                row("d", parent = "a"),
            ),
        )
        fun all(nodes: List<InboxThreadNode>): List<String> = nodes.flatMap { listOf(it.threadId) + all(it.children) }
        assertEquals(setOf("a", "b", "c", "d"), all(forest).toSet())
        assertEquals(4, all(forest).size)
        // d still folds under a (a is a promoted cycle member).
        assertEquals(listOf("d"), forest.first { it.threadId == "a" }.children.map { it.threadId })
    }

    // ---- Sections ---------------------------------------------------------------------

    @Test
    fun `sections split by status, pinned rail excludes pinned from running and ready`() {
        val s = InboxOrganizer.organize(
            inbox(
                row("needs", InboxStatus.NEEDS_INPUT),
                row("pin", InboxStatus.WORKING, InboxState.PINNED),
                row("run", InboxStatus.WORKING, InboxState.WORKING, workingSince = now - 5_000),
                row("bg", InboxStatus.BACKGROUND, InboxState.WORKING, workingSince = now - 10_000),
                row("done", InboxStatus.DONE, at = now - 100),
                row("failed", InboxStatus.FAILED, at = now - 50),
                row("plain", null, at = now - 10),
                row("limited", InboxStatus.LIMITED, at = now - 200),
                row("stopped", InboxStatus.STOPPED, at = now - 300),
                row("snoozed", InboxStatus.DONE, InboxState.SNOOZED),
                row("settled", InboxStatus.DONE, InboxState.SETTLED),
            ),
        )
        assertEquals(listOf("needs"), s.needsYou.mapNotNull { it.row?.threadId })
        assertEquals(listOf("pin"), s.pinned.map { it.threadId })
        // Running ordered by longest-running first.
        assertEquals(listOf("bg", "run"), s.running.map { it.threadId })
        // Ready ordered by most recent activity.
        assertEquals(listOf("plain", "failed", "done", "limited", "stopped"), s.ready.map { it.threadId })
        assertEquals(1, s.snoozedCount)
        assertEquals(3, s.liveCount)
        assertTrue(s.hasRunning)
    }

    @Test
    fun `snoozed thread that needs input still reaches Needs You`() {
        val s = InboxOrganizer.organize(inbox(row("z", InboxStatus.NEEDS_INPUT, InboxState.SNOOZED)))
        assertEquals("z", s.needsYou.single().row?.threadId)
        assertTrue(s.ready.isEmpty())
    }

    @Test
    fun `pending agent requests attach to their thread, pull it into Needs You, and orphan requests get cards`() {
        val requests = listOf(
            AgentRequestItem(id = "r1", threadId = "run", title = "Auth key", label = "TS_KEY"),
            AgentRequestItem(id = "r2", threadId = "needs", title = "Token"),
            AgentRequestItem(id = "r3", threadId = "gone", title = "Machine link", kind = "machine_link"),
            AgentRequestItem(id = "r4", threadId = null, title = "Global secret"),
            AgentRequestItem(id = "r5", threadId = "needs", status = "answered"),
        )
        val s = InboxOrganizer.organize(
            inbox(
                row("run", InboxStatus.WORKING, InboxState.WORKING, at = now),
                row("needs", InboxStatus.NEEDS_INPUT, at = now - 1),
            ),
            requests,
        )
        val byThread = s.needsYou.filter { it.row != null }.associateBy { it.row!!.threadId }
        assertEquals(listOf("r1"), byThread.getValue("run").requests.map { it.id })
        assertEquals(listOf("r2"), byThread.getValue("needs").requests.map { it.id })
        // A request-bearing working thread moves out of Running Now.
        assertTrue(s.running.isEmpty())
        val orphanCards = s.needsYou.filter { it.row == null }
        assertEquals(listOf("request:r3", "request:r4"), orphanCards.map { it.key })
        // Thread cards come before standalone request cards.
        assertEquals(2, s.needsYou.indexOfFirst { it.row == null })
    }

    @Test
    fun `profile filter narrows ready only and never hides Needs You`() {
        val profiles = listOf(
            InboxProfile("dev", "Dev", lastUsedAt = now),
            InboxProfile("research", "Research", lastUsedAt = now - 1_000),
        )
        val s = InboxOrganizer.organize(
            InboxListResponse(
                rows = listOf(
                    row("dev-done", InboxStatus.DONE, profile = "dev"),
                    row("res-done", InboxStatus.DONE, profile = "research"),
                    row("res-needs", InboxStatus.NEEDS_INPUT, profile = "research"),
                    row("res-run", InboxStatus.WORKING, InboxState.WORKING, profile = "research"),
                ),
                profiles = profiles,
            ),
            profileFilter = "dev",
        )
        assertEquals(listOf("dev-done"), s.ready.map { it.threadId })
        assertEquals("res-needs", s.needsYou.single().row?.threadId)
        assertEquals("res-run", s.running.single().threadId)
        assertEquals("dev", s.profileFilter)
        val chips = s.profileChips.associateBy { it.profileId }
        assertEquals(listOf("dev", "research"), s.profileChips.map { it.profileId })
        assertEquals(1, chips.getValue("research").needsInputCount)
        assertEquals(1, chips.getValue("research").runningCount)
        assertEquals(1, chips.getValue("research").unreadCount)
        assertEquals("Research", chips.getValue("research").displayName)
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
    fun `1600 rows organize correctly and fast`() {
        val rnd = Random(42)
        val statuses = InboxStatus.entries + listOf<InboxStatus?>(null, null, null)
        val rows = ArrayList<InboxRow>()
        // 200 parents each with up to 3 children, plus independent rows, to 1,600 total.
        for (p in 0 until 200) {
            rows += row(
                "p$p",
                status = if (p % 4 == 0) InboxStatus.WORKING else statuses[rnd.nextInt(statuses.size)],
                state = if (p % 25 == 0) InboxState.SETTLED else InboxState.INBOX,
                profile = "profile${p % 17}",
                at = now - rnd.nextLong(0, 30L * 86_400_000L),
                workingSince = now - 1_000L * p,
            )
            repeat(3) { c ->
                rows += row(
                    "p$p-c$c",
                    status = if (c == 0 && p % 10 == 0) InboxStatus.NEEDS_INPUT else statuses[rnd.nextInt(statuses.size)],
                    state = if (c == 2 && p % 3 == 0) InboxState.SETTLED else InboxState.WORKING,
                    parent = "p$p",
                    profile = "profile${p % 17}",
                    at = now - rnd.nextLong(0, 30L * 86_400_000L),
                )
            }
        }
        var i = 0
        while (rows.size < 1_600) {
            val state = when (i % 20) {
                0 -> InboxState.SETTLED
                1 -> InboxState.SNOOZED
                2 -> InboxState.PINNED
                else -> InboxState.INBOX
            }
            rows += row(
                "x$i",
                status = statuses[rnd.nextInt(statuses.size)],
                state = state,
                profile = "profile${i % 17}",
                at = now - rnd.nextLong(0, 90L * 86_400_000L),
                parent = if (i % 50 == 0) "missing-$i" else null,
            )
            i++
        }
        assertEquals(1_600, rows.size)
        val data = InboxListResponse(rows = rows.shuffled(rnd))

        // Warm up the JIT, then time.
        repeat(3) { InboxOrganizer.organize(data) }
        val start = System.nanoTime()
        val runs = 10
        var s: InboxSections? = null
        repeat(runs) { s = InboxOrganizer.organize(data) }
        val avgMs = (System.nanoTime() - start) / 1_000_000.0 / runs
        val sections = s!!
        assertTrue("organize took ${"%.1f".format(avgMs)} ms on average", avgMs < 100.0)

        // Every visible (non-settled, non-snoozed) row appears exactly once in the forest.
        fun ids(nodes: List<InboxThreadNode>): List<String> = nodes.flatMap { listOf(it.threadId) + ids(it.children) }
        val visible = rows.filter { it.state != InboxState.SETTLED && it.state != InboxState.SNOOZED }
        val forest = InboxOrganizer.buildForest(visible)
        val all = ids(forest)
        assertEquals(visible.size, all.size)
        assertEquals(visible.map { it.threadId }.toSet(), all.toSet())

        // Each root lands in exactly one home: pinned rail, Needs You, Running or Ready.
        val needsIds = sections.needsYou.mapNotNull { it.row?.threadId }.toSet()
        val pinnedIds = sections.pinned.map { it.threadId }.toSet()
        val runningIds = sections.running.map { it.threadId }.toSet()
        val readyIds = sections.ready.map { it.threadId }.toSet()
        for (root in forest) {
            val id = root.threadId
            val homes = listOf(id in pinnedIds, id in runningIds, id in readyIds).count { it }
            when {
                root.row.state == InboxState.PINNED -> assertTrue(id in pinnedIds && homes == 1)
                id in needsIds -> assertEquals("$id only in Needs You", 0, homes)
                else -> assertEquals("$id placed once", 1, homes)
            }
        }
        assertEquals(forest.size - forest.count { it.threadId in needsIds && it.row.state != InboxState.PINNED },
            pinnedIds.size + runningIds.size + readyIds.size)

        // Every non-settled NEEDS_INPUT row (including folded children) is in Needs You.
        val expectedNeeds = rows.filter { it.status == InboxStatus.NEEDS_INPUT && it.state != InboxState.SETTLED }
            .map { it.threadId }.toSet()
        assertTrue(expectedNeeds.isNotEmpty())
        assertEquals(expectedNeeds, needsIds)

        // Ready is sorted by recency; Running holds only live rows; nothing settled is shown.
        assertEquals(sections.ready.sortedByDescending { it.row.lastActivityAt }.map { it.threadId }, sections.ready.map { it.threadId })
        assertTrue(sections.running.all { it.row.isLiveWorking })
        assertTrue(sections.pinned.all { it.row.state == InboxState.PINNED })

        // Children of a settled parent (p0 is settled) are promoted, not lost.
        val roots = forest.associateBy { it.threadId }
        listOf("p0-c0", "p0-c1").forEach { id -> assertTrue("$id promoted", roots[id]?.isOrphanedSubagent == true) }
        // Children of a visible parent are folded (p1 is visible).
        assertTrue(roots["p1"]!!.children.isNotEmpty())
        assertNull(roots["p1-c0"])
    }

    // ---- Patches ----------------------------------------------------------------------

    @Test
    fun `optimistic settle hides the row until the server snapshot agrees`() {
        val rows = listOf(row("a", InboxStatus.DONE), row("b", InboxStatus.DONE))
        val patches = mapOf("a" to RowPatch(state = InboxState.SETTLED))
        val s = InboxOrganizer.organize(InboxListResponse(rows), patches = patches)
        assertEquals(listOf("b"), s.ready.map { it.threadId })

        // Server hasn't caught up → keep; server settled → drop.
        assertEquals(patches, InboxOrganizer.prunePatches(rows, patches))
        val serverSettled = listOf(row("a", InboxStatus.DONE, InboxState.SETTLED), rows[1])
        assertTrue(InboxOrganizer.prunePatches(serverSettled, patches).isEmpty())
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
        )
        val active = InboxOrganizer.organizeProfile(rows, "dev", ProfileSegment.ACTIVE)
        // a has a waiting child so it sorts before the running thread.
        assertEquals(listOf("a", "b"), active.map { it.threadId })
        assertEquals(1, active.first().needsInputChildCount)
        assertEquals(listOf("pin"), InboxOrganizer.organizeProfile(rows, "dev", ProfileSegment.PINNED).map { it.threadId })
        assertEquals(listOf("s2", "s1"), InboxOrganizer.organizeProfile(rows, "dev", ProfileSegment.SETTLED).map { it.threadId })
        val counts = InboxOrganizer.profileSegmentCounts(rows, "dev")
        assertEquals(3, counts[ProfileSegment.ACTIVE])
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
