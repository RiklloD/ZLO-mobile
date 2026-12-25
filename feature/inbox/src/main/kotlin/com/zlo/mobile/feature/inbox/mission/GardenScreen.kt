package com.zlo.mobile.feature.inbox.mission

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.MapProfile
import com.zlo.mobile.core.model.MapProject
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.formatRelativeTime
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.ui.InboxTopBar
import com.zlo.mobile.feature.inbox.ui.SectionHeader

private const val PROJECTS_SHOWN = 4

/** The planet's middle: the vine its projects hang on starts there. */
private val STEM = 42.dp

/** Every profile as a planet, and what grows on it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Garden(
    container: AppContainer,
    vm: MissionViewModel,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMonitorSettings: () -> Unit,
    onOpenThreads: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenProject: (String) -> Unit,
    onAskNova: (String) -> Unit,
    onStart: () -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val icons by vm.icons.icons.collectAsStateWithLifecycle()
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val failed by vm.refreshError.collectAsStateWithLifecycle()
    val now = rememberMinute()
    Column(Modifier.fillMaxSize().background(ZloTheme.colors.surfaceCanvas)) {
        InboxTopBar(container, onOpenHostSwitcher, onOpenSearch, onOpenMonitorSettings, onOpenThreads)
        PullToRefreshBox(refreshing, { vm.refresh() }, Modifier.weight(1f).fillMaxWidth()) {
            MissionFrame(ui, failed, { vm.refresh() }, onOpenThreads) {
                val map = ui.map ?: return@MissionFrame
                // A profile keeps its place: only those where nothing grows stand apart, below.
                val (planted, quiet) = map.profiles.partition { it.projects.isNotEmpty() }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = Space.xs, bottom = Space.xl)) {
                    if (map.profiles.isEmpty()) item(key = "empty") {
                        Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(.9f)) {
                            ZloEmptyState("Nothing planted yet", "Profiles you make in ZLO stand here with their projects.")
                        }
                    }
                    planted.forEach { plot(it, map.attention, icons[it.profileId], now, onOpenProfile, onOpenProject) }
                    if (quiet.isNotEmpty()) {
                        if (planted.isNotEmpty()) item(key = "h:quiet", contentType = "header") { SectionHeader("Quiet") }
                        items(quiet, key = { "q:${it.profileId}" }, contentType = { "planet" }) { f ->
                            PlanetRow(f, map.attention, icons[f.profileId], now, { onOpenProfile(f.profileId) })
                        }
                    }
                }
            }
        }
        NovaBar("New project", { vm.mission.askNova(GardenPlace(), onAskNova) }, onStart, enabled = ui.fresh && ui.map != null)
    }
}

private fun LazyListScope.plot(
    profile: MapProfile,
    attention: List<AttentionItem>,
    icon: ImageBitmap?,
    now: Long,
    onOpenProfile: (String) -> Unit,
    onOpenProject: (String) -> Unit,
) {
    val all = Garden.ordered(profile, attention)
    val shown = if (all.size <= PROJECTS_SHOWN + 1) all else all.take(PROJECTS_SHOWN)
    val more = all.size - shown.size
    item(key = "p:${profile.profileId}", contentType = "planet") {
        PlanetRow(profile, attention, icon, now, { onOpenProfile(profile.profileId) }, Modifier.animateItem(), rooted = true)
    }
    items(shown, key = { "j:${it.first.projectId}" }, contentType = { "project" }) { (project, sign) ->
        ProjectRow(project, sign, attention, now, last = more == 0 && project === shown.last().first,
            { onOpenProject(project.projectId) }, Modifier.animateItem())
    }
    if (more > 0) item(key = "m:${profile.profileId}", contentType = "more") {
        Row(Modifier.fillMaxWidth().clickable { onOpenProfile(profile.profileId) }.heightIn(min = 48.dp)
            .padding(start = Space.lg + STEM * 2 - 8.dp, end = Space.gutter), verticalAlignment = Alignment.CenterVertically) {
            Text(if (more == 1) "1 more project" else "$more more projects", style = MaterialTheme.typography.labelLarge,
                color = ZloTheme.colors.textSecondary)
        }
    }
    item(key = "g:${profile.profileId}", contentType = "gap") { Box(Modifier.height(Space.md)) }
}

@Composable
internal fun PlanetRow(
    profile: MapProfile,
    attention: List<AttentionItem>,
    icon: ImageBitmap?,
    now: Long,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** The vine leaves it below, to its first project. */
    rooted: Boolean = false,
) {
    val c = ZloTheme.colors
    Row(
        modifier.fillMaxWidth().then(if (!rooted) Modifier else Modifier.drawBehind {
            val x = (Space.lg + STEM).toPx()
            drawLine(c.borderStrong, Offset(x, size.height / 2 + 33.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
        }).then(if (onClick != null) Modifier.clickable(onClickLabel = "Open profile", onClick = onClick) else Modifier)
            .padding(start = Space.lg, end = Space.gutter, top = Space.xs, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        Planet(profile.displayName, icon, Garden.ordered(profile, attention).map { it.second }, profile.recentSettledNotches, now)
        Column(Modifier.weight(1f)) {
            Text(profile.displayName, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Standing(Garden.status(profile, attention))
            profile.standing?.text?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Text(it, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A project on its planet's vine: its name, and the one thing that matters of it now. */
@Composable
internal fun ProjectRow(
    project: MapProject,
    sign: Sign,
    attention: List<AttentionItem>,
    now: Long,
    last: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    vine: Boolean = true,
) {
    val c = ZloTheme.colors
    val start = if (vine) Space.lg + STEM - 8.dp else Space.gutter
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).height(IntrinsicSize.Min).padding(start = start, end = Space.gutter)) {
        Box(Modifier.width(16.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            if (vine) Box(Modifier.width(1.dp).then(if (last) Modifier.height(18.dp) else Modifier.fillMaxHeight()).background(c.borderStrong))
            SignMark(sign, Modifier.padding(top = 11.dp))
        }
        Column(Modifier.weight(1f).heightIn(min = 56.dp).padding(start = Space.md, top = Space.sm, bottom = Space.sm)) {
            Row {
                Text(project.displayTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2,
                    fontWeight = if (sign == Sign.STILL) FontWeight.Normal else FontWeight.SemiBold,
                    color = c.textPrimary, overflow = TextOverflow.Ellipsis)
                Text(formatRelativeTime(project.lastActivityAt, now), Modifier.padding(start = Space.sm, top = 3.dp),
                    style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
            }
            Text(Garden.projectLine(project, attention, now), style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                color = if (sign == Sign.ASKS || sign == Sign.BROKEN) signColor(sign) else c.textSecondary, overflow = TextOverflow.Ellipsis)
            val more = listOfNotNull(
                project.runsOn?.label?.takeIf { it.isNotBlank() }?.let { "On $it" },
                when (project.tasks.size) { 0 -> null; 1 -> "1 task"; else -> "${project.tasks.size} tasks" },
                "Kept".takeIf { project.keep },
            )
            if (more.isNotEmpty()) Text(more.joinToString(" · "), Modifier.padding(top = 2.dp), maxLines = 1,
                style = MaterialTheme.typography.labelMedium, color = c.textSecondary, overflow = TextOverflow.Ellipsis)
        }
    }
}
