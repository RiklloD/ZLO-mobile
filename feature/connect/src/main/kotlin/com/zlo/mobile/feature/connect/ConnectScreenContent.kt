package com.zlo.mobile.feature.connect

import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.PairClient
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
        if (startWithScanner && initialDeepLinkUri.isNullOrBlank()) vm.openScanner(true)
    }
    LaunchedEffect(state.connectedLabel) {
        if (state.connectedLabel != null) onConnected()
    }

    val colors = ZloTheme.colors
    Box(modifier = Modifier.fillMaxSize().background(colors.surfaceCanvas)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterEnd) {
                if (onClose != null) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = colors.textSecondary)
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
            Text(
                "Connect your computer",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Pair this phone with ZLO on your Mac or another computer.",
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(40.dp))
            PairingSteps(state = state, vm = vm)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * The pairing flow, one step at a time (see [scanStepFor]): the two ways in, the camera, a
 * single progress line, and only when the app cannot go on by itself, one question.
 * [connectedActions] adds buttons under "Connected to …" where the screen stays put.
 */
@Composable
internal fun PairingSteps(
    state: ConnectUiState,
    vm: ConnectViewModel,
    connectedActions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = ZloTheme.colors
    val focus = LocalFocusManager.current
    val step = scanStepFor(state)

    BackHandler(enabled = step != ScanStep.Idle && step !is ScanStep.Connected) {
        if (step == ScanStep.Scanning) vm.openScanner(false) else vm.reset()
    }

    Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
        when (step) {
            ScanStep.Idle -> {
                Button(
                    onClick = {
                        focus.clearFocus()
                        vm.openScanner(true)
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Scan QR code", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
                Spacer(Modifier.height(10.dp))
                Help("On the computer, open ZLO → Settings → Computers.", centered = true)

                Spacer(Modifier.height(28.dp))
                OrDivider()
                Spacer(Modifier.height(24.dp))

                val submit = {
                    focus.clearFocus()
                    vm.submitAddress()
                }
                OutlinedTextField(
                    value = state.address,
                    onValueChange = vm::onAddressChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Tailscale address") },
                    placeholder = {
                        Text("mac.${state.knownTailnetSuffix ?: "tailnet.ts.net"}", color = colors.textTertiary)
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onGo = { if (state.address.isNotBlank()) submit() }),
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = submit,
                    enabled = state.address.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) { Text("Connect", fontWeight = FontWeight.Medium) }
                Spacer(Modifier.height(10.dp))
                Help("Find it in the Tailscale app on the computer.", centered = true)
            }

            ScanStep.Scanning -> QrScannerPanel(
                onResult = { vm.handleExternalInput(it, autoPair = true) },
                onCancel = { vm.openScanner(false) },
            )

            is ScanStep.Working -> Row(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(step.label, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                TextButton(onClick = vm::reset) { Text("Cancel", color = colors.textSecondary) }
            }

            is ScanStep.Confirm -> {
                Question("Pair with ${step.label}?")
                if (step.host.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Help(step.host)
                }
                Spacer(Modifier.height(24.dp))
                PrimaryButton("Pair", onClick = vm::confirmPairing)
                QuietButton("Cancel", onClick = vm::reset)
            }

            is ScanStep.NeedsCode -> {
                val requester = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
                Question("Enter the pairing code")
                Spacer(Modifier.height(6.dp))
                Help("${step.label} shows it in ZLO → Settings → Computers.")
                Spacer(Modifier.height(20.dp))
                OutlinedTextField(
                    value = state.code,
                    onValueChange = vm::onCodeChange,
                    modifier = Modifier.fillMaxWidth().focusRequester(requester),
                    singleLine = true,
                    placeholder = {
                        Text(
                            "XXXX-XXXX-XXXX",
                            fontFamily = FontFamily.Monospace,
                            color = colors.textTertiary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 2.sp,
                        textAlign = TextAlign.Center,
                        color = colors.textPrimary,
                    ),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onDone = { vm.pairWithCode() }),
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Pair", enabled = PairingLinkParser.isCompleteCode(state.code), onClick = vm::pairWithCode)
                QuietButton("Start over", onClick = vm::reset)
            }

            is ScanStep.Connected -> {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.statusDone, modifier = Modifier.size(22.dp))
                    Text("Connected to ${step.label}", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                }
                if (connectedActions != null) {
                    Spacer(Modifier.height(12.dp))
                    connectedActions()
                }
            }

            is ScanStep.Failed -> {
                val host = step.error.insecureHost
                Question(step.error.title)
                Spacer(Modifier.height(6.dp))
                Help(step.error.message)
                Spacer(Modifier.height(24.dp))
                if (host != null) {
                    PrimaryButton("Allow and continue", onClick = { vm.allowInsecureHost(host) })
                } else {
                    PrimaryButton("Try again", onClick = vm::retry)
                }
                QuietButton("Start over", onClick = vm::reset)
            }
        }
    }
}

@Composable
private fun Question(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, color = ZloTheme.colors.textPrimary, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Help(text: String, centered: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = ZloTheme.colors.textTertiary,
        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(16.dp),
    ) { Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
}

@Composable
private fun QuietButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(text, color = ZloTheme.colors.textSecondary)
    }
}

@Composable
private fun OrDivider() {
    val colors = ZloTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = colors.hairline)
        Text("or", style = MaterialTheme.typography.labelMedium, color = colors.textTertiary, modifier = Modifier.padding(horizontal = 14.dp))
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
