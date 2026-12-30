package com.zlo.mobile.blood

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.AtomicFile
import android.util.Base64
import android.view.HapticFeedbackConstants
import com.zlo.mobile.BuildConfig
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.PairClient
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.net.RawStreamEvent
import com.zlo.mobile.core.net.StreamLane
import com.zlo.mobile.core.net.TransportRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.bloodlang.ui.BloodView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TimeZone
import java.util.UUID

/**
 * One open window's side of the bridge: it carries out the orders of `phone/model.blood` and tells the
 * view what happened. The numbers here are those of that file.
 */
class Screen(private val activity: Activity, private val engine: Engine, private val view: BloodView, private val post: (Int, ByteArray) -> Boolean) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Handler(Looper.getMainLooper())
    private val words = AtomicFile(File(activity.filesDir, "blood.json"))
    private val lane = StreamLane("conversation")
    private var thread: String? = null
    private var following: Job? = null
    private var shown = false
    private var every = 0L
    private var scanner: Scanner? = null

    fun begin(light: Boolean, link: String?) {
        scope.launch {
            val kept = runCatching { String(words.readFully()) }.getOrDefault("{}").replace('\n', ' ')
            val zone = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
            val start = "${UUID.randomUUID().toString().substring(0, 24)}\n$zone\n$kept".toByteArray()
            // The view takes events once its thread runs.
            while (!send(START, 0, if (light) 1 else 0, start)) delay(2)
            launch { combine(engine.store.environments, engine.store.activeEnvironmentId, engine.alerts.preferences) { _, _, _ -> }.collect { tell() } }
            launch { combine(engine.store.connectionStatus, engine.store.activeEnvironmentId) { s, _ -> s }.collect(::stands) }
            link?.let(::linked)
            engine.hints.collect { if (shown) send(HINT, 0, it.kind, it.data.toByteArray()) }
        }
    }

    fun light(on: Boolean) { send(LIGHT, 0, if (on) 1 else 0, NOTHING) }

    fun linked(link: String) {
        val uri = Uri.parse(link)
        if (uri.scheme == "zlo" && uri.host == "thread") uri.lastPathSegment?.let { send(OPENED, 0, 0, it.toByteArray()) }
        else send(LINKED, 0, 0, link.toByteArray())
    }

    /** In front: the streams run, and what was missed is read again. */
    fun show() {
        shown = true
        main.removeCallbacks(rest)
        engine.wanted(front = true)
        scope.launch { if (engine.active.call { it.target }.isSuccess) send(HINT, 0, 2, NOTHING) }
        synchronized(this) { if (following?.isActive != true) thread?.let(::follow) }
        beat(every)
        tell()
        scanner?.start()
    }

    /** A turn of the phone is not leaving, so the streams wait a moment before they end. */
    fun hide() {
        shown = false
        tilt.stop()
        main.removeCallbacks(beating)
        main.postDelayed(rest, 700)
        scanner?.stop()
    }

    private val rest = Runnable {
        engine.wanted(front = false)
        synchronized(this) { following?.cancel(); following = null }
        thread?.let { frame(it, 2, "") }
    }

    fun end() {
        main.removeCallbacksAndMessages(null)
        tilt.stop()
        scanner?.close()
        engine.wanted(front = false)
        scope.cancel()
    }

    fun call(op: Int, id: Long, a: String, b: String) {
        when (op) {
            JOB -> engine.workers.execute { val done = Bridge.work(id); if (done != 0L) send(DONE, done, 0, NOTHING) }
            FOLLOW -> synchronized(this) { following?.cancel(); following = null; thread = a.ifEmpty { null }; if (shown) thread?.let(::follow) }
            PAIR -> scope.launch { pair(a, b, id == 1L) }
            COPY -> main.post { activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ZLO", a)) }
            BROWSE -> main.post { browse(a) }
            WAKE -> main.postDelayed({ send(AWAKE, 0, 0, a.toByteArray()) }, id)
            BEAT -> main.post { every = id; beat(id) }
            KEEP -> scope.launch { synchronized(words) { runCatching { val out = words.startWrite(); out.write(a.toByteArray()); words.finishWrite(out) } } }
            HOSTS -> scope.launch { host(a, b) }
            PICK -> main.post { pick(a, id == 1L) }
            SCAN -> main.post(::scan)
            BUZZ -> main.post { view.performHapticFeedback(feel(a)) }
            RATE -> main.post { view.setBoostAnimations(id == 1L) }
            TILT -> main.post { if (id == 1L && shown) tilt.start() else tilt.stop() }
            AGAIN -> scope.launch { engine.active.invalidate(); engine.active.call { it.target }; stands(engine.store.connectionStatus.value) }
            LEAVE -> main.post { activity.finish() }
        }
    }

    /** What a hand feels: a tick at a threshold, something heavier when a thing is done. */
    private fun feel(what: String): Int = when {
        what == "tick" -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
        what == "done" && Build.VERSION.SDK_INT >= 30 -> HapticFeedbackConstants.GESTURE_END
        Build.VERSION.SDK_INT >= 30 -> HapticFeedbackConstants.CONFIRM
        else -> HapticFeedbackConstants.LONG_PRESS
    }

    private val tilt = Tilt(activity) { x, y -> send(TILTED, (x.toLong() and 0xFFFFFFFFL) or (y.toLong() shl 32), 0, NOTHING) }

    private val beating = object : Runnable {
        override fun run() { send(BEATS, 0, 0, NOTHING); if (shown && every > 0) main.postDelayed(this, every) }
    }

    private fun beat(ms: Long) {
        main.removeCallbacks(beating)
        if (shown && ms > 0) main.postDelayed(beating, ms)
    }

    private fun follow(id: String) {
        following = scope.launch {
            while (true) {
                val at = engine.active.call { it.target }.getOrNull()
                var over = false
                if (at != null) engine.sse.rawThreadEvents(at, id, lane).collect {
                    when (it) {
                        is RawStreamEvent.Status -> frame(id, if (it.live) 1 else 2, "")
                        is RawStreamEvent.Frame -> frame(id, 0, it.data)
                        is RawStreamEvent.Ended -> { frame(id, 3, ""); over = true }
                    }
                }
                delay(if (over) 10_000 else 3_000)
            }
        }
    }

    private fun stands(s: ConnectionStatus) {
        val env = engine.store.activeEnvironment
        val (status, why) = if (env == null) 0 to "" else when (s) {
            is ConnectionStatus.Live -> 2 to ""
            is ConnectionStatus.Error -> 3 to s.message
            is ConnectionStatus.AuthError -> 3 to s.message
            else -> 1 to ""
        }
        // A status of the computer before this one says nothing of it.
        val of = (s as? ConnectionStatus.Live)?.environment?.environmentId
        send(LINK, 0, if (of != null && of != env?.environmentId) 1 else status, "${env?.environmentId.orEmpty()}\n${env?.label.orEmpty().replace('\n', ' ')}\n${why.replace('\n', ' ')}".toByteArray())
    }

    private fun tell() {
        val on = engine.store.activeEnvironmentId.value
        val p = engine.alerts.preferences.value
        val hosts = JSONArray()
        for (e in engine.store.environments.value) hosts.put(
            JSONObject().put("id", e.environmentId).put("label", e.label).put("active", e.environmentId == on).put("version", e.serverVersion)
                .put("route", e.routes.minByOrNull { it.kind.ordinal }?.let { TransportRules.hostOf(it.url) }.orEmpty()),
        )
        val may = activity.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val all = JSONObject().put("hosts", hosts).put("alerts", p.backgroundMonitorEnabled).put("needs", p.notifyNeedsInput).put("done", p.notifyDone).put("blocked", p.backgroundMonitorEnabled && !may)
        send(KNOWN, 0, 0, all.toString().toByteArray())
    }

    private suspend fun host(what: String, arg: String) {
        val yes = arg == "1"
        when (what) {
            "use" -> engine.store.setActiveEnvironment(arg)
            "forget" -> engine.forget(arg)
            "alert needs" -> engine.alerts.update { it.copy(notifyNeedsInput = yes) }
            "alert done" -> engine.alerts.update { it.copy(notifyDone = yes, notifyFailed = yes) }
            "alert on" -> {
                engine.alerts.update { it.copy(backgroundMonitorEnabled = yes) }
                main.post {
                    if (yes && Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), MAY_TELL)
                    Monitor.sync(activity, yes)
                }
            }
            "settings" -> main.post { runCatching { activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)) } }
        }
    }

    // --- pairing ---

    private suspend fun pair(typed: String, typedCode: String, insecure: Boolean) {
        val target = when (val p = PairingLinkParser.parse(typed, PairingLinkParser.extractTailnetSuffix(engine.store.environments.value.flatMap { e -> e.routes.map { it.url } }))) {
            is PairingInput.Target -> p
            is PairingInput.BareCode -> return paired(1, "That's a pairing code. Enter the computer's Tailscale address too.")
            is PairingInput.Invalid -> return paired(1, p.reason)
        }
        if (insecure) engine.pairing.allowInsecureHostForPairing(TransportRules.hostOf(target.origin))
        val code = target.code ?: typedCode.takeIf(String::isNotBlank)?.let { PairingLinkParser.formatCodeInput(it).takeIf(PairingLinkParser::isCompleteCode) ?: return paired(1, "A pairing code has 12 letters and digits, like 7KQ2-M9XD-4TRA.") }
        val me = PairClient(label = Build.MODEL, appVersion = BuildConfig.VERSION_NAME)
        val token = target.legacyToken
        runCatching {
            val at = engine.pairing.discoverHost(target.origin, target.hasExplicitPort).getOrThrow().origin
            val (env, key) = when {
                code != null -> engine.pairing.pairWithCode(at, code, me)
                token != null -> engine.pairing.pairWithLegacyToken(at, token)
                else -> engine.pairing.pairByTailnet(at, me)
            }.getOrThrow()
            engine.store.saveEnvironment(env, key)
        }.onSuccess {
            engine.active.invalidate()
            engine.wanted()
            paired(0, "")
            engine.active.call { it.target }
        }.onFailure { e -> if (e is ZloError.CleartextBlocked) paired(2, e.host) else paired(1, why(e, TransportRules.hostOf(target.origin), code != null)) }
    }

    private fun paired(status: Int, words: String) { send(PAIRED, 0, status, words.toByteArray()) }

    private fun why(e: Throwable, host: String, code: Boolean): String = when {
        e is ZloError.Refused && e.code == "invalid_code" -> "That code didn't work. Get a fresh one in ZLO → Settings → Computers."
        e is ZloError.Refused && e.code == "not_owner" -> "Sign in to Tailscale as the computer's owner, or use a pairing code."
        !code && (e is ZloError.Refused || e is ZloError.Unauthorized) -> "This computer asks for a pairing code. Get one in ZLO → Settings → Computers."
        e is ZloError.ProtocolMismatch -> if (e.found > e.expected) "Update ZLO Mobile, then try again." else "Update ZLO on the computer, then try again."
        e is ZloError.RateLimited -> "Too many tries. Wait a minute, then try again."
        e is ZloError.Unreachable || e is ZloError.UnsupportedFeature || e is ZloError.NotFound || e is ZloError.Decode ->
            "Can't reach $host. Check that it's awake with ZLO open, and that Tailscale access is on in ZLO → Settings → Computers."
        else -> e.message ?: "Something went wrong."
    }

    private fun scan() {
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), MAY_SEE)
        if (scanner != null) return
        scanner = Scanner(activity, { scanner = null }) { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); linked(it) }.also { it.start() }
    }

    fun allowed(request: Int, yes: Boolean) {
        if (request == MAY_SEE) { if (yes) scan() else paired(1, "Camera access is off. Allow it in Settings, or enter the address instead.") }
        if (request == MAY_TELL) tell()
    }

    // --- files, pictures, links ---

    /** The message the files are for, while the picker is open. */
    private var choosing = ""

    private fun pick(to: String, photos: Boolean) {
        choosing = to
        val any = Intent(if (photos) Intent.ACTION_GET_CONTENT else Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(if (photos) "image/*" else "*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        // Android's own photo picker needs no permission; phones before 13 choose from their gallery.
        val own = if (photos && Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*").putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 10) else null
        for (i in listOfNotNull(own, any)) if (runCatching { @Suppress("DEPRECATION") activity.startActivityForResult(i, CHOSEN) }.isSuccess) return
    }

    fun chosen(request: Int, data: Intent?) {
        if (request != CHOSEN || data == null || choosing.isEmpty()) return
        val to = choosing
        val all = (data.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } } ?: listOfNotNull(data.data)).take(30)
        send(PICKED, 0, 2, "$to\n${all.size}".toByteArray())
        scope.launch(Dispatchers.IO) {
            for (uri in all) {
                var name = "A file"
                var mime = ""
                try {
                    activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = (it.getString(0) ?: name).replace('\n', ' ') }
                    mime = activity.contentResolver.getType(uri) ?: "application/octet-stream"
                    val photo = if (mime.startsWith("image/")) Photo.of(activity.contentResolver, uri, name, mime) else null
                    val bytes = photo?.bytes ?: read(uri)
                    // More than any computer takes is not sent on; Blood says that it is too large.
                    val body = if (bytes.size > MOST) "" else Base64.encodeToString(bytes, Base64.NO_WRAP)
                    val tile = photo?.tile?.let { Base64.encodeToString(it, Base64.NO_WRAP) }.orEmpty()
                    send(PICKED, 0, 0, "$to\n${photo?.name ?: name}\n${photo?.mime ?: mime}\n${bytes.size}\n$body\n$tile".toByteArray())
                } catch (e: Exception) {
                    send(PICKED, 0, 1, "$to\n${if (mime.startsWith("image/")) "One photo" else name}".toByteArray())
                } catch (e: OutOfMemoryError) {
                    send(PICKED, 0, 1, "$to\n${if (mime.startsWith("image/")) "One photo" else name}".toByteArray())
                }
            }
        }
    }

    private fun read(uri: Uri): ByteArray = (activity.contentResolver.openInputStream(uri) ?: throw java.io.IOException("nothing to read")).use { s ->
        val out = java.io.ByteArrayOutputStream()
        val part = ByteArray(65_536)
        while (out.size() <= MOST) { val n = s.read(part); if (n < 0) break; out.write(part, 0, n) }
        out.toByteArray()
    }

    private fun browse(link: String) {
        val uri = Uri.parse(link)
        if (uri.scheme?.lowercase() !in setOf("http", "https", "mailto")) return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }

    private fun frame(id: String, status: Int, data: String) { send(FRAME, 0, status, "$id\n$data".toByteArray()) }

    private fun send(kind: Int, id: Long, status: Int, body: ByteArray): Boolean = post(
        kind,
        ByteBuffer.allocate(24 + body.size).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(id).putInt(status).putInt(0).putLong(System.currentTimeMillis()).put(body).array(),
    )

    companion object {
        private val NOTHING = ByteArray(0)
        private const val MOST = 32 * 1024 * 1024
        private const val CHOSEN = 71
        private const val MAY_SEE = 72
        private const val MAY_TELL = 73
        private const val JOB = 1; private const val FOLLOW = 2; private const val PAIR = 3; private const val COPY = 4
        private const val BROWSE = 5; private const val WAKE = 6; private const val BEAT = 7; private const val KEEP = 8
        private const val HOSTS = 9; private const val PICK = 10; private const val SCAN = 11; private const val BUZZ = 12
        private const val AGAIN = 14; private const val LEAVE = 16; private const val RATE = 17; private const val TILT = 18
        private const val START = 1; private const val DONE = 2; private const val FRAME = 3; private const val HINT = 4
        private const val LINK = 5; private const val PAIRED = 6; private const val LINKED = 7; private const val AWAKE = 8
        private const val BEATS = 9; private const val KNOWN = 10; private const val PICKED = 11
        private const val OPENED = 13; private const val LIGHT = 14; private const val TILTED = 15
    }
}
