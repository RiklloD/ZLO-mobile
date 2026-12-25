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
import com.zlo.mobile.feature.inbox.domain.InboxShelves
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.domain.ProfileCardModel
import com.zlo.mobile.feature.inbox.domain.ProfileDirectory
import com.zlo.mobile.feature.inbox.domain.ProfileSectionModel
import com.zlo.mobile.feature.inbox.domain.ProfileSegment
import com.zlo.mobile.feature.inbox.domain.SearchMerge
import com.zlo.mobile.feature.inbox.domain.SearchResultItem
import com.zlo.mobile.feature.inbox.domain.Shelf
import com.zlo.mobile.feature.inbox.mission.Ask
import com.zlo.mobile.feature.inbox.mission.HistoryLoader
import com.zlo.mobile.feature.inbox.mission.Home
import com.zlo.mobile.feature.inbox.mission.HomeRow
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.core.model.MissionLedgerRow
import java.time.LocalDate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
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

/** What every list of threads needs: actions that show at once, and the latest row by its id. */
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

    /**
     * Keeps the screen in step with the computer while it is started: a full refresh on
     * entry, when the inbox stream goes LIVE and when the connection comes back. While
     * this collects the stream, the repository re-reads the inbox on every `Changed`
     * hint (a settle on the Mac, a run ending), so only the agent requests are fetched
     * here. Cancelled, and the stream released, when the screen stops.
     */
    suspend fun runLiveSync() = coroutineScope {
        val full = Channel<Unit>(Channel.CONFLATED)
        full.trySend(Unit)
        launch {
            for (unused in full) {
                runCatching { refreshNow() }
                delay(400)
            }
        }
        launch {
            repository.observeInboxEvents().collect { event ->
                when (event) {
                    is InboxStreamEvent.Changed -> repository.refreshAgentRequests()
                    is InboxStreamEvent.StatusChanged -> if (event.status == StreamStatus.LIVE) full.trySend(Unit)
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
                .collect { full.trySend(Unit) }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
/** The four shelves. Its changes go through [mission], the one for the whole app, so that a row settled on one screen is gone from every other. */
class InboxHomeViewModel(container: AppContainer, private val mission: MissionViewModel) : ViewModel() {
    private val repository = container.repository

    private val _profileFilter = MutableStateFlow<String?>(null)
    val profileFilter: StateFlow<String?> = _profileFilter.asStateFlow()

    private val _shelf = MutableStateFlow(Shelf.INBOX)
    val shelf: StateFlow<Shelf> = _shelf.asStateFlow()

    private val _expanded = MutableStateFlow<Set<String>>(emptySet())
    val expanded: StateFlow<Set<String>> = _expanded.asStateFlow()

    /** Put in order off the main thread, and only when something it is made of changes. */
    val shelves: StateFlow<InboxShelves?> = combine(
        repository.inboxState,
        repository.pendingAgentRequests,
        _profileFilter,
        mission.actions.patches,
    ) { inbox, requests, filter, patches ->
        InboxOrganizer.organize(inbox, requests, filter, patches)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "Working for 14 min" goes on by itself. */
    private val minute = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000)
        }
    }

    val home: StateFlow<Home?> = combine(shelves, mission.ui, minute) { s, ui, _ ->
        s?.let { Home.arrange(it, ui.map, ui.fresh, System.currentTimeMillis()) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val cachedInboxLoaded: StateFlow<Boolean> = repository.cachedInboxLoaded

    // ---- settled: the phone has every row, the computer says what came of each

    private val ledger = HistoryLoader(repository)
    private val reading = Channel<Unit>(Channel.CONFLATED)
    private var wanted = 0

    val settled: StateFlow<List<Pair<LocalDate, List<Pair<InboxThreadNode, MissionLedgerRow?>>>>> =
        combine(shelves, ledger.state) { s, told -> Home.settled(s?.settled.orEmpty(), told.rows.associateBy { it.threadId }) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            for (unused in reading) {
                while (ledger.state.value.let { it.rows.size < wanted && it.cursor != null && it.error == null }) ledger.more(_profileFilter.value, "")
            }
        }
        // What will be opened next is read while the person is still looking at the list.
        viewModelScope.launch {
            home.filterNotNull().map { h ->
                (h.asks.mapNotNull { (it as? Ask.Decision)?.item?.let { a -> a.threadId to a.raisedAt } } + (h.news + h.working).map { it.threadId to it.row.lastActivityAt }).take(WARM)
            }.distinctUntilChanged().debounce(700).collectLatest { next ->
                next.forEach { (id, at) -> repository.warmTimeline(id, at) }
            }
        }
    }

    suspend fun readSettled() {
        val on = repository.missionState.value.takeIf { it.map != null }?.environmentId ?: return
        ledger.first(on, _profileFilter.value, "")
    }

    fun readSettledTo(count: Int) {
        if (count <= wanted) return
        wanted = count
        reading.trySend(Unit)
    }

    fun setProfileFilter(profileId: String?) {
        _profileFilter.value = profileId
        if (_shelf.value == Shelf.SETTLED) viewModelScope.launch { readSettled() }
    }

    fun setShelf(shelf: Shelf) {
        _shelf.value = shelf
    }

    fun toggleExpanded(threadId: String) {
        _expanded.update { if (threadId in it) it - threadId else it + threadId }
    }

    private companion object {
        const val WARM = 6
    }
}

class ProfilesViewModel(container: AppContainer, private val mission: MissionViewModel) : ViewModel() {
    private val repository = container.repository
    private val infos = MutableStateFlow<List<ProfileInfo>>(emptyList())
    val sections: StateFlow<List<ProfileSectionModel>?> = combine(
        repository.inboxState,
        infos,
        mission.actions.patches,
    ) { inbox, infoList, patches -> ProfileDirectory.build(inbox, infoList, patches) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { repository.listProfiles().onSuccess { infos.value = it.profiles } }
    }
}

data class ProfileDetailState(
    val profile: ProfileCardModel?,
    val rows: List<HomeRow>,
    val counts: Map<ProfileSegment, Int>,
)

class ProfileDetailViewModel(
    container: AppContainer,
    private val mission: MissionViewModel,
    val profileId: String,
) : ViewModel() {
    private val repository = container.repository
    private val infos = MutableStateFlow<List<ProfileInfo>>(emptyList())
    private val _segment = MutableStateFlow(ProfileSegment.ACTIVE)
    val segment: StateFlow<ProfileSegment> = _segment.asStateFlow()

    private val _expanded = MutableStateFlow<Set<String>>(emptySet())
    val expanded: StateFlow<Set<String>> = _expanded.asStateFlow()

    val state: StateFlow<ProfileDetailState?> = combine(
        repository.inboxState,
        infos,
        _segment,
        mission.actions.patches,
        mission.ui,
    ) { inbox, infoList, seg, patches, ui ->
        val card = ProfileDirectory.build(inbox, infoList, patches)
            .asSequence()
            .flatMap { it.profiles }
            .firstOrNull { it.profileId == profileId }
        val projects = Home.projects(ui.map)
        val now = System.currentTimeMillis()
        ProfileDetailState(
            profile = card,
            rows = InboxOrganizer.organizeProfile(inbox.rows, profileId, seg, patches).map {
                Home.row(it, projects[it.threadId], ui.map?.attention.orEmpty(), null, ui.map != null, now)
            },
            counts = InboxOrganizer.profileSegmentCounts(inbox.rows, profileId, patches),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSegment(segment: ProfileSegment) {
        _segment.value = segment
    }

    fun toggleExpanded(threadId: String) = _expanded.update { if (threadId in it) it - threadId else it + threadId }

    init {
        viewModelScope.launch { repository.listProfiles().onSuccess { infos.value = it.profiles } }
    }
}

data class SearchUiState(
    val results: List<SearchResultItem> = emptyList(),
    val localCount: Int = 0,
    val remoteLoading: Boolean = false,
    val remoteError: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(container: AppContainer, mission: MissionViewModel) : ViewModel() {
    private val repository = container.repository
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
        mission.actions.patches,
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
