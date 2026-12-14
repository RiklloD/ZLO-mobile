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

/** A friendly, actionable error card. */
data class ConnectErrorUi(
    val title: String,
    val message: String,
    val hint: String? = null,
    /** Set when plain HTTP to this host was blocked and the person may explicitly allow it. */
    val insecureHost: String? = null,
)

enum class ConnectBusy { PROBING, PAIRING_TAILNET, PAIRING_CODE, PAIRING_TOKEN, SAVING }

data class ClipboardCandidate(
    val raw: String,
    val displayHost: String,
    val hasCode: Boolean,
)

data class ConnectUiState(
    val address: String = "",
    /** Empty string = Auto multi-port probe; otherwise explicit port digits (e.g. "8443"). */
    val portOverride: String = "",
    val customPortExpanded: Boolean = false,
    val origin: String? = null,
    val descriptor: EnvironmentDescriptor? = null,
    val code: String = "",
    val legacyToken: String = "",
    val showAdvanced: Boolean = false,
    val busy: ConnectBusy? = null,
    val error: ConnectErrorUi? = null,
    val scannerOpen: Boolean = false,
    val connectedLabel: String? = null,
    val knownTailnetSuffix: String? = null,
    val clipboardCandidate: ClipboardCandidate? = null,
    val fromExternalDeepLink: Boolean = false,
) {
    val supportsTailnet: Boolean get() = descriptor?.pairing?.contains(PairingMethod.TAILNET_IDENTITY) == true
    val supportsCode: Boolean
        get() = descriptor?.let { it.pairing.isEmpty() || PairingMethod.ONE_TIME_CODE in it.pairing } == true
}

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

    /** Code / token waiting for the probe to finish (from an in-app QR scan or pasted link). */
    private var pendingCode: String? = null
    private var pendingToken: String? = null

    fun onAddressChange(value: String) {
        _state.update { it.copy(address = value, error = null) }
    }

    fun onPortPresetSelected(port: String) {
        _state.update { it.copy(portOverride = port, customPortExpanded = false, error = null) }
    }

    fun onCustomPortToggle() {
        _state.update { it.copy(customPortExpanded = !it.customPortExpanded, error = null) }
    }

    fun onCustomPortChange(raw: String) {
        val digits = raw.filter(Char::isDigit).take(5)
        _state.update { it.copy(portOverride = digits, error = null) }
    }

    fun appendTailnetSuffix() {
        val suffix = _state.value.knownTailnetSuffix ?: return
        val current = _state.value.address.trim()
        if (current.isEmpty() || current.contains('.')) return
        _state.update { it.copy(address = "$current.$suffix", error = null) }
    }

    fun inspectClipboard(raw: String?) {
        if (raw.isNullOrBlank()) {
            _state.update { it.copy(clipboardCandidate = null) }
            return
        }
        val parsed = PairingLinkParser.parse(raw, _state.value.knownTailnetSuffix)
        val candidate = when (parsed) {
            is PairingInput.Target -> if (parsed.code != null || parsed.legacyToken != null || parsed.origin.contains(".ts.net")) {
                val hostPort = parsed.origin.removePrefix("https://").removePrefix("http://")
                ClipboardCandidate(raw = raw, displayHost = hostPort, hasCode = parsed.code != null)
            } else {
                null
            }
            else -> null
        }
        _state.update { it.copy(clipboardCandidate = candidate) }
    }

    fun onCodeChange(value: String) {
        val formatted = PairingLinkParser.formatCodeInput(value)
        _state.update { it.copy(code = formatted, error = null) }
    }

    fun onLegacyTokenChange(value: String) = _state.update { it.copy(legacyToken = value, error = null) }

    fun toggleAdvanced() = _state.update { it.copy(showAdvanced = !it.showAdvanced) }

    fun openScanner(open: Boolean) = _state.update { it.copy(scannerOpen = open, error = null) }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun reset() {
        job?.cancel()
        pendingCode = null
        pendingToken = null
        _state.update {
            ConnectUiState(
                address = it.address,
                portOverride = it.portOverride,
                knownTailnetSuffix = it.knownTailnetSuffix,
                clipboardCandidate = it.clipboardCandidate,
            )
        }
    }

    fun quickPickLocalDev() {
        _state.update { it.copy(address = LOCAL_DEV_ADDRESS, portOverride = "", customPortExpanded = false) }
        submitAddress()
    }

    fun handleDeepLink(raw: String?) {
        if (raw.isNullOrBlank() || raw == consumedDeepLink) return
        consumedDeepLink = raw
        // Security: deep links from outside the app must NEVER auto-pair or switch host
        // without the user reviewing the discovered machine label/host and tapping Confirm.
        handleExternalInput(raw, autoPair = false, isDeepLink = true)
    }

    /** A scanned QR, pasted clipboard text or deep link. */
    fun handleExternalInput(raw: String, autoPair: Boolean = true, isDeepLink: Boolean = false) {
        _state.update { it.copy(scannerOpen = false) }
        when (val parsed = PairingLinkParser.parse(raw, _state.value.knownTailnetSuffix)) {
            is PairingInput.Target -> {
                pendingCode = if (autoPair) parsed.code else null
                pendingToken = if (autoPair) parsed.legacyToken else null
                _state.update {
                    it.copy(
                        address = parsed.origin,
                        portOverride = "",
                        customPortExpanded = false,
                        code = parsed.code ?: it.code,
                        legacyToken = parsed.legacyToken ?: it.legacyToken,
                        showAdvanced = it.showAdvanced || parsed.legacyToken != null,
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
                it.copy(error = ConnectErrorUi("That link didn't work", parsed.reason))
            }
        }
    }

    fun submitAddress() {
        val current = _state.value
        when (val rawParsed = PairingLinkParser.parse(current.address, current.knownTailnetSuffix)) {
            is PairingInput.Target -> {
                val parsed = if (current.portOverride.isNotBlank() && !rawParsed.hasExplicitPort) {
                    PairingLinkParser.withPortOverride(rawParsed, current.portOverride)
                } else {
                    rawParsed
                }
                pendingCode = parsed.code
                pendingToken = parsed.legacyToken
                if (parsed.code != null) _state.update { it.copy(code = parsed.code) }
                if (parsed.legacyToken != null) _state.update { it.copy(legacyToken = parsed.legacyToken, showAdvanced = true) }
                _state.update { it.copy(fromExternalDeepLink = false) }
                probe(parsed.origin, hasExplicitPort = parsed.hasExplicitPort)
            }
            is PairingInput.BareCode -> _state.update {
                it.copy(
                    code = rawParsed.code,
                    error = ConnectErrorUi(
                        "Which computer?",
                        "That's a pairing code. First enter the computer's Tailscale name (or scan its QR code), then pair.",
                    ),
                )
            }
            is PairingInput.Invalid -> _state.update { it.copy(error = ConnectErrorUi("Check the address", rawParsed.reason)) }
        }
    }

    /** The person explicitly allowed plain HTTP to [host] (shown with a warning). */
    fun allowInsecureHost(host: String) {
        (pairing as? InsecureHostConfirmation)?.allowInsecureHostForPairing(host)
        val parsed = PairingLinkParser.parse(_state.value.address, _state.value.knownTailnetSuffix) as? PairingInput.Target
        val origin = _state.value.origin ?: parsed?.origin
        _state.update { it.copy(error = null) }
        if (origin != null) probe(origin, hasExplicitPort = parsed?.hasExplicitPort ?: true)
    }

    private fun probe(origin: String, hasExplicitPort: Boolean) {
        job?.cancel()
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
                    when {
                        code != null -> pairWithCode()
                        token != null -> pairWithLegacyToken()
                    }
                }
                .onFailure { e -> fail(e, origin) }
        }
    }

    fun pairByTailnet() = runPairing(ConnectBusy.PAIRING_TAILNET) { origin -> pairing.pairByTailnet(origin, client) }

    fun pairWithCode() {
        val code = _state.value.code
        if (!PairingLinkParser.isCompleteCode(code)) {
            _state.update { it.copy(error = ConnectErrorUi("Code incomplete", "A pairing code has 12 letters and digits, like 7KQ2-M9XD-4TRA.")) }
            return
        }
        runPairing(ConnectBusy.PAIRING_CODE) { origin -> pairing.pairWithCode(origin, code, client) }
    }

    fun pairWithLegacyToken() {
        val token = _state.value.legacyToken.trim()
        if (token.isEmpty()) {
            _state.update { it.copy(error = ConnectErrorUi("Token missing", "Paste the master token from the legacy #token= link.")) }
            return
        }
        runPairing(ConnectBusy.PAIRING_TOKEN) { origin -> pairing.pairWithLegacyToken(origin, token) }
    }

    private fun runPairing(busy: ConnectBusy, block: suspend (String) -> Result<Pair<SavedEnvironment, String>>) {
        val origin = _state.value.origin ?: return
        job?.cancel()
        _state.update { it.copy(busy = busy, error = null) }
        job = viewModelScope.launch {
            block(origin)
                .onSuccess { (env, token) ->
                    _state.update { it.copy(busy = ConnectBusy.SAVING) }
                    runCatching { connections.saveEnvironment(env, token) }
                        .onSuccess { _state.update { it.copy(busy = null, connectedLabel = env.label) } }
                        .onFailure { e -> fail(e, origin) }
                }
                .onFailure { e -> fail(e, origin) }
        }
    }

    private fun fail(e: Throwable, origin: String) {
        _state.update { it.copy(busy = null, error = errorUi(e, origin)) }
    }

    companion object {
        const val LOCAL_DEV_ADDRESS = "127.0.0.1:3000"

        fun errorUi(e: Throwable, origin: String?): ConnectErrorUi {
            val host = origin?.let(TransportRules::hostOf) ?: "the computer"
            return when (e) {
                is ZloError.Unreachable -> ConnectErrorUi(
                    "Can't reach $host",
                    "Check that it is awake, ZLO is running, and both devices are on your tailnet.",
                    hint = if (TransportRules.isLoopbackOrEmulator(host)) {
                        "For local dev over USB run: adb reverse tcp:3000 tcp:3000"
                    } else {
                        "On the computer, run \"zlo remote enable\" to expose ZLO to your tailnet."
                    },
                )
                is ZloError.CleartextBlocked -> ConnectErrorUi(
                    "Insecure connection blocked",
                    "Plain HTTP to ${e.host} could expose your device token. Use the computer's Tailscale HTTPS name instead.",
                    hint = "Only allow this for a computer on a network you trust.",
                    insecureHost = e.host,
                )
                is ZloError.Refused -> when (e.code) {
                    "invalid_code" -> ConnectErrorUi("Code didn't work", e.message, hint = "Run \"zlo pair\" on your computer for a fresh code.")
                    "not_owner" -> ConnectErrorUi("Not your computer", e.message)
                    "tailnet_pairing_disabled" -> ConnectErrorUi("One-click pairing is off", e.message)
                    else -> ConnectErrorUi("Pairing refused", e.message)
                }
                is ZloError.ScopeRequired -> ConnectErrorUi(
                    "Missing permission",
                    e.message,
                    hint = "Make a new code with \"zlo pair\" (full scopes) and pair again.",
                )
                is ZloError.ProtocolMismatch -> ConnectErrorUi(
                    "Version mismatch",
                    e.message,
                    hint = if (e.found > e.expected) "Update ZLO Mobile." else "Update ZLO on the computer.",
                )
                is ZloError.DifferentMachine -> ConnectErrorUi("Different computer", e.message)
                is ZloError.RateLimited -> ConnectErrorUi("Too many tries", e.message)
                is ZloError.Unauthorized -> ConnectErrorUi("Not accepted", e.message)
                is ZloError.UnsupportedFeature -> ConnectErrorUi("Not a ZLO server", e.message)
                is ZloError -> ConnectErrorUi("Something went wrong", e.message)
                else -> ConnectErrorUi("Something went wrong", e.message ?: e.javaClass.simpleName)
            }
        }
    }
}
