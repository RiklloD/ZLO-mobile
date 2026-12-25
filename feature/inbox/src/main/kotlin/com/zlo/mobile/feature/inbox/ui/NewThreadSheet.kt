package com.zlo.mobile.feature.inbox.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.components.ModelPickerSheet
import com.zlo.mobile.core.ui.components.ModelPill
import com.zlo.mobile.core.ui.components.ProfileMonogram
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.ProfileSectionModel
import com.zlo.mobile.feature.inbox.domain.RouteSelection
import com.zlo.mobile.feature.inbox.state.NewThreadController
import com.zlo.mobile.feature.inbox.state.PendingAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewThreadSheet(
    container: AppContainer,
    initialProfileId: String?,
    initialPrompt: String?,
    onDismiss: () -> Unit,
    onThreadCreated: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val controller = remember(container) { NewThreadController(container, scope, initialProfileId, initialPrompt) }
    LaunchedEffect(controller) { controller.start() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !controller.launching },
    )
    var pickingProfile by remember { mutableStateOf(false) }
    var pickingModel by remember { mutableStateOf(false) }
    val c = ZloTheme.colors

    ModalBottomSheet(
        onDismissRequest = { controller.dismiss(onDismiss) },
        sheetState = sheetState,
        containerColor = c.surfaceCanvas,
        contentWindowInsets = { WindowInsets.statusBars },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            AnimatedContent(
                targetState = pickingProfile,
                transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
                label = "composerMode",
            ) { picking ->
                if (picking) {
                    ProfilePicker(
                        controller = controller,
                        onPicked = { id ->
                            controller.selectProfile(id)
                            pickingProfile = false
                        },
                        onBack = { pickingProfile = false },
                    )
                } else {
                    Composer(
                        controller = controller,
                        onPickProfile = { if (!controller.profileLocked) pickingProfile = true },
                        onPickModel = { pickingModel = true },
                        onClose = { controller.dismiss(onDismiss) },
                        onLaunch = { controller.launch(onThreadCreated) },
                    )
                }
            }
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
private fun Composer(
    controller: NewThreadController,
    onPickProfile: () -> Unit,
    onPickModel: () -> Unit,
    onClose: () -> Unit,
    onLaunch: () -> Unit,
) {
    val c = ZloTheme.colors
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { controller.addAttachment(context.contentResolver, it) }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { controller.addAttachment(context.contentResolver, it) }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    var options by remember { mutableStateOf(controller.goalEnabled || controller.useWorktree) }
    var attach by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (controller.isProject) "New project" else "New thread",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose, enabled = !controller.launching) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = c.textSecondary)
                }
            }

            if (controller.restoredDraft && controller.failure == null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surfaceElevated)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (controller.createdThreadId != null) "Resuming your draft — the thread already exists" else "Draft restored",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = controller::discardDraft, enabled = !controller.launching) { Text("Discard") }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Row(Modifier.heightIn(min = 48.dp)
                        .clickable(enabled = !controller.profileLocked && !controller.launching, onClick = onPickProfile)
                        .semantics { contentDescription = "Choose profile" },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileMonogram(controller.profileName(), size = 28.dp)
                        Text(controller.profileName(), Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.labelLarge, color = c.textPrimary, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Icon(if (controller.profileLocked) Icons.Rounded.Lock else Icons.Rounded.KeyboardArrowDown,
                            null, Modifier.size(18.dp), tint = c.textSecondary)
                    }
                }
                IconButton(onClick = { options = !options }, enabled = !controller.launching) {
                    Icon(Icons.Rounded.Tune, "Thread options",
                        tint = if (options || controller.useWorktree || controller.goalEnabled) c.textPrimary else c.textSecondary)
                }
            }
            if (options || controller.useWorktree || controller.goalEnabled) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (controller.supportsWorktrees && (options || controller.useWorktree)) {
                        DraftOption("Worktree", controller.useWorktree, !controller.launching) { controller.useWorktree = it }
                    }
                    if (options || controller.goalEnabled) {
                        DraftOption("Goal", controller.goalEnabled, !controller.launching) { controller.goalEnabled = it }
                    }
                }
            }

            AnimatedVisibility(controller.goalEnabled) {
                TextField(
                    value = controller.goal,
                    onValueChange = { controller.goal = it },
                    placeholder = { Text("What does done look like?") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = quietFieldColors(),
                )
            }

            Spacer(Modifier.height(8.dp))
            TextField(
                value = controller.prompt,
                onValueChange = { controller.prompt = it },
                placeholder = { Text("What should we work on?") },
                minLines = 4,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
                shape = RoundedCornerShape(14.dp),
                colors = quietFieldColors(),
            )

            if (controller.attachments.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    controller.attachments.forEach { att ->
                        AttachmentChip(att, onRemove = { controller.removeAttachment(att.id) })
                    }
                }
            }
            controller.attachmentError?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelMedium,
                    color = c.statusFailed,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            controller.failure?.let { failure ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surfaceCard)
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = c.statusFailed, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${failure.step.label} failed",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.statusFailed,
                        )
                        Text(
                            failure.message + if (failure.draft.createdThreadId != null) " · Retry continues the same thread." else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        controller.currentStep?.let {
            Text(it.label + "…", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                IconButton(onClick = { attach = true }, enabled = !controller.launching) {
                    Icon(Icons.Rounded.AttachFile, "Add attachment", tint = c.textSecondary)
                }
                DropdownMenu(expanded = attach, onDismissRequest = { attach = false }, containerColor = c.surfaceElevated) {
                    DropdownMenuItem(text = { Text("Attach image") }, leadingIcon = { Icon(Icons.Rounded.Image, null) },
                        onClick = { attach = false; pickImage.launch("image/*") })
                    DropdownMenuItem(text = { Text("Attach file") }, leadingIcon = { Icon(Icons.Rounded.Description, null) },
                        onClick = { attach = false; pickFile.launch("*/*") })
                }
            }
            val current = controller.selection
            Box(Modifier.weight(1f)) {
                ModelPill(current.provider, current.model, current.effort, onPickModel,
                    enabled = !controller.launching)
            }
            if (controller.failure != null) {
                TextButton(onClick = onLaunch, enabled = controller.canLaunch) { Text("Retry") }
            } else {
                FilledIconButton(onClick = onLaunch, enabled = controller.canLaunch, modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.textPrimary,
                        contentColor = c.surfaceCanvas)) {
                    if (controller.launching) CircularProgressIndicator(Modifier.size(18.dp), color = c.textSecondary, strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.ArrowUpward, "Send")
                }
            }
        }
    }
}

@Composable
private fun quietFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = ZloTheme.colors.surfaceCard,
    unfocusedContainerColor = ZloTheme.colors.surfaceCard,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
)

@Composable
private fun DraftOption(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.heightIn(min = 48.dp).toggleable(checked, enabled, Role.Checkbox, change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge,
            color = ZloTheme.colors.textSecondary)
    }
}

@Composable
private fun AttachmentChip(att: PendingAttachment, onRemove: () -> Unit) {
    val c = ZloTheme.colors
    Box {
        if (att.isImage) {
            AsyncImage(
                model = att.uri,
                contentDescription = att.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(0.5.dp, c.hairline, RoundedCornerShape(10.dp)),
            )
        } else {
            Row(
                Modifier
                    .height(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surfaceElevated)
                    .border(0.5.dp, c.hairline, RoundedCornerShape(10.dp))
                    .padding(start = 10.dp, end = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Description, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(
                        att.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 140.dp),
                    )
                    Text(
                        NewThreadController.formatBytes(att.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary,
                    )
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(48.dp)
                .clickable(onClick = onRemove)
                .padding(start = 22.dp, top = 2.dp, bottom = 22.dp, end = 2.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.Black.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "Remove ${att.name}", tint = Color.White, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun ProfilePicker(
    controller: NewThreadController,
    onPicked: (String) -> Unit,
    onBack: () -> Unit,
) {
    val c = ZloTheme.colors
    var query by remember { mutableStateOf("") }
    val infos = controller.profileInfos
    val sections by produceState(initialValue = emptyList<ProfileSectionModel>(), infos) {
        value = withContext(Dispatchers.Default) { controller.buildProfileSections() }
    }
    val q = query.trim().lowercase()
    val filtered = remember(sections, q) {
        if (q.isEmpty()) {
            sections
        } else {
            sections.mapNotNull { s ->
                val ps = s.profiles.filter {
                    it.displayName.lowercase().contains(q) || it.profileId.lowercase().contains(q) ||
                        (it.folder?.lowercase()?.contains(q) == true)
                }
                if (ps.isEmpty()) null else s.copy(profiles = ps)
            }
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(Modifier.padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = c.textPrimary)
            }
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search profiles") },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = c.textSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = quietFieldColors(),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .focusRequester(focus),
            )
        }
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .padding(top = 6.dp, bottom = 12.dp),
        ) {
            filtered.forEach { section ->
                item(key = "h:${section.title}") {
                    Text(
                        section.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary,
                        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
                    )
                }
                items(section.profiles, key = { "p:${it.profileId}" }) { p ->
                    val selected = p.profileId == controller.profileId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent)
                            .clickable { onPicked(p.profileId) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProfileMonogram(p.displayName, size = 30.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.displayName, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            p.shortFolder?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (filtered.isEmpty()) {
                item(key = "none") {
                    Text(
                        "No profiles match “$query”",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textSecondary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}
