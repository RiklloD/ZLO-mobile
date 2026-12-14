package com.zlo.mobile.feature.inbox.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.ui.components.formatRelativeTime
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.ArchiveFilter
import com.zlo.mobile.feature.inbox.domain.SearchResultItem
import com.zlo.mobile.feature.inbox.state.SearchViewModel

@Composable
internal fun SearchArchive(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    val query by vm.query.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val profileFilter by vm.profileFilter.collectAsStateWithLifecycle()
    val profiles by vm.profileNames.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val actionsUi = rememberThreadActionsUiState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var limit by rememberSaveable(query, filter, profileFilter) { mutableIntStateOf(PAGE_SIZE) }
    val c = ZloTheme.colors
    val names = remember(profiles) { profiles.toMap() }

    LaunchedEffect(Unit) { focus.requestFocus() }
    InboxMessagesEffect(vm.actions.messages, snackbar, vm::undo)

    Scaffold(
        containerColor = c.surfaceCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = c.textPrimary)
                }
                TextField(
                    value = query,
                    onValueChange = vm::setQuery,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focus),
                    placeholder = { Text("Search all threads") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = c.textTertiary) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = c.textTertiary)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = c.surfaceCard,
                        unfocusedContainerColor = c.surfaceCard,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ArchiveFilter.entries.forEach { f ->
                    FilterPill(label = f.label, selected = filter == f, onClick = { vm.setFilter(f) })
                }
                if (profiles.isNotEmpty()) {
                    Box(
                        Modifier
                            .padding(horizontal = 4.dp)
                            .width(0.5.dp)
                            .height(28.dp)
                            .background(c.hairline),
                    )
                }
                profiles.forEach { (id, name) ->
                    FilterPill(
                        label = name,
                        selected = profileFilter == id,
                        onClick = { vm.setProfileFilter(if (profileFilter == id) null else id) },
                    )
                }
            }
            if (state.remoteLoading) {
                LinearProgressIndicator(
                    Modifier
                        .fillMaxWidth()
                        .height(1.5.dp),
                )
            } else {
                HorizontalDivider(color = c.hairline, thickness = 0.5.dp)
            }

            val results = state.results
            val shown = if (results.size > limit) results.subList(0, limit) else results
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
            ) {
                item(key = "meta", contentType = "meta") {
                    val text = buildString {
                        append(
                            when {
                                results.isEmpty() && query.isBlank() -> "No threads match these filters"
                                results.isEmpty() -> "No matches for “${query.trim()}”"
                                else -> "${results.size} thread${if (results.size == 1) "" else "s"}"
                            },
                        )
                        val remote = results.count { it.fromBackend }
                        if (remote > 0) append(" · $remote from full-text history")
                        state.remoteError?.let { append(" · full-text search unavailable") }
                    }
                    Text(
                        text,
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textTertiary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                items(shown, key = { it.threadId }, contentType = { "result" }) { item ->
                    SearchResultRow(
                        item = item,
                        profileName = item.profileId?.let { names[it] ?: it },
                        onOpen = { onOpenThread(item.threadId) },
                        onLongPress = item.row?.let { row -> { actionsUi.sheetRow = row } },
                        modifier = Modifier
                            .animateItem()
                            .padding(horizontal = 16.dp, vertical = 3.dp),
                    )
                }
                val remaining = results.size - shown.size
                if (remaining > 0) {
                    item(key = "more") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { limit += PAGE_SIZE }) {
                                Text("Show ${minOf(PAGE_SIZE, remaining)} more · $remaining hidden")
                            }
                        }
                    }
                }
            }
        }
    }
    ThreadActionsHost(actionsUi) { row, action -> vm.perform(row, action) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchResultRow(
    item: SearchResultItem,
    profileName: String?,
    onOpen: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    val row: InboxRow? = item.row
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onLongPress?.let {
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        it()
                    }
                },
            ),
        shape = CardShape,
        color = c.surfaceCard,
        border = BorderStroke(0.5.dp, c.hairline),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(row?.status, size = 7.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                row?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatRelativeTime(it.lastActivityAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textTertiary,
                    )
                }
            }
            item.snippet?.let {
                Spacer(Modifier.height(3.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 15.dp),
                )
            }
            Spacer(Modifier.height(5.dp))
            Row(
                Modifier.padding(start = 15.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (row?.state) {
                    InboxState.SETTLED -> SmallBadge("Settled", c.textSecondary, c.surfaceElevated)
                    InboxState.SNOOZED -> SmallBadge("Snoozed", c.textSecondary, c.surfaceElevated)
                    InboxState.PINNED -> SmallBadge("Pinned", c.statusPinned, c.statusPinned.copy(alpha = 0.14f))
                    else -> Unit
                }
                if (row?.automation == true) SmallBadge("Auto", c.textSecondary, c.surfaceElevated)
                if (row?.parentThreadId != null) SubagentBadge()
                if (item.fromBackend) SmallBadge("History", c.statusWorking, c.statusWorkingBg)
                profileName?.let { ProfileTag(it) }
            }
        }
    }
}
