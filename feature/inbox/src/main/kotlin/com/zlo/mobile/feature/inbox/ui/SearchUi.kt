package com.zlo.mobile.feature.inbox.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.components.ZloChip
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.ArchiveFilter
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

    InboxMessagesEffect(vm.actions.messages, snackbar, vm::undo)
    LiveInboxSync(vm)

    Scaffold(
        containerColor = c.surfaceCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LaunchedEffect(focus) { focus.requestFocus() }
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
                    ZloChip(f.label, filter == f, { vm.setFilter(f) })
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
            val now = rememberTicker(shown.any { it.row?.isLiveWorking == true })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
            ) {
                item(key = "meta", contentType = "meta") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (results.size == 1) "1 thread" else "${results.size} threads", Modifier.weight(1f),
                            color = c.textSecondary, style = MaterialTheme.typography.labelLarge)
                        if (profiles.isNotEmpty()) ProfileFilter(profiles, profileFilter, vm::setProfileFilter)
                    }
                    if (state.remoteError != null) Text("Couldn’t search messages. Check your connection and search again.",
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = c.statusFailed,
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (results.isEmpty()) item(key = "empty") {
                    if (state.remoteLoading) SkeletonList(3)
                    else ZloEmptyState("No matching threads", "Try different words or clear your filters.",
                        Modifier.fillParentMaxWidth().fillParentMaxHeight(.75f), "Clear search", {
                            vm.setQuery("")
                            vm.setFilter(ArchiveFilter.ALL)
                            vm.setProfileFilter(null)
                        })
                }
                items(shown, key = { "result:${it.threadId}" }, contentType = { "result" }) { item ->
                    ThreadRow(item.row, item.title, item.profileId?.let { names[it] ?: it }, now,
                        { onOpenThread(item.threadId) }, item.row?.let { row -> { actionsUi.sheetRow = row } },
                        Modifier.animateItem(), preview = item.snippet, history = item.fromBackend)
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
    ThreadActionsHost(actionsUi, container) { row, action -> vm.perform(row, action) }
}
