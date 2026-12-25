package com.zlo.mobile

import com.zlo.mobile.core.model.*
import java.time.LocalDate

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** A garden with one of everything it can show. */
internal fun missionFixture(now: Long = System.currentTimeMillis()): MissionMap {
    val opus = InboxEngine("claude-cli", "claude-cli", "claude-opus-5-6")
    val gpt = InboxEngine("codex", "codex", "gpt-6.3-astra")
    val pairing = MapProject(
        "th-main-build", title = "Build the ZLO Android app", state = MapProjectState.OPEN, workingSince = now - 47 * MIN,
        lastActivityAt = now - MIN, liveVerb = "Running the network tests", engine = opus, worktreeBranch = "zlo/mobile",
        goal = GoalRecord("An app that pairs over Tailscale and keeps every conversation at hand"),
        plan = WorkPlan(2, 5, steps = listOf(
            WorkStep("Read the pairing contract", PlanStepStatus.COMPLETED), WorkStep("Write the client", PlanStepStatus.COMPLETED),
            WorkStep("Run the network tests", PlanStepStatus.IN_PROGRESS), WorkStep("Draw the screens", PlanStepStatus.PENDING),
            WorkStep("Try it on a phone", PlanStepStatus.PENDING))),
        pulse = WorkPulse(now),
        tasks = listOf(
            MapTask("th-child-net", "Verify Tailscale pairing", MapTaskState.NEEDS_YOU, lastActivityAt = now - 14 * MIN, engine = opus),
            MapTask("th-child-inbox", "Organize the inbox and profiles", MapTaskState.WORKING, workingSince = now - 20 * MIN, lastActivityAt = now,
                liveVerb = "Editing InboxHome.kt", engine = gpt, runsOn = MapEnvironment("env-fake-other", "Fedora"), totalSubagents = 2),
            MapTask("th-child-icons", "Draw the launcher icon", MapTaskState.DONE, lastActivityAt = now - HOUR, outcome = "The icon is in all five sizes.", engine = opus),
        ),
    )
    val guide = MapProject(
        "th-working-guide", title = "Rewrite the pairing guide", state = MapProjectState.OPEN, workingSince = now - 9 * MIN,
        lastActivityAt = now, liveVerb = "Checking every command", plan = WorkPlan(3, 4), pulse = WorkPulse(now), engine = gpt,
    )
    val release = MapProject(
        "th-pinned-release", title = "Prepare the 1.4 release", state = MapProjectState.COMPLETE_UNREAD, keep = true,
        lastActivityAt = now - 2 * HOUR, lastEndedAt = now - 2 * HOUR, engine = opus,
        outcome = "The release is ready: 214 tests pass and the notes are written. Two migration steps need a restart, and both are in the notes.",
        earlier = listOf(EarlierResult("The changelog covers all 38 changes since 1.3.", now - 5 * HOUR)),
        next = listOf("Publish it", "Try the migration on a copy first"),
        decided = listOf(SettledQuestion("Should 1.4 still read the old settings file?", "Yes, until 1.6", now - DAY)),
        made = listOf(MadeFile("release-notes.md", "/work/release-notes.md")), changed = CodeChange(12, 340, 96),
    )
    val flaky = MapProject("th-failed-ci", title = "Investigate intermittent disconnects", state = MapProjectState.OPEN, lastActivityAt = now - 90 * MIN, engine = gpt)
    val review = MapProject(
        "th-thesis-draft", title = "Synthesize literature review section 3", state = MapProjectState.COMPLETE_READ,
        lastActivityAt = now - 20 * HOUR, lastEndedAt = now - 20 * HOUR, engine = opus, outcome = "Eleven studies, grouped by method. Three contradict each other.",
    )
    return MissionMap(
        revision = 40,
        novaThreadId = "th-nova",
        profiles = listOf(
            MapProfile("zlo-mobile", "ZLO Mobile", folder = "/work/zlo-mobile", gitBranch = "main", settledCount = 23, lastSettledAt = now - 2 * HOUR,
                recentSettledNotches = listOf(now - 2 * HOUR, now - DAY, now - 2 * DAY, now - 6 * DAY),
                about = "The Android app and everything that ships with it.",
                standing = ProfileStanding("Pairing works; the screens come next.", listOf("Test pairing on a second phone", "Write the store listing"), now),
                dates = listOf(MissionDate("d1", LocalDate.now().plusDays(1).toString(), "Show the app to the team", "th-main-build")),
                holds = listOf(HeldWord("h1", "Targets are at least 48 dp"), HeldWord("h2", "Android 8 and later", "Which versions should it support?")),
                projects = listOf(pairing), parkedProjects = listOf(
                    MapProject("th-inbox-plan", title = "Plan the 1.4 milestones", state = MapProjectState.PARKED, lastActivityAt = now - 9 * DAY))),
            MapProfile("ironclaw-builder", "IronClaw Builder", settledCount = 118, recentSettledNotches = List(9) { now - it * DAY - HOUR },
                projects = listOf(release, flaky, guide)),
            MapProfile("thesis", "Thesis", settledCount = 6, recentSettledNotches = listOf(now - 3 * DAY),
                dates = listOf(MissionDate("d2", LocalDate.now().plusDays(12).toString(), "Chapter 3 is due")), projects = listOf(review)),
            MapProfile("garden-house", "Garden house", settledCount = 4),
            MapProfile("music", "Music"),
        ),
        attention = listOf(
            AttentionItem(AttentionKind.CLI_APPROVAL, "gate:push", "th-child-net", "th-main-build", "zlo-mobile", "Build the ZLO Android app", "Verify Tailscale pairing",
                toolName = "Bash", question = "Run Bash: git push origin zlo/mobile",
                approval = ApprovalAsk("Allow Bash to run this?", "git push origin zlo/mobile --force-with-lease"),
                choices = listOf(AttentionChoice("allow", "Approve"), AttentionChoice("deny", "Decline")), raisedAt = now - 14 * MIN, blocks = 1, runId = "run-net"),
            AttentionItem(AttentionKind.QUESTION, "call-7", "th-main-build", "th-main-build", "zlo-mobile", "Build the ZLO Android app",
                question = "Which phones should the first version support?", why = "Older ones need a second build of the camera scanner.",
                choices = listOf(AttentionChoice("a", "Android 8 and later", "Covers nearly every phone", recommended = true), AttentionChoice("b", "Android 12 and later", "A smaller app")),
                novaSuggestion = "a", raisedAt = now - 5 * MIN, runId = "run-1", questionFieldId = "q1", questionOpen = true),
            AttentionItem(AttentionKind.BROKEN, "broken:th-failed-ci:1", "th-failed-ci", "th-failed-ci", "ironclaw-builder", "Investigate intermittent disconnects",
                question = "It stopped before it was done", why = "The provider closed the connection twice.",
                choices = listOf(AttentionChoice("continue", "Retry", recommended = true), AttentionChoice("open_sheet", "Inspect")), raisedAt = now - 90 * MIN),
        ),
    )
}

internal fun ledgerFixture(now: Long = System.currentTimeMillis()) = listOf(
    MissionLedgerRow("th-settled-notes", "zlo-mobile", "Draft the release notes for 1.2", outcome = "The notes cover 21 changes.", settledAt = now - 3 * HOUR,
        made = listOf(MadeFile("notes-1.2.md")), taskCount = 2),
    MissionLedgerRow("th-settled-flaky", "zlo-mobile", "Fix the flaky reconnect test", outcome = "A retry raced the old stream. It now waits for the close.",
        changed = CodeChange(3, 41, 12), settledAt = now - 2 * DAY, taskCount = 1),
    MissionLedgerRow("th-settled-old", "ironclaw-builder", "Configure Tailscale MagicDNS on Studio", outcome = "Stopped by the administrator.",
        outcomeSource = OutcomeSource.ERROR, settledAt = now - 2 * DAY - HOUR),
) + List(60) { MissionLedgerRow("th-older-$it", "thesis", "Read source ${it + 1}", outcome = "Summarised in two paragraphs.", settledAt = now - (4 + it) * DAY) }

internal fun missionContainer(map: MissionMap = missionFixture()) = FakeAppContainer(FakeZloRepository(mission = map, ledger = ledgerFixture()))
