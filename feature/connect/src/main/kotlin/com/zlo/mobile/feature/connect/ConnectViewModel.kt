package com.zlo.mobile.feature.connect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zlo.mobile.core.model.ConnectionStore
import com.zlo.mobile.core.model.EnvironmentDescriptor
import com.zlo.mobile.core.model.PairClient
import com.zlo.mobile.core.model.PairingMethod
import com.zlo.mobile.core.model.PairingService
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.net.InsecureHostConfirmation
import com.zlo.mobile.core.net.SmartPairingCapable
import com.zlo.mobile.core.net.TransportRules
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What went wrong, in one short sentence the person can act on. */
data class ConnectErrorUi(
    val title: String,
    val message: String,
    /** Set when plain HTTP to this host was blocked and the person may explicitly allow it. */
    val insecureHost: String? = null,
)

enum class ConnectBusy { PROBING, PAIRING_TAILNET, PAIRING_CODE, PAIRING_TOKEN, SAVING }

data class ConnectUiState(
    val address: String = "",
    val origin: String? = null,
    val descriptor: EnvironmentDescriptor? = null,
    val code: String = "",
    /** From a legacy `#token=` link; never typed, so it has no UI of its own. */
    val legacyToken: String = "",
    val busy: ConnectBusy? = null,
    val error: ConnectErrorUi? = null,
    val scannerOpen: Boolean = false,
    val connectedLabel: String? = null,
    val knownTailnetSuffix: String? = null,
    /** A deep link from outside the app: pairing waits for one Confirm tap. */
    val fromExternalDeepLink: Boolean = false,
) {
    val supportsTailnet: Boolean get() = descriptor?.pairing?.contains(PairingMethod.TAILNET_IDENTITY) == true
    val supportsCode: Boolean
        get() = descriptor?.let { it.pairing.isEmpty() || PairingMethod.ONE_TIME_CODE in it.pairing } == true
}

/**
 * Scan, typed address or deep link → find the computer (every likely port) → pair by itself:
 * the code or token that came with the link, else the Tailscale login when the computer
 * offers it, else ask for a pairing code. A deep link always waits for [confirmPairing].
 */
class ConnectViewModel(
    private val pairing: PairingService,
    private val connections: ConnectionStore,
    private val client: PairClient,
) : ViewModel() {
    private val _state = MutableStateFlow(
        ConnectUiState(
            knownTailnetSuffix = PairingLinkParser.extractTailnetSuffix(
                connections.environments.value.flatMap { env -> env.routes.map { it.url } },
            ),
        ),
    )
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var consumedDeepLink: String? = null

    /** Code / token waiting for discovery to finish (from an in-app scan, paste or typed link). */
    private var pendingCode: String? = null
    private var pendingToken: String? = null

    /** The last origin looked up, so Try again and Allow repeat it exactly. */
    private var lastProbe: Pair<String, Boolean>? = null
    private var lastPairing: ConnectBusy? = null

    fun onAddressChange(value: String) {
        _state.update { it.copy(address = value, error = null) }
    }

    /** Typing a code: pairs as soon as all 12 characters are in. */
    fun onCodeChange(value: String) {
        val before = _state.value
        val formatted = PairingLinkParser.formatCodeInput(value)
        _state.update { it.copy(code = formatted, error = null) }
        val complete = PairingLinkParser.isCompleteCode(formatted)
        if (complete && !PairingLinkParser.isCompleteCode(before.code) && before.descriptor != null && before.busy == null) {
            pairWithCode()
        }
    }

    fun openScanner(open: Boolean) = _state.update { it.copy(scannerOpen = open, error = null) }

    fun reset() {
        job?.cancel()
        pendingCode = null
        pendingToken = null
        lastProbe = null
        lastPairing = null
        _state.update { ConnectUiState(address = it.address, knownTailnetSuffix = it.knownTailnetSuffix) }
    }

    fun handleDeepLink(raw: String?) {
        if (raw.isNullOrBlank() || raw == consumedDeepLink) return
        consumedDeepLink = raw
        // Security: deep links from outside the app must NEVER auto-pair or switch host
        // without the user reviewing the discovered machine label/host and tapping Confirm.
        handleExternalInput(raw, autoPair = false, isDeepLink = true)
    }

    /** A scanned QR, pasted text or deep link. */
    fun handleExternalInput(raw: String, autoPair: Boolean = true, isDeepLink: Boolean = false) {
        _state.update { it.copy(scannerOpen = false) }
        lastProbe = null
        when (val parsed = PairingLinkParser.parse(raw, _state.value.knownTailnetSuffix)) {
            is PairingInput.Target -> {
                pendingCode = if (autoPair) parsed.code else null
                pendingToken = if (autoPair) parsed.legacyToken else null
                _state.update {
                    it.copy(
                        address = parsed.origin,
                        code = parsed.code ?: it.code,
                        legacyToken = parsed.legacyToken ?: it.legacyToken,
                        fromExternalDeepLink = isDeepLink,
                        error = null,
                    )
                }
                probe(parsed.origin, hasExplicitPort = parsed.hasExplicitPort)
            }
            is PairingInput.BareCode -> {
                _state.update { it.copy(code = parsed.code, error = null) }
                if (autoPair && _state.value.descriptor != null) pairWithCode()
            }
            is PairingInput.Invalid -> _state.update {
                it.copy(error = ConnectErrorUi("That QR code isn't from ZLO", "Scan the one in ZLO → Settings → Computers."))
            }
        }
    }

    /** The address field: anything from a full pairing link to a bare machine name or Tailscale IP. */
    fun submitAddress() {
        val current = _state.value
        lastProbe = null
        when (val parsed = PairingLinkParser.parse(current.address, current.knownTailnetSuffix)) {
            is PairingInput.Target -> {
                pendingCode = parsed.code ?: current.code.takeIf(PairingLinkParser::isCompleteCode)
                pendingToken = parsed.legacyToken
                _state.update {
                    it.copy(
                        code = parsed.code ?: it.code,
                        legacyToken = parsed.legacyToken ?: it.legacyToken,
                        fromExternalDeepLink = false,
                    )
                }
                probe(parsed.origin, hasExplicitPort = parsed.hasExplicitPort)
            }
            is PairingInput.BareCode -> _state.update {
                it.copy(
                    address = "",
                    code = parsed.code,
                    error = ConnectErrorUi("That's a pairing code", "Enter the computer's Tailscale address first."),
                )
            }
            is PairingInput.Invalid -> _state.update {
                it.copy(error = ConnectErrorUi("Check the address", parsed.reason))
            }
        }
    }

    /** The one tap a deep link needs after the person has seen which computer it is. */
    fun confirmPairing() {
        val s = _state.value
        if (s.descriptor == null || s.busy != null) return
        _state.update { it.copy(fromExternalDeepLink = false) }
        when {
            PairingLinkParser.isCompleteCode(s.code) -> pairWithCode()
            s.legacyToken.isNotBlank() -> pairWithLegacyToken()
            s.supportsTailnet -> pairByTailnet()
        }
    }

    /** Repeats whatever failed: the lookup, or the last pairing attempt; else back to the code. */
    fun retry() {
        val s = _state.value
        _state.update { it.copy(error = null) }
        val probe = lastProbe
        when {
            s.descriptor == null && probe != null -> probe(probe.first, probe.second)
            s.descriptor == null -> Unit
            lastPairing == ConnectBusy.PAIRING_TAILNET -> pairByTailnet()
            lastPairing == ConnectBusy.PAIRING_TOKEN -> pairWithLegacyToken()
        }
    }

    /** The person explicitly allowed plain HTTP to [host] (shown with a warning). */
    fun allowInsecureHost(host: String) {
        (pairing as? InsecureHostConfirmation)?.allowInsecureHostForPairing(host)
        _state.update { it.copy(error = null) }
        val probe = lastProbe ?: return
        if (_state.value.descriptor == null) {
            probe(probe.first, probe.second)
        } else {
            retry()
        }
    }

    private fun probe(origin: String, hasExplicitPort: Boolean) {
        job?.cancel()
        lastProbe = origin to hasExplicitPort
        _state.update { it.copy(origin = origin, descriptor = null, busy = ConnectBusy.PROBING, error = null) }
        job = viewModelScope.launch {
            val smart = pairing as? SmartPairingCapable
            val result = if (smart != null) {
                smart.discoverHost(origin, hasExplicitPort)
            } else {
                pairing.probeDescriptor(origin).map { com.zlo.mobile.core.net.DiscoveredHost(origin, it) }
            }
            result
                .onSuccess { discovered ->
                    _state.update {
                        it.copy(
                            origin = discovered.origin,
                            descriptor = discovered.descriptor,
                            busy = null,
                        )
                    }
                    val code = pendingCode
                    val token = pendingToken
                    pendingCode = null
                    pendingToken = null
                    val s = _state.value
                    when {
                        code != null -> pairWithCode()
                        token != null -> pairWithLegacyToken()
                        s.fromExternalDeepLink -> Unit // waits for confirmPairing()
                        s.supportsTailnet -> pairByTailnet()
                        else -> Unit // asks for a pairing code
                    }
                }
                .onFailure { e -> fail(notFoundAsNoZlo(e, origin), origin) }
        }
    }

    fun pairByTailnet() = runPairing(ConnectBusy.PAIRING_TAILNET) { origin -> pairing.pairByTailnet(origin, client) }

    fun pairWithCode() {
        val code = _state.value.code
        if (!PairingLinkParser.isCompleteCode(code)) {
            _state.update { it.copy(error = ConnectErrorUi("Code incomplete", "A pairing code has 12 letters and digits.")) }
            return
        }
        runPairing(ConnectBusy.PAIRING_CODE) { origin -> pairing.pairWithCode(origin, code, client) }
    }

    private fun pairWithLegacyToken() {
        val token = _state.value.legacyToken.trim()
        if (token.isEmpty()) return
        runPairing(ConnectBusy.PAIRING_TOKEN) { origin -> pairing.pairWithLegacyToken(origin, token) }
    }

    private fun runPairing(busy: ConnectBusy, block: suspend (String) -> Result<Pair<SavedEnvironment, String>>) {
        val origin = _state.value.origin ?: return
        job?.cancel()
        lastPairing = busy
        _state.update { it.copy(busy = busy, error = null) }
        job = viewModelScope.launch {
            block(origin)
                .onSuccess { (env, token) ->
                    _state.update { it.copy(busy = ConnectBusy.SAVING) }
                    runCatching { connections.saveEnvironment(env, token) }
                        .onSuccess { _state.update { it.copy(busy = null, connectedLabel = env.label) } }
                        .onFailure { e -> fail(e, origin) }
                }
                .onFailure { e ->
                    // NotFound: this address isn't the computer's Tailscale identity listener
                    // (a LAN or loopback address), so one-click can't work here.
                    val declined = e is ZloError.Refused || e is ZloError.Unauthorized || e is ZloError.NotFound
                    if (busy == ConnectBusy.PAIRING_TAILNET && declined && _state.value.supportsCode) {
                        // One-click was refused for this phone: ask for a code instead.
                        lastPairing = null
                        _state.update { it.copy(busy = null) }
                    } else {
                        fail(e, origin)
                    }
                }
        }
    }

    private fun fail(e: Throwable, origin: String) {
        _state.update { it.copy(busy = null, error = errorUi(e, origin)) }
    }

    companion object {
        /** Discovery found nothing that speaks ZLO: say what to turn on, not which ports were tried. */
        private fun notFoundAsNoZlo(e: Throwable, origin: String): Throwable =
            if (e is ZloError.UnsupportedFeature || e is ZloError.NotFound || e is ZloError.Decode) {
                ZloError.Unreachable(TransportRules.hostOf(origin))
            } else {
                e
            }

        fun errorUi(e: Throwable, origin: String?): ConnectErrorUi {
            val host = origin?.let(TransportRules::hostOf) ?: "the computer"
            return when (e) {
                is ZloError.Unreachable -> ConnectErrorUi(
                    "Can't reach $host",
                    "Check that it's awake with ZLO open, and that Tailscale access is on in ZLO → Settings → Computers.",
                )
                is ZloError.CleartextBlocked -> ConnectErrorUi(
                    "Allow an unencrypted connection?",
                    "${e.host} doesn't use HTTPS. Only allow this on a network you trust.",
                    insecureHost = e.host,
                )
                is ZloError.Refused -> when (e.code) {
                    "invalid_code" -> ConnectErrorUi("That code didn't work", "Get a fresh code in ZLO → Settings → Computers.")
                    "not_owner" -> ConnectErrorUi("Not your computer", "Sign in to Tailscale as the computer's owner, or use a pairing code.")
                    "tailnet_pairing_disabled" -> ConnectErrorUi("One-click pairing is off", "Use a pairing code from ZLO → Settings → Computers.")
                    else -> ConnectErrorUi("Pairing refused", e.message)
                }
                is ZloError.ScopeRequired -> ConnectErrorUi(
                    "Missing permission",
                    "Make a new code in ZLO → Settings → Computers and pair again.",
                )
                is ZloError.ProtocolMismatch -> ConnectErrorUi(
                    "Update needed",
                    if (e.found > e.expected) "Update ZLO Mobile, then try again." else "Update ZLO on the computer, then try again.",
                )
                is ZloError.DifferentMachine -> ConnectErrorUi("Different computer", e.message)
                is ZloError.RateLimited -> ConnectErrorUi("Too many tries", "Wait a minute, then try again.")
                is ZloError.Unauthorized -> ConnectErrorUi("Not accepted", e.message)
                is ZloError.UnsupportedFeature -> ConnectErrorUi("Not available", e.message)
                is ZloError -> ConnectErrorUi("Something went wrong", e.message)
                else -> ConnectErrorUi("Something went wrong", e.message ?: e.javaClass.simpleName)
            }
        }
    }
}
