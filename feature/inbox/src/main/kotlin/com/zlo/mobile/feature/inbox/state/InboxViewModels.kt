package com.zlo.mobile.feature.inbox.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.HistorySearchHit
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxStreamEvent
import com.zlo.mobile.core.model.ProfileInfo
import com.zlo.mobile.core.model.StreamStatus
import com.zlo.mobile.feature.inbox.domain.ArchiveFilter
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.InboxSections
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.domain.ProfileCardModel
import com.zlo.mobile.feature.inbox.domain.ProfileDirectory
import com.zlo.mobile.feature.inbox.domain.ProfileSectionModel
import com.zlo.mobile.feature.inbox.domain.ProfileSegment
import com.zlo.mobile.feature.inbox.domain.SearchMerge
import com.zlo.mobile.feature.inbox.domain.SearchResultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Shared by every inbox screen: optimistic actions + lookup of the latest row by id. */
abstract class InboxBaseViewModel(protected val container: AppContainer) : ViewModel() {
    protected val repository = container.repository
    val reasons = ReasonPreviewLoader(repository)
    protected val refreshFailed = MutableStateFlow(false)
    val refreshError = refreshFailed.asStateFlow()
    val actions = ThreadActionsController(viewModelScope, repository)

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    init {
        viewModelScope.launch {
            repository.inboxState.collect { actions.onSnapshot(it.rows) }
        }
    }

    fun rowById(threadId: String): InboxRow? =
        repository.inboxState.value.rows.firstOrNull { it.threadId == threadId }

    fun perform(row: InboxRow, action: ThreadAction) = actions.perform(row, action)

    fun undo(spec: UndoSpec) {
        val row = rowById(spec.threadId) ?: return
        actions.undo(spec, row)
    }

    /** Pull-to-refresh: inbox and agent requests in parallel. */
    fun refresh(showIndicator: Boolean = true) {
        viewModelScope.launch {
            if (showIndicator) _isRefreshing.value = true
            try {
                refreshNow()
            } finally {
                if (showIndicator) _isRefreshing.value = false
            }
        }
    }

    protected open suspend fun refreshNow() {
        coroutineScope {
            val inbox = async { repository.refreshInbox() }
            val requests = async { repository.refreshAgentRequests() }
            val failed = inbox.await().isFailure
            refreshFailed.value = requests.await().isFailure || failed
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class InboxHomeViewModel(container: AppContainer) : InboxBaseViewModel(container) {

    private val _profileFilter = MutableStateFlow<String?>(null)
    val profileFilter: StateFlow<String?> = _profileFilter.asStateFlow()

    private val _expanded = MutableStateFlow<Set<String>>(emptySet())
    val expanded: StateFlow<Set<String>> = _expanded.asStateFlow()

    /** Organized off the main thread; recomputed only when an input actually changes. */
    val sections: StateFlow<InboxSections?> = combine(
        repository.inboxState,
        repository.pendingAgentRequests,
        _profileFilter,
        actions.patches,
    ) { inbox, requests, filter, patches ->
        InboxOrganizer.organize(inbox, requests, filter, patches)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val cachedInboxLoaded: StateFlow<Boolean> = repository.cachedInboxLoaded

    fun setProfileFilter(profileId: String?) {
        _profileFilter.value = profileId
    }

    fun toggleExpanded(threadId: String) {
        _expanded.update { if (threadId in it) it - threadId else it + threadId }
    }

    /**
     * Keeps the inbox fresh while the screen is started: an initial refresh, then a
     * refetch on every `Changed` hint, on the inbox stream going LIVE, and when the
     * connection becomes Live again. Bursts are coalesced to one fetch per 400 ms.
     * Cancelled (and the stream released) when the screen stops.
     */
    suspend fun runLiveSync() = coroutineScope {
        val signal = Channel<Unit>(Channel.CONFLATED)
        signal.trySend(Unit)
        launch {
            for (unused in signal) {
                runCatching { refreshNow() }
                delay(400)
            }
        }
        launch {
            repository.observeInboxEvents().collect { event ->
                when (event) {
                    is InboxStreamEvent.Changed -> signal.trySend(Unit)
                    is InboxStreamEvent.StatusChanged -> if (event.status == StreamStatus.LIVE) signal.trySend(Unit)
                    else -> Unit
                }
            }
        }
        launch {
            container.connectionStore.connectionStatus
                .map { it is ConnectionStatus.Live }
                .distinctUntilChanged()
                .drop(1)
                .filter { it }
                .collect { signal.trySend(Unit) }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ProfilesViewModel(container: AppContainer) : InboxBaseViewModel(container) {
    private val infos = MutableStateFlow<List<ProfileInfo>>(emptyList())
    val icons = ProfileIconLoader(viewModelScope, repository)

    val sections: StateFlow<List<ProfileSectionModel>?> = combine(
        repository.inboxState,
        infos,
        actions.patches,
    ) { inbox, infoList, patches -> ProfileDirectory.build(inbox, infoList, patches) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        refresh(showIndicator = false)
    }

    fun requestIcons(list: List<ProfileSectionModel>) {
        list.forEach { s -> s.profiles.forEach { icons.request(it.profileId, it.iconRevision) } }
    }

    override suspend fun refreshNow() {
        coroutineScope {
            val inbox = async { repository.refreshInbox() }
            val profiles = async { repository.listProfiles() }
            val failed = inbox.await().isFailure
            refreshFailed.value = profiles.await().onSuccess { infos.value = it.profiles }.isFailure || failed
        }
    }
}

data class ProfileDetailState(
    val profile: ProfileCardModel?,
    val nodes: List<InboxThreadNode>,
    val counts: Map<ProfileSegment, Int>,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileDetailViewModel(
    container: AppContainer,
    val profileId: String,
) : InboxBaseViewModel(container) {
    private val infos = MutableStateFlow<List<ProfileInfo>>(emptyList())
    private val _segment = MutableStateFlow(ProfileSegment.ACTIVE)
    val segment: StateFlow<ProfileSegment> = _segment.asStateFlow()

    private val expansionOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val expanded = expansionOverrides.asStateFlow()

    val state: StateFlow<ProfileDetailState?> = combine(
        repository.inboxState,
        infos,
        _segment,
        actions.patches,
    ) { inbox, infoList, seg, patches ->
        val card = ProfileDirectory.build(inbox, infoList, patches)
            .asSequence()
            .flatMap { it.profiles }
            .firstOrNull { it.profileId == profileId }
        ProfileDetailState(
            profile = card,
            nodes = InboxOrganizer.organizeProfile(inbox.rows, profileId, seg, patches),
            counts = InboxOrganizer.profileSegmentCounts(inbox.rows, profileId, patches),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        refresh(showIndicator = false)
    }

    fun setSegment(segment: ProfileSegment) {
        _segment.value = segment
    }

    fun toggleExpanded(threadId: String) {
        val waiting = state.value?.nodes?.firstOrNull { it.threadId == threadId }?.needsInputChildCount ?: 0
        expansionOverrides.update { it + (threadId to !(it[threadId] ?: (waiting > 0))) }
    }

    override suspend fun refreshNow() {
        coroutineScope {
            val inbox = async { repository.refreshInbox() }
            val profiles = async { repository.listProfiles() }
            val failed = inbox.await().isFailure
            refreshFailed.value = profiles.await().onSuccess { infos.value = it.profiles }.isFailure || failed
        }
    }
}

data class SearchUiState(
    val results: List<SearchResultItem> = emptyList(),
    val localCount: Int = 0,
    val remoteLoading: Boolean = false,
    val remoteError: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(container: AppContainer) : InboxBaseViewModel(container) {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(ArchiveFilter.ALL)
    val filter: StateFlow<ArchiveFilter> = _filter.asStateFlow()

    private val _profileFilter = MutableStateFlow<String?>(null)
    val profileFilter: StateFlow<String?> = _profileFilter.asStateFlow()

    private val remoteHits = MutableStateFlow<Pair<String, List<HistorySearchHit>>>("" to emptyList())
    private val remoteLoading = MutableStateFlow(false)
    private val remoteError = MutableStateFlow<String?>(null)

    val profileNames: StateFlow<List<Pair<String, String>>> = repository.inboxState
        .map { inbox ->
            val names = InboxOrganizer.profileNameMap(inbox.profiles)
            val ids = LinkedHashSet<String>()
            inbox.profiles.sortedByDescending { it.lastUsedAt ?: 0L }.forEach { ids += it.profileId }
            inbox.rows.forEach { ids += it.profileId }
            ids.map { it to (names[it] ?: it) }
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private data class LocalInput(
        val query: String,
        val filter: ArchiveFilter,
        val profile: String?,
    )

    val state: StateFlow<SearchUiState> = combine(
        repository.inboxState,
        combine(_query, _filter, _profileFilter) { q, f, p -> LocalInput(q, f, p) },
        actions.patches,
        remoteHits,
        combine(remoteLoading, remoteError) { l, e -> l to e },
    ) { inbox, input, patches, remote, status ->
        val local = InboxOrganizer.searchLocal(inbox.rows, input.query, input.filter, input.profile, patches)
        val hits = if (remote.first == input.query.trim() && input.query.isNotBlank()) remote.second else emptyList()
        val rowsById = if (hits.isEmpty()) {
            emptyMap()
        } else {
            InboxOrganizer.applyPatches(inbox.rows, patches).associateBy { it.threadId }
        }
        SearchUiState(
            results = SearchMerge.merge(local, hits, rowsById, input.filter, input.profile),
            localCount = local.size,
            remoteLoading = status.first,
            remoteError = status.second,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    init {
        viewModelScope.launch {
            _query
                .map { it.trim() }
                .distinctUntilChanged()
                .debounce(350)
                .collectLatest { q ->
                    if (q.length < 2) {
                        remoteHits.value = q to emptyList()
                        remoteLoading.value = false
                        remoteError.value = null
                        return@collectLatest
                    }
                    remoteLoading.value = true
                    remoteError.value = null
                    repository.searchHistory(q)
                        .onSuccess { remoteHits.value = q to it }
                        .onFailure { remoteError.value = it.message ?: "Full-text search unavailable" }
                    remoteLoading.value = false
                }
        }
    }

    fun setQuery(q: String) {
        _query.value = q
    }

    fun setFilter(f: ArchiveFilter) {
        _filter.value = f
    }

    fun setProfileFilter(p: String?) {
        _profileFilter.value = p
    }
}
