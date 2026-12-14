package com.zlo.mobile.feature.connect

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.EnvironmentDescriptor
import com.zlo.mobile.core.model.PairClient
import com.zlo.mobile.core.model.PairingMethod
import com.zlo.mobile.core.ui.theme.ZloTheme

@Composable
internal fun ConnectScreenImpl(
    container: AppContainer,
    initialDeepLinkUri: String?,
    onConnected: () -> Unit,
    onClose: (() -> Unit)?,
    startWithScanner: Boolean = false,
) {
    val context = LocalContext.current
    val client = remember { pairClientFor(context) }
    val vm: ConnectViewModel = viewModel {
        ConnectViewModel(container.pairingService, container.connectionStore, client)
    }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(initialDeepLinkUri) { vm.handleDeepLink(initialDeepLinkUri) }
    LaunchedEffect(startWithScanner) {
        if (startWithScanner && initialDeepLinkUri.isNullOrBlank()) {
            vm.openScanner(true)
        }
    }
    LaunchedEffect(Unit) {
        val text = readClipboardText(context)
        vm.inspectClipboard(text)
    }
    LaunchedEffect(state.connectedLabel) {
        if (state.connectedLabel != null) onConnected()
    }

    ConnectContent(
        state = state,
        onClose = onClose,
        onAddressChange = vm::onAddressChange,
        onSubmitAddress = vm::submitAddress,
        onPortPreset = vm::onPortPresetSelected,
        onToggleCustomPort = vm::onCustomPortToggle,
        onCustomPortChange = vm::onCustomPortChange,
        onAppendTailnetSuffix = vm::appendTailnetSuffix,
        onOpenScanner = { vm.openScanner(true) },
        onCloseScanner = { vm.openScanner(false) },
        onScanned = { vm.handleExternalInput(it, autoPair = true) },
        onPaste = { vm.handleExternalInput(it, autoPair = true) },
        onLocalDev = vm::quickPickLocalDev,
        onCodeChange = vm::onCodeChange,
        onPairCode = vm::pairWithCode,
        onPairTailnet = vm::pairByTailnet,
        onToggleAdvanced = vm::toggleAdvanced,
        onTokenChange = vm::onLegacyTokenChange,
        onPairToken = vm::pairWithLegacyToken,
        onDismissError = vm::dismissError,
        onAllowInsecure = vm::allowInsecureHost,
        onChangeAddress = vm::reset,
    )
}

private fun readClipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectContent(
    state: ConnectUiState,
    onClose: (() -> Unit)?,
    onAddressChange: (String) -> Unit,
    onSubmitAddress: () -> Unit,
    onPortPreset: (String) -> Unit,
    onToggleCustomPort: () -> Unit,
    onCustomPortChange: (String) -> Unit,
    onAppendTailnetSuffix: () -> Unit,
    onOpenScanner: () -> Unit,
    onCloseScanner: () -> Unit,
    onScanned: (String) -> Unit,
    onPaste: (String) -> Unit,
    onLocalDev: () -> Unit,
    onCodeChange: (String) -> Unit,
    onPairCode: () -> Unit,
    onPairTailnet: () -> Unit,
    onToggleAdvanced: () -> Unit,
    onTokenChange: (String) -> Unit,
    onPairToken: () -> Unit,
    onDismissError: () -> Unit,
    onAllowInsecure: (String) -> Unit,
    onChangeAddress: () -> Unit,
) {
    val colors = ZloTheme.colors
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val busy = state.busy != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surfaceCanvas),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (onClose != null) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = colors.textSecondary)
                    }
                } else {
                    Spacer(Modifier.height(36.dp))
                }
            }

            Hero()

            // Primary 1-Click Action: Scan the QR code shown in ZLO Desktop → Settings → Computers.
            if (!state.scannerOpen && state.descriptor == null) {
                Button(
                    onClick = {
                        focus.clearFocus()
                        onOpenScanner()
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Scan ZLO QR Code", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            "Settings → Computers on your Mac",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f),
                        )
                    }
                }
            }

            // 1-Click Auto-Detected Clipboard Banner (when a ZLO pairing link is already copied).
            val clipCandidate = state.clipboardCandidate
            if (clipCandidate != null && state.descriptor == null && !state.scannerOpen) {
                ZloCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.ContentPaste,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (clipCandidate.hasCode) "Pairing link in clipboard" else "Tailscale host in clipboard",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textPrimary,
                            )
                            MonoText(clipCandidate.displayHost)
                        }
                        FilledTonalButton(
                            onClick = { onPaste(clipCandidate.raw) },
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(if (clipCandidate.hasCode) "Pair" else "Connect")
                        }
                    }
                }
            }

            AnimatedVisibility(visible = state.scannerOpen) {
                ZloCard {
                    QrScannerPanel(onResult = onScanned, onCancel = onCloseScanner)
                }
            }

            // Step 1 — Tailscale hostname / IP / custom port
            ZloCard {
                SectionLabel("Or connect via Tailscale / address")
                OutlinedTextField(
                    value = state.address,
                    onValueChange = onAddressChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !busy,
                    placeholder = {
                        val hint = state.knownTailnetSuffix?.let { "my-mac.$it" } ?: "name.tailnet.ts.net"
                        Text(hint, color = colors.textTertiary)
                    },
                    leadingIcon = { Icon(Icons.Rounded.Computer, contentDescription = null, tint = colors.textTertiary) },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                focus.clearFocus()
                                onSubmitAddress()
                            },
                            enabled = !busy && state.address.isNotBlank(),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Find computer")
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onGo = {
                        focus.clearFocus()
                        onSubmitAddress()
                    }),
                    shape = RoundedCornerShape(14.dp),
                )

                // Port selector row: Auto probes 443, 8443, 8444, 9443, 10000 in parallel!
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("" to "Auto port", "443" to ":443", "8443" to ":8443", "10000" to ":10000", "3000" to ":3000").forEach { (value, label) ->
                        FilterChip(
                            selected = !state.customPortExpanded && state.portOverride == value,
                            onClick = { onPortPreset(value) },
                            enabled = !busy,
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                    FilterChip(
                        selected = state.customPortExpanded || (state.portOverride.isNotEmpty() && state.portOverride !in setOf("443", "8443", "10000", "3000")),
                        onClick = onToggleCustomPort,
                        enabled = !busy,
                        label = {
                            val label = if (state.portOverride.isNotEmpty() && state.portOverride !in setOf("443", "8443", "10000", "3000")) {
                                ":${state.portOverride}"
                            } else {
                                "Custom"
                            }
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        },
                    )
                }

                AnimatedVisibility(visible = state.customPortExpanded) {
                    OutlinedTextField(
                        value = state.portOverride,
                        onValueChange = onCustomPortChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !busy,
                        label = { Text("Custom port (1–65535)") },
                        placeholder = { Text("e.g. 8443 or 3002", color = colors.textTertiary) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            focus.clearFocus()
                            onSubmitAddress()
                        }),
                        shape = RoundedCornerShape(12.dp),
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    QuickChip("Paste link", Icons.Rounded.ContentPaste, enabled = !busy) {
                        readClipboardText(context)?.let(onPaste)
                    }
                    state.knownTailnetSuffix?.let { suffix ->
                        if (state.address.isNotBlank() && !state.address.contains('.')) {
                            QuickChip(".$suffix", Icons.Rounded.Computer, enabled = !busy, onClick = onAppendTailnetSuffix)
                        }
                    }
                    QuickChip("Local dev", Icons.Rounded.Terminal, enabled = !busy, onClick = onLocalDev)
                }
                Text(
                    "Auto port probes Tailscale HTTPS ports (:443, :8443, :8444, :9443, :10000) in parallel. Local dev uses 127.0.0.1:3000 via adb reverse.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textTertiary,
                )
            }

            state.error?.let { ErrorCard(it, onDismiss = onDismissError, onAllowInsecure = onAllowInsecure) }

            if (state.busy == ConnectBusy.PROBING) {
                ZloCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        val probingText = if (state.portOverride.isBlank() && state.origin?.contains(".ts.net") == true) {
                            "Finding ZLO across Tailscale ports…"
                        } else {
                            "Looking for ZLO at ${state.origin.orEmpty()}…"
                        }
                        Text(probingText, color = colors.textSecondary)
                    }
                }
            }

            state.descriptor?.let { descriptor ->
                DiscoveredCard(
                    descriptor = descriptor,
                    origin = state.origin.orEmpty(),
                    state = state,
                    onPairTailnet = onPairTailnet,
                    onCodeChange = onCodeChange,
                    onPairCode = {
                        focus.clearFocus()
                        onPairCode()
                    },
                    onToggleAdvanced = onToggleAdvanced,
                    onTokenChange = onTokenChange,
                    onPairToken = onPairToken,
                    onChangeAddress = onChangeAddress,
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Hero() {
    val colors = ZloTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, colors.statusLimited))),
            contentAlignment = Alignment.Center,
        ) {
            Text("Z", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 24.sp)
        }
        Text("Connect to ZLO", style = MaterialTheme.typography.headlineSmall, color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
        Text(
            "Watch your agents, answer approvals and steer threads from your phone — over your private tailnet.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
    }
}

@Composable
private fun QuickChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        enabled = enabled,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
        shape = RoundedCornerShape(10.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoveredCard(
    descriptor: EnvironmentDescriptor,
    origin: String,
    state: ConnectUiState,
    onPairTailnet: () -> Unit,
    onCodeChange: (String) -> Unit,
    onPairCode: () -> Unit,
    onToggleAdvanced: () -> Unit,
    onTokenChange: (String) -> Unit,
    onPairToken: () -> Unit,
    onChangeAddress: () -> Unit,
) {
    val colors = ZloTheme.colors
    val busy = state.busy != null
    ZloCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusDot(colors.statusDone)
            SectionLabel("Found ZLO")
            Spacer(Modifier.weight(1f))
            Text(
                "Change",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(enabled = !busy, onClick = onChangeAddress),
            )
        }
        Text(descriptor.label, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
        MonoText(origin)
        val version = listOfNotNull(
            descriptor.serverVersion.takeIf { it.isNotBlank() }?.let { "ZLO $it" },
            "protocol v${descriptor.protocolVersion}",
            descriptor.buildCommit?.take(7),
        ).joinToString(" · ")
        Text(version, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MethodPill("Port :${PairingLinkParser.displayPort(origin)}")
            descriptor.pairing.filter { it != PairingMethod.UNKNOWN }.forEach { method ->
                MethodPill(if (method == PairingMethod.TAILNET_IDENTITY) "Tailscale identity" else "One-time code")
            }
        }

        // Deep-link confirmation CTA: 1 tap after verifying host & machine label.
        if (state.fromExternalDeepLink && PairingLinkParser.isCompleteCode(state.code)) {
            Button(
                onClick = onPairCode,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (state.busy == ConnectBusy.PAIRING_CODE) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text("Confirm & Connect to ${descriptor.label}", fontWeight = FontWeight.SemiBold)
            }
        }

        if (state.supportsTailnet) {
            Button(
                onClick = onPairTailnet,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (state.busy == ConnectBusy.PAIRING_TAILNET) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text("One-Click Tailscale Pair", fontWeight = FontWeight.SemiBold)
            }
            Text(
                "Uses your Tailscale login. Works when this phone is signed in as the computer's owner.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textTertiary,
            )
            OrDivider()
        }

        if (state.supportsCode || !state.supportsTailnet) {
            Text("Pair with Code", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.code,
                    onValueChange = onCodeChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !busy,
                    placeholder = { Text("XXXX-XXXX-XXXX", fontFamily = FontFamily.Monospace, color = colors.textTertiary) },
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onPairCode() }),
                    shape = RoundedCornerShape(14.dp),
                )
                FilledTonalButton(
                    onClick = onPairCode,
                    enabled = !busy && PairingLinkParser.isCompleteCode(state.code),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(56.dp),
                ) {
                    if (state.busy == ConnectBusy.PAIRING_CODE) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Pair")
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = colors.textTertiary, modifier = Modifier.size(14.dp))
                Text("Tip: Run ", style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
                MonoText("zlo pair", color = colors.textPrimary)
                Text(" on your computer", style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
            }
        }

        HorizontalDivider(color = colors.hairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleAdvanced)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Key, contentDescription = null, tint = colors.textTertiary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Advanced: Master / Legacy Token", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary, modifier = Modifier.weight(1f))
            Icon(if (state.showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = colors.textTertiary)
        }
        AnimatedVisibility(visible = state.showAdvanced) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "For local dev or an old #token= link. A master token has full access and cannot be revoked per device — prefer a pairing code.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.statusNeedsInput,
                )
                OutlinedTextField(
                    value = state.legacyToken,
                    onValueChange = onTokenChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !busy,
                    placeholder = { Text("Master token", color = colors.textTertiary) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    shape = RoundedCornerShape(14.dp),
                )
                FilledTonalButton(
                    onClick = onPairToken,
                    enabled = !busy && state.legacyToken.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                ) {
                    if (state.busy == ConnectBusy.PAIRING_TOKEN) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Connect with token")
                    }
                }
            }
        }

        if (state.busy == ConnectBusy.SAVING) {
            Text("Paired. Saving securely…", style = MaterialTheme.typography.bodySmall, color = colors.statusDone)
        }
    }
}

@Composable
private fun MethodPill(text: String) {
    val colors = ZloTheme.colors
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = colors.textSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.surfaceElevated)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun OrDivider() {
    val colors = ZloTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = colors.hairline)
        Text("or", style = MaterialTheme.typography.labelSmall, color = colors.textTertiary, modifier = Modifier.padding(horizontal = 12.dp), textAlign = TextAlign.Center)
        HorizontalDivider(modifier = Modifier.weight(1f), color = colors.hairline)
    }
}

internal fun pairClientFor(context: Context): PairClient {
    val model = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { !it.isNullOrBlank() }
        .joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }
        .let { label -> if (Build.MODEL?.startsWith(Build.MANUFACTURER ?: "", ignoreCase = true) == true) Build.MODEL else label }
        .ifBlank { "Android phone" }
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "0.1.0"
    return PairClient(label = model, os = "Android ${Build.VERSION.RELEASE}", appVersion = version)
}
