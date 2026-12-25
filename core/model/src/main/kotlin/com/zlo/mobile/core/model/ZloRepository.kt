package com.zlo.mobile.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class NewThreadDraft(
    val profileId: String = "default",
    val prompt: String = "",
    val provider: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val useWorktree: Boolean = false,
    val goalObjective: String = "",
    val clientActionId: String = "",
    val createdThreadId: String? = null,
)

data class MonitorPreferences(
    val backgroundMonitorEnabled: Boolean = false,
    val notifyNeedsInput: Boolean = true,
    val notifyDone: Boolean = true,
    val notifyFailed: Boolean = true,
)

interface ConnectionStore {
    val environments: StateFlow<List<SavedEnvironment>>
    val activeEnvironmentId: StateFlow<String?>
    val connectionStatus: StateFlow<ConnectionStatus>

    suspend fun saveEnvironment(env: SavedEnvironment, token: String)
    suspend fun setActiveEnvironment(environmentId: String)
    suspend fun removeEnvironment(environmentId: String)
    suspend fun getToken(environmentId: String): String?
    suspend fun setAllowInsecureHost(environmentId: String, allow: Boolean)
}

interface PairingService {
    suspend fun probeDescriptor(origin: String): Result<EnvironmentDescriptor>
    suspend fun pairByTailnet(origin: String, client: PairClient): Result<Pair<SavedEnvironment, String>>
    suspend fun pairWithCode(origin: String, code: String, client: PairClient): Result<Pair<SavedEnvironment, String>>
    suspend fun pairWithLegacyToken(origin: String, token: String): Result<Pair<SavedEnvironment, String>>
    suspend fun listDevices(): Result<List<DeviceRecord>>
    suspend fun revokeDevice(deviceId: String): Result<Unit>
    suspend fun mintPairingCode(): Result<PairingCodeIssued>
}

interface ZloRepository {
    val inboxState: StateFlow<InboxListResponse>
    val cachedInboxLoaded: StateFlow<Boolean>
    val pendingAgentRequests: StateFlow<List<AgentRequestItem>>

    // Session & Inbox
    suspend fun fetchSession(): Result<SessionInfo>
    suspend fun refreshInbox(): Result<InboxListResponse>
    suspend fun mutateInbox(threadId: String, action: InboxAction, until: Long? = null): Result<InboxListResponse>
    suspend fun listProfiles(): Result<ProfileListResponse>
    suspend fun fetchProfileIcon(profileId: String): Result<ProfileIcon?>
    suspend fun searchHistory(query: String): Result<List<HistorySearchHit>>

    // Mission Control: the garden, what needs the person, and the history of the active computer.
    val missionState: StateFlow<MissionSnapshot>

    /** The last thing Nova asked an open app to do, until [clearNovaDirective]. */
    val novaDirective: StateFlow<NovaDirective?>
    fun clearNovaDirective(id: Long)

    /** Reads the map into [missionState]. Null: this computer has no Mission Control. */
    suspend fun refreshMission(): Result<MissionMap?>

    /*
     * Everything below names the computer it is meant for. Once another one is active it is
     * refused and nothing is sent: an answer never lands on a computer that didn't ask.
     */

    /** Settled work, newest first, a page at a time. */
    suspend fun missionLedger(
        environmentId: String,
        profileId: String? = null,
        query: String? = null,
        cursor: String? = null,
        limit: Int = 40,
    ): Result<MissionLedgerPage>

    /** Sends one change; [missionState] is up to date with it when this returns. */
    suspend fun changeMission(environmentId: String, change: MissionChange): Result<Unit>
    suspend fun startMission(environmentId: String, request: MissionStartRequest): Result<MissionStartResponse>
    suspend fun novaThread(environmentId: String, place: GardenPlace): Result<MissionNovaThread>

    // Thread lifecycle & messaging
    suspend fun createProfileThread(
        profileId: String,
        clientActionId: String,
    ): Result<ProfileThreadCreateResponse>

    suspend fun deleteThread(threadId: String): Result<Unit>

    suspend fun fetchTimeline(
        threadId: String,
        limit: Int = 80,
        cursor: String? = null,
    ): Result<TimelinePage>

    /** What the phone kept of a conversation, to show until [fetchTimeline] answers. */
    suspend fun keptTimeline(threadId: String): TimelinePage?

    /** Reads a conversation ahead of time, unless what is kept is newer than [changedAt]. */
    suspend fun warmTimeline(threadId: String, changedAt: Long)

    suspend fun sendMessage(
        threadId: String,
        content: String,
        attachments: List<ProductInboundAttachment> = emptyList(),
        clientActionId: String,
    ): Result<SubmitAck>

    suspend fun cancelRun(threadId: String, runId: String, reason: String? = null): Result<Unit>
    suspend fun retryRun(threadId: String, runId: String): Result<Unit>

    suspend fun resolveGate(
        threadId: String,
        runId: String,
        gateRef: String,
        resolution: GateResolution,
        always: Boolean = false,
        feedback: String? = null,
    ): Result<Unit>

    suspend fun listCommands(): Result<CommandListResponse>
    suspend fun executeCommand(threadId: String, text: String): Result<CommandOutcomeResponse>

    // Agent requests (secrets / machine links)
    suspend fun refreshAgentRequests(): Result<List<AgentRequestItem>>
    suspend fun answerAgentRequest(
        requestId: String,
        value: String? = null,
        approve: Boolean = true,
    ): Result<Unit>

    // Orchestration: providers, route, tasks, queue, lineage, fork, worktree, offload, goal
    suspend fun listProviders(): Result<ProviderCatalogResponse>
    suspend fun getThreadRoute(threadId: String): Result<ThreadRouteResponse>
    suspend fun setThreadRoute(
        threadId: String,
        provider: String?,
        model: String?,
        effort: String?,
    ): Result<ThreadRouteResponse>

    suspend fun getThreadTasks(threadId: String): Result<ThreadTasksResponse>
    suspend fun cancelTask(taskId: String, reason: String? = null): Result<Unit>

    suspend fun getThreadQueue(threadId: String): Result<QueueDoc>
    suspend fun mutateQueue(
        threadId: String,
        action: String,
        itemId: String? = null,
        text: String? = null,
        beforeId: String? = null,
    ): Result<QueueDoc>

    suspend fun getThreadLineage(threadId: String): Result<ThreadLineageResponse>
    suspend fun forkThread(
        threadId: String,
        summary: Boolean = false,
        title: String? = null,
        provider: String? = null,
        model: String? = null,
    ): Result<ForkResponse>

    suspend fun createWorktree(threadId: String): Result<WorktreeResponse>
    suspend fun listPeerLinks(): Result<List<PeerLinkSummary>>
    suspend fun offloadThread(
        threadId: String,
        environment: String,
        task: String? = null,
    ): Result<OffloadResponse>

    suspend fun getThreadGoal(threadId: String): Result<ThreadGoalResponse>
    suspend fun setThreadGoal(request: ThreadGoalSetRequest): Result<ThreadGoalResponse>

    // Git
    suspend fun getGitStatus(threadId: String): Result<GitStatusView>
    suspend fun getGitDiff(
        threadId: String,
        scope: GitDiffScope = GitDiffScope.WORKING,
        path: String? = null,
    ): Result<GitPatchView>

    suspend fun applyGitAction(threadId: String, action: ThreadGitAction): Result<GitChangeResult>

    // "Continue on another computer": this phone carries the thread between two paired computers.
    val threadMove: StateFlow<ThreadMoveState?>

    /** Sends [threadId] from the active computer to [toEnvironmentId]. One send at a time; outlives the screen. */
    fun moveThread(threadId: String, title: String, toEnvironmentId: String)
    fun clearThreadMove()

    // Live Streams (strictly bounded by StreamLane!)
    fun observeInboxEvents(): Flow<InboxStreamEvent>
    fun observeThreadEvents(threadId: String): Flow<ThreadStreamEvent>
    fun stopAllStreams()
    fun resumeStreams()
}

interface DraftStore {
    val pendingDraft: StateFlow<NewThreadDraft?>
    suspend fun saveDraft(draft: NewThreadDraft)
    suspend fun clearDraft()
}

interface MonitorPreferencesStore {
    val preferences: StateFlow<MonitorPreferences>
    suspend fun update(transform: (MonitorPreferences) -> MonitorPreferences)
}

interface AppContainer {
    val connectionStore: ConnectionStore
    val pairingService: PairingService
    val repository: ZloRepository
    val draftStore: DraftStore
    val monitorPreferencesStore: MonitorPreferencesStore
}
