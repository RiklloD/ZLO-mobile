package com.zlo.mobile.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Rich in-memory fake repository for unit tests, Compose previews, and offline UI development.
 */
/**
 * [settledExtra] adds that many settled threads, to see a long Settled shelf. Without a [mission]
 * it is a computer from before Mission Control.
 */
class FakeZloRepository(
    emptyInbox: Boolean = false,
    settledExtra: Int = 0,
    mission: MissionMap? = null,
    private val ledger: List<MissionLedgerRow> = emptyList(),
) : ZloRepository, ConnectionStore, PairingService, DraftStore, MonitorPreferencesStore {
    private val now = System.currentTimeMillis()

    private val defaultEnv = SavedEnvironment(
        environmentId = "98f9a4cd-dda6-4f74-b5d0-664ad6f7bcee",
        label = "Studio Mac",
        routes = listOf(
            SavedRoute(RouteKind.TAILNET, "https://studio-mac.tailabc123.ts.net:8443"),
            SavedRoute(RouteKind.LOCAL_DEV, "http://127.0.0.1:3000"),
        ),
        deviceId = "dev_fake_01",
        serverVersion = "1.2.0",
        lastConnectedAt = now,
    )

    private val _environments = MutableStateFlow(listOf(defaultEnv))
    override val environments: StateFlow<List<SavedEnvironment>> = _environments.asStateFlow()

    private val _activeEnvironmentId = MutableStateFlow<String?>(defaultEnv.environmentId)
    override val activeEnvironmentId: StateFlow<String?> = _activeEnvironmentId.asStateFlow()

    private val _connectionStatus = MutableStateFlow<ConnectionStatus>(
        ConnectionStatus.Live(defaultEnv, defaultEnv.primaryUrl!!),
    )
    override val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val tokens = mutableMapOf(defaultEnv.environmentId to "icd_dev_fake_01_secret")

    private val sampleProfiles = listOf(
        InboxProfile(
            profileId = "zlo-mobile",
            displayName = "ZLO Mobile",
            gitBranch = "main",
            lastUsedAt = now - 60_000,
            folder = "/Users/me/Dev/ZLO mobile",
            section = "Dev",
        ),
        InboxProfile(
            profileId = "ironclaw-builder",
            displayName = "IronClaw Builder",
            gitBranch = "rune-port",
            lastUsedAt = now - 600_000,
            folder = "/Users/me/ironclaw",
            section = "Dev",
        ),
        InboxProfile(
            profileId = "thesis",
            displayName = "Thesis",
            gitBranch = null,
            lastUsedAt = now - 3_600_000,
            folder = "/Users/me/Documents/Thesis",
            section = "Research",
        ),
    )

    private val sampleRows = listOf(
        InboxRow(
            threadId = "th-main-build",
            title = "Build the ZLO Android app",
            profileId = "zlo-mobile",
            state = InboxState.WORKING,
            status = InboxStatus.WORKING,
            engines = listOf(
                InboxEngine("antigravity", "antigravity", "gemini-4-neon"),
                InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5"),
            ),
            lastActivityAt = now - 12_000,
            workingSince = now - 145_000,
            worktreeBranch = "main",
        ),
        InboxRow(
            threadId = "th-child-net",
            title = "Verify Tailscale pairing",
            profileId = "zlo-mobile",
            state = InboxState.WORKING,
            status = InboxStatus.NEEDS_INPUT,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
            lastActivityAt = now - 8_000,
            workingSince = now - 90_000,
            parentThreadId = "th-main-build",
            worktreeBranch = "zlo/worker-net",
        ),
        InboxRow(
            threadId = "th-child-inbox",
            title = "Organize the inbox and profiles",
            profileId = "zlo-mobile",
            state = InboxState.WORKING,
            status = InboxStatus.WORKING,
            engines = listOf(InboxEngine("claude-cli-2", "claude-cli-2", "claude-opus-5-5")),
            lastActivityAt = now - 25_000,
            workingSince = now - 85_000,
            parentThreadId = "th-main-build",
            worktreeBranch = "zlo/worker-inbox",
        ),
        InboxRow(
            threadId = "th-pinned-release",
            title = "ZLO v1.3 release checklist & migration notes",
            profileId = "ironclaw-builder",
            state = InboxState.PINNED,
            status = InboxStatus.DONE,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-fable-5-2")),
            lastActivityAt = now - 900_000,
        ),
        InboxRow(
            threadId = "th-thesis-draft",
            title = "Synthesize literature review section 3",
            profileId = "thesis",
            state = InboxState.INBOX,
            status = InboxStatus.DONE,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
            lastActivityAt = now - 2_400_000,
        ),
        InboxRow(
            threadId = "th-failed-ci",
            title = "Investigate intermittent disconnects",
            profileId = "ironclaw-builder",
            state = InboxState.INBOX,
            status = InboxStatus.FAILED,
            engines = listOf(InboxEngine("codex", "codex", "gpt-6.3-astra")),
            lastActivityAt = now - 5_400_000,
        ),
        InboxRow(
            threadId = "th-settled-old",
            title = "Configure Tailscale MagicDNS on Studio",
            profileId = "ironclaw-builder",
            state = InboxState.SETTLED,
            status = null,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-sonnet-5-5")),
            lastActivityAt = now - 86_400_000,
            settledAt = now - 80_000_000,
        ),
        InboxRow(
            threadId = "th-working-guide",
            title = "Rewrite the pairing guide",
            profileId = "ironclaw-builder",
            state = InboxState.WORKING,
            status = InboxStatus.WORKING,
            engines = listOf(InboxEngine("codex", "codex", "gpt-6.3-astra")),
            lastActivityAt = now - 20_000,
            workingSince = now - 41_000,
        ),
        InboxRow(
            threadId = "th-inbox-plan",
            title = "Plan the 1.4 milestones",
            profileId = "zlo-mobile",
            state = InboxState.INBOX,
            status = null,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
            lastActivityAt = now - 7_200_000,
        ),
        InboxRow(
            threadId = "th-side-chat",
            title = "Side chat",
            profileId = "thesis",
            state = InboxState.INBOX,
            status = null,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
            lastActivityAt = now - 1_800_000,
            sideChatOf = "th-thesis-draft",
        ),
        InboxRow(
            threadId = "th-snoozed-costs",
            title = "Compare hosting costs for the relay",
            profileId = "ironclaw-builder",
            state = InboxState.SNOOZED,
            status = null,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
            lastActivityAt = now - 10_800_000,
            snoozeUntil = now + 64_800_000,
        ),
        InboxRow(
            threadId = "th-settled-notes",
            title = "Draft the release notes for 1.2",
            profileId = "zlo-mobile",
            state = InboxState.SETTLED,
            status = null,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
            lastActivityAt = now - 172_800_000,
            settledAt = now - 7_200_000,
        ),
        InboxRow(
            threadId = "th-settled-flaky",
            title = "Fix the flaky reconnect test",
            profileId = "zlo-mobile",
            state = InboxState.SETTLED,
            status = null,
            engines = listOf(InboxEngine("codex", "codex", "gpt-6.3-astra")),
            lastActivityAt = now - 260_000_000,
            settledAt = now - 250_000_000,
        ),
        InboxRow(
            threadId = "th-settled-flaky-child",
            title = "Bisect the reconnect regression",
            profileId = "zlo-mobile",
            state = InboxState.SETTLED,
            status = null,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
            lastActivityAt = now - 261_000_000,
            settledAt = now - 250_000_000,
            parentThreadId = "th-settled-flaky",
        ),
        InboxRow(
            threadId = "th-settled-icons",
            title = "Tidy the profile icons",
            profileId = "ironclaw-builder",
            state = InboxState.SETTLED,
            status = null,
            engines = listOf(InboxEngine("antigravity", "antigravity", "gemini-4-neon")),
            lastActivityAt = now - 600_000_000,
            settledAt = now - 590_000_000,
        ),
        InboxRow(
            threadId = "th-settled-sources",
            title = "Collect sources for chapter 2",
            profileId = "thesis",
            state = InboxState.SETTLED,
            status = null,
            engines = listOf(InboxEngine("claude-cli", "claude-cli", "claude-opus-5-5")),
            lastActivityAt = now - 1_300_000_000,
            settledAt = now - 1_290_000_000,
        ),
    ) + List(settledExtra) { i ->
        InboxRow(
            threadId = "th-settled-extra-$i",
            title = "Settled thread ${i + 1}",
            profileId = sampleProfiles[i % sampleProfiles.size].profileId,
            state = InboxState.SETTLED,
            lastActivityAt = now - 1_400_000_000 - i * 3_600_000L,
            settledAt = now - 1_400_000_000 - i * 3_600_000L,
        )
    }

    /** The server keeps a pin apart from the state it shows: a settled pin comes back pinned. */
    private val pinned = sampleRows.filter { it.state == InboxState.PINNED }.mapTo(mutableSetOf()) { it.threadId }

    private val _inboxState = MutableStateFlow(
        InboxListResponse(
            rows = if (emptyInbox) emptyList() else sampleRows,
            profiles = sampleProfiles,
            lastUsedProfileId = "zlo-mobile",
        ),
    )
    override val inboxState: StateFlow<InboxListResponse> = _inboxState.asStateFlow()

    private val _cachedInboxLoaded = MutableStateFlow(true)
    override val cachedInboxLoaded: StateFlow<Boolean> = _cachedInboxLoaded.asStateFlow()

    private val _pendingAgentRequests = MutableStateFlow(
        if (emptyInbox) emptyList() else listOf(
            AgentRequestItem(
                id = "req-1",
                kind = "secret",
                threadId = "th-child-net",
                title = "Tailscale Auth Key",
                prompt = "Add a temporary key to test the connection.",
                label = "TAILSCALE_AUTH_KEY",
                status = "pending",
            ),
        ),
    )
    override val pendingAgentRequests: StateFlow<List<AgentRequestItem>> = _pendingAgentRequests.asStateFlow()

    private val _pendingDraft = MutableStateFlow<NewThreadDraft?>(null)
    override val pendingDraft: StateFlow<NewThreadDraft?> = _pendingDraft.asStateFlow()

    private val _monitorPrefs = MutableStateFlow(MonitorPreferences())
    override val preferences: StateFlow<MonitorPreferences> = _monitorPrefs.asStateFlow()

    private val messagesByThread = mutableMapOf(
        "th-pinned-release" to mutableListOf(
            TimelineMessage("release", 1, MessageKind.ASSISTANT, MessageStatus.FINALIZED,
                content = "The checklist is ready for review."),
        ),
        "th-thesis-draft" to mutableListOf(
            TimelineMessage("draft", 1, MessageKind.ASSISTANT, MessageStatus.FINALIZED,
                content = "I grouped the studies by research method."),
        ),
        "th-child-inbox" to mutableListOf(
            TimelineMessage("review", 1, MessageKind.USER, MessageStatus.FINALIZED,
                content = "Run the inbox regression tests before merging."),
            TimelineMessage("plan", 2, MessageKind.ASSISTANT, MessageStatus.FINALIZED,
                content = "The new filters are in place. I’ll run the focused tests in the mobile workspace."),
        ),
        "th-failed-ci" to mutableListOf(
            TimelineMessage("repro", 1, MessageKind.USER, MessageStatus.FINALIZED,
                content = "Reproduce the flaky stream test and check whether the retry closes the previous connection."),
            TimelineMessage("logs", 2, MessageKind.ASSISTANT, MessageStatus.FINALIZED,
                content = "The first four runs passed. On the fifth, the reconnect fired before the old stream closed."),
            TimelineMessage("test", 3, MessageKind.CAPABILITY_DISPLAY_PREVIEW, MessageStatus.FINALIZED,
                content = """{"capability_id":"cli.shell","input_summary":"./gradlew :core:net:test","status":"failed","summary":"One test failed"}"""),
        ),
        "th-main-build" to mutableListOf(
            TimelineMessage(
                messageId = "m1",
                sequence = 1,
                kind = MessageKind.USER,
                status = MessageStatus.FINALIZED,
                createdAt = "2026-12-14T11:17:49Z",
                turnRunId = "run-0",
                content = "Build an Android app to connect to ZLO over Tailscale with clean thread organization.",
            ),
            TimelineMessage(
                messageId = "m2",
                sequence = 2,
                kind = MessageKind.CAPABILITY_DISPLAY_PREVIEW,
                status = MessageStatus.FINALIZED,
                createdAt = "2026-12-14T11:18:02Z",
                turnRunId = "run-0",
                content = """{"capability_id":"cli.read_file","input_summary":"crates/product/ironclaw_webui/CONTRACT.md","status":"completed","summary":"Read 350 lines"}""",
            ),
            TimelineMessage(
                messageId = "m3",
                sequence = 3,
                kind = MessageKind.ASSISTANT,
                status = MessageStatus.FINALIZED,
                createdAt = "2026-12-14T11:18:20Z",
                turnRunId = "run-0",
                content = "## Architecture Ready\n\nI inspected ZLO's remote-environment contract and scaffolded a native Kotlin + Jetpack Compose app:\n\n```kotlin\nval lane = StreamLane(maxThreadSlots = 1)\nlane.subscribeInbox()\n```\n\nTwo Opus 5.5 workers are currently implementing `:core:net` and `:feature:inbox`.",
            ),
            TimelineMessage("m4", 4, MessageKind.USER, MessageStatus.FINALIZED,
                content = "What happens if the phone sleeps while another agent is working?"),
            TimelineMessage("m5", 5, MessageKind.CAPABILITY_DISPLAY_PREVIEW, MessageStatus.FINALIZED,
                content = """{"capability_id":"cli.read_file","input_summary":"ThreadSync.kt","status":"completed","summary":"Read 84 lines"}"""),
            TimelineMessage("m6", 6, MessageKind.ASSISTANT, MessageStatus.FINALIZED,
                turnRunId = "run-0", content = """
                    **The computer keeps working.** The phone can disconnect without cancelling the run.

                    On resume, refresh the timeline before listening for new events.

                    ```kotlin
                    if (foreground) {
                        refreshTimeline()
                        streams.resume(cursor)
                    }
                    ```

                    This keeps the last reply visible while the stream reconnects.
                """.trimIndent()),
        ),
    )

    private val queuesByThread = mutableMapOf(
        "th-main-build" to QueueDoc(
            threadId = "th-main-build",
            held = false,
            running = true,
            runtime = "antigravity",
            activeRunId = "run-1",
            items = listOf(
                QueueItem(
                    id = "q1",
                    text = "Run full Gradle assembleDebug once workers land.",
                    position = 1.0,
                    status = "queued",
                    createdAt = now - 30_000,
                ),
            ),
        ),
    )

    override suspend fun saveEnvironment(env: SavedEnvironment, token: String) {
        tokens[env.environmentId] = token
        val list = _environments.value.filterNot { it.environmentId == env.environmentId } + env
        _environments.value = list
        _activeEnvironmentId.value = env.environmentId
        _connectionStatus.value = ConnectionStatus.Live(env, env.primaryUrl.orEmpty())
    }

    override suspend fun setActiveEnvironment(environmentId: String) {
        val env = _environments.value.firstOrNull { it.environmentId == environmentId } ?: return
        _activeEnvironmentId.value = environmentId
        _connectionStatus.value = ConnectionStatus.Live(env, env.primaryUrl.orEmpty())
    }

    override suspend fun removeEnvironment(environmentId: String) {
        tokens.remove(environmentId)
        val remaining = _environments.value.filterNot { it.environmentId == environmentId }
        _environments.value = remaining
        if (_activeEnvironmentId.value == environmentId) {
            val next = remaining.firstOrNull()
            _activeEnvironmentId.value = next?.environmentId
            _connectionStatus.value = if (next != null) {
                ConnectionStatus.Live(next, next.primaryUrl.orEmpty())
            } else {
                ConnectionStatus.Disconnected
            }
        }
    }

    override suspend fun getToken(environmentId: String): String? = tokens[environmentId]

    override suspend fun setAllowInsecureHost(environmentId: String, allow: Boolean) {
        _environments.value = _environments.value.map {
            if (it.environmentId == environmentId) it.copy(allowInsecureLocal = allow) else it
        }
    }

    override suspend fun probeDescriptor(origin: String): Result<EnvironmentDescriptor> =
        Result.success(
            EnvironmentDescriptor(
                environmentId = defaultEnv.environmentId,
                label = defaultEnv.label,
                serverVersion = "1.2.0",
                protocolVersion = ZLO_PROTOCOL_VERSION,
                pairing = listOf(PairingMethod.TAILNET_IDENTITY, PairingMethod.ONE_TIME_CODE),
                tailnetUrl = origin,
                peerLinks = true,
            ),
        )

    override suspend fun pairByTailnet(origin: String, client: PairClient): Result<Pair<SavedEnvironment, String>> =
        Result.success(defaultEnv to "icd_fake_tailnet_token")

    override suspend fun pairWithCode(origin: String, code: String, client: PairClient): Result<Pair<SavedEnvironment, String>> =
        Result.success(defaultEnv to "icd_fake_code_token")

    override suspend fun pairWithLegacyToken(origin: String, token: String): Result<Pair<SavedEnvironment, String>> =
        Result.success(defaultEnv.copy(legacyToken = true) to token)

    override suspend fun listDevices(): Result<List<DeviceRecord>> = Result.success(
        listOf(
            DeviceRecord(
                deviceId = "dev_fake_01",
                label = "Xiaomi 17T Pro",
                os = "Android",
                appVersion = "0.1.0",
                pairedBy = "tailnet_identity",
                createdAt = "2026-12-14T11:00:00Z",
                lastSeenAt = "2026-12-14T12:15:00Z",
                current = true,
            ),
        ),
    )

    override suspend fun revokeDevice(deviceId: String): Result<Unit> = Result.success(Unit)

    override suspend fun mintPairingCode(): Result<PairingCodeIssued> =
        Result.success(PairingCodeIssued("7KQ2-M9XD-4TRA", "2026-12-14T12:30:00Z"))

    override suspend fun fetchSession(): Result<SessionInfo> = Result.success(
        SessionInfo(
            tenantId = "reborn-cli",
            userId = "reborn-cli",
            sessionChannelExtensionId = "web-app",
        ),
    )

    override suspend fun refreshInbox(): Result<InboxListResponse> = Result.success(_inboxState.value)

    override suspend fun mutateInbox(threadId: String, action: InboxAction, until: Long?): Result<InboxListResponse> {
        val rows = _inboxState.value.rows
        if (action == InboxAction.PIN) pinned += threadId
        if (action == InboxAction.UNPIN) pinned -= threadId
        // A settle takes the thread's subagents with it, as the server does.
        val settling = mutableSetOf<String>()
        if (action == InboxAction.SETTLE) {
            settling += threadId
            do {
                val before = settling.size
                rows.forEach { if (it.parentThreadId in settling) settling += it.threadId }
            } while (settling.size != before)
        }
        fun open(row: InboxRow) = if (row.threadId in pinned) InboxState.PINNED else InboxState.INBOX
        val updated = rows.map { row ->
            when {
                row.threadId in settling -> row.copy(state = InboxState.SETTLED, settledAt = System.currentTimeMillis())
                row.threadId != threadId -> row
                else -> when (action) {
                    InboxAction.PIN, InboxAction.UNPIN ->
                        if (row.state == InboxState.PINNED || row.state == InboxState.INBOX) row.copy(state = open(row)) else row
                    InboxAction.SNOOZE -> row.copy(state = InboxState.SNOOZED, snoozeUntil = until)
                    InboxAction.WAKE -> row.copy(state = open(row), snoozeUntil = null)
                    InboxAction.UNSETTLE -> row.copy(state = open(row), settledAt = null)
                    InboxAction.VISIT -> if (row.status == InboxStatus.DONE || row.status == InboxStatus.WOKE) {
                        row.copy(status = null)
                    } else {
                        row
                    }
                    InboxAction.SETTLE -> row
                }
            }
        }
        val next = _inboxState.value.copy(rows = updated)
        _inboxState.value = next
        return Result.success(next)
    }

    override suspend fun listProfiles(): Result<ProfileListResponse> = Result.success(
        ProfileListResponse(
            profiles = sampleProfiles.map { p ->
                ProfileInfo(
                    profileId = p.profileId,
                    displayName = p.displayName,
                    section = p.section,
                    defaultProvider = "claude-cli",
                    defaultModel = "claude-opus-5-5",
                    workingFolder = p.folder,
                    effectiveFolder = p.folder.orEmpty(),
                    gitBranch = p.gitBranch,
                    threadCount = _inboxState.value.rows.count { it.profileId == p.profileId }.toLong(),
                    lastUsedAt = p.lastUsedAt,
                )
            },
            lastUsedProfileId = "zlo-mobile",
        ),
    )

    override suspend fun fetchProfileIcon(profileId: String): Result<ProfileIcon?> = Result.success(null)

    override suspend fun searchHistory(query: String): Result<List<HistorySearchHit>> {
        val q = query.trim().lowercase()
        val hits = _inboxState.value.rows
            .filter { it.displayTitle.lowercase().contains(q) }
            .map { HistorySearchHit(threadId = it.threadId, title = it.displayTitle, profileId = it.profileId) }
        return Result.success(hits)
    }

    /** Set to change what the mission says, as the computer would. */
    val mission = MutableStateFlow(
        MissionSnapshot(
            environmentId = defaultEnv.environmentId,
            support = if (mission == null) MissionSupport.UNSUPPORTED else MissionSupport.SUPPORTED,
            map = mission,
            fresh = true,
        ),
    )
    override val missionState: StateFlow<MissionSnapshot> = this.mission.asStateFlow()
    val nova = MutableStateFlow<NovaDirective?>(null)
    override val novaDirective: StateFlow<NovaDirective?> = nova.asStateFlow()
    override fun clearNovaDirective(id: Long) {
        if (nova.value?.id == id) nova.value = null
    }

    /** What the app sent, in order. */
    val missionChanges = mutableListOf<MissionChange>()
    val missionStarts = mutableListOf<MissionStartRequest>()

    override suspend fun refreshMission(): Result<MissionMap?> = Result.success(mission.value.map)

    private fun editMap(edit: (MissionMap) -> MissionMap) {
        mission.value = mission.value.copy(map = mission.value.map?.let(edit))
    }

    private fun editProjects(edit: (MapProject) -> MapProject?) = editMap { m ->
        m.copy(profiles = m.profiles.map { p -> p.copy(projects = p.projects.mapNotNull(edit)) })
    }

    override suspend fun missionLedger(
        environmentId: String,
        profileId: String?,
        query: String?,
        cursor: String?,
        limit: Int,
    ): Result<MissionLedgerPage> {
        val rows = ledger.filter { row ->
            (profileId == null || row.profileId == profileId) &&
                (query.isNullOrBlank() || row.title.contains(query.trim(), ignoreCase = true))
        }
        val from = cursor?.toIntOrNull() ?: 0
        val to = minOf(from + limit, rows.size)
        return Result.success(MissionLedgerPage(rows.subList(from, to), if (to < rows.size) "$to" else null, rows.size.toLong()))
    }

    override suspend fun changeMission(environmentId: String, change: MissionChange): Result<Unit> {
        missionChanges += change
        fun answered(match: (AttentionItem) -> Boolean) = editMap { it.copy(attention = it.attention.filterNot(match)) }
        when (change) {
            is MissionChange.MarkRead -> editProjects {
                if (it.projectId != change.threadId) it
                else it.copy(
                    state = if (it.state == MapProjectState.COMPLETE_UNREAD) MapProjectState.COMPLETE_READ else it.state,
                    earlier = emptyList(),
                    tasks = it.tasks.map { t -> if (t.state == MapTaskState.NEW_RESULT) t.copy(state = MapTaskState.DONE) else t },
                )
            }
            is MissionChange.Settle -> if (change.settle) editProjects { it.takeUnless { p -> p.projectId in change.threadIds } }
            is MissionChange.Keep -> editProjects { if (it.projectId == change.threadId) it.copy(keep = change.keep) else it }
            is MissionChange.Drop -> editMap { m ->
                m.copy(profiles = m.profiles.map { p ->
                    p.copy(dates = p.dates.filterNot { it.dateId == change.id }, holds = p.holds.filterNot { it.id == change.id })
                })
            }
            is MissionChange.HoldWord -> editMap { m ->
                m.copy(profiles = m.profiles.map { p ->
                    if (p.profileId != change.profileId) p else p.copy(holds = p.holds + HeldWord("held-${p.holds.size}", change.text))
                })
            }
            is AttentionReply.Gate -> answered { it.sourceRef == change.gateRef }
            is AttentionReply.Answer -> answered { it.sourceRef == change.callId }
            is AttentionReply.DeclineRequest -> answered { it.sourceRef == change.requestId }
            is AttentionReply.RunCheck -> answered { it.threadId == change.threadId && it.kind == AttentionKind.CHECK_FAILED }
            is AttentionReply.Continue -> answered { it.threadId == change.threadId && it.kind == AttentionKind.BROKEN }
            is MissionChange.Seen, is MissionChange.Say -> Unit
        }
        return Result.success(Unit)
    }

    override suspend fun startMission(environmentId: String, request: MissionStartRequest): Result<MissionStartResponse> {
        missionStarts += request
        return Result.success(MissionStartResponse("th-started", request.profileId))
    }

    override suspend fun novaThread(environmentId: String, place: GardenPlace): Result<MissionNovaThread> =
        Result.success(MissionNovaThread("th-nova", "nova"))

    override suspend fun createProfileThread(
        profileId: String,
        clientActionId: String,
    ): Result<ProfileThreadCreateResponse> {
        val id = "th-${UUID.randomUUID().toString().take(8)}"
        val newRow = InboxRow(
            threadId = id,
            title = null,
            profileId = profileId,
            state = InboxState.INBOX,
            lastActivityAt = System.currentTimeMillis(),
        )
        _inboxState.value = _inboxState.value.copy(rows = listOf(newRow) + _inboxState.value.rows)
        messagesByThread[id] = mutableListOf()
        return Result.success(ProfileThreadCreateResponse(threadId = id, profileId = profileId))
    }

    override suspend fun deleteThread(threadId: String): Result<Unit> {
        _inboxState.value = _inboxState.value.copy(
            rows = _inboxState.value.rows.filterNot { it.threadId == threadId },
        )
        return Result.success(Unit)
    }

    override suspend fun fetchTimeline(threadId: String, limit: Int, cursor: String?): Result<TimelinePage> {
        val row = _inboxState.value.rows.firstOrNull { it.threadId == threadId }
        return Result.success(
            TimelinePage(
                thread = ThreadSummary(threadId = threadId, title = row?.title),
                messages = messagesByThread[threadId]?.toList().orEmpty(),
            ),
        )
    }

    override suspend fun sendMessage(
        threadId: String,
        content: String,
        attachments: List<ProductInboundAttachment>,
        clientActionId: String,
    ): Result<SubmitAck> {
        val list = messagesByThread.getOrPut(threadId) { mutableListOf() }
        val nextSeq = (list.maxOfOrNull { it.sequence } ?: 0L) + 1L
        list.add(
            TimelineMessage(
                messageId = "msg-$nextSeq",
                sequence = nextSeq,
                kind = MessageKind.USER,
                status = MessageStatus.FINALIZED,
                content = content,
            ),
        )
        return Result.success(
            SubmitAck(
                outcome = "submitted",
                threadId = threadId,
                runId = "run-$nextSeq",
                delivery = SubmitDelivery.STARTED,
            ),
        )
    }

    override suspend fun cancelRun(threadId: String, runId: String, reason: String?): Result<Unit> =
        Result.success(Unit)

    override suspend fun retryRun(threadId: String, runId: String): Result<Unit> =
        Result.success(Unit)

    override suspend fun resolveGate(
        threadId: String,
        runId: String,
        gateRef: String,
        resolution: GateResolution,
        always: Boolean,
        feedback: String?,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun listCommands(): Result<CommandListResponse> = Result.success(
        CommandListResponse(
            commands = listOf(
                CommandDescriptor("goal", "Set or inspect this thread's goal"),
                CommandDescriptor("compact", "Compact the conversation context"),
                CommandDescriptor("status", "Show active run and model status"),
            ),
        ),
    )

    override suspend fun executeCommand(threadId: String, text: String): Result<CommandOutcomeResponse> =
        Result.success(CommandOutcomeResponse(command = text))

    override suspend fun refreshAgentRequests(): Result<List<AgentRequestItem>> =
        Result.success(_pendingAgentRequests.value)

    override suspend fun answerAgentRequest(
        requestId: String,
        value: String?,
        approve: Boolean,
    ): Result<Unit> {
        _pendingAgentRequests.value = _pendingAgentRequests.value.filterNot { it.id == requestId }
        return Result.success(Unit)
    }

    override suspend fun listProviders(): Result<ProviderCatalogResponse> = Result.success(
        ProviderCatalogResponse(
            providers = listOf(
                ProviderInfo(
                    provider = "claude-cli",
                    name = "Claude CLI",
                    runtime = "claude-cli",
                    authenticated = true,
                    models = listOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5", "claude-fable-5-2"),
                    efforts = listOf("low", "medium", "high", "xhigh", "max"),
                    worktrees = true,
                ),
                ProviderInfo(
                    provider = "antigravity",
                    name = "Antigravity",
                    runtime = "antigravity",
                    authenticated = true,
                    models = listOf("gemini-4-neon", "gemini-4-carbon", "claude-opus-5-5"),
                    efforts = listOf("low", "medium", "high", "xhigh"),
                    worktrees = true,
                ),
                ProviderInfo(
                    provider = "codex",
                    name = "Codex CLI",
                    runtime = "codex",
                    authenticated = true,
                    models = listOf("gpt-6.3-astra", "gpt-6.2-sol"),
                    efforts = listOf("low", "medium", "high"),
                    worktrees = true,
                ),
            ),
        ),
    )

    override suspend fun getThreadRoute(threadId: String): Result<ThreadRouteResponse> = Result.success(
        ThreadRouteResponse(
            threadId = threadId,
            runtime = "claude-cli",
            provider = "claude-cli",
            model = "claude-opus-5-5",
            effort = "high",
            providers = listProviders().getOrThrow().providers,
        ),
    )

    override suspend fun setThreadRoute(
        threadId: String,
        provider: String?,
        model: String?,
        effort: String?,
    ): Result<ThreadRouteResponse> = Result.success(
        ThreadRouteResponse(
            threadId = threadId,
            runtime = provider ?: "claude-cli",
            provider = provider,
            model = model,
            effort = effort,
            providers = listProviders().getOrThrow().providers,
        ),
    )

    override suspend fun getThreadTasks(threadId: String): Result<ThreadTasksResponse> = Result.success(
        ThreadTasksResponse(
            tasks = if (threadId != "th-main-build") emptyList() else listOf(
                TaskView(
                    taskId = "task-net",
                    title = "Verify Tailscale pairing",
                    status = TaskStatus.RUNNING,
                    runtime = "claude-cli",
                    provider = "claude-cli",
                    model = "claude-opus-5-5",
                    role = "implementation",
                    parentThreadId = threadId,
                    childThreadId = "th-child-net",
                    createdAt = now - 90_000,
                    startedAt = now - 89_000,
                    parentRunId = "run-1",
                    progress = TaskProgress(
                        lastTool = "Edit(ZloSseClient.kt)",
                        latestOutput = "Checking how the app reconnects after sleep",
                        running = true,
                        toolCount = 14,
                    ),
                ),
                TaskView(
                    taskId = "task-inbox",
                    title = "Organize the inbox and profiles",
                    status = TaskStatus.RUNNING,
                    runtime = "claude-cli-2",
                    provider = "claude-cli-2",
                    model = "claude-opus-5-5",
                    role = "implementation",
                    parentThreadId = threadId,
                    childThreadId = "th-child-inbox",
                    createdAt = now - 85_000,
                    startedAt = now - 84_000,
                    parentRunId = "run-1",
                    progress = TaskProgress(
                        lastTool = "Write(InboxScreen.kt)",
                        latestOutput = "Building Needs You cards and collapsible subagent trees",
                        running = true,
                        toolCount = 9,
                    ),
                ),
            ),
        ),
    )

    override suspend fun cancelTask(taskId: String, reason: String?): Result<Unit> = Result.success(Unit)

    override suspend fun getThreadQueue(threadId: String): Result<QueueDoc> =
        Result.success(queuesByThread[threadId] ?: QueueDoc(threadId = threadId))

    override suspend fun mutateQueue(
        threadId: String,
        action: String,
        itemId: String?,
        text: String?,
        beforeId: String?,
    ): Result<QueueDoc> {
        val current = queuesByThread[threadId] ?: QueueDoc(threadId = threadId)
        val next = when (action) {
            "hold" -> current.copy(held = true, holdReason = HoldReason.USER)
            "release" -> current.copy(held = false, holdReason = null)
            "remove" -> current.copy(items = current.items.filterNot { it.id == itemId })
            "clear" -> current.copy(items = emptyList())
            "add" -> current.copy(
                items = current.items + QueueItem(
                    id = "q-${UUID.randomUUID().toString().take(6)}",
                    text = text.orEmpty(),
                    position = (current.items.maxOfOrNull { it.position } ?: 0.0) + 1.0,
                    status = "queued",
                    createdAt = System.currentTimeMillis(),
                ),
            )
            else -> current
        }
        queuesByThread[threadId] = next
        return Result.success(next)
    }

    override suspend fun getThreadLineage(threadId: String): Result<ThreadLineageResponse> =
        Result.success(ThreadLineageResponse(threadId = threadId))

    override suspend fun forkThread(
        threadId: String,
        summary: Boolean,
        title: String?,
        provider: String?,
        model: String?,
    ): Result<ForkResponse> = Result.success(
        ForkResponse(ok = true, threadId = "th-fork-${UUID.randomUUID().toString().take(6)}"),
    )

    override suspend fun createWorktree(threadId: String): Result<WorktreeResponse> =
        Result.success(WorktreeResponse(ok = true, branch = "zlo/mobile-task"))

    override suspend fun listPeerLinks(): Result<List<PeerLinkSummary>> = Result.success(
        listOf(
            PeerLinkSummary(
                environmentId = "2240d4af-72b7-45b3-8b33-764df62e5a51",
                label = "Verpin cloud",
                access = "operate",
            ),
        ),
    )

    override suspend fun offloadThread(
        threadId: String,
        environment: String,
        task: String?,
    ): Result<OffloadResponse> = Result.success(OffloadResponse(ok = true, taskId = "task-offload-1"))

    override suspend fun getThreadGoal(threadId: String): Result<ThreadGoalResponse> =
        Result.success(ThreadGoalResponse(threadId = threadId, goal = null))

    override suspend fun setThreadGoal(request: ThreadGoalSetRequest): Result<ThreadGoalResponse> =
        Result.success(
            ThreadGoalResponse(
                threadId = request.threadId,
                goal = request.objective?.let { GoalRecord(objective = it) },
            ),
        )

    override suspend fun getGitStatus(threadId: String): Result<GitStatusView> = Result.success(
        GitStatusView(
            repoRoot = "/Users/me/Dev/ZLO mobile",
            branch = GitBranch(name = "main", upstream = "origin/main", ahead = 2, behind = 0),
            changes = listOf(
                GitChange(path = "core/net/src/main/kotlin/ZloSseClient.kt", index = "M", worktree = " "),
                GitChange(path = "feature/inbox/src/main/kotlin/InboxScreen.kt", index = " ", worktree = "M"),
                GitChange(path = "feature/thread/src/main/kotlin/MarkdownBlocks.kt", index = "?", worktree = "?"),
            ),
            checkpoint = true,
        ),
    )

    override suspend fun getGitDiff(threadId: String, scope: GitDiffScope, path: String?): Result<GitPatchView> =
        Result.success(
            GitPatchView(
                patch = """
                    diff --git a/core/net/src/main/kotlin/ZloSseClient.kt b/core/net/src/main/kotlin/ZloSseClient.kt
                    index 1234567..89abcdef 100644
                    --- a/core/net/src/main/kotlin/ZloSseClient.kt
                    +++ b/core/net/src/main/kotlin/ZloSseClient.kt
                    @@ -40,6 +40,9 @@ class ZloSseClient {
                         fun connect(threadId: String) {
                    -        val timeout = 10_000L
                    +        val timeout = 60_000L // Watchdog for 25s SSE keep-alive comments
                    +        sendAuthorizationHeaderOnly()
                         }
                     }
                """.trimIndent(),
                truncated = false,
            ),
        )

    override suspend fun applyGitAction(threadId: String, action: ThreadGitAction): Result<GitChangeResult> =
        Result.success(GitChangeResult(status = getGitStatus(threadId).getOrThrow(), note = "Updated"))

    override fun observeInboxEvents(): Flow<InboxStreamEvent> = emptyFlow()
    override fun observeThreadEvents(threadId: String): Flow<ThreadStreamEvent> = flow {
        emit(ThreadStreamEvent.StatusChanged(StreamStatus.LIVE))
        val payload = JsonObject(emptyMap())
        when (threadId) {
            "th-main-build" -> emit(ThreadStreamEvent.Frame(null, "running", payload,
                progress = ProgressUpdateView("run-1", "Checking reconnect behavior",
                    delta = "I’m testing a second case now, where the network changes while the phone is asleep.")))
            "th-child-inbox" -> emit(ThreadStreamEvent.Frame(null, "gate", payload, gate = GatePromptView(
                turnRunId = "run-inbox", gateRef = "gate-tests", gateKind = "approval",
                title = "Run inbox tests?", summary = "Allow the agent to run Gradle in this workspace.",
                capabilityId = "cli.shell", details = listOf(GateDetailItem("Command", "./gradlew :feature:inbox:test")),
            )))
            "th-failed-ci" -> {
                emit(ThreadStreamEvent.Frame(null, "running", payload, progress = ProgressUpdateView("run-ci")))
                emit(ThreadStreamEvent.Frame(null, "failed", buildJsonObject {
                    put("run_state", buildJsonObject { put("failure_summary", "Timed out waiting for the stream to close.") })
                }))
            }
        }
    }
    override fun stopAllStreams() = Unit
    override fun resumeStreams() = Unit
    override suspend fun keptTimeline(threadId: String): TimelinePage? = null
    override suspend fun warmTimeline(threadId: String, changedAt: Long) = Unit

    // Thread move: a second computer and a send that stays in whatever state a scene sets.
    val threadMoveState = MutableStateFlow<ThreadMoveState?>(null)
    override val threadMove: StateFlow<ThreadMoveState?> = threadMoveState.asStateFlow()

    val otherComputer = SavedEnvironment(
        environmentId = "env-fake-other",
        label = "Fedora",
        routes = listOf(SavedRoute(RouteKind.TAILNET, "https://fedora.example.ts.net")),
    )

    fun addOtherComputer() {
        _environments.value = _environments.value.filterNot { it.environmentId == otherComputer.environmentId } + otherComputer
    }

    /** Marks [threadId] as sent to [otherComputer], as the computer does after a move. */
    fun markMoved(threadId: String) {
        val to = InboxMovedTo(otherComputer.environmentId, otherComputer.label, "th-arrived")
        _inboxState.value = _inboxState.value.copy(
            rows = _inboxState.value.rows.map {
                if (it.threadId == threadId) it.copy(state = InboxState.SETTLED, status = null, movedTo = to) else it
            },
        )
    }

    override fun moveThread(threadId: String, title: String, toEnvironmentId: String) {
        val to = _environments.value.firstOrNull { it.environmentId == toEnvironmentId } ?: return
        threadMoveState.value = ThreadMoveState.Sending(threadId, title, to.environmentId, to.label)
    }

    override fun clearThreadMove() {
        threadMoveState.value = null
    }

    override suspend fun saveDraft(draft: NewThreadDraft) {
        _pendingDraft.value = draft
    }

    override suspend fun clearDraft() {
        _pendingDraft.value = null
    }

    override suspend fun update(transform: (MonitorPreferences) -> MonitorPreferences) {
        _monitorPrefs.value = transform(_monitorPrefs.value)
    }
}

class FakeAppContainer(override val repository: FakeZloRepository = FakeZloRepository()) : AppContainer {
    override val connectionStore = repository
    override val pairingService = repository
    override val draftStore = repository
    override val monitorPreferencesStore = repository
}
