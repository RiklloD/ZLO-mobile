package com.zlo.mobile.feature.connect

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.DeviceRecord
import com.zlo.mobile.core.model.PairingCodeIssued
import com.zlo.mobile.core.ui.components.ZloPrimaryButton
import com.zlo.mobile.core.ui.components.ZloSectionHeader
import com.zlo.mobile.core.ui.components.ZloSkeletonLine
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.components.ZloTopBar
import com.zlo.mobile.core.ui.theme.ZloTheme
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DevicesScreenImpl(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val colors = ZloTheme.colors
    val pairing = container.pairingService
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val status by container.connectionStore.connectionStatus.collectAsStateWithLifecycle()
    val environments by container.connectionStore.environments.collectAsStateWithLifecycle()
    val activeId by container.connectionStore.activeEnvironmentId.collectAsStateWithLifecycle()
    val activeEnv = environments.firstOrNull { it.environmentId == activeId }
    val origin = (status as? ConnectionStatus.Live)?.activeRouteUrl ?: activeEnv?.primaryUrl

    var devices by remember(activeId) { mutableStateOf<List<DeviceRecord>?>(null) }
    var loadError by remember(activeId) { mutableStateOf<ConnectErrorUi?>(null) }
    var loading by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableLongStateOf(0L) }
    var pendingRevoke by remember(activeId) { mutableStateOf<DeviceRecord?>(null) }
    var issued by remember(activeId) { mutableStateOf<PairingCodeIssued?>(null) }
    var minting by remember(activeId) { mutableStateOf(false) }

    LaunchedEffect(refreshTick, activeId) {
        loading = true
        pairing.listDevices()
            .onSuccess {
                devices = it.filter { d -> d.revokedAt == null }.sortedWith(compareByDescending<DeviceRecord> { d -> d.current }.thenByDescending { d -> d.lastSeenAt ?: d.createdAt })
                loadError = null
            }
            .onFailure { loadError = ConnectViewModel.errorUi(it, origin) }
        loading = false
    }

    Scaffold(
        containerColor = colors.surfaceCanvas,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            ZloTopBar("Paired devices", onBack = onBack) {
                IconButton(onClick = { refreshTick++ }, enabled = !loading) {
                    Icon(Icons.Rounded.Refresh, "Refresh")
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            loadError?.let { err ->
                item {
                    Text(err.title, color = colors.danger)
                    Text(err.message, color = colors.textSecondary)
                    ZloTextButton("Try again", { refreshTick++ }, enabled = !loading)
                }
            }

            item { ZloSectionHeader(activeEnv?.let { "Access to ${it.label}" } ?: "Devices with access") }

            val list = devices
            when {
                list == null && loading -> item {
                    ZloSkeletonLine(Modifier.padding(vertical = 16.dp).fillMaxWidth(.7f))
                }
                list == null && loadError != null -> Unit
                list.isNullOrEmpty() -> item {
                    Text("No paired devices to show.", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
                }
                else -> items(list, key = { it.deviceId }) { device ->
                    DeviceRow(device = device, onRevoke = { pendingRevoke = device })
                }
            }
            item { HorizontalDivider(Modifier.padding(vertical = 12.dp), color = colors.hairline) }
            item {
                PairingCodeCard(
                    issued = issued,
                    origin = origin,
                    minting = minting,
                    onMint = {
                        minting = true
                        scope.launch {
                            pairing.mintPairingCode()
                                .onSuccess { issued = it }
                                .onFailure { snackbar.showSnackbar(ConnectViewModel.errorUi(it, origin).message) }
                            minting = false
                        }
                    },
                    onCopy = { text, what ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText(what, text))
                        scope.launch { snackbar.showSnackbar("$what copied") }
                    },
                )
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    pendingRevoke?.let { device ->
        AlertDialog(
            onDismissRequest = { pendingRevoke = null },
            title = { Text("Revoke ${device.label}?") },
            text = { Text("It loses access to this computer immediately and must pair again with a new code.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRevoke = null
                    scope.launch {
                        pairing.revokeDevice(device.deviceId)
                            .onSuccess {
                                devices = devices?.filterNot { it.deviceId == device.deviceId }
                                snackbar.showSnackbar("${device.label} revoked")
                            }
                            .onFailure { snackbar.showSnackbar(ConnectViewModel.errorUi(it, origin).message) }
                    }
                }) { Text("Revoke", color = colors.statusFailed) }
            },
            dismissButton = { TextButton(onClick = { pendingRevoke = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DeviceRow(device: DeviceRecord, onRevoke: () -> Unit) {
    val colors = ZloTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val mobile = device.os.contains("android", true) || device.os.contains("ios", true)
        Icon(
            if (mobile) Icons.Rounded.PhoneAndroid else Icons.Rounded.Computer,
            contentDescription = null,
            tint = if (device.current) MaterialTheme.colorScheme.primary else colors.textSecondary,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(device.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val seen = relativeIso(device.lastSeenAt)?.let { "Last seen $it" } ?: relativeIso(device.createdAt)?.let { "Paired $it" }
            val detail = listOfNotNull(if (device.current) "This device" else null,
                device.os.takeIf { it.isNotBlank() }, if (device.current) null else seen).joinToString(" · ")
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        if (!device.current) {
            TextButton(onClick = onRevoke) { Text("Revoke", color = colors.statusFailed) }
        }
    }
}

@Composable
private fun PairingCodeCard(
    issued: PairingCodeIssued?,
    origin: String?,
    minting: Boolean,
    onMint: () -> Unit,
    onCopy: (String, String) -> Unit,
) {
    val colors = ZloTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Pair another device", style = MaterialTheme.typography.titleMedium)
        if (issued == null) {
            Text(
                "Enter the code on the new device within 5 minutes. Only share it with someone you trust.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
        } else {
            var remaining by remember(issued) { mutableLongStateOf(secondsUntil(issued.expiresAt)) }
            LaunchedEffect(issued) {
                while (remaining > 0) {
                    delay(1_000)
                    remaining = secondsUntil(issued.expiresAt)
                }
            }
            val expired = remaining <= 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    issued.code,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                    letterSpacing = 1.sp,
                    color = if (expired) colors.textSecondary else colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onCopy(issued.code, "Code") }, enabled = !expired) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy code")
                }
            }
            Text(
                if (expired) "Expired — make a new one." else "Expires in ${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}",
                style = MaterialTheme.typography.labelMedium,
                color = if (expired) colors.statusFailed else colors.statusNeedsInput,
            )
            if (origin != null && !expired) {
                val link = "${origin.trimEnd('/')}/pair#code=${issued.code}"
                TextButton(onClick = { onCopy(link, "Pairing link") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Link, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Copy pairing link")
                }
            }
        }
        ZloPrimaryButton(if (minting) "Creating code…" else if (issued == null) "Create pairing code" else "Create another code",
            onMint, Modifier.fillMaxWidth(), enabled = !minting)
    }
}

private fun secondsUntil(iso: String): Long =
    runCatching { Duration.between(Instant.now(), Instant.parse(iso)).seconds.coerceAtLeast(0) }.getOrDefault(300L)
