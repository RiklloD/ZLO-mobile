package com.zlo.mobile.feature.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.DeviceRecord
import com.zlo.mobile.core.model.PairingCodeIssued
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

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

    var devices by remember { mutableStateOf<List<DeviceRecord>?>(null) }
    var loadError by remember { mutableStateOf<ConnectErrorUi?>(null) }
    var loading by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableLongStateOf(0L) }
    var pendingRevoke by remember { mutableStateOf<DeviceRecord?>(null) }
    var issued by remember { mutableStateOf<PairingCodeIssued?>(null) }
    var minting by remember { mutableStateOf(false) }

    LaunchedEffect(refreshTick, activeId) {
        loading = true
        pairing.listDevices()
            .onSuccess {
                devices = it.sortedWith(compareByDescending<DeviceRecord> { d -> d.current }.thenByDescending { d -> d.lastSeenAt ?: d.createdAt })
                loadError = null
            }
            .onFailure { loadError = ConnectViewModel.errorUi(it, origin) }
        loading = false
    }

    Scaffold(
        containerColor = colors.surfaceCanvas,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Paired Devices", style = MaterialTheme.typography.titleMedium)
                        activeEnv?.let { Text(it.label, style = MaterialTheme.typography.labelSmall, color = colors.textTertiary) }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { refreshTick++ }, enabled = !loading) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfaceCanvas),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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

            loadError?.let { err ->
                item { ErrorCard(err, onDismiss = { loadError = null }) }
            }

            item { SectionLabel("Devices with access", Modifier.padding(top = 8.dp)) }

            val list = devices
            when {
                list == null && loading -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
                list.isNullOrEmpty() -> item {
                    Text("No paired devices to show.", color = colors.textTertiary, style = MaterialTheme.typography.bodyMedium)
                }
                else -> items(list, key = { it.deviceId }) { device ->
                    DeviceRow(device = device, onRevoke = { pendingRevoke = device })
                }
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
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, colors.hairline, shape)
            .background(colors.surfaceCard, shape)
            .padding(14.dp),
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(device.label, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                if (device.current) {
                    Text(
                        "This device",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.statusDone,
                        modifier = Modifier
                            .background(colors.statusDoneBg, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            val pairedBy = when (device.pairedBy) {
                "tailnet_identity" -> "Tailscale identity"
                "one_time_code" -> "pairing code"
                "" -> null
                else -> device.pairedBy.replace('_', ' ')
            }
            val meta = listOfNotNull(
                device.os.takeIf { it.isNotBlank() },
                pairedBy?.let { "via $it" },
                device.appVersion.takeIf { it.isNotBlank() }?.let { "v$it" },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            val seen = relativeIso(device.lastSeenAt)?.let { "Last seen $it" } ?: relativeIso(device.createdAt)?.let { "Paired $it" }
            seen?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.textTertiary) }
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
    ZloCard {
        SectionLabel("Pair another device")
        if (issued == null) {
            Text(
                "Make a one-time code (valid 5 minutes) and enter it on the new device, or share the link.",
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
                    fontSize = 26.sp,
                    letterSpacing = 2.sp,
                    color = if (expired) colors.textTertiary else colors.textPrimary,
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MonoText(link, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onCopy(link, "Pairing link") }) {
                        Icon(Icons.Rounded.Link, contentDescription = "Copy pairing link")
                    }
                }
            }
        }
        Button(
            onClick = onMint,
            enabled = !minting,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            if (minting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (issued == null) "New pairing code" else "Make another code")
        }
    }
}

private fun secondsUntil(iso: String): Long =
    runCatching { Duration.between(Instant.now(), Instant.parse(iso)).seconds.coerceAtLeast(0) }.getOrDefault(300L)
