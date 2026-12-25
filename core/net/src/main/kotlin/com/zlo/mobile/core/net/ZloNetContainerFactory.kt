package com.zlo.mobile.core.net

import android.content.Context
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStore
import com.zlo.mobile.core.model.DraftStore
import com.zlo.mobile.core.model.MonitorPreferencesStore
import com.zlo.mobile.core.model.PairingService
import com.zlo.mobile.core.model.ZloRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * Factory creating the real network-backed [AppContainer]: OkHttp (cleartext allowlist +
 * same-origin redirects), SSE lanes, Keystore-encrypted tokens and one small preferences file.
 */
object ZloNetContainerFactory {
    @Volatile private var instance: AppContainer? = null

    fun create(context: Context): AppContainer {
        instance?.let { return it }
        return synchronized(this) { instance ?: build(context.applicationContext).also { instance = it } }
    }

    private fun build(app: Context): AppContainer {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val prefs = PrefsFile(File(app.filesDir, "datastore/zlo_mobile.preferences_pb"))
        val connectionStore = SavedConnectionStore(prefs, SecureTokenStore(prefs, KeystoreTokenCipher()))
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
            threadCache = LocalThreadCache(app.cacheDir),
            scope = scope,
        )
        val drafts = LocalDraftStore(prefs)
        val monitor = LocalMonitorPrefsStore(prefs)

        return object : AppContainer {
            override val connectionStore: ConnectionStore = connectionStore
            override val pairingService: PairingService = pairing
            override val repository: ZloRepository = repository
            override val draftStore: DraftStore = drafts
            override val monitorPreferencesStore: MonitorPreferencesStore = monitor
        }
    }
}
