package com.zlo.mobile.feature.inbox.mission

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Timelapse
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.EarlierResult
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.MapProfile
import com.zlo.mobile.core.model.MapProject
import com.zlo.mobile.core.model.MapProjectState
import com.zlo.mobile.core.model.MapTaskState
import com.zlo.mobile.core.model.PlanStepStatus
import com.zlo.mobile.core.model.WorkPlan
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.ZloSecondaryButton
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.components.ZloTextField
import com.zlo.mobile.core.ui.components.shortModelLabel
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.ui.SectionHeader
import com.zlo.mobile.feature.inbox.ui.ThreadActionsHost
import com.zlo.mobile.feature.inbox.ui.rememberThreadActionsUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

/** An answer that comes in at a glance is not read yet. */
private const val READ_AFTER_MS = 1_200L

@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ZloTheme.colors.textPrimary) }
}

/** One project, readable in five seconds: what it asks, what it does or what came of it, then its tasks. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Project(
    container: AppContainer,
    vm: MissionViewModel,
    projectId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onAskNova: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenChanges: (String) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    // It belongs to the computer it was opened on.
    val home = rememberSaveable { ui.environmentId.orEmpty() }
    val found = ui.map?.takeIf { ui.environmentId == home }?.locate(projectId)
    val now = rememberMinute()
    val c = ZloTheme.colors
    val actionsUi = rememberThreadActionsUiState()

    if (found == null) {
        Column(Modifier.fillMaxSize().background(c.surfaceCanvas)) {
            BackButton(onBack)
            ZloEmptyState("No longer in the garden", "It was settled or put away. Its conversation is kept.",
                actionLabel = if (ui.environmentId == home) "Open conversation" else null, onAction = { onOpenThread(projectId) })
        }
        return
    }
    val (profile, project) = found
    val attention = ui.map?.attention.orEmpty()
    val asks = Garden.waiting(Garden.asksOf(project, attention))
    val sign = Garden.sign(project, attention)

    // Reading marks it read, and then the computer tells of the earlier results no more: they stay here while it is open.
    var missed by remember(projectId) { mutableStateOf<List<EarlierResult>>(emptyList()) }
    if (project.earlier.isNotEmpty() && project.earlier != missed) missed = project.earlier
    val owner = LocalLifecycleOwner.current
    val unread = project.state == MapProjectState.COMPLETE_UNREAD || project.tasks.any { it.state == MapTaskState.NEW_RESULT }
    LaunchedEffect(projectId, unread, project.outcome, ui.fresh, owner) {
        if (unread && ui.fresh) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(READ_AFTER_MS)
            vm.mission.markRead(project.projectId)
        }
    }

    var words by rememberSaveable(projectId) { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(c.surfaceCanvas).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = Space.xs, end = Space.xs, top = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(profile.displayName, Modifier.weight(1f).clickable { onOpenProfile(profile.profileId) }.heightIn(min = 48.dp).padding(vertical = 14.dp),
                style = MaterialTheme.typography.labelLarge, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ vm.mission.askNova(GardenPlace(profile.profileId, project.leadThreadId), onAskNova) }, enabled = ui.fresh) {
                Icon(Icons.Outlined.AutoAwesome, "Ask Nova about this project", tint = c.textSecondary)
            }
            val row = vm.rowById(project.leadThreadId)
            if (row != null) IconButton({ actionsUi.sheetRow = row }) { Icon(Icons.Rounded.MoreHoriz, "More for this project", tint = c.textSecondary) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = Space.xl)) {
            item(key = "head") { Head(project, sign, now) }
            items(asks, key = { "a:${it.kind}:${it.sourceRef}" }) { item ->
                AttentionCard(item, null, now, ui.fresh, { vm.mission.answer(item, it) }, { onOpenThread(item.threadId) },
                    Modifier.padding(horizontal = Space.lg, vertical = Space.xs).animateItem())
            }
            if (sign == Sign.WORKING) item(key = "doing") {
                Block {
                    Text(Garden.projectLine(project, attention, now), style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                    project.plan?.let { Steps(it) }
                }
            }
            val outcome = project.outcome?.trim()?.takeIf { it.isNotEmpty() }
            if (outcome != null || project.made.isNotEmpty() || project.changed != null) item(key = "outcome") {
                Block(if (sign == Sign.WORKING) "Last result" else "What came of it") {
                    if (outcome != null) Text(outcome, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                    Brought(project.made, project.changed)
                    if (project.changed != null) ZloTextButton("See the changes", { onOpenChanges(project.leadThreadId) }, Modifier.offset(x = -Space.md))
                }
            }
            if (missed.isNotEmpty()) item(key = "missed") {
                Block("Before that") {
                    missed.forEach { r ->
                        Text(r.text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Text(Garden.ago(r.at, now), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    }
                    if (project.earlierMore > 0) Text("${project.earlierMore} more in the conversation", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                }
            }
            if (project.tasks.isNotEmpty()) {
                item(key = "h:tasks") {
                    val far = Garden.far(null, project.tasks)
                    SectionHeader("Tasks") {
                        if (far != null) Text("${far.done} of ${far.total} done", Modifier.padding(end = Space.sm), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    }
                }
                items(project.tasks, key = { "t:${it.threadId}" }) { task ->
                    val helpers = when (task.totalSubagents) { 0 -> null; 1 -> "1 subagent"; else -> "${task.totalSubagents} subagents" }
                    val from = listOfNotNull(task.engine.model?.takeIf { it.isNotBlank() }?.let(::shortModelLabel) ?: task.engine.displayLabel,
                        task.runsOn?.label?.takeIf { it.isNotBlank() }?.let { "on $it" }, helpers)
                    DeskRow(Garden.sign(task.state), task.title.ifBlank { "Untitled task" }, Garden.taskLine(task, attention, now),
                        from.joinToString(" · "), { onOpenThread(task.threadId) }, Modifier.animateItem())
                }
            }
            if (project.decided.isNotEmpty()) item(key = "decided") {
                Block("What you decided") {
                    project.decided.forEach { d ->
                        Text(d.question, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        Text(d.answer, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                    }
                }
            }
            if (project.next.isNotEmpty()) item(key = "next") {
                Block("What could come next") { project.next.forEach { n -> Slip(n, { words = n }, Modifier.fillMaxWidth()) } }
            }
            item(key = "acts") {
                FlowRow(Modifier.padding(horizontal = Space.gutter, vertical = Space.md), horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    ZloSecondaryButton("Open conversation", { onOpenThread(project.leadThreadId) })
                    ZloSecondaryButton(if (project.keep) "Stop keeping" else "Keep in the garden", { vm.mission.keep(project) }, enabled = ui.fresh)
                    // Work that goes on cannot be put away; the computer would pass over it.
                    if (sign != Sign.WORKING) ZloSecondaryButton("Settle", { vm.mission.settle(project); onBack() }, enabled = ui.fresh)
                }
            }
        }
        Reply(words, { words = it }, enabled = ui.fresh) { said -> vm.mission.say(home, project.leadThreadId, said) }
    }
    ThreadActionsHost(actionsUi, container) { row, action -> vm.perform(row, action) }
}

@Composable
private fun Head(project: MapProject, sign: Sign, now: Long) {
    val c = ZloTheme.colors
    Column(Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.sm)) {
        Text(project.displayTitle, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, color = c.textPrimary)
        Row(Modifier.padding(top = Space.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            SignMark(sign)
            val since = project.workingSince ?: project.tasks.mapNotNull { it.workingSince }.minOrNull()
            val words = when (sign) {
                Sign.ASKS -> "Waiting on you"
                Sign.BROKEN -> "Stopped"
                Sign.WORKING -> if (since != null) "Working for ${Garden.span(since, now)}" else "Working"
                Sign.NEWS -> "Finished ${Garden.ago(project.lastEndedAt ?: project.lastActivityAt, now)}"
                Sign.STILL -> if (project.state == MapProjectState.PARKED) "Idle for ${Garden.span(project.lastActivityAt, now)}"
                    else "Finished ${Garden.ago(project.lastEndedAt ?: project.lastActivityAt, now)}"
            }
            val where = listOfNotNull(words, project.runsOn?.label?.takeIf { it.isNotBlank() }?.let { "on $it" }, project.worktreeBranch)
            Text(where.joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = signColor(sign), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        project.goal?.objective?.trim()?.takeIf { it.isNotEmpty() && it != project.title }?.let {
            Text(it, Modifier.padding(top = Space.sm), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
                maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Block(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) SectionHeader(title)
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.xs), verticalArrangement = Arrangement.spacedBy(Space.sm), content = content)
}

@Composable
private fun Steps(plan: WorkPlan) {
    if (plan.total <= 0) return
    val c = ZloTheme.colors
    LinearProgressIndicator({ (plan.done.toFloat() / plan.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = c.statusWorking,
        trackColor = c.surfaceElevated, drawStopIndicator = {})
    if (plan.before > 0) Text("${plan.before} steps before these", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
    plan.steps.forEach { step ->
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            val (icon, state) = when (step.status) {
                PlanStepStatus.COMPLETED -> Icons.Outlined.CheckCircle to "Done"
                PlanStepStatus.IN_PROGRESS -> Icons.Outlined.Timelapse to "Under way"
                else -> Icons.Outlined.RadioButtonUnchecked to "To do"
            }
            val on = step.status == PlanStepStatus.IN_PROGRESS
            Icon(icon, state, Modifier.padding(top = 2.dp).size(16.dp), tint = if (on) c.statusWorking else c.textSecondary)
            Text(step.what, style = MaterialTheme.typography.bodyMedium, color = if (on) c.textPrimary else c.textSecondary)
        }
    }
}

/** Going on in the project without leaving it. What didn't get through stays in the field. */
@Composable
private fun Reply(words: String, onWords: (String) -> Unit, enabled: Boolean, send: suspend (String) -> Boolean) {
    val c = ZloTheme.colors
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    Column {
        HorizontalDivider(thickness = ZloTheme.hairline, color = c.hairline)
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.sm), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            OutlinedTextField(words, onWords, Modifier.weight(1f), enabled = !sending, maxLines = 5, placeholder = { Text("Go on with it") },
                shape = RoundedCornerShape(Radius.field), textStyle = MaterialTheme.typography.bodyMedium)
            FilledIconButton(
                {
                    val said = words
                    sending = true
                    scope.launch { try { if (send(said)) onWords("") } finally { sending = false } }
                },
                Modifier.padding(bottom = 4.dp).size(48.dp), enabled = enabled && !sending && words.isNotBlank(),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.textPrimary, contentColor = c.surfaceCanvas),
            ) {
                if (sending) CircularProgressIndicator(Modifier.size(18.dp), color = c.textSecondary, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.ArrowUpward, "Send")
            }
        }
    }
}

// ------------------------------------------------------------------ one planet

/** A profile up close: how it stands, what grows there, what holds, and its days ahead. */
@Composable
internal fun ProfileGarden(
    vm: MissionViewModel,
    profileId: String,
    onBack: () -> Unit,
    onOpenProject: (String) -> Unit,
    onAskNova: (String) -> Unit,
    onOpenHistory: (String) -> Unit,
    onOpenConversations: (String) -> Unit,
    onStart: (String, String?) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val icons by vm.icons.icons.collectAsStateWithLifecycle()
    val home = rememberSaveable { ui.environmentId.orEmpty() }
    val now = rememberMinute()
    val c = ZloTheme.colors
    val profile = ui.map?.takeIf { ui.environmentId == home }?.profile(profileId)
    Column(Modifier.fillMaxSize().background(c.surfaceCanvas).imePadding()) {
        BackButton(onBack)
        if (profile == null) {
            ZloEmptyState("This profile isn't here", "It was removed, or the app moved to another computer.")
            return@Column
        }
        val attention = ui.map?.attention.orEmpty()
        val today = LocalDate.now()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = Space.xl)) {
            item(key = "head") { PlanetRow(profile.copy(standing = null), attention, icons[profileId], now, null) }
            item(key = "about") { About(profile) }
            val next = profile.standing?.next.orEmpty()
            if (next.isNotEmpty()) item(key = "next") {
                Block("What could come next") { next.forEach { n -> Slip(n, { onStart(profileId, n) }, Modifier.fillMaxWidth(), ui.fresh) } }
            }
            item(key = "h:projects") { SectionHeader("Projects") }
            val projects = Garden.ordered(profile, attention)
            if (projects.isEmpty()) item(key = "none") {
                Block { Text("Nothing grows here now.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary) }
            }
            items(projects, key = { "j:${it.first.projectId}" }) { (p, sign) ->
                ProjectRow(p, sign, attention, now, last = true, { onOpenProject(p.projectId) }, Modifier.animateItem(), vine = false)
            }
            if (profile.parkedProjects.isNotEmpty()) {
                item(key = "h:parked") { SectionHeader("Parked") }
                items(profile.parkedProjects, key = { "k:${it.projectId}" }) { p ->
                    ProjectRow(p, Sign.STILL, attention, now, last = true, { onOpenProject(p.projectId) }, Modifier.animateItem(), vine = false)
                }
            }
            val ahead = Garden.ahead(listOf(profile), today)
            if (ahead.isNotEmpty()) {
                item(key = "h:ahead") { SectionHeader("Coming up") }
                items(ahead, key = { "d:${it.date.dateId}" }) { a -> Line(a.date.what, Garden.dayLabel(a.day, today), ui.fresh, Modifier.animateItem()) { vm.mission.drop(a.date.dateId, a.date.what) } }
            }
            item(key = "h:holds") { SectionHeader("What holds here") }
            items(Garden.holds(profile), key = { "w:${it.id}" }) { w ->
                Line(w.text, w.question ?: if (w.everywhere) "In every profile" else null, ui.fresh, Modifier.animateItem()) { vm.mission.drop(w.id, w.text) }
            }
            item(key = "hold") { AddWord(ui.fresh) { vm.mission.holdWord(profileId, it) } }
            item(key = "more") {
                Column(Modifier.padding(horizontal = Space.sm)) {
                    ZloTextButton(if (profile.settledCount > 0) "History · ${"%,d".format(profile.settledCount)} settled" else "History", { onOpenHistory(profileId) })
                    ZloTextButton("All conversations", { onOpenConversations(profileId) })
                }
            }
        }
        NovaBar("Start here", { vm.mission.askNova(GardenPlace(profileId), onAskNova) }, { onStart(profileId, null) }, enabled = ui.fresh)
    }
}

@Composable
private fun About(profile: MapProfile) {
    val c = ZloTheme.colors
    Column(Modifier.padding(horizontal = Space.gutter, vertical = Space.xs), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        profile.about?.trim()?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary) }
        profile.standing?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary) }
        val where = listOfNotNull(profile.folder?.trimEnd('/')?.substringAfterLast('/')?.ifBlank { null }, profile.gitBranch,
            "Private to Nova".takeIf { profile.privateToNova })
        if (where.isNotEmpty()) Text(where.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
    }
}

@Composable
private fun Line(text: String, note: String?, enabled: Boolean, modifier: Modifier = Modifier, onRemove: () -> Unit) {
    val c = ZloTheme.colors
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = Space.gutter, end = Space.sm), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
            if (note != null) Text(note, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, fontWeight = FontWeight.Normal)
        }
        IconButton(onRemove, enabled = enabled) { Icon(Icons.Rounded.Close, "Remove $text", tint = c.textSecondary) }
    }
}

@Composable
private fun AddWord(enabled: Boolean, onAdd: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        ZloTextField(words, { words = it }, "Something all its work should know", Modifier.weight(1f))
        if (words.isNotBlank()) Box(Modifier.padding(start = Space.xs)) { ZloTextButton("Keep", { onAdd(words); words = "" }, enabled = enabled) }
    }
}
