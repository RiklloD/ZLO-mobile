package com.zlo.mobile.feature.inbox.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.MapProfile
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.ZloPrimaryButton
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.kit.FilledIconButton
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.HorizontalDivider
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.kit.IconButton
import com.zlo.mobile.core.ui.kit.OutlinedTextField
import com.zlo.mobile.core.ui.kit.PullToRefreshBox
import com.zlo.mobile.core.ui.kit.Text
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.ProfileCardModel
import com.zlo.mobile.feature.inbox.domain.ProfileSegment
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.feature.inbox.mission.Said
import com.zlo.mobile.feature.inbox.mission.Sign
import com.zlo.mobile.feature.inbox.mission.Work
import com.zlo.mobile.feature.inbox.mission.said
import com.zlo.mobile.feature.inbox.state.ProfileDetailViewModel
import com.zlo.mobile.feature.inbox.state.ProfilesViewModel
import com.zlo.mobile.feature.inbox.state.ThreadAction
import java.time.LocalDate

@Composable
internal fun ProfilesDirectory(
    container: AppContainer,
    mission: MissionViewModel,
    onOpenProfile: (String) -> Unit,
    onOpenNova: (String) -> Unit,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onStart: (String?) -> Unit,
) {
    val vm: ProfilesViewModel = viewModel { ProfilesViewModel(container, mission) }
    val sections by vm.sections.collectAsStateWithLifecycle()
    val icons by mission.icons.icons.collectAsStateWithLifecycle()
    val refreshing by mission.isRefreshing.collectAsStateWithLifecycle()
    val ui by mission.ui.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopBar(container, mission, onOpenHostSwitcher, onOpenSearch, onOpenNova)
        PullToRefreshBox(refreshing, { mission.refresh() }, Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xl)) {
                item("title", "title") {
                    Text("Profiles", Modifier.padding(start = Space.gutter, top = 10.dp, bottom = Space.xs).semantics { heading() }, style = ZloTheme.type.headlineMedium)
                }
                val list = sections
                if (list == null) item("loading") { SkeletonList() }
                else if (list.isEmpty()) item("empty") {
                    Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(.8f)) { ZloEmptyState("No profiles yet", "Profiles you make in ZLO show up here, by section.") }
                }
                list?.forEach { section ->
                    if (list.size > 1) item("h:${section.title}", "header") { SectionHeader(section.title) }
                    items(section.profiles, { "p:${it.profileId}" }, { "profile" }) { p ->
                        ProfileRow(p, ui.map?.profile(p.profileId), ui.map?.attention.orEmpty(), icons[p.profileId], { onOpenProfile(p.profileId) }) { onStart(p.profileId) }
                        if (p !== section.profiles.last()) HorizontalDivider(Modifier.padding(start = 74.dp, end = Space.gutter))
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileRow(profile: ProfileCardModel, known: MapProfile?, attention: List<AttentionItem>, icon: ImageBitmap?, onOpen: () -> Unit, onStart: () -> Unit) {
    val c = ZloTheme.colors
    val said = remember(profile, known, attention) {
        known?.said(attention) ?: buildList {
            if (profile.needsInputCount > 0) add(Said("${profile.needsInputCount} waiting", Sign.ASKS))
            if (profile.runningCount > 0) add(Said("${profile.runningCount} working", Sign.WORKING))
            if (isEmpty()) add(Said(if (profile.threadCount == 1L) "1 thread" else "${profile.threadCount} threads", Sign.STILL))
        }
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = Space.gutter, end = Space.xs, top = 13.dp, bottom = 13.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        ProfileAvatar(profile.displayName, icon, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(profile.displayName, style = ZloTheme.type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            (known?.standing?.text?.takeIf { it.isNotBlank() } ?: profile.shortFolder)?.let {
                Text(it, Modifier.padding(top = 1.dp), style = ZloTheme.type.bodyMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(Space.sm)) {
                said.forEach { s ->
                    Text(s.words, style = ZloTheme.type.labelMedium, color = when (s.sign) {
                        Sign.ASKS -> c.statusNeedsInput
                        Sign.BROKEN -> c.statusFailed
                        Sign.NEWS -> c.statusDone
                        Sign.WORKING -> c.statusWorking
                        Sign.STILL -> c.textSecondary
                    })
                }
            }
        }
        IconButton(onStart) { Icon(Glyph.Plus, "Start something in ${profile.displayName}", tint = c.textSecondary) }
    }
}

@Composable
internal fun ProfileDetail(
    container: AppContainer,
    mission: MissionViewModel,
    profileId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenNova: (String) -> Unit,
    onStart: (String, String?) -> Unit,
) {
    val vm: ProfileDetailViewModel = viewModel { ProfileDetailViewModel(container, mission, profileId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val segment by vm.segment.collectAsStateWithLifecycle()
    val expanded by vm.expanded.collectAsStateWithLifecycle()
    val refreshing by mission.isRefreshing.collectAsStateWithLifecycle()
    val icons by mission.icons.icons.collectAsStateWithLifecycle()
    val ui by mission.ui.collectAsStateWithLifecycle()
    val sheets = rememberThreadActionsUiState()
    var limit by rememberSaveable(segment) { mutableIntStateOf(PAGE_SIZE) }
    val now = rememberTicker(state?.rows?.any { it.row.isLiveWorking } == true)
    val c = ZloTheme.colors
    val card = state?.profile
    val known = ui.map?.profile(profileId)
    val name = card?.displayName ?: known?.displayName ?: profileId
    val actions = remember(mission, onOpenThread) {
        RowActions(
            open = { id ->
                mission.rowById(id)?.takeIf(InboxOrganizer::isUnread)?.let { mission.actions.perform(it, ThreadAction.MarkRead, announce = false) }
                onOpenThread(id)
            },
            sheet = { sheets.sheetRow = it }, snooze = { sheets.snoozeRow = it }, perform = mission::perform, reasons = mission.reasons,
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = Space.xs, end = 6.dp, top = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Glyph.Back, "Back") }
            Box(Modifier.weight(1f))
            if (ui.map != null) IconButton({ mission.openNova(GardenPlace(profileId = profileId), onOpenNova) }) { Icon(Glyph.Nova, "Ask Nova about $name") }
        }
        PullToRefreshBox(refreshing, { mission.refresh() }, Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xl)) {
                item("head", "head") {
                    Row(Modifier.padding(start = Space.gutter, end = Space.gutter, bottom = Space.sm), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        ProfileAvatar(name, icons[profileId], 48.dp)
                        Column(Modifier.weight(1f)) {
                            Text(name, Modifier.semantics { heading() }, style = ZloTheme.type.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val at = listOfNotNull(card?.shortFolder, card?.gitBranch).joinToString(" · ")
                            if (at.isNotEmpty()) Text(at, style = ZloTheme.type.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    known?.standing?.text?.takeIf { it.isNotBlank() }?.let { Text(it, Modifier.padding(horizontal = Space.gutter, vertical = Space.xs), style = ZloTheme.type.bodyLarge) }
                }
                val next = known?.standing?.next.orEmpty()
                if (next.isNotEmpty()) {
                    item("h:next", "header") { SectionHeader("What could come next") }
                    items(next, { "next:$it" }, { "next" }) { words ->
                        Row(Modifier.fillMaxWidth().clickable { onStart(profileId, words) }.heightIn(min = 48.dp).padding(start = Space.gutter, end = Space.gutter), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            Icon(Glyph.Plus, null, Modifier.size(18.dp), tint = c.textSecondary)
                            Text(words, Modifier.weight(1f).padding(vertical = 10.dp), style = ZloTheme.type.bodyLarge)
                        }
                    }
                }
                val ahead = known?.let { Work.ahead(listOf(it), LocalDate.now()) }.orEmpty()
                if (ahead.isNotEmpty()) {
                    item("h:ahead", "header") { SectionHeader("Coming up") }
                    items(ahead, { "date:${it.date.dateId}" }, { "held" }) { a ->
                        Held(a.date.what, Work.dayLabel(a.day, LocalDate.now()), "Remove ${a.date.what}") { mission.mission.drop(a.date.dateId, a.date.what) }
                    }
                }
                item("segments", "segments") { Segments(segment, state?.counts.orEmpty(), vm::setSegment) }
                val rows = state?.rows
                if (rows == null) item("loading") { SkeletonList(4) }
                else if (rows.isEmpty()) item("none", "empty") {
                    Text(when (segment) {
                        ProfileSegment.ACTIVE -> "Nothing is open here."
                        ProfileSegment.PINNED -> "Nothing pinned. Press and hold a thread to pin it."
                        ProfileSegment.SETTLED -> "Nothing settled yet. Swipe a thread left once you're done with it."
                    }, Modifier.padding(horizontal = Space.gutter, vertical = Space.xl), style = ZloTheme.type.bodyMedium, color = c.textSecondary)
                }
                homeRows(segment.name, rows.orEmpty().take(limit), now, actions, expanded, vm::toggleExpanded)
                if ((rows?.size ?: 0) > limit) item("more", "more") { Box(Modifier.fillMaxWidth(), Alignment.Center) { ZloTextButton("Show more", { limit += PAGE_SIZE }) } }
                if (known != null && segment == ProfileSegment.ACTIVE) {
                    item("h:holds", "header") { SectionHeader("What holds here") }
                    items(Work.holds(known), { "hold:${it.id}" }, { "held" }) { h -> Held(h.text, h.question, "Remove ${h.text}") { mission.mission.drop(h.id, h.text) } }
                    item("hold", "hold") { NewHold { mission.mission.holdWord(profileId, it) } }
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm)) { ZloPrimaryButton("Start something in $name", { onStart(profileId, null) }, Modifier.fillMaxWidth()) }
    }
    ThreadActionsHost(sheets, container, mission::perform)
}

@Composable
private fun Segments(selected: ProfileSegment, counts: Map<ProfileSegment, Int>, onSelect: (ProfileSegment) -> Unit) {
    val c = ZloTheme.colors
    Column(Modifier.padding(top = Space.md)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.md).selectableGroup()) {
            ProfileSegment.entries.forEach { seg ->
                val active = seg == selected
                Row(Modifier.selectable(active, null, null, role = Role.Tab) { onSelect(seg) }.heightIn(min = 48.dp).padding(horizontal = Space.sm), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    Text(seg.label, style = ZloTheme.type.titleSmall, color = if (active) c.textPrimary else c.textSecondary)
                    val n = counts[seg] ?: 0
                    if (n > 0) Text("$n", style = ZloTheme.type.labelSmall, color = c.textSecondary)
                }
            }
        }
        HorizontalDivider()
    }
}

/** A day or a word that is kept, and the way to let it go. */
@Composable
private fun Held(what: String, under: String?, remove: String, onRemove: () -> Unit) {
    val c = ZloTheme.colors
    Row(Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = Space.sm)) {
            Text(what, style = ZloTheme.type.bodyLarge)
            if (!under.isNullOrBlank()) Text(under, style = ZloTheme.type.bodySmall, color = c.textSecondary)
        }
        IconButton(onRemove) { Icon(Glyph.Close, remove, Modifier.size(16.dp), tint = c.textTertiary) }
    }
}

@Composable
private fun NewHold(onKeep: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().padding(start = Space.gutter, end = if (words.isBlank()) Space.gutter else Space.sm, top = Space.xs), verticalAlignment = Alignment.Bottom) {
        OutlinedTextField(words, { words = it }, Modifier.weight(1f), maxLines = 4, textStyle = ZloTheme.type.bodyMedium, placeholder = { Text("Something all its work should know") })
        if (words.isNotBlank()) FilledIconButton({ onKeep(words); words = "" }) { Icon(Glyph.Up, "Keep") }
    }
}
