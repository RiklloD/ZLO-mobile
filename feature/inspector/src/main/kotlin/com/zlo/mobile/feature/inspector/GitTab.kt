package com.zlo.mobile.feature.inspector

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.GitChange
import com.zlo.mobile.core.model.GitDiffScope
import com.zlo.mobile.core.model.GitPatchView
import com.zlo.mobile.core.model.GitStatusView
import com.zlo.mobile.core.model.ThreadGitAction
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.model.ZloRepository
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inspector.diff.DiffFile
import com.zlo.mobile.feature.inspector.diff.UnifiedDiffParser
import com.zlo.mobile.feature.inspector.diff.unifiedDiffItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Path sentinel meaning "the whole scope", used when the diff pane is open without a file. */
private const val ALL_FILES = "\u0000all"

internal class GitState(
    private val repository: ZloRepository,
    private val threadId: String,
    private val scope: CoroutineScope,
    private val notify: (String) -> Unit,
) {
    var status by mutableStateOf<GitStatusView?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Non-null when git is unavailable for this thread (no repo, unsupported, refused). */
    var unavailable by mutableStateOf<String?>(null)
        private set
    var diffScope by mutableStateOf(GitDiffScope.WORKING)
        private set
    var openPath by mutableStateOf<String?>(null)
        private set
    var patch by mutableStateOf<GitPatchView?>(null)
        private set
    var parsedDiff by mutableStateOf<List<DiffFile>>(emptyList())
        private set
    var diffLoading by mutableStateOf(false)
        private set
    var diffError by mutableStateOf<String?>(null)
        private set
    var acting by mutableStateOf(false)
        private set

    private var diffJob: Job? = null

    fun load() {
        if (loading) return
        loading = true
        scope.launch {
            repository.getGitStatus(threadId)
                .onSuccess { applyStatus(it); error = null; unavailable = null }
                .onFailure { e ->
                    when (e) {
                        is ZloError.UnsupportedFeature -> unavailable = e.message
                        is ZloError.Refused -> unavailable = e.message
                        is ZloError.NotFound -> unavailable = "This thread's folder is not a git repository."
                        else -> error = e.userMessage()
                    }
                }
            loading = false
        }
    }

    private fun applyStatus(view: GitStatusView) {
        status = view
        if (view.repoRoot.isBlank() && view.branch.name.isBlank() && view.changes.isEmpty()) {
            unavailable = "This thread's folder is not a git repository."
        }
        if (!view.checkpoint && diffScope == GitDiffScope.TURN) diffScope = GitDiffScope.WORKING
    }

    fun selectScope(scope: GitDiffScope) {
        if (diffScope == scope) return
        diffScope = scope
        if (openPath != null) loadDiff()
    }

    fun openDiff(path: String?) {
        openPath = path ?: ALL_FILES
        loadDiff()
    }

    fun closeDiff() {
        diffJob?.cancel()
        openPath = null
        patch = null
        parsedDiff = emptyList()
        diffError = null
    }

    val openPathLabel: String?
        get() = openPath?.let { if (it == ALL_FILES) "All changes · ${diffScope.label}" else it }

    private fun loadDiff() {
        val path = openPath ?: return
        diffJob?.cancel()
        diffLoading = true
        diffError = null
        diffJob = scope.launch {
            repository.getGitDiff(threadId, diffScope, path.takeUnless { it == ALL_FILES })
                .onSuccess {
                    patch = it
                    parsedDiff = UnifiedDiffParser.parse(it.patch)
                }
                .onFailure { diffError = it.userMessage() }
            diffLoading = false
        }
    }

    fun act(action: ThreadGitAction, success: String) {
        acting = true
        scope.launch {
            repository.applyGitAction(threadId, action)
                .onSuccess { res ->
                    applyStatus(res.status)
                    notify(res.note?.takeIf { it.isNotBlank() } ?: success)
                    if (openPath != null) {
                        val stillChanged = openPath == ALL_FILES || res.status.changes.any { it.path == openPath }
                        if (stillChanged) loadDiff() else closeDiff()
                    }
                }
                .onFailure { notify(it.userMessage()) }
            acting = false
        }
    }
}

internal val GitDiffScope.label: String
    get() = when (this) {
        GitDiffScope.WORKING -> "Working"
        GitDiffScope.STAGED -> "Staged"
        GitDiffScope.UNSTAGED -> "Unstaged"
        GitDiffScope.TURN -> "Turn"
    }

private fun GitChange.visibleIn(scope: GitDiffScope): Boolean = when (scope) {
    GitDiffScope.STAGED -> isStaged
    GitDiffScope.UNSTAGED -> isUntracked || worktree.isNotBlank()
    GitDiffScope.WORKING, GitDiffScope.TURN -> true
}

@Composable
internal fun GitTab(state: GitState, modifier: Modifier = Modifier) {
    LaunchedEffect(Unit) { if (state.status == null && state.unavailable == null) state.load() }

    var confirmUndo by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf<GitChange?>(null) }

    val unavailable = state.unavailable
    val status = state.status
    if (unavailable != null) {
        ZloEmptyState(
            title = "Git unavailable",
            subtitle = unavailable,
            modifier = modifier,
            actionLabel = "Check again",
            onAction = state::load,
        )
        return
    }
    if (status == null) {
        Box(modifier.fillMaxSize().padding(16.dp)) {
            val err = state.error
            if (err != null) {
                InlineError(err, onRetry = state::load)
            } else {
                CircularProgressIndicator(
                    Modifier.align(Alignment.TopCenter).padding(top = 24.dp).size(22.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
        return
    }

    Column(modifier.fillMaxSize()) {
        GitHeader(
            status = status,
            scope = state.diffScope,
            busy = state.acting || state.loading,
            onScope = state::selectScope,
            onRefresh = state::load,
            onUndoTurn = { confirmUndo = true },
        )
        if (state.acting || state.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        if (state.openPath != null) {
            DiffPane(state)
        } else {
            val visible = status.changes.filter { it.visibleIn(state.diffScope) }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            ) {
                state.error?.let { item(key = "error") { InlineError(it, onRetry = state::load) } }
                item(key = "label") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel(
                            if (visible.isEmpty()) "Changes" else "Changes · ${visible.size}" +
                                if (status.truncated) "+" else "",
                            Modifier.weight(1f),
                        )
                        if (visible.isNotEmpty()) {
                            TextButton(onClick = { state.openDiff(null) }) { Text("View full diff") }
                        }
                    }
                }
                if (visible.isEmpty()) {
                    item(key = "clean") {
                        Text(
                            text = if (status.changes.isEmpty()) "Working tree clean." else "No ${state.diffScope.label.lowercase()} changes.",
                            modifier = Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ZloTheme.colors.textSecondary,
                        )
                    }
                }
                items(visible, key = { it.path }) { change ->
                    GitChangeRow(
                        change = change,
                        enabled = !state.acting,
                        onOpen = { state.openDiff(change.path) },
                        onToggleStage = {
                            if (change.isStaged) {
                                state.act(ThreadGitAction.Unstage(listOf(change.path)), "Unstaged ${change.path.fileName()}")
                            } else {
                                state.act(ThreadGitAction.Stage(listOf(change.path)), "Staged ${change.path.fileName()}")
                            }
                        },
                        onDiscard = { confirmDiscard = change },
                    )
                }
            }
        }
    }

    if (confirmUndo) {
        ConfirmDialog(
            title = "Undo last turn?",
            message = "Restores files to the checkpoint taken before the agent's last turn. Edits made since then are lost.",
            confirmLabel = "Undo turn",
            onConfirm = { state.act(ThreadGitAction.UndoTurn, "Turn undone") },
            onDismiss = { confirmUndo = false },
        )
    }
    confirmDiscard?.let { change ->
        ConfirmDialog(
            title = if (change.isUntracked) "Delete untracked file?" else "Discard changes?",
            message = "${change.path}\n\nThis cannot be undone from ZLO.",
            confirmLabel = if (change.isUntracked) "Delete" else "Discard",
            onConfirm = { state.act(ThreadGitAction.Discard(change.path), "Discarded ${change.path.fileName()}") },
            onDismiss = { confirmDiscard = null },
        )
    }
}

private fun String.fileName() = substringAfterLast('/')

@Composable
private fun GitHeader(
    status: GitStatusView,
    scope: GitDiffScope,
    busy: Boolean,
    onScope: (GitDiffScope) -> Unit,
    onRefresh: () -> Unit,
    onUndoTurn: () -> Unit,
) {
    val colors = ZloTheme.colors
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val branch = status.branch
            val branchLabel = buildString {
                append(branch.name.ifBlank { "HEAD" })
                if (branch.upstream != null || branch.ahead > 0 || branch.behind > 0) {
                    append(" ↑").append(branch.ahead).append(" ↓").append(branch.behind)
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.codeBg,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp)),
            ) {
                Text(
                    text = branchLabel,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            branch.upstream?.let {
                Text(
                    it,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } ?: Spacer(Modifier.weight(1f))
            IconButton(onClick = onRefresh, enabled = !busy) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh git status")
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val scopes = buildList {
                add(GitDiffScope.WORKING)
                add(GitDiffScope.STAGED)
                add(GitDiffScope.UNSTAGED)
                if (status.checkpoint) add(GitDiffScope.TURN)
            }
            scopes.forEach { s ->
                FilterChip(selected = scope == s, onClick = { onScope(s) }, label = { Text(s.label) })
            }
            if (status.checkpoint) {
                OutlinedButton(onClick = onUndoTurn, enabled = !busy) {
                    Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(16.dp), tint = colors.statusFailed)
                    Spacer(Modifier.size(4.dp))
                    Text("Undo turn", color = colors.statusFailed)
                }
            }
        }
    }
}

@Composable
private fun statusBadgeColors(code: String): Pair<Color, Color> {
    val c = ZloTheme.colors
    return when (code.trim().firstOrNull()) {
        'A' -> c.diffAdded to c.diffAddedBg
        'D' -> c.diffRemoved to c.diffRemovedBg
        'U', '?' -> c.statusDone to c.statusDoneBg
        'R', 'C' -> c.statusLimited to c.statusLimitedBg
        else -> c.statusNeedsInput to c.statusNeedsInputBg
    }
}

@Composable
private fun GitChangeRow(
    change: GitChange,
    enabled: Boolean,
    onOpen: () -> Unit,
    onToggleStage: () -> Unit,
    onDiscard: () -> Unit,
) {
    val colors = ZloTheme.colors
    val code = change.displayStatus
    val (fg, bg) = statusBadgeColors(code)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = RoundedCornerShape(6.dp), color = bg, modifier = Modifier.widthIn(min = 26.dp)) {
            Text(
                text = code,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = fg,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = change.path.fileName(),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val dir = change.path.substringBeforeLast('/', "")
            val subtitle = listOfNotNull(
                change.from?.let { "from $it" },
                dir.ifBlank { null },
                if (change.isStaged) "staged" else null,
            ).joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TextButton(onClick = onToggleStage, enabled = enabled) {
            Text(if (change.isStaged) "Unstage" else "Stage")
        }
        TextButton(onClick = onDiscard, enabled = enabled) {
            Text("Discard", color = colors.statusFailed)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.DiffPane(state: GitState) {
    val colors = ZloTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = state::closeDiff) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to changes")
        }
        Text(
            text = state.openPathLabel.orEmpty(),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val patch = state.patch
    val diffError = state.diffError
    when {
        state.diffLoading && patch == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        diffError != null -> InlineError(diffError, Modifier.padding(16.dp))
        patch != null -> LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        ) {
            unifiedDiffItems(state.parsedDiff, patch.truncated)
        }
    }
}
