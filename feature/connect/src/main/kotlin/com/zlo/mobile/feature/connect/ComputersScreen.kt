package com.zlo.mobile.feature.connect

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.theme.ZloTheme

/** What the pairing card shows for a [ConnectUiState]. */
internal sealed interface ScanStep {
    /** Nothing in progress: the Scan button. */
    data object Idle : ScanStep

    /** The camera is open. */
    data object Scanning : ScanStep

    /** A step is running; [label] names it. */
    data class Working(val label: String) : ScanStep

    /** The computer answered but the QR carried no usable code: the person picks how to pair. */
    data class NeedsChoice(val label: String, val canUseTailscale: Boolean) : ScanStep

    data class Connected(val label: String) : ScanStep

    data class Failed(val error: ConnectErrorUi) : ScanStep
}

internal fun scanStepFor(state: ConnectUiState): ScanStep {
    val host = state.descriptor?.label
        ?: state.origin?.removePrefix("https://")?.removePrefix("http://")
    return when {
        state.error != null -> ScanStep.Failed(state.error)
        state.connectedLabel != null -> ScanStep.Connected(state.connectedLabel)
        state.scannerOpen -> ScanStep.Scanning
        state.busy == ConnectBusy.PROBING -> ScanStep.Working("Finding ${host ?: "the computer"}…")
        state.busy == ConnectBusy.SAVING -> ScanStep.Working("Connecting to ${host ?: "the computer"}…")
        state.busy != null -> ScanStep.Working("Pairing with ${host ?: "the computer"}…")
        state.descriptor != null -> ScanStep.NeedsChoice(host.orEmpty(), state.supportsTailnet)
        else -> ScanStep.Idle
    }
}

/**
 * The Computers section: scan the QR a computer shows in ZLO → Settings → Computers, follow
 * the connection through to Connected, and switch between the computers already paired.
 */
@Composable
internal fun ComputersScreenImpl(
    container: AppContainer,
    onEnterAddress: () -> Unit,
    onManageDevices: () -> Unit,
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surfaceCanvas)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Computers", style = MaterialTheme.typography.headlineSmall, color = colors.textPrimary, fontWeight = FontWeight.SemiBold)

        SectionLabel("Pair a computer")
        ZloCard(modifier = Modifier.animateContentSize()) {
            when (val step = scanStepFor(state)) {
                ScanStep.Idle -> {
                    Text(
                        "On the computer, open ZLO → Settings → Computers and scan the QR code shown there.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                    Button(
                        onClick = { vm.openScanner(true) },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Scan computer QR", fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = onEnterAddress, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Enter address or code instead")
                    }
                }

                ScanStep.Scanning -> QrScannerPanel(
                    onResult = { vm.handleExternalInput(it, autoPair = true) },
                    onCancel = { vm.openScanner(false) },
                )

                is ScanStep.Working -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text(step.label, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    TextButton(onClick = vm::reset) { Text("Cancel") }
                }

                is ScanStep.NeedsChoice -> {
                    Text("Found ${step.label}", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    Text(
                        "This QR code has no pairing code in it. Scan a fresh one from Settings → Computers" +
                            if (step.canUseTailscale) ", or pair with your Tailscale login." else ".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                    if (step.canUseTailscale) {
                        Button(
                            onClick = vm::pairByTailnet,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) { Text("Pair with Tailscale login") }
                    }
                    OutlinedButton(
                        onClick = {
                            vm.reset()
                            vm.openScanner(true)
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Scan again") }
                }

                is ScanStep.Connected -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.statusDone, modifier = Modifier.size(24.dp))
                        Text("Connected to ${step.label}", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    }
                    Button(
                        onClick = {
                            vm.reset()
                            onOpenInbox()
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Open Inbox") }
                    TextButton(
                        onClick = {
                            vm.reset()
                            vm.openScanner(true)
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) { Text("Pair another computer") }
                }

                is ScanStep.Failed -> {
                    ErrorCard(error = step.error, onDismiss = vm::reset, onAllowInsecure = vm::allowInsecureHost)
                    Button(
                        onClick = {
                            vm.reset()
                            vm.openScanner(true)
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Scan again") }
                }
            }
        }

        SectionLabel("Paired computers")
        HostList(container = container)

        OutlinedButton(
            onClick = onManageDevices,
            enabled = activeId != null,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Rounded.Devices, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Manage paired devices")
        }
        Spacer(Modifier.height(8.dp))
    }
}
