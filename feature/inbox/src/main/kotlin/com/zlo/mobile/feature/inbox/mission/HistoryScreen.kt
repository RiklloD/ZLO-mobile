package com.zlo.mobile.feature.inbox.mission

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.ZloNotice
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.components.ZloTextField
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.ui.ProfileFilter
import com.zlo.mobile.feature.inbox.ui.SkeletonList
import java.time.LocalDate

/** All that came in, newest first and by day: results still in the garden, and settled work. */
@Composable
internal fun History(
    container: AppContainer,
    mission: MissionViewModel,
    profileId: String?,
    onBack: (() -> Unit)?,
    onOpenProject: (String) -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val vm: HistoryViewModel = viewModel(key = "history:$profileId") { HistoryViewModel(container, profileId) }
    val ui by mission.ui.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val whose by vm.profileId.collectAsStateWithLifecycle()
    val c = ZloTheme.colors
    val names = ui.map?.profiles.orEmpty().map { it.profileId to it.displayName }
    val nameOf = names.toMap()
    val days = remember(state.rows, state.cursor, ui.map, whose, query) {
        val here = ui.map?.takeIf { query.isBlank() && state.error == null }?.let { Garden.stillHere(it, whose) }.orEmpty()
        Garden.timeline(state.rows, here, more = state.cursor != null)
    }
    val today = LocalDate.now()

    Column(Modifier.fillMaxSize().background(c.surfaceCanvas)) {
        Row(Modifier.fillMaxWidth().padding(start = if (onBack == null) Space.gutter else Space.xs, end = Space.md, top = Space.sm),
            verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) BackButton(onBack)
            Text("History", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall, color = c.textPrimary)
            if (names.size > 1) ProfileFilter(names, whose, vm::setProfile)
        }
        ZloTextField(
            query, vm::setQuery, "Search settled work", Modifier.padding(horizontal = Space.gutter, vertical = Space.xs),
            leading = { Icon(Icons.Rounded.Search, null, tint = c.textSecondary) },
            trailing = if (query.isEmpty()) null else {
                { IconButton({ vm.setQuery("") }) { Icon(Icons.Rounded.Close, "Clear search", tint = c.textSecondary) } }
            },
        )
        when {
            days.isEmpty() && state.error != null ->
                ZloEmptyState("The history can't be read", state.error!!, actionLabel = "Try again", onAction = vm::again)
            days.isEmpty() && state.loading -> SkeletonList()
            days.isEmpty() -> ZloEmptyState(
                if (query.isBlank()) "Nothing here yet" else "Nothing found",
                if (query.isBlank()) "Results and settled projects are kept here." else "No settled work matches “$query”.",
            )
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xl)) {
                days.forEach { (day, rows) ->
                    item(key = "day:$day", contentType = "day") {
                        Text(Garden.dayLabel(day, today), Modifier.padding(start = Space.gutter, top = Space.lg, bottom = Space.xs).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
                    }
                    items(rows, key = { "r:${it.row.threadId}" }, contentType = { "row" }) { came ->
                        CameRow(came, nameOf[came.row.profileId] ?: came.row.profileId, showProfile = whose == null, enabled = ui.fresh,
                            onOpen = { if (came.settled) onOpenThread(came.row.threadId) else onOpenProject(came.row.threadId) },
                            onBringBack = { mission.mission.bringBack(came.row.threadId, came.row.title) },
                            Modifier.animateItem())
                    }
                }
                item(key = "end", contentType = "end") {
                    Box(Modifier.fillMaxWidth().padding(Space.gutter), contentAlignment = Alignment.Center) {
                        when {
                            state.error != null -> Column {
                                ZloNotice(state.error!!, error = true)
                                ZloTextButton("Try again", vm::older)
                            }
                            state.loading -> Text("Reading…", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                            state.cursor != null -> ZloTextButton("Show older", vm::older)
                            else -> Text("${"%,d".format(state.total)} settled", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameRow(
    came: Garden.Came,
    profile: String,
    showProfile: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
    onBringBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZloTheme.colors
    val row = came.row
    Column(modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        HorizontalDivider(Modifier.padding(horizontal = Space.gutter), ZloTheme.hairline, c.hairline)
        Row(Modifier.padding(start = Space.gutter, end = Space.xs, top = Space.md, bottom = Space.md), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(end = Space.sm)) {
                Text(row.title.ifBlank { "Untitled project" }, style = MaterialTheme.typography.titleMedium, color = c.textPrimary,
                    fontWeight = if (came.fresh) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Garden.result(row.outcome, row.outcomeSource)?.let {
                    Text(it, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Brought(row.made, row.changed, Modifier.padding(top = Space.xs))
                val from = listOfNotNull(profile.takeIf { showProfile }, if (came.fresh) "New" else if (!came.settled) "In the garden" else null,
                    when (row.taskCount) { 0 -> null; 1 -> "1 task"; else -> "${row.taskCount} tasks" })
                if (from.isNotEmpty()) Text(from.joinToString(" · "), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium,
                    color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (came.settled) IconButton(onBringBack, enabled = enabled) {
                Icon(Icons.Outlined.Unarchive, "Bring ${row.title} back to the garden", tint = c.textSecondary)
            }
        }
    }
}
