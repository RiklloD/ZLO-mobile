package com.zlo.mobile.core.net

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.ConnectionStore
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ZloJson
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer
import java.util.concurrent.ConcurrentHashMap

/**
 * Saved environments + active id in DataStore Preferences; device tokens via [SecureTokenStore].
 *
 * [initial] is read once at construction (a few hundred bytes) so the first frame already
 * knows whether to show Connect or the Inbox.
 */
class DataStoreConnectionStore(
    private val dataStore: DataStore<Preferences>,
    private val tokens: SecureTokenStore,
    initial: Preferences?,
) : ConnectionStore {
    private val _environments = MutableStateFlow(initial?.let(::decodeEnvironments).orEmpty())
    override val environments: StateFlow<List<SavedEnvironment>> = _environments.asStateFlow()

    private val _activeEnvironmentId = MutableStateFlow(
        initial?.get(ACTIVE_KEY)?.takeIf { id -> _environments.value.any { it.environmentId == id } }
            ?: _environments.value.firstOrNull()?.environmentId,
    )
    override val activeEnvironmentId: StateFlow<String?> = _activeEnvironmentId.asStateFlow()

    private val _connectionStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Disconnected)
    override val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    /** Fires whenever the active environment (or its credentials/routes) changed and should be re-resolved. */
    private val _activeChanged = MutableSharedFlow<String?>(extraBufferCapacity = 8)
    val activeChanged: SharedFlow<String?> = _activeChanged.asSharedFlow()

    /** Hosts the person allowed over plain HTTP while pairing (before an environment exists). */
    private val pairingInsecureHosts = ConcurrentHashMap.newKeySet<String>()

    val activeEnvironment: SavedEnvironment?
        get() = _activeEnvironmentId.value?.let { id -> _environments.value.firstOrNull { it.environmentId == id } }

    fun setStatus(status: ConnectionStatus) {
        _connectionStatus.value = status
    }

    fun allowInsecureHostForPairing(host: String) {
        pairingInsecureHosts += host.lowercase().trim('[', ']')
    }

    /** Every host the person explicitly confirmed for cleartext HTTP. */
    fun confirmedInsecureHosts(): Set<String> {
        val fromEnvs = _environments.value
            .filter { it.allowInsecureLocal }
            .flatMap { env -> env.routes.map { TransportRules.hostOf(it.url).lowercase() } }
        return fromEnvs.toSet() + pairingInsecureHosts
    }

    override suspend fun saveEnvironment(env: SavedEnvironment, token: String) {
        tokens.put(env.environmentId, token)
        val previous = _environments.value.firstOrNull { it.environmentId == env.environmentId }
        val merged = if (previous != null && previous.allowInsecureLocal && !env.allowInsecureLocal) {
            env.copy(allowInsecureLocal = true)
        } else {
            env
        }
        val list = _environments.value.filterNot { it.environmentId == env.environmentId } + merged
        persist(list, env.environmentId)
        _activeChanged.tryEmit(env.environmentId)
    }

    override suspend fun setActiveEnvironment(environmentId: String) {
        if (_environments.value.none { it.environmentId == environmentId }) return
        val changed = _activeEnvironmentId.value != environmentId
        persist(_environments.value, environmentId)
        if (changed) _activeChanged.tryEmit(environmentId)
    }

    override suspend fun removeEnvironment(environmentId: String) {
        tokens.remove(environmentId)
        val remaining = _environments.value.filterNot { it.environmentId == environmentId }
        val wasActive = _activeEnvironmentId.value == environmentId
        val nextActive = if (wasActive) remaining.firstOrNull()?.environmentId else _activeEnvironmentId.value
        persist(remaining, nextActive)
        if (wasActive) {
            if (nextActive == null) _connectionStatus.value = ConnectionStatus.Disconnected
            _activeChanged.tryEmit(nextActive)
        }
    }

    override suspend fun getToken(environmentId: String): String? = tokens.get(environmentId)

    override suspend fun setAllowInsecureHost(environmentId: String, allow: Boolean) {
        val list = _environments.value.map {
            if (it.environmentId == environmentId) it.copy(allowInsecureLocal = allow) else it
        }
        persist(list, _activeEnvironmentId.value)
        if (environmentId == _activeEnvironmentId.value) _activeChanged.tryEmit(environmentId)
    }

    /** Updates non-credential metadata (server version, last-connected time) without re-keying the token. */
    suspend fun updateEnvironment(environmentId: String, transform: (SavedEnvironment) -> SavedEnvironment) {
        val list = _environments.value.map { if (it.environmentId == environmentId) transform(it) else it }
        if (list != _environments.value) persist(list, _activeEnvironmentId.value)
    }

    suspend fun reload() {
        val prefs = dataStore.data.first()
        _environments.value = decodeEnvironments(prefs)
        _activeEnvironmentId.value = prefs[ACTIVE_KEY] ?: _environments.value.firstOrNull()?.environmentId
    }

    private suspend fun persist(list: List<SavedEnvironment>, activeId: String?) {
        val encoded = ZloJson.instance.encodeToString(LIST_SERIALIZER, list)
        dataStore.edit { prefs ->
            prefs[ENVIRONMENTS_KEY] = encoded
            if (activeId != null) prefs[ACTIVE_KEY] = activeId else prefs.remove(ACTIVE_KEY)
        }
        _environments.value = list
        _activeEnvironmentId.value = activeId
    }

    companion object {
        private val ENVIRONMENTS_KEY = stringPreferencesKey("saved_environments_v1")
        private val ACTIVE_KEY = stringPreferencesKey("active_environment_id")
        private val LIST_SERIALIZER = ListSerializer(SavedEnvironment.serializer())

        fun decodeEnvironments(prefs: Preferences): List<SavedEnvironment> {
            val raw = prefs[ENVIRONMENTS_KEY] ?: return emptyList()
            return runCatching { ZloJson.instance.decodeFromString(LIST_SERIALIZER, raw) }.getOrDefault(emptyList())
        }
    }
}
