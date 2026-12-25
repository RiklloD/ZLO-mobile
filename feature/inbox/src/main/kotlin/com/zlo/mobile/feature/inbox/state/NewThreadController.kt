package com.zlo.mobile.feature.inbox.state

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.AttachmentLimits
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.MissionSupport
import com.zlo.mobile.core.model.NewThreadDraft
import com.zlo.mobile.core.model.ProductInboundAttachment
import com.zlo.mobile.core.model.ProfileInfo
import com.zlo.mobile.core.model.ProviderInfo
import com.zlo.mobile.feature.inbox.domain.ModelCatalog
import com.zlo.mobile.feature.inbox.domain.NewThreadSaga
import com.zlo.mobile.feature.inbox.domain.NewThreadSagaResult
import com.zlo.mobile.feature.inbox.domain.ProfileDirectory
import com.zlo.mobile.feature.inbox.domain.ProfileSectionModel
import com.zlo.mobile.feature.inbox.domain.RouteSelection
import com.zlo.mobile.feature.inbox.domain.SagaStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class PendingAttachment(
    val id: String,
    val uri: Uri,
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val payload: ProductInboundAttachment,
) {
    val isImage: Boolean get() = mime.startsWith("image/")
}

/**
 * State for one opening of the New Thread sheet. Restores any pending draft,
 * autosaves while typing, and drives [NewThreadSaga] so Retry reuses the same
 * `clientActionId` and created thread.
 */
@OptIn(FlowPreview::class)
class NewThreadController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    initialProfileId: String?,
    /** Words to begin with, from a suggestion. A draft that waits is kept above them. */
    initialPrompt: String? = null,
) {
    private val repository = container.repository
    private val drafts = container.draftStore
    private val saga = NewThreadSaga(repository, drafts)

    var profileId by mutableStateOf("default")
        private set
    var prompt by mutableStateOf("")
    var selection by mutableStateOf(RouteSelection())
        private set
    /** True once the user picks a model by hand; until then profile defaults follow the profile. */
    var routeTouched by mutableStateOf(false)
        private set
    var useWorktree by mutableStateOf(false)
    var goalEnabled by mutableStateOf(false)
    var goal by mutableStateOf("")
    val attachments = mutableStateListOf<PendingAttachment>()

    var providers by mutableStateOf<List<ProviderInfo>>(emptyList())
        private set
    var providersLoading by mutableStateOf(true)
        private set
    var profileInfos by mutableStateOf<List<ProfileInfo>>(emptyList())
        private set
    var limits by mutableStateOf(AttachmentLimits())
        private set

    var launching by mutableStateOf(false)
        private set
    var currentStep by mutableStateOf<SagaStep?>(null)
        private set
    var failure by mutableStateOf<NewThreadSagaResult.Failed?>(null)
        private set
    var attachmentError by mutableStateOf<String?>(null)
    var restoredDraft by mutableStateOf(false)
        private set

    /** Set once a thread exists for this draft; the profile is locked from then on. */
    var createdThreadId by mutableStateOf<String?>(null)
        private set
    private var clientActionId: String = newActionId()
    private var finished = false

    init {
        val inbox = repository.inboxState.value
        val pending = drafts.pendingDraft.value
        if (pending != null && (pending.prompt.isNotBlank() || pending.goalObjective.isNotBlank() || pending.createdThreadId != null)) {
            restoredDraft = true
            createdThreadId = pending.createdThreadId
            clientActionId = pending.clientActionId.ifBlank { newActionId() }
            profileId = if (pending.createdThreadId != null) pending.profileId else initialProfileId ?: pending.profileId
            prompt = pending.prompt
            useWorktree = pending.useWorktree
            goal = pending.goalObjective
            goalEnabled = pending.goalObjective.isNotBlank()
            if (pending.provider != null || pending.model != null || pending.effort != null) {
                selection = RouteSelection(pending.provider, pending.model, pending.effort)
                routeTouched = true
            }
        } else {
            profileId = initialProfileId ?: inbox.lastUsedProfileId ?: "default"
        }
        if (!initialPrompt.isNullOrBlank() && createdThreadId == null && initialPrompt !in prompt) {
            prompt = if (prompt.isBlank()) initialPrompt else "${prompt.trimEnd()}\n\n$initialPrompt"
        }
    }

    private var started = false

    /** Starts catalog loading and draft autosave; call once from a LaunchedEffect. */
    fun start() {
        if (started) return
        started = true
        loadCatalogs()
        autosave()
    }

    /** Section-grouped profiles for the picker. Builds over every row, so call off the main thread. */
    fun buildProfileSections(): List<ProfileSectionModel> =
        ProfileDirectory.build(repository.inboxState.value, profileInfos)

    fun profileName(id: String = profileId): String =
        profileInfos.firstOrNull { it.profileId == id }?.displayName
            ?: repository.inboxState.value.profiles.firstOrNull { it.profileId == id }?.displayName
            ?: id

    /** Nova decides whose it is and what to do about it. Only where the computer has her. */
    val hasNova: Boolean = repository.missionState.value.support == MissionSupport.SUPPORTED
    var toNova by mutableStateOf(false)
        private set
    var novaError by mutableStateOf<String?>(null)
        private set

    fun chooseNova() {
        if (!profileLocked) toNova = true
    }

    /** The profiles used last, and always the chosen one. */
    fun recentProfiles(most: Int = 5): List<String> {
        val recent = repository.inboxState.value.profiles.sortedByDescending { it.lastUsedAt ?: 0L }.map { it.profileId }
        return if (profileId in recent.take(most)) recent.take(most) else listOf(profileId) + recent.filter { it != profileId }.take(most - 1)
    }

    val profileLocked: Boolean get() = createdThreadId != null

    val supportsWorktrees: Boolean
        get() = ModelCatalog.supportsWorktrees(providers, selection.provider)

    val canLaunch: Boolean
        get() = !launching && (prompt.isNotBlank() || attachments.isNotEmpty() || createdThreadId != null)

    fun selectProfile(id: String) {
        if (profileLocked) return
        toNova = false
        profileId = id
        if (!routeTouched) applyProfileDefaults()
    }

    fun selectRoute(next: RouteSelection) {
        selection = next
        routeTouched = true
        if (!supportsWorktrees) useWorktree = false
    }

    fun resetRouteToDefault() {
        routeTouched = false
        applyProfileDefaults()
    }

    fun removeAttachment(id: String) {
        attachments.removeAll { it.id == id }
    }

    fun discardDraft() {
        scope.launch { drafts.clearDraft() }
        restoredDraft = false
        createdThreadId = null
        clientActionId = newActionId()
        failure = null
        prompt = ""
        goal = ""
        goalEnabled = false
        useWorktree = false
        attachments.clear()
        resetRouteToDefault()
    }

    fun addAttachment(resolver: ContentResolver, uri: Uri) {
        attachmentError = null
        if (attachments.size >= limits.maxCount) {
            attachmentError = "Up to ${limits.maxCount} attachments per message"
            return
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) { readAttachment(resolver, uri) }
            result
                .onSuccess { att ->
                    val total = attachments.sumOf { it.sizeBytes } + att.sizeBytes
                    if (total > limits.maxTotalBytes) {
                        attachmentError = "Attachments are limited to ${formatBytes(limits.maxTotalBytes)} in total"
                    } else {
                        attachments += att
                    }
                }
                .onFailure { attachmentError = it.message ?: "Couldn't read that file" }
        }
    }

    private fun readAttachment(resolver: ContentResolver, uri: Uri): Result<PendingAttachment> = runCatching {
        var name = uri.lastPathSegment ?: "attachment"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        val max = limits.maxFileBytes
        if (size > max) error("$name is ${formatBytes(size)}; the limit is ${formatBytes(max)}")
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                total += n
                if (total > max) error("$name is larger than ${formatBytes(max)}")
                buf.write(chunk, 0, n)
            }
            buf.toByteArray()
        } ?: error("Couldn't open $name")
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        PendingAttachment(
            id = UUID.randomUUID().toString(),
            uri = uri,
            name = name,
            mime = mime,
            sizeBytes = bytes.size.toLong(),
            payload = ProductInboundAttachment(
                mimeType = mime,
                filename = name,
                dataBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
            ),
        )
    }

    fun launch(onCreated: (String) -> Unit) {
        if (!canLaunch) return
        launching = true
        failure = null
        novaError = null
        if (toNova) return tellNova(onCreated)
        scope.launch {
            val result = try {
                saga.run(currentDraft(), attachments.map { it.payload }) { currentStep = it }
            } finally {
                launching = false
                currentStep = null
            }
            when (result) {
                is NewThreadSagaResult.Success -> {
                    finished = true
                    onCreated(result.threadId)
                }
                is NewThreadSagaResult.Failed -> {
                    failure = result
                    createdThreadId = result.draft.createdThreadId
                    clientActionId = result.draft.clientActionId
                }
            }
        }
    }

    private fun tellNova(onOpened: (String) -> Unit) {
        scope.launch {
            val on = repository.missionState.value.environmentId
            val thread = if (on == null) null else repository.novaThread(on, GardenPlace())
            val sent = thread?.mapCatching { t ->
                repository.sendMessage(t.threadId, prompt.trim(), attachments.map { it.payload }, clientActionId).getOrThrow()
                t.threadId
            }
            launching = false
            sent?.onSuccess {
                finished = true
                drafts.clearDraft()
                onOpened(it)
            }
            if (sent?.isSuccess != true) novaError = sent?.exceptionOrNull()?.message ?: "Nova could not be reached."
        }
    }

    /** Persist a meaningful draft or clear an empty one, then close. */
    fun dismiss(onDismissed: () -> Unit) {
        if (launching) return
        scope.launch {
            val draft = currentDraft()
            if (isMeaningful(draft)) drafts.saveDraft(draft) else drafts.clearDraft()
            onDismissed()
        }
    }

    private fun currentDraft(): NewThreadDraft {
        val info = profileInfos.firstOrNull { it.profileId == profileId }
        val override = routeTouched && ModelCatalog.isOverride(selection, info?.defaultProvider, info?.defaultModel)
        return NewThreadDraft(
            profileId = profileId,
            prompt = prompt,
            provider = if (override) selection.provider else null,
            model = if (override) selection.model else null,
            effort = if (override) selection.effort else null,
            useWorktree = useWorktree && (supportsWorktrees || providers.isEmpty()),
            goalObjective = if (goalEnabled) goal.trim() else "",
            clientActionId = clientActionId,
            createdThreadId = createdThreadId,
        )
    }

    private fun isMeaningful(d: NewThreadDraft) =
        d.prompt.isNotBlank() || d.goalObjective.isNotBlank() || d.createdThreadId != null

    private fun autosave() {
        scope.launch {
            snapshotFlow { currentDraft() }
                .distinctUntilChanged()
                .debounce(600)
                .collect { d ->
                    if (launching || finished) return@collect
                    if (isMeaningful(d)) drafts.saveDraft(d) else if (drafts.pendingDraft.value != null) drafts.clearDraft()
                }
        }
    }

    private fun loadCatalogs() {
        scope.launch {
            val p = async { repository.listProviders() }
            val pr = async { repository.listProfiles() }
            val session = async { repository.fetchSession() }
            pr.await().onSuccess { profileInfos = it.profiles }
            p.await().onSuccess { providers = ModelCatalog.visibleProviders(it) }
            providersLoading = false
            session.await().onSuccess { limits = it.attachments }
            if (!routeTouched) applyProfileDefaults()
        }
    }

    private fun applyProfileDefaults() {
        val info = profileInfos.firstOrNull { it.profileId == profileId }
        selection = ModelCatalog.defaultSelection(providers, info?.defaultProvider, info?.defaultModel)
    }

    private fun newActionId() = "mobile-${UUID.randomUUID()}"

    companion object {
        fun formatBytes(bytes: Long): String = when {
            bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> "${bytes / 1024L} KB"
            else -> "$bytes B"
        }
    }
}
