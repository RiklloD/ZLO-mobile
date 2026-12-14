package com.zlo.mobile.feature.inspector

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inspector.diff.DiffFile
import com.zlo.mobile.feature.inspector.diff.UnifiedDiffParser
import com.zlo.mobile.feature.inspector.diff.unifiedDiffItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private var countsJob: Job? = null
    var counts by mutableStateOf<Map<String, Pair<Int, Int>>>(emptyMap())
        private set

    // Status has no line statistics. One patch for the scope avoids a request per file.
    private fun loadCounts() {
        countsJob?.cancel()
        counts = emptyMap()
        if (status?.changes.isNullOrEmpty()) return
        val selected = diffScope
        countsJob = scope.launch {
            val view = repository.getGitDiff(threadId, selected, null).getOrNull() ?: return@launch
            if (!view.truncated) counts = withContext(Dispatchers.Default) {
                UnifiedDiffParser.parse(view.patch).filter { file ->
                    !file.isBinary && file.hunks.isNotEmpty() && file.hunks.none { it.incomplete }
                }.associate { (it.newPath ?: it.oldPath).orEmpty() to (it.additions to it.deletions) }
            }
        }
    }

    fun load() {
        if (loading) return
        loading = true
        scope.launch {
            repository.getGitStatus(threadId)
                .onSuccess { error = null; unavailable = null; applyStatus(it) }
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
        loadCounts()
    }

    fun selectScope(scope: GitDiffScope) {
        if (diffScope == scope) return
        diffScope = scope
        loadCounts()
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

    private fun loadDiff() {
        val path = openPath ?: return
        diffJob?.cancel()
        patch = null
        parsedDiff = emptyList()
        diffLoading = true
        diffError = null
        diffJob = scope.launch {
            repository.getGitDiff(threadId, diffScope, path.takeUnless { it == ALL_FILES })
                .onSuccess {
                    parsedDiff = withContext(Dispatchers.Default) { UnifiedDiffParser.parse(it.patch) }
                    patch = it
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
        GitDiffScope.WORKING -> "All changes"
        GitDiffScope.STAGED -> "Staged"
        GitDiffScope.UNSTAGED -> "Unstaged"
        GitDiffScope.TURN -> "Last turn"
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
                LoadingRows()
            }
        }
        return
    }

    Column(modifier.fillMaxSize()) {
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
                item(key = "header") {
                    GitHeader(status, state.diffScope, state.acting || state.loading, state::selectScope,
                        state::load, { confirmUndo = true }, { state.openDiff(null) }, visible.isNotEmpty())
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
                        counts = state.counts[change.path],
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
    onFullDiff: () -> Unit,
    hasChanges: Boolean,
) {
    val colors = ZloTheme.colors
    val branch = status.branch
    var scopes by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(branch.name.ifBlank { "HEAD" }, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            val tracking = listOfNotNull(branch.upstream, if (branch.ahead > 0) "↑${branch.ahead}" else null,
                if (branch.behind > 0) "↓${branch.behind}" else null).joinToString("  ")
            if (tracking.isNotEmpty()) Text(tracking, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onRefresh, enabled = !busy) { Icon(Icons.Filled.Refresh, "Refresh Git status") }
        if (status.checkpoint) Box {
            IconButton(onClick = { options = true }) { Icon(Icons.Filled.MoreHoriz, "Git actions") }
            DropdownMenu(options, { options = false }, containerColor = colors.surfaceElevated) {
                DropdownMenuItem(text = { Text("Undo last turn", color = colors.danger) }, enabled = !busy,
                    onClick = { options = false; onUndoTurn() })
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Row(Modifier.clickable { scopes = true }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(scope.label, style = MaterialTheme.typography.titleSmall)
                Icon(Icons.Filled.ExpandMore, "Filter changes", Modifier.size(18.dp))
            }
            DropdownMenu(scopes, { scopes = false }, containerColor = colors.surfaceElevated) {
                GitDiffScope.entries.filter { status.checkpoint || it != GitDiffScope.TURN }.forEach { choice ->
                    DropdownMenuItem(text = { Text(choice.label) }, onClick = { scopes = false; onScope(choice) })
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (hasChanges) ZloTextButton("View full diff", onFullDiff)
    }
    if (status.truncated) Text("Only some files are shown.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
}

@Composable
private fun GitChangeRow(
    change: GitChange,
    counts: Pair<Int, Int>?,
    enabled: Boolean,
    onOpen: () -> Unit,
    onToggleStage: () -> Unit,
    onDiscard: () -> Unit,
) {
    val colors = ZloTheme.colors
    var expanded by remember { mutableStateOf(false) }
    HorizontalDivider(color = colors.hairline)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onOpen).heightIn(min = 64.dp).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(change.path.fileName(), style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val kind = when {
                    change.isUntracked -> "New"
                    change.from != null -> "From ${change.from}"
                    change.displayStatus == "M" -> "Modified"
                    change.displayStatus == "A" -> "Added"
                    change.displayStatus == "D" -> "Deleted"
                    else -> change.displayStatus
                }
                val detail = listOfNotNull(if (change.isStaged) "Staged" else null, kind,
                    change.path.substringBeforeLast('/', "").ifBlank { null }).joinToString(" · ")
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            counts?.let { (added, removed) ->
                Text("+$added", style = MaterialTheme.typography.labelSmall, color = colors.diffAdded)
                Text("−$removed", style = MaterialTheme.typography.labelSmall, color = colors.diffRemoved)
            }
        }
        Box {
            IconButton(onClick = { expanded = true }, enabled = enabled) {
                Icon(Icons.Filled.MoreHoriz, "Actions for ${change.path}", tint = colors.textSecondary)
            }
            DropdownMenu(expanded, { expanded = false }, containerColor = colors.surfaceElevated) {
                DropdownMenuItem(text = { Text(if (change.isStaged) "Unstage" else "Stage") },
                    onClick = { expanded = false; onToggleStage() })
                DropdownMenuItem(text = { Text(if (change.isUntracked) "Delete file" else "Discard changes", color = colors.danger) },
                    onClick = { expanded = false; onDiscard() })
            }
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
            text = if (state.openPath == ALL_FILES) state.diffScope.label else "Changes",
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
            LoadingRows()
        }
        diffError != null -> InlineError(diffError, Modifier.padding(16.dp)) { state.openDiff(state.openPath) }
        patch != null -> LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        ) {
            unifiedDiffItems(state.parsedDiff, patch.truncated)
        }
    }
}
