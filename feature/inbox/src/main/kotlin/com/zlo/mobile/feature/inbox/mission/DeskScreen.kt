package com.zlo.mobile.feature.inbox.mission

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.formatRelativeTime
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.ui.InboxTopBar
import com.zlo.mobile.feature.inbox.ui.ScreenHeading
import com.zlo.mobile.feature.inbox.ui.SectionHeader
import java.time.LocalDate

/** What wants the person: decisions first, then what came in, what is coming up, and what is at work. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Desk(
    container: AppContainer,
    vm: MissionViewModel,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMonitorSettings: () -> Unit,
    onOpenThreads: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenProject: (String) -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val failed by vm.refreshError.collectAsStateWithLifecycle()
    val now = rememberMinute()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(ui.map?.attention, ui.fresh, owner) {
        if (ui.fresh) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { ui.map?.let { vm.mission.saw(it.attention) } }
    }
    Column(Modifier.fillMaxSize().background(ZloTheme.colors.surfaceCanvas).imePadding()) {
        InboxTopBar(container, onOpenHostSwitcher, onOpenSearch, onOpenMonitorSettings, onOpenThreads)
        ScreenHeading("Desk")
        PullToRefreshBox(refreshing, { vm.refresh() }, Modifier.weight(1f).fillMaxWidth()) {
            MissionFrame(ui, failed, { vm.refresh() }, onOpenThreads) {
                val map = ui.map ?: return@MissionFrame
                val waiting = Garden.waiting(map.attention)
                val news = Garden.news(map)
                val working = Garden.working(map)
                val today = LocalDate.now()
                val ahead = Garden.ahead(map.profiles, today)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xl)) {
                    if (waiting.isEmpty() && news.isEmpty() && working.isEmpty() && ahead.isEmpty()) item(key = "empty") {
                        Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(.85f)) {
                            ZloEmptyState("All clear", "Nothing waits on you and nothing is running.")
                        }
                    }
                    if (waiting.isNotEmpty()) {
                        item(key = "h:asks", contentType = "header") { SectionHeader("Waiting on you") }
                        items(waiting, key = { "a:${it.kind}:${it.sourceRef}" }, contentType = { "ask" }) { item ->
                            val project = map.locate(item.rootThreadId)?.second
                            AttentionCard(
                                item, map.profile(item.profileId)?.displayName, now, ui.fresh,
                                onAnswer = { vm.mission.answer(item, it) },
                                onOpenThread = { onOpenThread(item.threadId) },
                                modifier = Modifier.padding(horizontal = Space.lg, vertical = Space.xs).animateItem(),
                                onOpenProject = project?.let { { onOpenProject(it.projectId) } },
                            )
                        }
                    }
                    if (news.isNotEmpty()) {
                        item(key = "h:news", contentType = "header") { SectionHeader("New results") }
                        items(news, key = { "n:${it.threadId}" }, contentType = { "news" }) { n ->
                            DeskRow(Sign.NEWS, n.title, n.said, "${n.profile.displayName} · ${formatRelativeTime(n.at, now)}",
                                { onOpenProject(n.project.projectId) }, Modifier.animateItem()) {
                                IconButton({ vm.mission.markRead(n.project.projectId) }, enabled = ui.fresh) {
                                    Icon(Icons.Rounded.Done, "Mark ${n.title} read", tint = ZloTheme.colors.textSecondary)
                                }
                            }
                        }
                    }
                    if (ahead.isNotEmpty()) {
                        item(key = "h:ahead", contentType = "header") { SectionHeader("Coming up") }
                        items(ahead, key = { "d:${it.date.dateId}" }, contentType = { "date" }) { a ->
                            DeskRow(null, a.date.what, null, "${Garden.dayLabel(a.day, today)} · ${a.profile.displayName}", {
                                val work = a.date.threadId?.let(map::locate)?.second
                                if (work != null) onOpenProject(work.projectId) else onOpenProfile(a.profile.profileId)
                            }, Modifier.animateItem()) {
                                IconButton({ vm.mission.drop(a.date.dateId, a.date.what) }, enabled = ui.fresh) {
                                    Icon(Icons.Rounded.Close, "Take ${a.date.what} off", tint = ZloTheme.colors.textSecondary)
                                }
                            }
                        }
                    }
                    if (working.isNotEmpty()) {
                        item(key = "h:working", contentType = "header") { SectionHeader("At work") }
                        items(working, key = { "w:${it.second.projectId}" }, contentType = { "work" }) { (profile, project) ->
                            DeskRow(Sign.WORKING, project.displayTitle, Garden.projectLine(project, map.attention, now), profile.displayName,
                                { onOpenProject(project.projectId) }, Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeskRow(
    sign: Sign?,
    title: String,
    said: String?,
    from: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    val c = ZloTheme.colors
    Column(modifier.fillMaxWidth().clickable(onClick = onClick)) {
        HorizontalDivider(Modifier.padding(horizontal = Space.gutter), ZloTheme.hairline, c.hairline)
        Row(Modifier.heightIn(min = 60.dp).padding(start = Space.gutter, end = Space.sm, top = Space.sm, bottom = Space.sm),
            verticalAlignment = Alignment.CenterVertically) {
            if (sign != null) SignMark(sign, Modifier.align(Alignment.Top).padding(top = 3.dp))
            Column(Modifier.weight(1f).padding(start = if (sign != null) Space.md else 0.dp, end = Space.sm)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (sign == Sign.NEWS) FontWeight.SemiBold else FontWeight.Normal)
                if (!said.isNullOrBlank()) Text(said, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(from, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium, color = c.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing()
        }
    }
}
