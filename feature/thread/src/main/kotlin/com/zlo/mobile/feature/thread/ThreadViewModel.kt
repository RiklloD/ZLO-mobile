package com.zlo.mobile.feature.thread

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.AttachmentLimits
import com.zlo.mobile.core.model.CommandDescriptor
import com.zlo.mobile.core.model.CommandOutcomeResponse
import com.zlo.mobile.core.model.GatePromptView
import com.zlo.mobile.core.model.GateResolution
import com.zlo.mobile.core.model.GoalRecord
import com.zlo.mobile.core.model.InboxAction
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.LandedDelivery
import com.zlo.mobile.core.model.LineageLink
import com.zlo.mobile.core.model.MessageKind
import com.zlo.mobile.core.model.MessageStatus
import com.zlo.mobile.core.model.ProductInboundAttachment
import com.zlo.mobile.core.model.ProviderInfo
import com.zlo.mobile.core.model.QueueDoc
import com.zlo.mobile.core.model.StreamStatus
import com.zlo.mobile.core.model.TaskView
import com.zlo.mobile.core.model.ThreadGoalSetRequest
import com.zlo.mobile.core.model.ThreadLineageResponse
import com.zlo.mobile.core.model.ThreadRouteResponse
import com.zlo.mobile.core.model.ThreadStreamEvent
import com.zlo.mobile.core.model.TimelineMessage
import com.zlo.mobile.core.model.TimelineSteerMark
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.model.ZloRepository
import com.zlo.mobile.feature.thread.markdown.MarkdownBlockCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/** Durable state fetched over REST. */
data class ThreadData(
    val loaded: Boolean = false,
    val title: String? = null,
    val messages: List<TimelineMessage> = emptyList(),
    val steerMarks: List<TimelineSteerMark> = emptyList(),
    val olderCursor: String? = null,
    val loadingOlder: Boolean = false,
    val route: ThreadRouteResponse? = null,
    val queue: QueueDoc = QueueDoc(),
    /** True once [queue] holds a server answer: until then the inbox row says whether it runs. */
    val queueLoaded: Boolean = false,
    val tasks: List<TaskView> = emptyList(),
    val goal: GoalRecord? = null,
    val lineage: ThreadLineageResponse? = null,
    val commands: List<CommandDescriptor> = emptyList(),
    val providers: List<ProviderInfo> = emptyList(),
    val loadError: String? = null,
)

data class PendingAttachment(
    val id: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val dataBase64: String,
    val previewUri: String? = null,
) {
    val isImage: Boolean get() = mimeType.startsWith("image/")
}

enum class DeliveryKind { SENT, STEERED, WAITING, QUEUED, REFUSED, UNCONFIRMED }

data class DeliveryPill(val id: Long, val kind: DeliveryKind, val label: String)

data class ThreadToast(val id: Long, val message: String, val isError: Boolean = false)

enum class SendMode { AUTO, STEER, QUEUE }

/** Short-lived UI state owned by the VM (survives config changes). */
data class Ephemeral(
    val composerText: String = "",
    val attachments: List<PendingAttachment> = emptyList(),
    val sending: Boolean = false,
    val delivery: DeliveryPill? = null,
    val toast: ThreadToast? = null,
    val busyActions: Set<String> = emptySet(),
    val runObservedSince: Long? = null,
)

data class ThreadUiState(
    val threadId: String,
    val data: ThreadData = ThreadData(),
    val transcript: List<TranscriptItem> = emptyList(),
    val live: LiveTurnState = LiveTurnState(),
    val streamStatus: StreamStatus = StreamStatus.CONNECTING,
    val pollMode: PollMode = PollMode.NONE,
    val agentRequests: List<AgentRequestItem> = emptyList(),
    val inboxRow: InboxRow? = null,
    val profileName: String? = null,
    val parent: LineageLink? = null,
    val ephemeral: Ephemeral = Ephemeral(),
) {
    val gate: GatePromptView? get() = live.gate
    /** Queue state wins once loaded; the inbox row only bridges the first paint. */
    val isRunning: Boolean
        get() = data.queue.running || live.isActive ||
            (!data.queueLoaded && inboxRow?.status == com.zlo.mobile.core.model.InboxStatus.WORKING)
    val activeRunId: String? get() = data.queue.activeRunId ?: live.turnRunId?.takeIf { live.isActive }
    val runningSince: Long? get() = inboxRow?.workingSince ?: ephemeral.runObservedSince
    val queuedCount: Int get() = data.queue.items.size
    val showInspectorBadge: Boolean get() = data.tasks.isNotEmpty() || data.queue.items.isNotEmpty()
    val modelLabel: String?
        get() = data.route?.model?.takeIf { it.isNotBlank() }
            ?: inboxRow?.engines?.firstOrNull()?.displayLabel

    val activeGoal: GoalRecord?
        get() = data.goal?.takeIf { it.status == com.zlo.mobile.core.model.GoalStatus.ACTIVE }

    val isCommand: Boolean
        get() = isCommand(ephemeral.composerText, ephemeral.attachments, data.commands)
}

private fun isCommand(text: String, attachments: List<PendingAttachment>, commands: List<CommandDescriptor>): Boolean {
    val trimmed = text.trim()
    if (attachments.isNotEmpty() || !trimmed.startsWith("/")) return false
    val name = trimmed.removePrefix("/").substringBefore(' ')
    return commands.any { it.name == name }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ThreadViewModel(
    private val repository: ZloRepository,
    val threadId: String,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val markdownCache = MarkdownBlockCache()
    // Reopening a thread paints its last transcript at once; loadAll() then refreshes it.
    private val data = MutableStateFlow(
        TimelineMemory.get(threadId)?.let { snap ->
            ThreadData(
                loaded = true,
                title = snap.title,
                messages = snap.messages,
                steerMarks = snap.steerMarks,
                olderCursor = snap.olderCursor,
            )
        } ?: ThreadData(),
    )
    private val live = MutableStateFlow(LiveTurnState())
    private val streamStatus = MutableStateFlow(StreamStatus.CONNECTING)
    private val foreground = MutableStateFlow(false)
    private val ephemeral = MutableStateFlow(Ephemeral())
    private var toastSeq = 0L
    private var refreshJob: Job? = null
    private var hasBeenForeground = false

    val attachmentLimits = AttachmentLimits()

    private data class TranscriptKey(
        val messages: List<TimelineMessage>,
        val steerMarks: List<TimelineSteerMark>,
        val tasks: List<TaskView>,
        val activeRunId: String?,
        val running: Boolean,
        val hasOlder: Boolean,
    )

    /** One throttled view of the live state feeds both the transcript and the screen. */
    private val liveThrottled: StateFlow<LiveTurnState> = live.throttleLatest(STREAM_THROTTLE_MS)
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveTurnState())

    private val transcript: StateFlow<List<TranscriptItem>> = combine(
        data.map {
            TranscriptKey(it.messages, it.steerMarks, it.tasks, it.queue.activeRunId, it.queue.running, it.olderCursor != null)
        }.distinctUntilChanged(),
        liveThrottled,
    ) { key, liveState ->
        TranscriptReducer.reduce(
            TranscriptInput(
                messages = key.messages,
                steerMarks = key.steerMarks,
                tasks = key.tasks,
                live = liveState,
                activeRunId = key.activeRunId,
                runActive = key.running,
                hasOlderHistory = key.hasOlder,
            ),
            markdownCache,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val pollMode: StateFlow<PollMode> = combine(foreground, data, streamStatus) { fg, d, status ->
        pollModeFor(fg, d.queue, status, d.tasks)
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, PollMode.NONE)

    private val inboxContext = repository.inboxState.map { inbox -> inboxContextOf(inbox) }

    private data class InboxContext(val row: InboxRow?, val profileName: String?, val parentTitle: String?)

    private fun inboxContextOf(inbox: InboxListResponse): InboxContext {
        val row = inbox.rows.firstOrNull { it.threadId == threadId }
        val profile = row?.let { r -> inbox.profiles.firstOrNull { it.profileId == r.profileId }?.displayName }
        val parentTitle = row?.parentThreadId?.let { pid -> inbox.rows.firstOrNull { it.threadId == pid }?.displayTitle }
        return InboxContext(row, profile, parentTitle)
    }

    val uiState: StateFlow<ThreadUiState> = combine(
        combine(data, transcript, liveThrottled) { d, t, l -> Triple(d, t, l) },
        combine(streamStatus, pollMode, repository.pendingAgentRequests) { s, p, r -> Triple(s, p, r) },
        inboxContext,
        ephemeral,
    ) { (d, t, l), (s, p, requests), inbox, eph ->
        val parent = d.lineage?.delegatedFrom?.takeIf { it.threadId.isNotBlank() }
            ?: inbox.row?.parentThreadId?.takeIf { it.isNotBlank() }?.let { LineageLink(threadId = it, title = inbox.parentTitle) }
        ThreadUiState(
            threadId = threadId,
            data = d,
            transcript = t,
            live = l,
            streamStatus = s,
            pollMode = p,
            agentRequests = requests.filter { it.threadId == threadId && it.status == "pending" },
            inboxRow = inbox.row,
            profileName = inbox.profileName,
            parent = parent,
            ephemeral = eph,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ThreadUiState(threadId, data = data.value))

    init {
        viewModelScope.launch { data.collect { TimelineMemory.put(threadId, it) } }
        viewModelScope.launch { repository.mutateInbox(threadId, InboxAction.VISIT) }
        viewModelScope.launch {
            // What the phone kept is there in a frame or two; the computer's answer takes its place.
            if (!data.value.loaded) repository.keptTimeline(threadId)?.let { page ->
                data.update { d ->
                    if (d.loaded) d else d.copy(loaded = true, title = page.thread.displayTitle, messages = page.messages,
                        steerMarks = page.steerMarks, olderCursor = page.nextCursor)
                }
            }
        }
        viewModelScope.launch { loadAll() }
        viewModelScope.launch { repository.listCommands().onSuccess { r -> data.update { it.copy(commands = r.commands) } } }

        // SSE subscription lives only while foregrounded (StreamLane closes on ON_STOP anyway).
        viewModelScope.launch {
            foreground.flatMapLatest { fg ->
                if (fg) repository.observeThreadEvents(threadId).catch { streamStatus.value = StreamStatus.CLOSED } else emptyFlow()
            }.collect(::onStreamEvent)
        }

        viewModelScope.launch {
            pollMode.collectLatest { mode ->
                when (mode) {
                    PollMode.NONE -> Unit
                    PollMode.FULL -> while (true) {
                        delay(CLI_POLL_INTERVAL_MS)
                        refreshCore(includeAgentRequests = true)
                    }
                    PollMode.TASKS_ONLY -> while (true) {
                        delay(TASKS_POLL_INTERVAL_MS)
                        repository.getThreadTasks(threadId).onSuccess { r -> data.update { it.copy(tasks = r.tasks) } }
                    }
                }
            }
        }

        // Track when we first saw the run as active (fallback for the elapsed timer).
        viewModelScope.launch {
            uiState.map { it.isRunning }.distinctUntilChanged().collect { running ->
                ephemeral.update { it.copy(runObservedSince = if (running) it.runObservedSince ?: clock() else null) }
            }
        }
    }

    // ------------------------------------------------------------ lifecycle

    fun onForeground() {
        streamStatus.value = StreamStatus.CONNECTING
        foreground.value = true
        if (hasBeenForeground) scheduleRefresh(0L, includeAgentRequests = true)
        hasBeenForeground = true
    }

    fun onBackground() {
        foreground.value = false
        streamStatus.value = StreamStatus.CLOSED
    }

    // ------------------------------------------------------------ loading

    /**
     * Every read starts at once and lands on screen the moment it answers: the transcript
     * never waits for the goal, lineage or route.
     */
    private suspend fun loadAll() = coroutineScope {
        launch {
            val page = repository.fetchTimeline(threadId)
            data.update { d ->
                d.copy(
                    loaded = true,
                    title = page.getOrNull()?.thread?.displayTitle ?: d.title,
                    messages = page.getOrNull()?.let { TranscriptReducer.mergeMessages(d.messages, it.messages) } ?: d.messages,
                    steerMarks = page.getOrNull()?.steerMarks ?: d.steerMarks,
                    olderCursor = page.getOrNull()?.nextCursor ?: d.olderCursor,
                    loadError = page.exceptionOrNull()?.let(::describe),
                )
            }
            afterTimelineRefresh()
        }
        launch {
            repository.getThreadRoute(threadId).onSuccess { r ->
                data.update { d -> d.copy(route = r, providers = r.providers.takeIf { it.isNotEmpty() } ?: d.providers) }
            }
        }
        launch {
            repository.getThreadQueue(threadId).onSuccess { q -> data.update { it.copy(queue = q, queueLoaded = true) } }
            afterTimelineRefresh()
        }
        launch { repository.getThreadTasks(threadId).onSuccess { r -> data.update { it.copy(tasks = r.tasks) } } }
        launch { repository.getThreadGoal(threadId).onSuccess { r -> data.update { it.copy(goal = r.goal ?: it.goal) } } }
        launch { repository.refreshAgentRequests() }
        launch { repository.getThreadLineage(threadId).onSuccess { r -> data.update { it.copy(lineage = r) } } }
    }

    /** Timeline + queue + tasks (+ agent requests): the polling / refetch unit. */
    private suspend fun refreshCore(includeAgentRequests: Boolean) {
        val scope = viewModelScope
        val timeline = scope.async { repository.fetchTimeline(threadId) }
        val queue = scope.async { repository.getThreadQueue(threadId) }
        val tasks = scope.async { repository.getThreadTasks(threadId) }
        val requests = if (includeAgentRequests) scope.async { repository.refreshAgentRequests() } else null
        val page = timeline.await()
        val queueR = queue.await()
        val tasksR = tasks.await()
        requests?.await()
        data.update { d ->
            d.copy(
                loaded = true,
                title = page.getOrNull()?.thread?.displayTitle ?: d.title,
                messages = page.getOrNull()?.let { TranscriptReducer.mergeMessages(d.messages, it.messages) } ?: d.messages,
                steerMarks = page.getOrNull()?.let { mergeMarks(d.steerMarks, it.steerMarks) } ?: d.steerMarks,
                // Keep the cursor of the oldest page we hold; only adopt a fresh one before any history load.
                olderCursor = if (d.messages.isEmpty()) page.getOrNull()?.nextCursor else d.olderCursor,
                queue = queueR.getOrNull() ?: d.queue,
                queueLoaded = d.queueLoaded || queueR.isSuccess,
                tasks = tasksR.getOrNull()?.tasks ?: d.tasks,
                loadError = if (page.isSuccess) null else d.loadError,
            )
        }
        afterTimelineRefresh()
    }

    private fun mergeMarks(old: List<TimelineSteerMark>, new: List<TimelineSteerMark>): List<TimelineSteerMark> {
        if (old.isEmpty()) return new
        val map = LinkedHashMap<String, TimelineSteerMark>()
        old.forEach { map[it.messageId] = it }
        new.forEach { map[it.messageId] = it }
        return map.values.toList()
    }

    private fun afterTimelineRefresh() {
        val d = data.value
        live.update { over(TranscriptReducer.reconcile(it, d.messages), d) }
    }

    /** Nothing is live about a run whose answer is already in the timeline. */
    private fun over(now: LiveTurnState, d: ThreadData): LiveTurnState {
        val run = now.turnRunId ?: return now
        val finished = now.gate == null && !d.queue.running && d.messages.any {
            it.turnRunId == run && it.kind == MessageKind.ASSISTANT && !it.commentary && it.status != MessageStatus.DRAFT
        }
        return if (finished) LiveTurnState(refreshHint = now.refreshHint) else now
    }

    fun loadEarlier() {
        val cursor = data.value.olderCursor ?: return
        if (data.value.loadingOlder) return
        data.update { it.copy(loadingOlder = true) }
        viewModelScope.launch {
            repository.fetchTimeline(threadId, cursor = cursor)
                .onSuccess { page ->
                    data.update { d ->
                        d.copy(
                            messages = TranscriptReducer.mergeMessages(d.messages, page.messages),
                            steerMarks = mergeMarks(page.steerMarks, d.steerMarks),
                            olderCursor = page.nextCursor,
                            loadingOlder = false,
                        )
                    }
                }
                .onFailure { e ->
                    data.update { it.copy(loadingOlder = false) }
                    toast("Couldn't load earlier messages: ${describe(e)}", error = true)
                }
        }
    }

    fun retryLoad() {
        viewModelScope.launch { loadAll() }
    }

    private fun scheduleRefresh(delayMs: Long = 350L, includeAgentRequests: Boolean = false) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            delay(delayMs)
            refreshCore(includeAgentRequests)
        }
    }

    // ------------------------------------------------------------ stream

    private fun onStreamEvent(event: ThreadStreamEvent) {
        when (event) {
            is ThreadStreamEvent.StatusChanged -> {
                val previous = streamStatus.value
                streamStatus.value = event.status
                // A reconnect may have missed frames: re-sync durable state.
                if (event.status == StreamStatus.LIVE && previous != StreamStatus.LIVE && previous != StreamStatus.CONNECTING) {
                    scheduleRefresh(0L, includeAgentRequests = true)
                }
            }
            is ThreadStreamEvent.Frame -> {
                if (streamStatus.value == StreamStatus.CONNECTING) streamStatus.value = StreamStatus.LIVE
                val before = live.value
                // A stream begins by telling of the last run again, finished or not.
                val after = over(TranscriptReducer.applyFrame(before, event), data.value)
                if (after !== before) live.value = after
                if (after.refreshHint != before.refreshHint) {
                    scheduleRefresh(includeAgentRequests = event.type == "auth_required")
                }
                if (event.type == "gate") {
                    viewModelScope.launch { repository.refreshAgentRequests() }
                }
            }
        }
    }

    // ------------------------------------------------------------ composer

    fun updateComposer(text: String) {
        ephemeral.update { it.copy(composerText = text) }
    }

    fun addAttachment(attachment: PendingAttachment) {
        val current = ephemeral.value.attachments
        when {
            current.size >= attachmentLimits.maxCount ->
                toast("Up to ${attachmentLimits.maxCount} attachments per message.", error = true)
            attachment.sizeBytes > attachmentLimits.maxFileBytes ->
                toast("${attachment.filename} is larger than ${attachmentLimits.maxFileBytes / (1024 * 1024)} MB.", error = true)
            current.sumOf { it.sizeBytes } + attachment.sizeBytes > attachmentLimits.maxTotalBytes ->
                toast("Attachments exceed the ${attachmentLimits.maxTotalBytes / (1024 * 1024)} MB total limit.", error = true)
            else -> ephemeral.update { it.copy(attachments = it.attachments + attachment) }
        }
    }

    fun removeAttachment(id: String) {
        ephemeral.update { e -> e.copy(attachments = e.attachments.filterNot { it.id == id }) }
    }

    fun send(mode: SendMode = SendMode.AUTO) {
        val e = ephemeral.value
        if (e.sending) return
        val text = e.composerText.trim()
        val attachments = e.attachments
        if (text.isEmpty() && attachments.isEmpty()) return

        if (mode == SendMode.QUEUE) {
            if (attachments.isNotEmpty()) {
                toast("Use Steer to send attachments during a run.", error = true)
                return
            }
            ephemeral.update { it.copy(sending = true) }
            viewModelScope.launch {
                repository.mutateQueue(threadId, action = "add", text = text)
                    .onSuccess { doc ->
                        data.update { it.copy(queue = doc) }
                        ephemeral.update { it.copy(sending = false, composerText = "") }
                        showDelivery(DeliveryKind.QUEUED, "Queued for next turn")
                    }
                    .onFailure { err ->
                        ephemeral.update { it.copy(sending = false) }
                        toast("Couldn't queue: ${describe(err)}", error = true)
                    }
            }
            return
        }

        if (isCommand(text, attachments, data.value.commands)) {
            ephemeral.update { it.copy(composerText = "") }
            executeCommand(text)
            return
        }

        ephemeral.update { it.copy(sending = true) }
        val clientActionId = UUID.randomUUID().toString()
        viewModelScope.launch {
            repository.sendMessage(
                threadId = threadId,
                content = text,
                attachments = attachments.map { ProductInboundAttachment(it.mimeType, it.filename, it.dataBase64) },
                clientActionId = clientActionId,
            ).onSuccess { ack ->
                ephemeral.update { it.copy(sending = false, composerText = "", attachments = emptyList()) }
                val landed = ack.landed()
                val (kind, label) = when (landed) {
                    LandedDelivery.STARTED -> DeliveryKind.SENT to "Sent"
                    LandedDelivery.STEERED -> DeliveryKind.STEERED to "Steered into the running turn"
                    LandedDelivery.STEERED_WAITING -> DeliveryKind.WAITING to "Steered · waiting for turn"
                    LandedDelivery.QUEUED -> DeliveryKind.QUEUED to "Queued for next turn"
                    LandedDelivery.REFUSED -> DeliveryKind.REFUSED to (ack.notice ?: "Refused · agent is busy")
                    LandedDelivery.UNCONFIRMED -> DeliveryKind.UNCONFIRMED to (ack.notice ?: "Sent · delivery unconfirmed")
                }
                showDelivery(kind, label)
                if (landed == LandedDelivery.REFUSED) {
                    // Give the words back so nothing is lost.
                    ephemeral.update { it.copy(composerText = text, attachments = attachments) }
                }
                val runId = ack.runId
                if (landed == LandedDelivery.STARTED && runId != null && runId != live.value.turnRunId) {
                    live.update { LiveTurnState(turnRunId = runId, refreshHint = it.refreshHint) }
                }
                scheduleRefresh(150L)
            }.onFailure { err ->
                ephemeral.update { it.copy(sending = false) }
                toast("Couldn't send: ${describe(err)}", error = true)
            }
        }
    }

    private fun showDelivery(kind: DeliveryKind, label: String) {
        val pill = DeliveryPill(clock(), kind, label)
        ephemeral.update { it.copy(delivery = pill) }
        viewModelScope.launch {
            delay(3_500)
            ephemeral.update { if (it.delivery?.id == pill.id) it.copy(delivery = null) else it }
        }
    }

    fun commandSuggestions(text: String): List<CommandDescriptor> {
        if (!text.startsWith("/") || text.contains(' ') || text.contains('\n')) return emptyList()
        val q = text.removePrefix("/").lowercase()
        return data.value.commands.filter { it.name.lowercase().startsWith(q) }.take(8)
    }

    /** Tap on a suggestion: commands that take arguments insert a template, others run now. */
    fun pickCommand(command: CommandDescriptor) {
        val takesArgs = command.usage?.let { u -> u.contains('<') || u.contains('[') || u.trim().contains(' ') } == true
        if (takesArgs) {
            updateComposer("/${command.name} ")
        } else {
            updateComposer("")
            executeCommand("/${command.name}")
        }
    }

    private val _openThread = MutableStateFlow<String?>(null)
    val openThreadRequest: StateFlow<String?> = _openThread.asStateFlow()
    fun consumeOpenThread() {
        _openThread.value = null
    }

    fun executeCommand(text: String) {
        viewModelScope.launch {
            repository.executeCommand(threadId, text)
                .onSuccess { outcome ->
                    toast(describeOutcome(outcome))
                    openThreadTarget(outcome)?.let { _openThread.value = it }
                    scheduleRefresh(200L)
                }
                .onFailure { toast("Command failed: ${describe(it)}", error = true) }
        }
    }

    // ------------------------------------------------------------ run controls

    fun stopRun() {
        val runId = uiState.value.activeRunId ?: run {
            toast("Still connecting. Try stopping again in a moment.", error = true)
            return
        }
        withBusy("stop") {
            repository.cancelRun(threadId, runId, reason = "Stopped from ZLO Mobile")
                .onSuccess { scheduleRefresh(200L) }
                .onFailure { toast("Couldn't stop: ${describe(it)}", error = true) }
        }
    }

    fun resolveGate(gate: GatePromptView, resolution: GateResolution, always: Boolean = false, feedback: String? = null) {
        withBusy("gate") {
            repository.resolveGate(
                threadId = threadId,
                runId = gate.turnRunId.ifBlank { uiState.value.activeRunId.orEmpty() },
                gateRef = gate.gateRef,
                resolution = resolution,
                always = always,
                feedback = feedback?.takeIf { it.isNotBlank() },
            ).onSuccess {
                live.update { if (it.gate?.gateRef == gate.gateRef) it.copy(gate = null) else it }
                scheduleRefresh(200L)
            }.onFailure { toast("Couldn't answer the approval: ${describe(it)}", error = true) }
        }
    }

    /** The secret value is passed straight through and never stored in VM state. */
    fun answerAgentRequest(request: AgentRequestItem, value: String?, approve: Boolean) {
        withBusy("request:${request.id}") {
            repository.answerAgentRequest(request.id, value = value, approve = approve)
                .onSuccess {
                    repository.refreshAgentRequests()
                    toast(if (approve) "Sent to the agent." else "Declined.")
                }
                .onFailure { toast("Couldn't answer: ${describe(it)}", error = true) }
        }
    }

    fun runGoalCheck() = goalCheckAction("run_now")
    fun stopGoalRetrying() = goalCheckAction("stop_retrying")

    private fun goalCheckAction(action: String) {
        val check = data.value.goal?.check
        withBusy("goal") {
            repository.setThreadGoal(
                ThreadGoalSetRequest(threadId = threadId, checkAction = action, checkRevision = check?.revision),
            ).onSuccess { r -> data.update { it.copy(goal = r.goal) } }
                .onFailure { toast("Goal check: ${describe(it)}", error = true) }
        }
    }

    fun loadProviders() {
        if (data.value.providers.isNotEmpty()) return
        viewModelScope.launch {
            repository.listProviders().onSuccess { r -> data.update { it.copy(providers = r.providers) } }
        }
    }

    fun setRoute(provider: String?, model: String?, effort: String?) {
        withBusy("route") {
            repository.setThreadRoute(threadId, provider, model, effort)
                .onSuccess { r ->
                    data.update { it.copy(route = r, providers = r.providers.ifEmpty { it.providers }) }
                }
                .onFailure { toast("Couldn't switch model: ${describe(it)}", error = true) }
        }
    }

    fun reportError(message: String) = toast(message, error = true)

    fun dismissToast(id: Long) {
        ephemeral.update { if (it.toast?.id == id) it.copy(toast = null) else it }
    }

    private fun withBusy(key: String, block: suspend () -> Unit) {
        if (key in ephemeral.value.busyActions) return
        ephemeral.update { it.copy(busyActions = it.busyActions + key) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                ephemeral.update { it.copy(busyActions = it.busyActions - key) }
            }
        }
    }

    private fun toast(message: String, error: Boolean = false) {
        val t = ThreadToast(++toastSeq, message, error)
        ephemeral.update { it.copy(toast = t) }
    }

    class Factory(private val repository: ZloRepository, private val threadId: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ThreadViewModel(repository, threadId) as T
    }

    companion object {
        fun describe(e: Throwable): String = when (e) {
            is ZloError -> e.message
            else -> e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong"
        }

        internal fun describeOutcome(outcome: CommandOutcomeResponse): String {
            fun field(el: kotlinx.serialization.json.JsonElement?, key: String): String? =
                ((el as? kotlinx.serialization.json.JsonObject)?.get(key) as? kotlinx.serialization.json.JsonPrimitive)
                    ?.takeIf { it.isString }?.content
            field(outcome.rejection, "message")?.let { return it }
            val title = field(outcome.result, "title")
            val lines = ((outcome.result as? kotlinx.serialization.json.JsonObject)?.get("lines") as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                .orEmpty()
            return listOfNotNull(title, lines.take(3).joinToString("\n").ifBlank { null }).joinToString("\n")
                .ifBlank { "Ran ${outcome.command.ifBlank { "command" }}" }
        }

        internal fun openThreadTarget(outcome: CommandOutcomeResponse): String? {
            val effect = outcome.effect as? kotlinx.serialization.json.JsonObject ?: return null
            val type = (effect["type"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            if (type != "open_thread") return null
            return (effect["thread_id"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        }
    }
}
