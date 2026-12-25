package com.zlo.mobile.feature.inbox.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.components.ModelPickerSheet
import com.zlo.mobile.core.ui.components.ModelPill
import com.zlo.mobile.core.ui.components.ProfileMonogram
import com.zlo.mobile.core.ui.components.ZloListRow
import com.zlo.mobile.core.ui.components.ZloNotice
import com.zlo.mobile.core.ui.components.ZloTextField
import com.zlo.mobile.core.ui.kit.CircularProgressIndicator
import com.zlo.mobile.core.ui.kit.DropdownMenu
import com.zlo.mobile.core.ui.kit.DropdownMenuItem
import com.zlo.mobile.core.ui.kit.FilledIconButton
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.kit.IconButton
import com.zlo.mobile.core.ui.kit.OutlinedTextField
import com.zlo.mobile.core.ui.kit.Sheet
import com.zlo.mobile.core.ui.kit.Text
import com.zlo.mobile.core.ui.kit.TextButton
import com.zlo.mobile.core.ui.kit.Thumbnail
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.ProfileSectionModel
import com.zlo.mobile.feature.inbox.domain.RouteSelection
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.feature.inbox.state.NewThreadController
import com.zlo.mobile.feature.inbox.state.PendingAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Words first: the keyboard is up, whom it is for is one press, and the rest has a default. */
@Composable
internal fun NewThreadSheet(
    container: AppContainer,
    mission: MissionViewModel,
    initialProfileId: String?,
    initialPrompt: String?,
    onDismiss: () -> Unit,
    onThreadCreated: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val controller = remember(container) { NewThreadController(container, scope, initialProfileId, initialPrompt) }
    LaunchedEffect(controller) { controller.start() }
    var pickingProfile by remember { mutableStateOf(false) }
    var pickingModel by remember { mutableStateOf(false) }

    Sheet({ controller.dismiss(onDismiss) }, dismissible = !controller.launching) {
        if (pickingProfile) {
            ProfilePicker(controller, { controller.selectProfile(it); pickingProfile = false }) { pickingProfile = false }
        } else {
            Composer(controller, mission, { pickingProfile = true }, { pickingModel = true }) { controller.launch(onThreadCreated) }
        }
    }

    if (pickingModel) {
        val current = controller.selection
        ModelPickerSheet(
            providers = controller.providers,
            loading = controller.providersLoading,
            currentProvider = current.provider,
            currentModel = current.model,
            currentEffort = current.effort,
            onReset = if (!controller.routeTouched) null else ({
                controller.resetRouteToDefault()
                pickingModel = false
            }),
            onApply = { provider, model, effort ->
                controller.selectRoute(RouteSelection(provider, model, effort))
                pickingModel = false
            },
            onDismiss = { pickingModel = false },
        )
    }
}

@Composable
private fun Composer(controller: NewThreadController, mission: MissionViewModel, onMoreProfiles: () -> Unit, onPickModel: () -> Unit, onLaunch: () -> Unit) {
    val c = ZloTheme.colors
    val resolver = LocalContext.current.contentResolver
    val focus = remember { FocusRequester() }
    fun add(uri: Uri?) = uri?.let { controller.addAttachment(resolver, it) } ?: Unit
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { add(it) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { add(it) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val idle = !controller.launching

    Column {
        Targets(controller, mission, onMoreProfiles)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter)) {
            OutlinedTextField(
                controller.prompt, { controller.prompt = it }, Modifier.fillMaxWidth().focusRequester(focus), enabled = idle, quiet = true, minLines = 4, maxLines = 12,
                placeholder = { Text(if (controller.toNova) "Tell Nova. She knows whose it is." else "What should we work on?") },
            )
            AnimatedVisibility(controller.goalEnabled && !controller.toNova) {
                ZloTextField(controller.goal, { controller.goal = it }, "What does done look like?", Modifier.padding(vertical = Space.sm), leading = { Icon(Glyph.Flag, null, Modifier.size(17.dp)) })
            }
            if (controller.attachments.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = Space.sm), Arrangement.spacedBy(Space.sm)) {
                controller.attachments.forEach { att -> AttachmentChip(att) { controller.removeAttachment(att.id) } }
            }
            if (controller.restoredDraft && controller.failure == null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (controller.createdThreadId != null) "This one was started before; it goes on from there." else "Your draft from before.", Modifier.weight(1f),
                    style = ZloTheme.type.bodySmall, color = c.textSecondary)
                TextButton(controller::discardDraft, enabled = idle) { Text("Discard") }
            }
            val failed = controller.failure?.let { "${it.step.label} failed. ${it.message}" + if (it.draft.createdThreadId != null) " Trying again continues the same thread." else "" }
            (failed ?: controller.novaError ?: controller.attachmentError)?.let { ZloNotice(it, Modifier.padding(vertical = Space.sm), error = true) }
        }
        Row(Modifier.fillMaxWidth().padding(start = Space.sm, end = Space.md, top = Space.xs, bottom = Space.sm), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            var attach by remember { mutableStateOf(false) }
            Box {
                IconButton({ attach = true }, enabled = idle) { Icon(Glyph.Attach, "Add attachment", tint = c.textSecondary) }
                DropdownMenu(attach, { attach = false }) {
                    DropdownMenuItem({ Text("Image") }, { attach = false; pickImage.launch("image/*") }, { Icon(Glyph.Image, null) })
                    DropdownMenuItem({ Text("File") }, { attach = false; pickFile.launch("*/*") }, { Icon(Glyph.File, null) })
                }
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (!controller.toNova) {
                    val current = controller.selection
                    ModelPill(current.provider, current.model, current.effort, onPickModel, enabled = idle)
                    Option("Goal", controller.goalEnabled, idle) { controller.goalEnabled = it }
                    if (controller.supportsWorktrees) Option("Worktree", controller.useWorktree, idle) { controller.useWorktree = it }
                }
            }
            val step = controller.currentStep
            if (step != null) Text(step.label, style = ZloTheme.type.labelMedium, color = c.textSecondary, maxLines = 1)
            FilledIconButton(onLaunch, enabled = controller.canLaunch) {
                if (controller.launching) CircularProgressIndicator(Modifier.size(18.dp)) else Icon(Glyph.Up, if (controller.failure != null || controller.novaError != null) "Try again" else "Send")
            }
        }
    }
}

/** Whom it is for: Nova, or one of the profiles used last. */
@Composable
private fun Targets(controller: NewThreadController, mission: MissionViewModel, onMore: () -> Unit) {
    val c = ZloTheme.colors
    val open = !controller.profileLocked && !controller.launching
    // Their order holds while the sheet is open, so that a press never moves them.
    val recent = remember { controller.recentProfiles() }
    val shown = if (controller.profileId in recent) recent else listOf(controller.profileId) + recent
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = Space.lg), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (controller.hasNova && !controller.profileLocked) Target("Nova", controller.toNova, open, controller::chooseNova) {
            Icon(Glyph.Nova, null, Modifier.size(16.dp), tint = if (controller.toNova) c.surfaceCanvas else c.textPrimary)
        }
        shown.forEach { id ->
            if (controller.profileLocked && id != controller.profileId) return@forEach
            val name = controller.profileName(id)
            Target(name, !controller.toNova && id == controller.profileId, open, { controller.selectProfile(id) }) { ProfileMonogram(name, size = 20.dp) }
        }
        if (open) TextButton(onMore) { Text("More", color = c.textSecondary) }
    }
}

@Composable
private fun Target(name: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit, mark: @Composable () -> Unit) {
    val c = ZloTheme.colors
    Box(Modifier.heightIn(min = 48.dp).selectable(selected, null, null, enabled, Role.RadioButton, onClick), Alignment.Center) {
        Row(
            Modifier.height(34.dp).clip(CircleShape).background(if (selected) c.textPrimary else Transparent).border(ZloTheme.stroke, if (selected) c.textPrimary else c.borderStrong, CircleShape)
                .padding(start = 7.dp, end = Space.md),
            Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
        ) {
            // A selected profile keeps its colours: the plate under them stays dark.
            if (selected && name != "Nova") Box(Modifier.background(c.surfaceCanvas, RoundedCornerShape(28))) { mark() } else mark()
            Text(name, Modifier.widthIn(max = 180.dp), style = ZloTheme.type.labelLarge, color = if (selected) c.surfaceCanvas else c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Option(label: String, on: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    val c = ZloTheme.colors
    Box(Modifier.heightIn(min = 48.dp).toggleable(on, null, null, enabled, Role.Checkbox, change), Alignment.Center) {
        Text(label, Modifier.clip(CircleShape).background(if (on) c.textPrimary else c.surfaceElevated).padding(horizontal = Space.md, vertical = 7.dp),
            style = ZloTheme.type.labelLarge, color = if (on) c.surfaceCanvas else c.textSecondary)
    }
}

@Composable
private fun AttachmentChip(att: PendingAttachment, onRemove: () -> Unit) {
    val c = ZloTheme.colors
    val shape = RoundedCornerShape(Radius.field)
    Row(Modifier.height(48.dp).clip(shape).background(c.surfaceElevated).padding(start = if (att.isImage) 0.dp else Space.md), Arrangement.spacedBy(Space.sm), Alignment.CenterVertically) {
        if (att.isImage) Thumbnail(att.uri.toString(), null, Modifier.size(48.dp)) else Icon(Glyph.File, null, Modifier.size(18.dp), tint = c.textSecondary)
        Column(Modifier.widthIn(max = 150.dp)) {
            Text(att.name, style = ZloTheme.type.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(NewThreadController.formatBytes(att.sizeBytes), style = ZloTheme.type.labelSmall, color = c.textSecondary)
        }
        IconButton(onRemove) { Icon(Glyph.Close, "Remove ${att.name}", Modifier.size(15.dp), tint = c.textSecondary) }
    }
}

@Composable
private fun ProfilePicker(controller: NewThreadController, onPicked: (String) -> Unit, onBack: () -> Unit) {
    val c = ZloTheme.colors
    var query by remember { mutableStateOf("") }
    val sections by produceState(emptyList<ProfileSectionModel>(), controller.profileInfos) {
        value = withContext(Dispatchers.Default) { controller.buildProfileSections() }
    }
    val words = query.trim()
    val found = remember(sections, words) {
        if (words.isEmpty()) sections else sections.mapNotNull { s ->
            s.profiles.filter { it.displayName.contains(words, true) || it.profileId.contains(words, true) || it.folder?.contains(words, true) == true }
                .takeIf { it.isNotEmpty() }?.let { s.copy(profiles = it) }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(end = Space.gutter), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Glyph.Back, "Back") }
            ZloTextField(query, { query = it }, "Search profiles", leading = { Icon(Glyph.Search, null, Modifier.size(18.dp)) })
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(bottom = Space.md)) {
            found.forEach { section ->
                item("h:${section.title}") { SectionHeader(section.title) }
                items(section.profiles, { "p:${it.profileId}" }) { p ->
                    ZloListRow(p.displayName, subtitle = p.shortFolder, onClick = { onPicked(p.profileId) }, leading = { ProfileMonogram(p.displayName, size = 30.dp) },
                        trailing = { if (p.profileId == controller.profileId) Icon(Glyph.Check, "Selected") })
                }
            }
            if (found.isEmpty()) item("none") { Text("No profile matches “$words”", Modifier.padding(Space.gutter), style = ZloTheme.type.bodyMedium, color = c.textSecondary) }
        }
    }
}
