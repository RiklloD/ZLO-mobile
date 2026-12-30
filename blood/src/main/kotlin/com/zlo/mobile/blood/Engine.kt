package com.zlo.mobile.blood

import android.content.Context
import android.util.AtomicFile
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.net.ActiveConnection
import com.zlo.mobile.core.net.ApiTarget
import com.zlo.mobile.core.net.KeystoreTokenCipher
import com.zlo.mobile.core.net.LocalMonitorPrefsStore
import com.zlo.mobile.core.net.PrefsFile
import com.zlo.mobile.core.net.RawStreamEvent
import com.zlo.mobile.core.net.RealPairingService
import com.zlo.mobile.core.net.SavedConnectionStore
import com.zlo.mobile.core.net.SecureTokenStore
import com.zlo.mobile.core.net.SseCloseReason
import com.zlo.mobile.core.net.StreamLane
import com.zlo.mobile.core.net.ZloApiClient
import com.zlo.mobile.core.net.ZloHttp
import com.zlo.mobile.core.net.ZloSseClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** One hint that something changed: [kind] as `Phone.hinted` counts them. */
class Hint(val kind: Int, val data: String = "")

/**
 * What outlives a screen: the computers and their keys, the requests, and the one stream of hints that
 * the app and its background alerts share. Blood gets bytes and never a token.
 */
class Engine private constructor(app: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = PrefsFile(File(app.filesDir, "datastore/zlo_mobile.preferences_pb"))
    val store = SavedConnectionStore(prefs, SecureTokenStore(prefs, KeystoreTokenCipher()))
    val alerts = LocalMonitorPrefsStore(prefs)
    private val http = ZloHttp.baseClient(store::confirmedInsecureHosts)
    val api = ZloApiClient(http)
    val sse = ZloSseClient(http)
    val active = ActiveConnection(store, api)
    val pairing = RealPairingService(api, store, active)

    /** The jobs of the drawing side. Their threads sleep until there is one, and end when there is none for a while. */
    val workers = java.util.concurrent.ThreadPoolExecutor(6, 6, 20, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    private val writer = Executors.newSingleThreadExecutor()
    private val shelf = File(app.cacheDir, "kept")
    private val others = ConcurrentHashMap<String, ApiTarget>()

    val hints = MutableSharedFlow<Hint>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val lane = StreamLane("hints")
    private var listening: Job? = null
    private var front = false
    private var watch = false

    init {
        scope.launch { store.activeChanged.collect { active.invalidate(); listen(true) } }
    }

    /** The stream runs while the app is in front or the person asked for alerts. */
    @Synchronized fun wanted(front: Boolean = this.front, watch: Boolean = this.watch) {
        this.front = front
        this.watch = watch
        listen(false)
    }

    @Synchronized private fun listen(anew: Boolean) {
        val on = (front || watch) && store.activeEnvironment != null
        if (!on || anew) { listening?.cancel(); listening = null }
        if (!on || listening?.isActive == true) return
        listening = scope.launch {
            var mission = true
            while (true) {
                val at = active.call { it.target }.getOrNull()
                if (at != null) {
                    var unsupported = false
                    sse.rawHints(at, mission, lane).collect {
                        when (it) {
                            is RawStreamEvent.Status -> if (it.live) hints.tryEmit(Hint(2))
                            is RawStreamEvent.Frame -> if (!mission) hints.tryEmit(Hint(0)) else if ("\"revision\"" in it.data) hints.tryEmit(Hint(1, it.data))
                            is RawStreamEvent.Ended -> unsupported = it.reason == SseCloseReason.UNSUPPORTED
                        }
                    }
                    // A computer from before Mission Control has the inbox's stream alone.
                    if (unsupported && mission) { mission = false; continue }
                }
                delay(if (front) 3_000 else 30_000)
                if (at != null) hints.tryEmit(Hint(2))
            }
        }
    }

    fun ask(env: String, method: String, path: String, kind: String, body: ByteArray, have: String, timeout: Long, meta: ByteArray): ByteArray {
        if (env.startsWith(KEPT)) return kept(env.substring(KEPT.length), path, meta)
        val done = runBlocking {
            if (env == store.activeEnvironmentId.value) active.call { api.raw(it.target, method, path, kind, body, have, timeout) }
            else runCatching { api.raw(other(env), method, path, kind, body, have, timeout) }
        }
        val a = done.getOrElse { mend(); return fill(meta, 0, null, "", (it.message ?: "It can't be reached.").toByteArray()) }
        if (method == "GET" && a.status == 200) keep(env, path, a.tag, a.body)
        return fill(meta, a.status, a.retryAfter, a.tag, a.body)
    }

    private var mending: Job? = null

    /** A request that got no answer says the computer is away. The streams may live on and never tell otherwise, so it is asked again. */
    @Synchronized private fun mend() {
        if (mending?.isActive == true) return
        mending = scope.launch {
            var wait = 1_000L
            while (front && store.connectionStatus.value is ConnectionStatus.Error) {
                delay(wait)
                active.call { it.target }
                wait = minOf(wait * 2, 15_000L)
            }
        }
    }

    private fun fill(meta: ByteArray, status: Int, wait: Int?, tag: String, body: ByteArray): ByteArray {
        val t = tag.toByteArray().let { if (it.size > meta.size - 12) ByteArray(0) else it }
        ByteBuffer.wrap(meta).order(ByteOrder.LITTLE_ENDIAN).putInt(status).putInt(wait ?: -1).putInt(t.size).put(t)
        return body
    }

    /** Another of the person's computers, by the first saved address that answers as itself. */
    private suspend fun other(id: String): ApiTarget {
        others[id]?.let { return it }
        val env: SavedEnvironment = store.environments.value.firstOrNull { it.environmentId == id } ?: throw ZloError.NotFound("That computer isn't paired any more.")
        val token = store.getToken(id) ?: throw ZloError.Unauthorized("Pair ${env.label} again.")
        for (route in env.routes.sortedBy { it.kind.ordinal }) {
            val said = runCatching { api.fetchDescriptor(route.url, 4_000L) }.getOrNull() ?: continue
            if (said.environmentId == id) return ApiTarget(route.url, token).also { others[id] = it }
        }
        throw ZloError.Unreachable(env.label)
    }

    // What an answer was last time, for a page to show at once: the lists and the newest part of a conversation.
    private fun place(env: String, path: String): AtomicFile? {
        if (!path.endsWith("/inbox") && !path.endsWith("/mission/map") && !(path.contains("/timeline?") && !path.contains("cursor="))) return null
        val name = MessageDigest.getInstance("SHA-256").digest("$env\n$path".toByteArray()).joinToString("") { "%02x".format(it) }
        return AtomicFile(File(shelf, name))
    }

    private fun kept(env: String, path: String, meta: ByteArray): ByteArray {
        val all = place(env, path)?.let { f -> runCatching { f.readFully() }.getOrNull() }
        val cut = all?.indexOf('\n'.code.toByte()) ?: -1
        if (all == null || cut < 0) return fill(meta, 0, null, "", ByteArray(0))
        return fill(meta, 200, null, String(all, 0, cut), all.copyOfRange(cut + 1, all.size))
    }

    private fun keep(env: String, path: String, tag: String, body: ByteArray) {
        val f = place(env, path) ?: return
        writer.execute {
            runCatching {
                shelf.mkdirs()
                val out = f.startWrite()
                out.write("$tag\n".toByteArray())
                out.write(body)
                f.finishWrite(out)
                val all = shelf.listFiles().orEmpty()
                if (all.size > 80) all.sortedBy(File::lastModified).take(all.size - 60).forEach(File::delete)
            }
        }
    }

    /** Nothing of a computer that is forgotten stays on the phone. */
    suspend fun forget(env: String) {
        store.removeEnvironment(env)
        others.remove(env)
        writer.execute { shelf.listFiles()?.forEach(File::delete) }
    }

    companion object {
        private const val KEPT = "kept:"

        @Volatile var instance: Engine? = null
            private set

        fun of(context: Context): Engine = instance ?: synchronized(this) { instance ?: Engine(context.applicationContext).also { instance = it } }
    }
}
