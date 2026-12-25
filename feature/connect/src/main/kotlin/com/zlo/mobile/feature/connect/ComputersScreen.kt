package com.zlo.mobile.feature.connect

import com.zlo.mobile.core.ui.kit.*
import androidx.compose.ui.layout.layout
import com.zlo.mobile.core.ui.components.ZloActionRow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.net.TransportRules
import com.zlo.mobile.core.ui.components.ZloPrimaryButton
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.components.ZloTopBar
import com.zlo.mobile.core.ui.theme.ZloTheme

/** Which single thing the pairing flow shows for a [ConnectUiState]; both Connect and Computers use it. */
internal sealed interface ScanStep {
    /** Nothing in progress: the two ways in (scan, address). */
    data object Idle : ScanStep

    /** The camera is open. */
    data object Scanning : ScanStep

    /** A step is running; [label] names it in plain words. */
    data class Working(val label: String) : ScanStep

    /** A deep link found [label] at [host]: one Confirm tap before pairing. */
    data class Confirm(val label: String, val host: String) : ScanStep

    /** The computer answered but one-click pairing isn't possible: ask for its pairing code. */
    data class NeedsCode(val label: String) : ScanStep

    data class Connected(val label: String) : ScanStep

    data class Failed(val error: ConnectErrorUi) : ScanStep
}

internal fun scanStepFor(state: ConnectUiState): ScanStep {
    val name = state.descriptor?.label ?: state.origin?.let(::friendlyHost) ?: "your computer"
    val descriptor = state.descriptor
    return when {
        state.error != null -> ScanStep.Failed(state.error)
        state.connectedLabel != null -> ScanStep.Connected(state.connectedLabel)
        state.scannerOpen -> ScanStep.Scanning
        state.busy == ConnectBusy.PROBING -> ScanStep.Working("Finding $name…")
        state.busy == ConnectBusy.SAVING -> ScanStep.Working("Connecting to $name…")
        state.busy != null -> ScanStep.Working("Pairing with $name…")
        descriptor == null -> ScanStep.Idle
        state.fromExternalDeepLink &&
            (PairingLinkParser.isCompleteCode(state.code) || state.legacyToken.isNotBlank() || state.supportsTailnet) ->
            ScanStep.Confirm(descriptor.label, state.origin?.let(TransportRules::hostOf).orEmpty())
        else -> ScanStep.NeedsCode(descriptor.label)
    }
}

/** `https://studio-mac.tailabc123.ts.net:8443` → `studio-mac`; other hosts stay whole, never with a port. */
internal fun friendlyHost(origin: String): String {
    val host = TransportRules.hostOf(origin)
    return if (host.endsWith(".ts.net")) host.substringBefore('.') else host
}

/**
 * The Computers section: pair a computer in place (scan its QR or type its Tailscale address)
 * and switch between the computers already paired.
 */
@Composable
internal fun ComputersScreenImpl(
    container: AppContainer,
    onManageDevices: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenInbox: () -> Unit,
) {
    val context = LocalContext.current
    val client = remember { pairClientFor(context) }
    val vm: ConnectViewModel = viewModel(key = "computers-scan") {
        ConnectViewModel(container.pairingService, container.connectionStore, client)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val activeId by container.connectionStore.activeEnvironmentId.collectAsStateWithLifecycle()
    val colors = ZloTheme.colors

    Column(Modifier.fillMaxSize().background(colors.surfaceCanvas).imePadding()) {
        ZloTopBar("Computers")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            HostList(container)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.layout { m, k ->
                // The rows reach the screen's edges, their words stand with everything else.
                val out = 20.dp.roundToPx()
                val it = m.measure(k.copy(minWidth = k.maxWidth + 2 * out, maxWidth = k.maxWidth + 2 * out))
                layout(k.maxWidth, it.height) { it.place(-out, 0) }
            }) {
                if (activeId != null) ZloActionRow(Glyph.Devices, "Paired devices", onManageDevices, leads = true)
                ZloActionRow(Glyph.Bell, "Notifications", onOpenNotifications, leads = true)
            }
            Spacer(Modifier.height(24.dp))
            HorizontalDivider(color = colors.hairline)
            Spacer(Modifier.height(24.dp))
            Text("Pair a computer", style = ZloTheme.type.titleMedium)
            if (scanStepFor(state) == ScanStep.Idle) {
                Spacer(Modifier.height(6.dp))
                Text("Open ZLO → Settings → Computers on the computer you want to pair.",
                    style = ZloTheme.type.bodyMedium, color = colors.textSecondary)
            }
            Spacer(Modifier.height(20.dp))
            PairingSteps(state = state, vm = vm) {
                ZloPrimaryButton("Open inbox", { vm.reset(); onOpenInbox() }, Modifier.fillMaxWidth())
                ZloTextButton("Pair another computer", vm::reset, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
