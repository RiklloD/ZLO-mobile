package com.zlo.mobile.feature.thread.ui

import com.zlo.mobile.core.ui.kit.*
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.zlo.mobile.core.model.AttachmentView
import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.AttentionReply
import com.zlo.mobile.core.model.WorkPlan
import com.zlo.mobile.core.model.StreamStatus
import com.zlo.mobile.core.ui.components.ModelPickerSheet
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.ZloPrimaryButton
import com.zlo.mobile.core.ui.components.ZloSkeletonLine
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.thread.PendingAttachment
import com.zlo.mobile.feature.thread.ThreadUiState
import com.zlo.mobile.feature.thread.ThreadViewModel
import com.zlo.mobile.feature.thread.TranscriptItem
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val BOTTOM_ANCHOR = "bottom-anchor"
private const val LOAD_EARLIER = "load-earlier"

@Composable
internal fun ThreadScreenContent(
    vm: ThreadViewModel,
    state: ThreadUiState,
    moved: MovedNotice? = null,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenInspector: (String) -> Unit,
    question: AttentionItem? = null,
    questionFresh: Boolean = false,
    onAnswer: (AttentionItem, AttentionReply) -> Unit = { _, _ -> },
    /** The steps its project set itself, what it is at, and what could be asked for next. */
    plan: WorkPlan? = null,
    doing: String? = null,
    next: List<String> = emptyList(),
) {
    val colors = ZloTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showRoute by remember { mutableStateOf(false) }
    var inspectAttachment by remember { mutableStateOf<AttachmentView?>(null) }

    // Toasts → snackbar.
    val toast = state.ephemeral.toast
    LaunchedEffect(toast?.id) {
        if (toast != null) {
            snackbar.show(toast.message, long = toast.isError)
            vm.dismissToast(toast.id)
        }
    }
    val openRequest by vm.openThreadRequest.collectAsStateWithLifecycle()
    LaunchedEffect(openRequest) {
        openRequest?.let {
            vm.consumeOpenThread()
            onOpenThread(it)
        }
    }

    val maxBytes = vm.attachmentLimits.maxFileBytes
    fun onPicked(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val result = withContext(Dispatchers.IO) { readAttachment(context, uri, maxBytes) }
            result.onSuccess(vm::addAttachment).onFailure { vm.reportError(it.message ?: "Couldn't read that file.") }
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { onPicked(it) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { onPicked(it) }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.surfaceCanvas)
            // The app's root already keeps clear of the system bars: the keyboard's height counts from there.
            .consumeWindowInsets(WindowInsets.systemBars),
    ) {
        Column(Modifier.fillMaxSize().imePadding()) {
            ThreadTopBar(state, onBack, onOpenThread, onOpenInspector)
            HorizontalDivider(thickness = 0.5.dp, color = colors.hairline)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                TranscriptList(
                    state = state,
                    onLoadEarlier = vm::loadEarlier,
                    onRetry = vm::retryLoad,
                    onOpenThread = onOpenThread,
                    onAttachmentClick = { inspectAttachment = it },
                )
            }

            Column(Modifier.fillMaxWidth()) {
                if (state.isRunning) {
                    RunStatusBar(
                        since = state.runningSince,
                        queuedCount = state.queuedCount,
                        progressSummary = if (state.gate != null || state.agentRequests.isNotEmpty()) "Waiting for you"
                            else state.live.progressSummary.takeIf { state.live.isActive } ?: doing,
                        plan = plan,
                        stopBusy = "stop" in state.ephemeral.busyActions,
                        canStop = state.activeRunId != null,
                        onStop = vm::stopRun,
                        onOpenQueue = { onOpenInspector(state.threadId) },
                    )
                }
                AttentionStrip(
                    modifier = Modifier.weight(1f, fill = false),
                    gate = state.gate,
                    requests = state.agentRequests,
                    goal = state.activeGoal,
                    busyActions = state.ephemeral.busyActions,
                    onResolveGate = { g, res, always, feedback -> vm.resolveGate(g, res, always, feedback) },
                    onAnswerRequest = { req, value, approve -> vm.answerAgentRequest(req, value, approve) },
                    onRunCheck = vm::runGoalCheck,
                    onStopRetrying = vm::stopGoalRetrying,
                    question = question,
                    questionFresh = questionFresh,
                    onAnswer = onAnswer,
                )
                if (moved != null) {
                    MovedThreadNotice(moved)
                } else {
                    val text = state.ephemeral.composerText
                    if (next.isNotEmpty() && text.isEmpty() && !state.isRunning && state.gate == null) NextSteps(next, vm::updateComposer)
                    val suggestions = remember(text, state.data.commands) { vm.commandSuggestions(text) }
                    ThreadComposer(
                        text = text,
                        onTextChange = vm::updateComposer,
                        attachments = state.ephemeral.attachments,
                        onRemoveAttachment = vm::removeAttachment,
                        onPickImage = { pickImage.launch("image/*") },
                        onPickFile = { pickFile.launch("*/*") },
                        sending = state.ephemeral.sending,
                        isRunning = state.isRunning,
                        isCommand = state.isCommand,
                        providerId = state.data.route?.provider ?: state.inboxRow?.engines?.firstOrNull()?.provider,
                        modelLabel = state.modelLabel,
                        effort = state.data.route?.effort,
                        onOpenRoute = {
                            vm.loadProviders()
                            showRoute = true
                        },
                        suggestions = suggestions,
                        onPickCommand = vm::pickCommand,
                        onSend = vm::send,
                        delivery = state.ephemeral.delivery,
                    )
                }
            }
        }
        SnackbarHost(
            snackbar,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 60.dp),
        )
    }

    if (showRoute) {
        val route = state.data.route
        ModelPickerSheet(
            providers = state.data.providers.ifEmpty { route?.providers.orEmpty() },
            currentProvider = route?.provider,
            currentModel = route?.model,
            currentEffort = route?.effort,
            busy = "route" in state.ephemeral.busyActions,
            onApply = { p, m, e ->
                vm.setRoute(p, m, e)
                showRoute = false
            },
            onDismiss = { showRoute = false },
        )
    }
    inspectAttachment?.let { AttachmentInfoDialog(it, onDismiss = { inspectAttachment = null }) }
}

/** What the person would most likely ask for now. A press writes it down; they send it, or say it their way. */
@Composable
private fun NextSteps(next: List<String>, onPick: (String) -> Unit) {
    val c = ZloTheme.colors
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
        next.forEach { words ->
            Box(Modifier.clickable { onPick(words) }.heightIn(min = 48.dp), Alignment.Center) {
                Text(words, Modifier.border(ZloTheme.stroke, c.borderStrong, CircleShape).padding(horizontal = 13.dp, vertical = 7.dp),
                    style = ZloTheme.type.labelLarge, color = c.textPrimary, maxLines = 1)
            }
        }
    }
}

// ------------------------------------------------------------------ moved thread

/** Where a thread that was sent to another computer continues; [onOpen] is null when this phone isn't paired with it. */
internal data class MovedNotice(val label: String, val onOpen: (() -> Unit)?)

/** Stands in for the composer: the computer takes no more messages for a moved thread. */
@Composable
private fun MovedThreadNotice(moved: MovedNotice) {
    val colors = ZloTheme.colors
    HorizontalDivider(thickness = 0.5.dp, color = colors.hairline)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(
            "This thread continues on ${moved.label}.",
            style = ZloTheme.type.bodyLarge,
            color = colors.textPrimary,
        )
        Text(
            if (moved.onOpen != null) "Open it there, or start a new thread here."
            else "Pair this phone with ${moved.label} to open it there, or start a new thread here.",
            style = ZloTheme.type.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = 2.dp),
        )
        moved.onOpen?.let { open ->
            ZloPrimaryButton("Open on ${moved.label}", onClick = open, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

// ------------------------------------------------------------------ top bar

@Composable
private fun ThreadTopBar(
    state: ThreadUiState,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenInspector: (String) -> Unit,
) {
    val colors = ZloTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surfaceCanvas)
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Glyph.Back, "Back", tint = colors.textPrimary)
        }
        val parent = state.parent
        Column(Modifier.weight(1f).heightIn(min = 48.dp)
            .clickable(enabled = parent != null, onClickLabel = "Open parent thread") {
                parent?.let { onOpenThread(it.threadId) }
            }, verticalArrangement = Arrangement.Center) {
            Text(
                state.data.title ?: state.inboxRow?.displayTitle ?: "Thread",
                style = ZloTheme.type.titleMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val connection = when (state.streamStatus) {
                StreamStatus.RECONNECTING -> "Reconnecting…"
                StreamStatus.CLOSED -> "Offline"
                else -> null
            }
            val subtitle = listOfNotNull(
                if (parent != null) "↖ Parent thread" else state.profileName, connection,
            ).joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = ZloTheme.type.bodySmall, color = colors.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            IconButton(onClick = { onOpenInspector(state.threadId) }) {
                Icon(Glyph.Tree, "Inspector", tint = colors.textSecondary)
            }
            if (state.showInspectorBadge) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 10.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (state.data.tasks.any { it.status.isLive }) colors.statusWorking else colors.statusPinned),
                )
            }
        }
    }
}

// ------------------------------------------------------------------ transcript

@Composable
private fun TranscriptList(
    state: ThreadUiState,
    onLoadEarlier: () -> Unit,
    onRetry: () -> Unit,
    onOpenThread: (String) -> Unit,
    onAttachmentClick: (AttachmentView) -> Unit,
) {
    val colors = ZloTheme.colors
    val items = remember(state.transcript) { state.transcript.distinctBy { it.id } }
    val hasOlder = state.data.olderCursor != null

    if (!state.data.loaded) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ZloSkeletonLine(Modifier.fillMaxWidth(0.64f).align(Alignment.End))
            Spacer(Modifier.height(12.dp))
            ZloSkeletonLine(Modifier.fillMaxWidth())
            ZloSkeletonLine(Modifier.fillMaxWidth(0.9f))
            ZloSkeletonLine(Modifier.fillMaxWidth(0.55f))
        }
        return
    }
    if (items.isEmpty() && state.data.loadError != null) {
        ZloEmptyState(
            title = "Couldn't load this thread",
            subtitle = state.data.loadError,
            actionLabel = "Retry",
            onAction = onRetry,
        )
        return
    }

    if (items.isEmpty() && !hasOlder) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                state.gate != null || state.agentRequests.isNotEmpty() -> Unit
                state.isRunning -> ZloSkeletonLine(Modifier.fillMaxWidth(0.6f))
                else -> ZloEmptyState("Start a conversation", "Describe a task or attach a file below.")
            }
        }
        return
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }

    // Pause auto-follow as soon as the user drags; resume once they settle at the bottom.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) follow = false }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollForward to listState.isScrollInProgress }
            .collect { (canForward, scrolling) -> if (!canForward && !scrolling) follow = true }
    }

    val anchorIndex = items.size + if (hasOlder) 1 else 0
    val last = items.lastOrNull()
    val tailSignature = when (last) {
        is TranscriptItem.AssistantMessage -> last.rawText.length
        is TranscriptItem.WorkGroup -> last.toolActivities.size * 31 + last.commentaryTexts.size
        else -> 0
    }
    LaunchedEffect(items.size, last?.id, tailSignature, state.gate != null) {
        if (follow && items.isNotEmpty()) listState.scrollToItem(anchorIndex)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (hasOlder) {
            item(key = LOAD_EARLIER) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (state.data.loadingOlder) {
                        ZloSkeletonLine(Modifier.fillMaxWidth(0.6f))
                    } else {
                        TextButton(onClick = onLoadEarlier) { Text("Load earlier messages") }
                    }
                }
            }
        }
        items(items, key = { it.id }, contentType = { it::class.simpleName }) { item ->
            TranscriptItemView(item, onOpenThread, onAttachmentClick)
        }
        item(key = BOTTOM_ANCHOR) { Spacer(Modifier.height(1.dp)) }
    }

    val showJump = !follow && listState.canScrollForward
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(showJump, enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.surfaceElevated,
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .clickable {
                        follow = true
                        scope.launch { listState.animateScrollToItem(anchorIndex) }
                    },
            ) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (state.isRunning) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(colors.statusWorking))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Jump to latest", style = ZloTheme.type.labelLarge, color = colors.textPrimary)
                    Spacer(Modifier.width(4.dp))
                    Icon(Glyph.ChevronDown, null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ attachments

internal fun readAttachment(context: Context, uri: Uri, maxBytes: Long): Result<PendingAttachment> = runCatching {
    val resolver = context.contentResolver
    var name: String? = null
    var size: Long = -1
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val si = c.getColumnIndex(OpenableColumns.SIZE)
            if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
            if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
        }
    }
    val limitMb = maxBytes / (1024 * 1024)
    require(size < 0 || size <= maxBytes) { "${name ?: "That file"} is larger than $limitMb MB." }
    val bytes = resolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            require(total <= maxBytes) { "${name ?: "That file"} is larger than $limitMb MB." }
            out.write(buf, 0, n)
        }
        out.toByteArray()
    } ?: error("Couldn't open that file.")
    val mime = resolver.getType(uri) ?: "application/octet-stream"
    PendingAttachment(
        id = UUID.randomUUID().toString(),
        filename = name ?: uri.lastPathSegment ?: "attachment",
        mimeType = mime,
        sizeBytes = bytes.size.toLong(),
        dataBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
        previewUri = uri.toString(),
    )
}
