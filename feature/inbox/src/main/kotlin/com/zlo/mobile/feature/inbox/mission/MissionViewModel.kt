package com.zlo.mobile.feature.inbox.mission

import androidx.lifecycle.viewModelScope
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.MissionLedgerRow
import com.zlo.mobile.core.model.MissionMap
import com.zlo.mobile.core.model.MissionSnapshot
import com.zlo.mobile.core.model.MissionSupport
import com.zlo.mobile.core.model.ZloRepository
import com.zlo.mobile.feature.inbox.state.InboxBaseViewModel
import com.zlo.mobile.feature.inbox.state.ProfileIconLoader
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/** The garden as it is drawn: the computer's map without what the person just answered or put away. */
data class MissionUi(
    val environmentId: String? = null,
    val support: MissionSupport = MissionSupport.UNKNOWN,
    val map: MissionMap? = null,
    val fresh: Boolean = false,
    val error: String? = null,
) {
    companion object {
        fun of(s: MissionSnapshot, hidden: Set<String>): MissionUi {
            val map = s.map?.let { m ->
                if (hidden.isEmpty()) m else m.copy(
                    attention = m.attention.filterNot { it.sourceRef in hidden || it.rootThreadId in hidden },
                    profiles = m.profiles.map { p ->
                        p.copy(
                            projects = p.projects.filterNot { it.projectId in hidden },
                            parkedProjects = p.parkedProjects.filterNot { it.projectId in hidden },
                            dates = p.dates.filterNot { it.dateId in hidden },
                            holds = p.holds.filterNot { it.id in hidden },
                        )
                    },
                )
            }
            return MissionUi(s.environmentId, s.support, map, s.fresh, s.error)
        }
    }
}

/**
 * One for the whole app, so that an answer given on the Desk is gone from the Garden in the same
 * moment, and one live connection serves every screen.
 */
class MissionViewModel(container: AppContainer) : InboxBaseViewModel(container) {
    val mission = MissionActions(viewModelScope, repository)
    val icons = ProfileIconLoader(viewModelScope, repository)
    val nova = repository.novaDirective

    /** On the main thread: it is next to nothing to do, and a press shows in the same frame. */
    val ui: StateFlow<MissionUi> = combine(repository.missionState, mission.hidden, MissionUi::of)
        .stateIn(viewModelScope, SharingStarted.Eagerly, MissionUi.of(repository.missionState.value, emptySet()))

    init {
        viewModelScope.launch {
            repository.missionState.map { it.environmentId }.distinctUntilChanged().drop(1).collect { icons.clear() }
        }
        viewModelScope.launch {
            repository.missionState.map { s -> s.map?.profiles.orEmpty().map { it.profileId to it.iconRevision } }
                .distinctUntilChanged()
                .collect { all -> all.forEach { (id, revision) -> icons.request(id, revision) } }
        }
    }

    fun dismissNova(id: Long) = repository.clearNovaDirective(id)

    override suspend fun refreshNow() = coroutineScope {
        val map = async { repository.refreshMission() }
        super.refreshNow()
        if (map.await().isFailure) refreshFailed.value = true
    }
}

data class HistoryUi(
    val environmentId: String? = null,
    val rows: List<MissionLedgerRow> = emptyList(),
    val total: Long = 0L,
    val cursor: String? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

/** The settled work of the active computer, read a page at a time. */
class HistoryLoader(private val repository: ZloRepository) {
    private val _state = MutableStateFlow(HistoryUi())
    val state: StateFlow<HistoryUi> = _state.asStateFlow()

    /** Questions, numbered: an answer to an older one is dropped. */
    private val asked = AtomicLong(0)

    /** The first page for these words. What was read stays in view until it is here, unless it was another computer's. */
    suspend fun first(environmentId: String, profileId: String?, query: String) {
        val ticket = asked.incrementAndGet()
        _state.update { if (it.environmentId == environmentId) it.copy(loading = true, error = null) else HistoryUi(environmentId) }
        val page = repository.missionLedger(environmentId, profileId, query.trim().ifEmpty { null })
        if (asked.get() != ticket) return
        _state.value = page.fold(
            { HistoryUi(environmentId, it.rows, it.totalCount, it.nextCursor, loading = false) },
            { HistoryUi(environmentId, loading = false, error = it.message ?: "The history could not be read.") },
        )
    }

    suspend fun more(profileId: String?, query: String) {
        val was = _state.value
        val on = was.environmentId ?: return
        val cursor = was.cursor ?: return
        if (was.loading) return
        val ticket = asked.incrementAndGet()
        _state.value = was.copy(loading = true, error = null)
        val page = repository.missionLedger(on, profileId, query.trim().ifEmpty { null }, cursor)
        if (asked.get() != ticket) return
        _state.value = page.fold(
            { p ->
                val known = was.rows.mapTo(hashSetOf()) { it.threadId }
                was.copy(rows = was.rows + p.rows.filterNot { it.threadId in known }, cursor = p.nextCursor, loading = false, error = null)
            },
            { was.copy(loading = false, error = it.message ?: "Older work could not be read.") },
        )
    }
}

@OptIn(FlowPreview::class)
class HistoryViewModel(container: AppContainer, profileId: String?) : InboxBaseViewModel(container) {
    private val loader = HistoryLoader(repository)
    val state: StateFlow<HistoryUi> = loader.state

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val _profileId = MutableStateFlow(profileId)
    val profileId: StateFlow<String?> = _profileId.asStateFlow()

    private data class Asked(val environmentId: String?, val settled: Long, val latest: Long, val supported: Boolean)

    init {
        viewModelScope.launch {
            combine(
                // Read again when the computer changes, or what it has put away does.
                repository.missionState.map { s ->
                    val all = s.map?.profiles.orEmpty()
                    Asked(s.environmentId, all.sumOf { it.settledCount }, all.maxOfOrNull { it.lastSettledAt ?: 0L } ?: 0L,
                        s.support == MissionSupport.SUPPORTED)
                }.distinctUntilChanged(),
                _query.debounce { if (it.isEmpty()) 0L else 300L },
                _profileId,
            ) { asked, words, whose -> Triple(asked, words, whose) }.collectLatest { (asked, words, whose) ->
                val on = asked.environmentId
                if (on != null && asked.supported) loader.first(on, whose, words)
            }
        }
    }

    fun setQuery(words: String) {
        _query.value = words
    }

    fun setProfile(id: String?) {
        _profileId.value = id
    }

    fun older() {
        viewModelScope.launch { loader.more(_profileId.value, _query.value) }
    }

    fun again() {
        val on = repository.missionState.value.environmentId ?: return
        viewModelScope.launch { loader.first(on, _profileId.value, _query.value) }
    }
}
