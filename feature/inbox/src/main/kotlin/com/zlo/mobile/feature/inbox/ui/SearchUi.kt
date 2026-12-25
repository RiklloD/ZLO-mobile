package com.zlo.mobile.feature.inbox.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.ui.components.Mark
import com.zlo.mobile.core.ui.components.ZloChip
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.HorizontalDivider
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.kit.IconButton
import com.zlo.mobile.core.ui.kit.LinearProgressIndicator
import com.zlo.mobile.core.ui.kit.OutlinedTextField
import com.zlo.mobile.core.ui.kit.Text
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.ArchiveFilter
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.SearchResultItem
import com.zlo.mobile.feature.inbox.mission.HomeRow
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.feature.inbox.state.SearchViewModel
import com.zlo.mobile.feature.inbox.state.ThreadAction

@Composable
internal fun SearchArchive(container: AppContainer, mission: MissionViewModel, onBack: () -> Unit, onOpenThread: (String) -> Unit) {
    val vm: SearchViewModel = viewModel { SearchViewModel(container, mission) }
    val query by vm.query.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val profileFilter by vm.profileFilter.collectAsStateWithLifecycle()
    val profiles by vm.profileNames.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val sheets = rememberThreadActionsUiState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var limit by rememberSaveable(query, filter, profileFilter) { mutableIntStateOf(PAGE_SIZE) }
    // The keyboard comes up on arrival, and not again on the way back from a result.
    var arrived by rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val c = ZloTheme.colors
    val names = remember(profiles) { profiles.toMap() }
    LaunchedEffect(Unit) {
        if (!arrived) focus.requestFocus()
        arrived = true
    }
    val actions = remember(mission, onOpenThread) {
        RowActions(
            open = { id ->
                mission.rowById(id)?.takeIf(InboxOrganizer::isUnread)?.let { mission.actions.perform(it, ThreadAction.MarkRead, announce = false) }
                onOpenThread(id)
            },
            sheet = { sheets.sheetRow = it }, snooze = { sheets.snoozeRow = it }, perform = mission::perform, reasons = mission.reasons,
        )
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = Space.xs, end = Space.lg, top = Space.sm), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Glyph.Back, "Back") }
            OutlinedTextField(
                query, vm::setQuery, Modifier.weight(1f).focusRequester(focus), singleLine = true, placeholder = { Text("Search every conversation") },
                leadingIcon = { Icon(Glyph.Search, null, Modifier.size(18.dp)) },
                trailingIcon = if (query.isEmpty()) null else ({ IconButton({ vm.setQuery("") }) { Icon(Glyph.Close, "Clear", Modifier.size(17.dp)) } }),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            )
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.lg), Arrangement.spacedBy(6.dp)) {
            ArchiveFilter.entries.forEach { f -> ZloChip(f.label, filter == f, { vm.setFilter(f) }) }
        }
        if (state.remoteLoading) LinearProgressIndicator(Modifier.padding(top = 2.dp)) else HorizontalDivider(Modifier.padding(top = 2.dp))

        val results = state.results
        val shown = if (results.size > limit) results.subList(0, limit) else results
        val now = rememberTicker(shown.any { it.row?.isLiveWorking == true })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl)) {
            item("meta", "meta") {
                Row(Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.md), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (results.size == 1) "1 thread" else "%,d threads".format(results.size), Modifier.weight(1f), style = ZloTheme.type.labelLarge, color = c.textSecondary)
                    if (profiles.isNotEmpty()) ProfileFilter(profiles, profileFilter, vm::setProfileFilter)
                }
                if (state.remoteError != null) Text("Couldn’t search what was said. These are titles only.", Modifier.padding(horizontal = Space.gutter), style = ZloTheme.type.bodySmall, color = c.statusFailed)
            }
            if (results.isEmpty()) item("empty", "empty") {
                if (state.remoteLoading) SkeletonList(3)
                else Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(.7f)) {
                    ZloEmptyState("No matching threads", "Try other words, or clear what narrows the search.", actionLabel = "Clear search", onAction = {
                        vm.setQuery("")
                        vm.setFilter(ArchiveFilter.ALL)
                        vm.setProfileFilter(null)
                    })
                }
            }
            items(shown, { "result:${it.threadId}" }, { "result" }) { item ->
                HomeRowView(item.asHomeRow(names), now, actions, Modifier.animateItem(), snippet = item.snippet, context = where(item))
                RowRule()
            }
            if (results.size > shown.size) item("more", "more") {
                Box(Modifier.fillMaxWidth(), Alignment.Center) { ZloTextButton("Show more", { limit += PAGE_SIZE }) }
            }
        }
    }
    ThreadActionsHost(sheets, container, mission::perform)
}

private fun where(item: SearchResultItem): String? = when {
    item.row == null -> "History"
    InboxOrganizer.isSettled(item.row) -> "Settled"
    InboxOrganizer.isSnoozed(item.row) -> "Snoozed"
    else -> null
}

private fun SearchResultItem.asHomeRow(names: Map<String, String>): HomeRow {
    val shown = row ?: InboxRow(threadId = threadId, title = title, profileId = profileId ?: "default")
    return HomeRow(shown, null, if (InboxOrganizer.isParked(shown)) Mark.READ else Mark.of(shown.status), profileId?.let { names[it] ?: it }, null)
}
