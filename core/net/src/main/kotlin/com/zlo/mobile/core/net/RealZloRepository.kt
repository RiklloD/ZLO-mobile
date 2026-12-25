package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.AttentionReply
import com.zlo.mobile.core.model.CommandListResponse
import com.zlo.mobile.core.model.CommandOutcomeResponse
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.ForkResponse
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.GateResolution
import com.zlo.mobile.core.model.GitChangeResult
import com.zlo.mobile.core.model.GitDiffScope
import com.zlo.mobile.core.model.GitPatchView
import com.zlo.mobile.core.model.GitStatusView
import com.zlo.mobile.core.model.HistorySearchHit
import com.zlo.mobile.core.model.InboxAction
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxStreamEvent
import com.zlo.mobile.core.model.LandedDelivery
import com.zlo.mobile.core.model.MissionChange
import com.zlo.mobile.core.model.MissionHintEvent
import com.zlo.mobile.core.model.MissionHintKind
import com.zlo.mobile.core.model.MissionLedgerPage
import com.zlo.mobile.core.model.MissionMap
import com.zlo.mobile.core.model.MissionNovaThread
import com.zlo.mobile.core.model.MissionSnapshot
import com.zlo.mobile.core.model.MissionStartRequest
import com.zlo.mobile.core.model.MissionStartResponse
import com.zlo.mobile.core.model.MissionSupport
import com.zlo.mobile.core.model.NovaDirective
import com.zlo.mobile.core.model.OffloadResponse
import com.zlo.mobile.core.model.PeerLinkSummary
import com.zlo.mobile.core.model.ProductInboundAttachment
import com.zlo.mobile.core.model.ProfileIcon
import com.zlo.mobile.core.model.ProfileListResponse
import com.zlo.mobile.core.model.ProfileThreadCreateResponse
import com.zlo.mobile.core.model.ProviderCatalogResponse
import com.zlo.mobile.core.model.QueueDoc
import com.zlo.mobile.core.model.SessionInfo
import com.zlo.mobile.core.model.StreamStatus
import com.zlo.mobile.core.model.SubmitAck
import com.zlo.mobile.core.model.ThreadGitAction
import com.zlo.mobile.core.model.ThreadGoalResponse
import com.zlo.mobile.core.model.ThreadGoalSetRequest
import com.zlo.mobile.core.model.ThreadLineageResponse
import com.zlo.mobile.core.model.ThreadMoveState
import com.zlo.mobile.core.model.ThreadRouteResponse
import com.zlo.mobile.core.model.ThreadStreamEvent
import com.zlo.mobile.core.model.ThreadTasksResponse
import com.zlo.mobile.core.model.TimelinePage
import com.zlo.mobile.core.model.WorktreeResponse
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.model.ZloRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException

/**
 * The network-backed [ZloRepository].
 *
 * Streams obey strict 1+1 slot discipline: one [StreamLane] for the open thread and one
 * for the inbox (shared by every inbox collector through a single hub). [stopAllStreams]
 * pauses both immediately; they resume on the next foreground ([resumeStreams]) or when a
 * new collector subscribes, so lifecycle-unaware collectors never hang forever.
 */
class RealZloRepository(
    private val api: ZloApiClient,
    private val sse: ZloSseClient,
    private val store: SavedConnectionStore,
    private val connection: ActiveConnection,
    private val inboxCache: LocalInboxCache,
    private val threadCache: LocalThreadCache? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val mover: ThreadMover = ThreadMover(api, store),
) : ZloRepository {

    private val _inboxState = MutableStateFlow(InboxListResponse())
    override val inboxState: StateFlow<InboxListResponse> = _inboxState.asStateFlow()

    private val _cachedInboxLoaded = MutableStateFlow(false)
    override val cachedInboxLoaded: StateFlow<Boolean> = _cachedInboxLoaded.asStateFlow()

    private val _pendingAgentRequests = MutableStateFlow<List<AgentRequestItem>>(emptyList())
    override val pendingAgentRequests: StateFlow<List<AgentRequestItem>> = _pendingAgentRequests.asStateFlow()

    private val threadLane = StreamLane("android-thread")
    private val inboxLane = StreamLane("android-inbox")

    /** True between [stopAllStreams] and the next resume. */
    private val streamsPaused = MutableStateFlow(false)

    /** Bumped when the active environment changes: running loops restart against the new target. */
    private val streamEpoch = AtomicLong(0)

    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)

    /**
     * Orders inbox snapshots. A read takes a ticket when it starts and a mutation when it
     * answers, so a list that was fetched before a settle can never replace the settled one,
     * and the on-disk cache can never replace anything the server sent.
     */
    private val inboxLock = Any()
    private var inboxTickets = 0L
    private var inboxApplied = 0L
    private var serverAnswered = false

    private fun nextInboxTicket(): Long = synchronized(inboxLock) { ++inboxTickets }

    /**
     * The server's ETag for exactly the list in [_inboxState], or null when what we hold
     * came from anywhere else (a mutation answer, a local delete, the disk cache). Only a
     * GET that we applied sets it, so a `304` can never stand in for a list we don't hold.
     */
    private var inboxEtag: String? = null

    private fun applyServerInbox(
        ticket: Long,
        environmentId: String,
        inbox: InboxListResponse,
        etag: String? = null,
    ): Boolean =
        synchronized(inboxLock) {
            if (store.activeEnvironmentId.value != environmentId || ticket <= inboxApplied) return false
            inboxApplied = ticket
            serverAnswered = true
            inboxEtag = etag
            _inboxState.value = inbox
            true
        }

    // Mission Control's state stands before `init`, whose first reads already fill it.
    private val _missionState = MutableStateFlow(MissionSnapshot(environmentId = store.activeEnvironmentId.value))
    override val missionState: StateFlow<MissionSnapshot> = _missionState.asStateFlow()

    private val _novaDirective = MutableStateFlow<NovaDirective?>(null)
    override val novaDirective: StateFlow<NovaDirective?> = _novaDirective.asStateFlow()
    private val directiveIds = AtomicLong(0)

    /** Ordered like the inbox (same lock): a map read before an answer cannot bring its question back. */
    private var missionTickets = 0L
    private var missionApplied = 0L

    /** The last revision the stream or a read told of; 0 when nothing is known to follow on. */
    private var missionRevision = 0L

    /** The hub reads the inbox's own stream now: an older computer, or one that has not answered yet. */
    @Volatile private var hubReadsInbox = false

    /** A computer without Mission Control is asked again on each connect: it may have been updated. */
    private val askMissionAgain = AtomicBoolean(false)

    init {
        scope.launch { loadCacheAndRefresh(store.activeEnvironmentId.value) }
        scope.launch {
            store.activeChanged.collect { envId -> onActiveEnvironmentChanged(envId) }
        }
        scope.launch {
            // A computer that is no longer paired leaves nothing on the phone.
            var known = store.environments.value.map { it.environmentId }
            store.environments.collect { all ->
                val now = all.map { it.environmentId }
                (known - now.toSet()).forEach {
                    inboxCache.delete(it)
                    threadCache?.forget(it)
                }
                known = now
            }
        }
        scope.launch {
            for (request in refreshRequests) {
                refreshInbox()
                val again = askMissionAgain.getAndSet(false)
                if (again || _missionState.value.support != MissionSupport.UNSUPPORTED) refreshMission()
                if (_inboxState.value.rows.any { it.isNeedsInput } || _pendingAgentRequests.value.isNotEmpty()) {
                    refreshAgentRequests()
                }
                delay(REFRESH_DEBOUNCE_MS)
            }
        }
    }

    private suspend fun loadCacheAndRefresh(envId: String?) {
        if (envId == null) {
            _inboxState.value = InboxListResponse()
            _cachedInboxLoaded.value = true
            return
        }
        inboxCache.readMission(envId)?.let { showKeptMission(envId, it) }
        inboxCache.read(envId)?.let { cached ->
            synchronized(inboxLock) {
                if (!serverAnswered && store.activeEnvironmentId.value == envId) _inboxState.value = cached
            }
        }
        _cachedInboxLoaded.value = true
        coroutineScope {
            launch { refreshMission() }
            refreshInbox()
        }
    }

    private suspend fun onActiveEnvironmentChanged(envId: String?) {
        streamEpoch.incrementAndGet()
        threadLane.stop()
        inboxLane.stop()
        connection.invalidate()
        _cachedInboxLoaded.value = false
        synchronized(inboxLock) {
            serverAnswered = false
            inboxEtag = null
            inboxApplied = inboxTickets
            _inboxState.value = InboxListResponse()
            missionApplied = missionTickets
            missionRevision = 0L
            _missionState.value = MissionSnapshot(environmentId = envId)
        }
        _novaDirective.value = null
        _pendingAgentRequests.value = emptyList()
        loadCacheAndRefresh(envId)
    }

    // ------------------------------------------------------------------ mission control

    override fun clearNovaDirective(id: Long) {
        _novaDirective.update { if (it?.id == id) null else it }
    }

    private fun showKeptMission(environmentId: String, map: MissionMap) = synchronized(inboxLock) {
        val held = _missionState.value
        if (store.activeEnvironmentId.value == environmentId && held.support == MissionSupport.UNKNOWN) {
            _missionState.value = MissionSnapshot(environmentId, MissionSupport.SUPPORTED, map)
        }
    }

    /** Null [map]: the computer answered that it has none. */
    private fun applyMission(ticket: Long, environmentId: String, map: MissionMap?): Boolean = synchronized(inboxLock) {
        if (store.activeEnvironmentId.value != environmentId || ticket <= missionApplied) return false
        missionApplied = ticket
        if (map != null) {
            missionRevision = maxOf(missionRevision, map.revision)
            val before = _missionState.value.map
            if (before != null) _novaDirective.update { cue ->
                if (cue?.environmentId == environmentId) cue.reconcile(before, map) else cue
            }
        }
        _missionState.value = MissionSnapshot(
            environmentId = environmentId,
            support = if (map == null) MissionSupport.UNSUPPORTED else MissionSupport.SUPPORTED,
            map = map,
            fresh = true,
        )
        // The hub may have settled for the inbox's stream before the computer said it has this one.
        if (map != null && hubReadsInbox) inboxLane.stop()
        true
    }

    override suspend fun refreshMission(): Result<MissionMap?> {
        val asked = store.activeEnvironmentId.value
        return connection.call { r ->
            val ticket = synchronized(inboxLock) { ++missionTickets }
            val environmentId = r.environment.environmentId
            val read = try {
                api.missionMap(r.target)
            } catch (_: ZloError.NotFound) {
                null
            }
            if (applyMission(ticket, environmentId, read?.map)) inboxCache.writeMission(environmentId, read?.raw)
            read?.map
        }.onFailure { e ->
            synchronized(inboxLock) {
                if (store.activeEnvironmentId.value == asked) {
                    // What is shown may be out of date by now: it stays to be read, not to be answered.
                    val lost = e is ZloError.Unreachable || e is ZloError.Unauthorized
                    _missionState.update { it.copy(environmentId = asked, fresh = it.fresh && !lost, error = e.message) }
                }
            }
        }
    }

    /** Runs [block] on [environmentId] and nowhere else. */
    private suspend fun <T> on(environmentId: String, block: suspend (ActiveConnection.Resolved) -> T): Result<T> =
        connection.call { r ->
            if (r.environment.environmentId != environmentId) {
                throw ZloError.Refused("computer_changed", "This belongs to another computer, so nothing was sent.")
            }
            block(r)
        }

    override suspend fun missionLedger(
        environmentId: String,
        profileId: String?,
        query: String?,
        cursor: String?,
        limit: Int,
    ): Result<MissionLedgerPage> = on(environmentId) { api.missionLedger(it.target, profileId, query, cursor, limit) }

    override suspend fun changeMission(environmentId: String, change: MissionChange): Result<Unit> {
        val result = on(environmentId) { r -> send(r, change) }
        if (result.isSuccess && change !is MissionChange.Seen) {
            synchronized(inboxLock) { missionApplied = maxOf(missionApplied, missionTickets) }
            refreshMission()
            requestInboxRefresh()
        }
        return result
    }

    private suspend fun send(r: ActiveConnection.Resolved, change: MissionChange) {
        val t = r.target
        when (change) {
            is MissionChange.MarkRead -> api.missionRead(t, change.threadId)
            is MissionChange.Settle -> api.missionSettle(t, change.threadIds, change.settle)
            is MissionChange.Keep ->
                applyInbox(r, api.mutateInbox(t, change.threadId, if (change.keep) InboxAction.PIN else InboxAction.UNPIN, null))
            is MissionChange.Seen -> api.missionSeen(t, change.kind, change.sourceRef)
            is MissionChange.HoldWord -> api.missionHoldWord(t, change.profileId, change.text)
            is MissionChange.Drop -> api.missionDrop(t, change.id)
            is MissionChange.Say -> say(r, change.threadId, change.text, change.clientActionId)
            is AttentionReply.Gate -> api.resolveGate(
                t, change.threadId, change.runId, change.gateRef,
                if (change.approve) GateResolution.APPROVED else GateResolution.DECLINED, change.always, null,
            )
            is AttentionReply.Answer -> api.answerQuestion(t, change)
            is AttentionReply.DeclineRequest -> {
                api.answerAgentRequest(t, change.requestId, "secret", null, approve = false)
                _pendingAgentRequests.update { all -> all.filterNot { it.id == change.requestId } }
            }
            is AttentionReply.RunCheck ->
                api.setGoal(t, ThreadGoalSetRequest(change.threadId, checkAction = "run_now", checkRevision = change.revision))
            is AttentionReply.Continue -> when (val run = change.runId) {
                null -> say(r, change.threadId, CONTINUE_WORDS, ZloApiClient.newClientActionId())
                else -> api.retryRun(t, change.threadId, run)
            }
        }
    }

    private suspend fun say(r: ActiveConnection.Resolved, threadId: String, text: String, clientActionId: String) {
        val ack = api.sendMessage(r.target, connection.sessionChannel(r), threadId, text, emptyList(), clientActionId)
        if (ack.landed() == LandedDelivery.REFUSED) {
            throw ZloError.Refused("busy", ack.notice?.takeIf { it.isNotBlank() } ?: "It is busy and didn't take the message.")
        }
    }

    override suspend fun startMission(environmentId: String, request: MissionStartRequest): Result<MissionStartResponse> =
        on(environmentId) { api.missionStart(it.target, request) }.onSuccess { requestInboxRefresh() }

    override suspend fun novaThread(environmentId: String, place: GardenPlace): Result<MissionNovaThread> =
        on(environmentId) { api.missionNovaThread(it.target, place) }

    /** Takes in one hint; true when the map and the inbox have to be read again. */
    private fun heard(environmentId: String, hint: MissionHintEvent): Boolean {
        val stale = synchronized(inboxLock) {
            if (store.activeEnvironmentId.value != environmentId) return false
            val skipped = hint.skips(missionRevision)
            missionRevision = maxOf(missionRevision, hint.revision)
            _missionState.update { s -> s.copy(map = s.map?.withVerbs(hint.verbs)) }
            skipped
        }
        hint.present?.let { _novaDirective.value = NovaDirective(directiveIds.incrementAndGet(), environmentId, it) }
        return stale || (hint.kind != MissionHintKind.ACTIVITY && hint.kind != MissionHintKind.PRESENT)
    }

    // ------------------------------------------------------------------ thread move

    private val _threadMove = MutableStateFlow<ThreadMoveState?>(null)
    override val threadMove: StateFlow<ThreadMoveState?> = _threadMove.asStateFlow()

    override fun clearThreadMove() {
        _threadMove.update { if (it is ThreadMoveState.Sending) it else null }
    }

    /**
     * The source is the computer that is active now, held for the whole send: switching
     * computers half way never redirects it.
     */
    override fun moveThread(threadId: String, title: String, toEnvironmentId: String) {
        val to = store.environments.value.firstOrNull { it.environmentId == toEnvironmentId } ?: return
        val sending = ThreadMoveState.Sending(threadId, title, to.environmentId, to.label)
        val previous = _threadMove.value
        if (previous is ThreadMoveState.Sending || !_threadMove.compareAndSet(previous, sending)) return
        scope.launch {
            _threadMove.value = try {
                val from = connection.resolve()
                if (from.environment.environmentId == to.environmentId) {
                    throw ZloError.Refused("same_computer", "This thread is already on ${to.label}.")
                }
                val arrived = mover.move(
                    source = from.target,
                    from = ThreadMover.End(from.environment.environmentId, from.environment.label),
                    target = mover.resolve(to),
                    to = ThreadMover.End(to.environmentId, to.label),
                    threadId = threadId,
                )
                refreshInbox()
                ThreadMoveState.Arrived(threadId, title, to.environmentId, to.label, arrived)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e as? ZloError ?: ZloErrors.from(e, to.label)
                val why = when (error) {
                    is ZloError.Refused, is ZloError.Unreachable -> error.message
                    else -> "The thread could not be sent: ${error.message}"
                }
                ThreadMoveState.Failed(threadId, title, to.environmentId, to.label, why)
            }
        }
    }

    // ------------------------------------------------------------------ session & inbox

    override suspend fun fetchSession(): Result<SessionInfo> = connection.call { r ->
        api.session(r.target).also { s ->
            s.sessionChannelExtensionId?.takeIf { it.isNotBlank() }?.let { r.sessionChannelId = it }
        }
    }

    override suspend fun refreshInbox(): Result<InboxListResponse> = connection.call { r ->
        val ticket = nextInboxTicket()
        val held = synchronized(inboxLock) { inboxEtag }
        val read = api.inboxIfChanged(r.target, held)
        if (read == null) {
            // 304: the server still has exactly the list we hold. Nothing to parse or draw.
            _inboxState.value
        } else {
            if (applyServerInbox(ticket, r.environment.environmentId, read.inbox, read.etag)) {
                inboxCache.writeRaw(r.environment.environmentId, read.raw)
            }
            read.inbox
        }
    }

    override suspend fun mutateInbox(threadId: String, action: InboxAction, until: Long?): Result<InboxListResponse> =
        connection.call { r ->
            api.mutateInbox(r.target, threadId, action, until).also { applyInbox(r, it) }
        }

    /** A list the server answered a change with: newer than every read still in flight. */
    private suspend fun applyInbox(r: ActiveConnection.Resolved, inbox: InboxListResponse) {
        if (applyServerInbox(nextInboxTicket(), r.environment.environmentId, inbox)) {
            inboxCache.write(r.environment.environmentId, inbox)
        }
    }

    override suspend fun listProfiles(): Result<ProfileListResponse> = connection.call { api.profiles(it.target) }

    override suspend fun fetchProfileIcon(profileId: String): Result<ProfileIcon?> =
        connection.call { api.profileIcon(it.target, profileId) }

    override suspend fun searchHistory(query: String): Result<List<HistorySearchHit>> =
        connection.call { api.searchHistory(it.target, query.trim()) }

    // ------------------------------------------------------------------ threads & messaging

    override suspend fun createProfileThread(profileId: String, clientActionId: String): Result<ProfileThreadCreateResponse> =
        connection.call { api.createProfileThread(it.target, profileId, clientActionId) }
            .onSuccess { requestInboxRefresh() }

    override suspend fun deleteThread(threadId: String): Result<Unit> = connection.call { r ->
        api.deleteThread(r.target, threadId)
        threadCache?.forget(r.environment.environmentId, threadId)
        val current = _inboxState.value
        applyInbox(r, current.copy(rows = current.rows.filterNot { it.threadId == threadId }))
    }

    override suspend fun fetchTimeline(threadId: String, limit: Int, cursor: String?): Result<TimelinePage> =
        connection.call { r ->
            val page = api.timeline(r.target, threadId, limit, cursor)
            // Written behind the answer, never before it.
            if (cursor == null && limit >= WARM_PAGE && threadCache != null) scope.launch { threadCache.write(r.environment.environmentId, threadId, page) }
            page
        }

    override suspend fun keptTimeline(threadId: String): TimelinePage? =
        store.activeEnvironmentId.value?.let { threadCache?.read(it, threadId) }

    override suspend fun warmTimeline(threadId: String, changedAt: Long) {
        val on = store.activeEnvironmentId.value ?: return
        if (threadCache != null && threadCache.keptAt(on, threadId) < changedAt) fetchTimeline(threadId, WARM_PAGE, null)
    }

    override suspend fun sendMessage(
        threadId: String,
        content: String,
        attachments: List<ProductInboundAttachment>,
        clientActionId: String,
    ): Result<SubmitAck> = connection.call { r ->
        val channel = connection.sessionChannel(r)
        api.sendMessage(r.target, channel, threadId, content, attachments, clientActionId.ifBlank { ZloApiClient.newClientActionId() })
    }

    override suspend fun cancelRun(threadId: String, runId: String, reason: String?): Result<Unit> =
        connection.call { api.cancelRun(it.target, threadId, runId, reason) }

    override suspend fun retryRun(threadId: String, runId: String): Result<Unit> =
        connection.call { api.retryRun(it.target, threadId, runId) }

    override suspend fun resolveGate(
        threadId: String,
        runId: String,
        gateRef: String,
        resolution: GateResolution,
        always: Boolean,
        feedback: String?,
    ): Result<Unit> = connection.call { api.resolveGate(it.target, threadId, runId, gateRef, resolution, always, feedback) }

    override suspend fun listCommands(): Result<CommandListResponse> = connection.call { api.commands(it.target) }

    override suspend fun executeCommand(threadId: String, text: String): Result<CommandOutcomeResponse> =
        connection.call { api.executeCommand(it.target, threadId, text) }

    // ------------------------------------------------------------------ agent requests

    override suspend fun refreshAgentRequests(): Result<List<AgentRequestItem>> = connection.call { r ->
        api.agentRequests(r.target).filter { it.status == "pending" }.also { _pendingAgentRequests.value = it }
    }

    override suspend fun answerAgentRequest(requestId: String, value: String?, approve: Boolean): Result<Unit> =
        connection.call { r ->
            val req = _pendingAgentRequests.value.firstOrNull { it.id == requestId }
            val kind = req?.kind ?: "secret"
            api.answerAgentRequest(r.target, requestId, kind, value, approve, req)
            _pendingAgentRequests.value = _pendingAgentRequests.value.filterNot { it.id == requestId }
        }

    // ------------------------------------------------------------------ orchestration

    override suspend fun listProviders(): Result<ProviderCatalogResponse> = connection.call { api.providers(it.target) }

    override suspend fun getThreadRoute(threadId: String): Result<ThreadRouteResponse> =
        connection.call { api.threadRoute(it.target, threadId) }

    override suspend fun setThreadRoute(threadId: String, provider: String?, model: String?, effort: String?): Result<ThreadRouteResponse> =
        connection.call { api.setThreadRoute(it.target, threadId, provider, model, effort) }

    override suspend fun getThreadTasks(threadId: String): Result<ThreadTasksResponse> =
        connection.call { api.threadTasks(it.target, threadId) }

    override suspend fun cancelTask(taskId: String, reason: String?): Result<Unit> =
        connection.call { api.cancelTask(it.target, taskId, reason) }

    override suspend fun getThreadQueue(threadId: String): Result<QueueDoc> =
        connection.call { api.threadQueue(it.target, threadId) }

    override suspend fun mutateQueue(threadId: String, action: String, itemId: String?, text: String?, beforeId: String?): Result<QueueDoc> =
        connection.call { api.mutateQueue(it.target, threadId, action, itemId, text, beforeId) }

    override suspend fun getThreadLineage(threadId: String): Result<ThreadLineageResponse> =
        connection.call { api.lineage(it.target, threadId) }

    override suspend fun forkThread(threadId: String, summary: Boolean, title: String?, provider: String?, model: String?): Result<ForkResponse> =
        connection.call { api.fork(it.target, threadId, summary, title, provider, model) }.onSuccess { requestInboxRefresh() }

    override suspend fun createWorktree(threadId: String): Result<WorktreeResponse> =
        connection.call { api.createWorktree(it.target, threadId) }

    override suspend fun listPeerLinks(): Result<List<PeerLinkSummary>> = connection.call { api.peerLinks(it.target) }

    override suspend fun offloadThread(threadId: String, environment: String, task: String?): Result<OffloadResponse> =
        connection.call { api.offload(it.target, threadId, environment, task) }

    override suspend fun getThreadGoal(threadId: String): Result<ThreadGoalResponse> =
        connection.call { api.goal(it.target, threadId) }

    override suspend fun setThreadGoal(request: ThreadGoalSetRequest): Result<ThreadGoalResponse> =
        connection.call { api.setGoal(it.target, request) }

    // ------------------------------------------------------------------ git

    override suspend fun getGitStatus(threadId: String): Result<GitStatusView> =
        connection.call { api.gitStatus(it.target, threadId) }

    override suspend fun getGitDiff(threadId: String, scope: GitDiffScope, path: String?): Result<GitPatchView> =
        connection.call { api.gitDiff(it.target, threadId, scope, path) }

    override suspend fun applyGitAction(threadId: String, action: ThreadGitAction): Result<GitChangeResult> =
        connection.call { api.gitAction(it.target, threadId, action) }

    // ------------------------------------------------------------------ live streams

    /** Re-opens paused streams (called on app foreground). */
    override fun resumeStreams() {
        streamsPaused.value = false
    }

    override fun stopAllStreams() {
        streamEpoch.incrementAndGet()
        streamsPaused.value = true
        threadLane.stop()
        inboxLane.stop()
    }

    override fun observeThreadEvents(threadId: String): Flow<ThreadStreamEvent> = flow {
        // A screen asking for a stream means the app is in front.
        streamsPaused.value = false
        var resolveAttempt = 0
        while (true) {
            val epoch = streamEpoch.get()
            val resolvedResult = connection.call { it }
            val resolved = resolvedResult.getOrNull()
            if (resolved == null) {
                val e = resolvedResult.exceptionOrNull()
                if (e is ZloError.Unauthorized || store.activeEnvironmentId.value == null) {
                    emit(ThreadStreamEvent.StatusChanged(StreamStatus.CLOSED, reason = e?.message))
                    return@flow
                }
                val step = ZloSseClient.BACKOFF_STEPS_SECONDS[
                    resolveAttempt.coerceAtMost(ZloSseClient.BACKOFF_STEPS_SECONDS.lastIndex)
                ]
                resolveAttempt += 1
                emit(
                    ThreadStreamEvent.StatusChanged(
                        StreamStatus.RECONNECTING,
                        attempt = resolveAttempt,
                        delaySeconds = step,
                        reason = e?.message,
                    ),
                )
                delay(step * 1000L)
                continue
            }
            resolveAttempt = 0
            var terminal: String? = null
            sse.threadEvents(resolved.target, threadId, threadLane).collect { event ->
                if (event is ThreadStreamEvent.StatusChanged) {
                    onStreamStatus(resolved, event.status, event.attempt, event.delaySeconds, event.reason)
                    if (event.status == StreamStatus.CLOSED) {
                        terminal = event.reason
                        return@collect
                    }
                }
                emit(event)
            }
            val restart = terminal == SseCloseReason.SUPERSEDED &&
                (streamsPaused.value || streamEpoch.get() != epoch)
            if (!restart) {
                emit(ThreadStreamEvent.StatusChanged(StreamStatus.CLOSED, reason = terminal))
                return@flow
            }
            emit(ThreadStreamEvent.StatusChanged(StreamStatus.CLOSED, reason = PAUSED))
            streamsPaused.first { !it }
        }
    }

    // One inbox connection shared by every collector (inbox screen + background monitor).
    private class InboxHub {
        val events = MutableSharedFlow<InboxStreamEvent>(
            replay = 1,
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        var job: Job? = null
        var subscribers = 0
    }

    private val hubLock = Any()
    private var hub: InboxHub? = null

    override fun observeInboxEvents(): Flow<InboxStreamEvent> = flow {
        streamsPaused.value = false
        val h = acquireHub()
        try {
            h.events
                .transformWhile { event ->
                    emit(event)
                    !(event is InboxStreamEvent.Unsupported || event is InboxStreamEvent.Closed)
                }
                .collect { }
        } finally {
            releaseHub(h)
        }
    }

    private fun acquireHub(): InboxHub = synchronized(hubLock) {
        val h = hub ?: InboxHub().also { fresh ->
            hub = fresh
            fresh.job = scope.launch { runInboxHub(fresh) }
        }
        h.subscribers += 1
        h
    }

    private fun releaseHub(h: InboxHub) {
        synchronized(hubLock) { h.subscribers -= 1 }
        scope.launch {
            delay(HUB_LINGER_MS) // ride out configuration changes without reconnecting
            synchronized(hubLock) {
                if (h.subscribers <= 0 && hub === h) {
                    hub = null
                    h.job?.cancel()
                }
            }
        }
    }

    private fun hasMission() = _missionState.value.support == MissionSupport.SUPPORTED

    /** Mission Control's stream where the computer has one, else the inbox's: one lane, never both. */
    private suspend fun runInboxHub(h: InboxHub) {
        try {
            var resolveAttempt = 0
            while (true) {
                streamsPaused.first { !it }
                val epoch = streamEpoch.get()
                val resolvedResult = connection.call { it }
                val resolved = resolvedResult.getOrNull()
                if (resolved == null) {
                    val e = resolvedResult.exceptionOrNull()
                    val reason = e?.message ?: "not connected"
                    if (e is ZloError.Unauthorized || store.activeEnvironmentId.value == null) {
                        h.events.emit(InboxStreamEvent.StatusChanged(StreamStatus.CLOSED, reason = reason))
                        h.events.emit(InboxStreamEvent.Closed(reason))
                        return
                    }
                    val step = ZloSseClient.BACKOFF_STEPS_SECONDS[
                        resolveAttempt.coerceAtMost(ZloSseClient.BACKOFF_STEPS_SECONDS.lastIndex)
                    ]
                    resolveAttempt += 1
                    h.events.emit(
                        InboxStreamEvent.StatusChanged(
                            StreamStatus.RECONNECTING,
                            attempt = resolveAttempt,
                            delaySeconds = step,
                            reason = reason,
                        ),
                    )
                    delay(step * 1000L)
                    continue
                }
                resolveAttempt = 0
                var terminal: InboxStreamEvent? = null
                if (_missionState.value.support == MissionSupport.UNKNOWN) refreshMission()
                hubReadsInbox = true
                val mission = hasMission()
                hubReadsInbox = !mission
                val stream = if (mission) sse.missionEvents(resolved.target, inboxLane) else sse.inboxEvents(resolved.target, inboxLane)
                stream.collect { event ->
                    when (event) {
                        is InboxStreamEvent.StatusChanged -> {
                            onStreamStatus(resolved, event.status, event.attempt, event.delaySeconds, event.reason)
                            if (event.status == StreamStatus.LIVE) {
                                // Hints have no replay: whatever came while nobody listened is read.
                                synchronized(inboxLock) { missionRevision = 0L }
                                askMissionAgain.set(true)
                                requestInboxRefresh()
                            }
                            // Every stream is taken by other apps: read at each try instead.
                            if (event.status == StreamStatus.POLLING_FALLBACK) requestInboxRefresh()
                            if (event.status == StreamStatus.CLOSED) return@collect
                        }
                        is InboxStreamEvent.Changed -> {
                            val hint = event.mission
                            if (hint != null && !heard(resolved.environment.environmentId, hint)) return@collect
                            requestInboxRefresh()
                        }
                        is InboxStreamEvent.Unsupported, is InboxStreamEvent.Closed -> {
                            terminal = event
                            return@collect
                        }
                    }
                    h.events.emit(event)
                }
                val end = terminal
                if (mission && end is InboxStreamEvent.Unsupported) {
                    // What was kept from before said it has Mission Control; the computer says it doesn't.
                    synchronized(inboxLock) {
                        if (store.activeEnvironmentId.value == resolved.environment.environmentId) {
                            _missionState.value = MissionSnapshot(resolved.environment.environmentId, MissionSupport.UNSUPPORTED, fresh = true)
                        }
                    }
                    continue
                }
                val restart = end is InboxStreamEvent.Closed && end.reason == SseCloseReason.SUPERSEDED &&
                    (streamsPaused.value || streamEpoch.get() != epoch || (!mission && hasMission()))
                if (!restart) {
                    if (end is InboxStreamEvent.Closed) {
                        h.events.emit(InboxStreamEvent.StatusChanged(StreamStatus.CLOSED, reason = end.reason))
                    }
                    h.events.emit(end ?: InboxStreamEvent.Closed("ended"))
                    return
                }
                h.events.emit(InboxStreamEvent.StatusChanged(StreamStatus.CLOSED, reason = PAUSED))
            }
        } finally {
            hubReadsInbox = false
            synchronized(hubLock) { if (hub === h) hub = null }
        }
    }

    private fun onStreamStatus(
        r: ActiveConnection.Resolved,
        status: StreamStatus,
        attempt: Int,
        delaySeconds: Int,
        reason: String?,
    ) {
        if (store.activeEnvironmentId.value != r.environment.environmentId) return
        when (status) {
            StreamStatus.LIVE -> store.setStatus(ConnectionStatus.Live(r.environment, r.target.baseUrl))
            StreamStatus.RECONNECTING, StreamStatus.POLLING_FALLBACK ->
                store.setStatus(ConnectionStatus.Reconnecting(r.environment, attempt, delaySeconds, reason))
            StreamStatus.CLOSED -> if (reason == SseCloseReason.UNAUTHORIZED) {
                connection.invalidate()
                store.setStatus(ConnectionStatus.AuthError(r.environment, ZloError.Unauthorized().message))
            }
            StreamStatus.CONNECTING -> Unit
        }
    }

    private fun requestInboxRefresh() {
        refreshRequests.trySend(Unit)
    }

    companion object {
        const val PAUSED = "paused"
        private const val WARM_PAGE = 40
        private const val REFRESH_DEBOUNCE_MS = 400L
        private const val HUB_LINGER_MS = 5_000L
        private const val CONTINUE_WORDS = "Continue from where you stopped."
    }
}
