package com.zlo.mobile.feature.inbox.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.components.ProfileMonogram
import com.zlo.mobile.core.ui.components.shortModelLabel
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.ProfileSectionModel
import com.zlo.mobile.feature.inbox.domain.RouteSelection
import com.zlo.mobile.feature.inbox.state.NewThreadController
import com.zlo.mobile.feature.inbox.state.PendingAttachment

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewThreadSheet(
    container: AppContainer,
    initialProfileId: String?,
    onDismiss: () -> Unit,
    onThreadCreated: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val controller = remember(container) { NewThreadController(container, scope, initialProfileId) }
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
        containerColor = c.surfaceCard,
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
                transitionSpec = { fadeIn() togetherWith fadeOut() },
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
        ModelPickerSheet(
            controller = controller,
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

    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "New thread",
                style = MaterialTheme.typography.titleLarge,
                color = c.textPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose, enabled = !controller.launching) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = c.textTertiary)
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

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ComposerChip(onClick = onPickProfile, enabled = !controller.profileLocked && !controller.launching) {
                ProfileMonogram(controller.profileName(), size = 20.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    controller.profileName(),
                    style = MaterialTheme.typography.labelLarge,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp),
                )
                Icon(
                    if (controller.profileLocked) Icons.Rounded.Lock else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = c.textTertiary,
                    modifier = Modifier.size(16.dp),
                )
            }
            ComposerChip(onClick = onPickModel, enabled = !controller.launching) {
                Text(
                    routeLabel(controller),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (controller.routeTouched) MaterialTheme.colorScheme.primary else c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 200.dp),
                )
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(16.dp))
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (controller.supportsWorktrees) {
                ToggleChip(
                    label = "Worktree",
                    icon = { Icon(Icons.AutoMirrored.Rounded.CallSplit, null, Modifier.size(14.dp)) },
                    checked = controller.useWorktree,
                    onToggle = { controller.useWorktree = !controller.useWorktree },
                )
            }
            ToggleChip(
                label = "Goal",
                icon = { Icon(Icons.Rounded.Flag, null, Modifier.size(14.dp)) },
                checked = controller.goalEnabled,
                onToggle = { controller.goalEnabled = !controller.goalEnabled },
            )
        }

        AnimatedVisibility(controller.goalEnabled) {
            TextField(
                value = controller.goal,
                onValueChange = { controller.goal = it },
                placeholder = { Text("Objective — what does done look like?") },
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
            placeholder = { Text("What should the agent work on?") },
            minLines = 4,
            maxLines = 10,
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
                    .background(c.statusFailedBg)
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
                TextButton(onClick = onLaunch, enabled = !controller.launching) { Text("Retry") }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { pickImage.launch("image/*") }, enabled = !controller.launching) {
                Icon(Icons.Rounded.Image, contentDescription = "Attach image", tint = c.textSecondary)
            }
            IconButton(onClick = { pickFile.launch("*/*") }, enabled = !controller.launching) {
                Icon(Icons.Rounded.AttachFile, contentDescription = "Attach file", tint = c.textSecondary)
            }
            Spacer(Modifier.weight(1f))
            controller.currentStep?.let {
                Text(
                    it.label + "…",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textTertiary,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            Button(
                onClick = onLaunch,
                enabled = controller.canLaunch,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                if (controller.launching) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (controller.failure != null) "Retry" else "Start")
            }
        }
    }
}

private fun routeLabel(controller: NewThreadController): String {
    val sel = controller.selection
    if (controller.providersLoading && sel.model == null) return "Loading models…"
    val providerName = controller.providers.firstOrNull { it.provider == sel.provider }?.name ?: sel.provider
    val parts = listOfNotNull(
        sel.model?.let(::shortModelLabel) ?: providerName ?: "Profile default",
        sel.effort,
    )
    return parts.joinToString(" · ")
}

@Composable
private fun quietFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = ZloTheme.colors.surfaceElevated,
    unfocusedContainerColor = ZloTheme.colors.surfaceElevated,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
)

@Composable
private fun ComposerChip(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val c = ZloTheme.colors
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(c.surfaceElevated)
            .border(0.5.dp, c.hairline, RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 6.dp, end = 8.dp, top = 5.dp, bottom = 5.dp)
            .heightIn(min = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(2.dp))
        content()
    }
}

@Composable
private fun ToggleChip(
    label: String,
    icon: @Composable () -> Unit,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val c = ZloTheme.colors
    val primary = MaterialTheme.colorScheme.primary
    val fg = if (checked) primary else c.textSecondary
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (checked) primary.copy(alpha = 0.14f) else Color.Transparent)
            .border(0.5.dp, if (checked) primary.copy(alpha = 0.6f) else c.hairline, RoundedCornerShape(999.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides fg,
        ) {
            if (checked) Icon(Icons.Rounded.Check, null, Modifier.size(14.dp)) else icon()
        }
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg)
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
                        color = c.textTertiary,
                    )
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(3.dp)
                .size(20.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onRemove),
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
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = c.textTertiary) },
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
                        section.title.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textTertiary,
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
                            Text(p.displayName, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1)
                            p.shortFolder?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = c.textTertiary, maxLines = 1)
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
                        color = c.textTertiary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPickerSheet(
    controller: NewThreadController,
    onDismiss: () -> Unit,
) {
    val c = ZloTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember { mutableStateOf(controller.selection) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.surfaceCard) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Model", style = MaterialTheme.typography.titleLarge, color = c.textPrimary, modifier = Modifier.weight(1f))
                if (controller.routeTouched) {
                    TextButton(onClick = {
                        controller.resetRouteToDefault()
                        onDismiss()
                    }) { Text("Use profile default") }
                }
            }
            if (controller.providers.isEmpty()) {
                Text(
                    if (controller.providersLoading) "Loading providers…" else "No signed-in providers on this host. The profile default will be used.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textTertiary,
                    modifier = Modifier.padding(20.dp),
                )
            }
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
            ) {
                controller.providers.forEach { provider ->
                    item(key = "h:${provider.provider}") {
                        Row(
                            Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                provider.name.uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = c.textTertiary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (provider.worktrees) {
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.AutoMirrored.Rounded.CallSplit, contentDescription = "Supports worktrees", tint = c.textTertiary, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                    val models = provider.models.ifEmpty { listOf<String?>(null) }
                    items(models, key = { "m:${provider.provider}:${it ?: "default"}" }) { model ->
                        val selected = draft.provider == provider.provider && draft.model == model
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val efforts = provider.effortsForModel(model)
                                    draft = RouteSelection(
                                        provider = provider.provider,
                                        model = model,
                                        effort = draft.effort?.takeIf { it in efforts },
                                    )
                                }
                                .padding(horizontal = 20.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                model?.let(::shortModelLabel) ?: "${provider.name} default",
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary else c.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            val efforts = controller.providers.firstOrNull { it.provider == draft.provider }?.effortsForModel(draft.model).orEmpty()
            if (efforts.isNotEmpty()) {
                HorizontalDivider(color = c.hairline, thickness = 0.5.dp)
                Text(
                    "EFFORT",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textTertiary,
                    modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 6.dp),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterPill("Default", selected = draft.effort == null, onClick = { draft = draft.copy(effort = null) })
                    efforts.forEach { e ->
                        FilterPill(e, selected = draft.effort == e, onClick = { draft = draft.copy(effort = e) })
                    }
                }
            }
            Button(
                onClick = {
                    if (draft.provider != null) controller.selectRoute(draft)
                    onDismiss()
                },
                enabled = draft.provider != null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) { Text("Done") }
        }
    }
}
