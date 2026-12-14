package com.zlo.mobile.core.net

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStore
import com.zlo.mobile.core.model.DraftStore
import com.zlo.mobile.core.model.MonitorPreferencesStore
import com.zlo.mobile.core.model.PairingService
import com.zlo.mobile.core.model.ZloRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Factory creating the real network-backed [AppContainer]: OkHttp (cleartext allowlist +
 * same-origin redirects), SSE lanes, Keystore-encrypted tokens and DataStore persistence.
 */
object ZloNetContainerFactory {
    @Volatile private var instance: AppContainer? = null

    fun create(context: Context): AppContainer {
        instance?.let { return it }
        return synchronized(this) { instance ?: build(context.applicationContext).also { instance = it } }
    }

    private fun build(app: Context): AppContainer {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val prefs: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + SupervisorJob())) {
            app.preferencesDataStoreFile("zlo_mobile")
        }
        // One small read so the first frame already knows Connect vs Inbox (no route flicker).
        val initial: Preferences? = runCatching { runBlocking { prefs.data.first() } }.getOrNull()

        val tokens = SecureTokenStore(prefs, KeystoreTokenCipher())
        val connectionStore = DataStoreConnectionStore(prefs, tokens, initial)
        val baseClient = ZloHttp.baseClient(connectionStore::confirmedInsecureHosts)
        val api = ZloApiClient(baseClient)
        val sse = ZloSseClient(baseClient)
        val active = ActiveConnection(connectionStore, api)
        val pairing = RealPairingService(api, connectionStore, active)
        val repository = RealZloRepository(
            api = api,
            sse = sse,
            store = connectionStore,
            connection = active,
            inboxCache = LocalInboxCache(app.filesDir),
            scope = scope,
        )
        val drafts = LocalDraftStore(prefs, initial)
        val monitor = LocalMonitorPrefsStore(prefs, initial)

        observeForeground(repository)

        return object : AppContainer {
            override val connectionStore: ConnectionStore = connectionStore
            override val pairingService: PairingService = pairing
            override val repository: ZloRepository = repository
            override val draftStore: DraftStore = drafts
            override val monitorPreferencesStore: MonitorPreferencesStore = monitor
        }
    }

    /** Streams paused by `stopAllStreams()` on ON_STOP come back on the next ON_START. */
    private fun observeForeground(repository: RealZloRepository) {
        val register = {
            runCatching {
                ProcessLifecycleOwner.get().lifecycle.addObserver(
                    object : DefaultLifecycleObserver {
                        override fun onStart(owner: LifecycleOwner) = repository.resumeStreams()
                    },
                )
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) register() else Handler(Looper.getMainLooper()).post { register() }
    }
}
