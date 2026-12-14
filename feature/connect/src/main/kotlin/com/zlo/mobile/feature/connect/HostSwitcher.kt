package com.zlo.mobile.feature.connect

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.net.SmartPairingCapable
import com.zlo.mobile.core.ui.components.ZloSheet
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HostSwitcherSheetImpl(
    container: AppContainer,
    onDismiss: () -> Unit,
    onAddHost: () -> Unit,
    onManageDevices: () -> Unit,
    onScanQr: () -> Unit = onAddHost,
) {
    val activeId by container.connectionStore.activeEnvironmentId.collectAsStateWithLifecycle()
    ZloSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text("Switch computer", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            HostList(container, onSelected = onDismiss)
            HorizontalDivider(color = ZloTheme.colors.hairline)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ZloTextButton("Pair a computer", onAddHost)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onScanQr) { Icon(Icons.Rounded.QrCodeScanner, "Scan QR code") }
                IconButton(onClick = onManageDevices, enabled = activeId != null) {
                    Icon(Icons.Rounded.Devices, "Paired devices")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * The paired computers with live status: tap to switch, change address or port, remove.
 * Shared by the host switcher sheet and the Computers section.
 */
@Composable
internal fun HostList(
    container: AppContainer,
    onSelected: (() -> Unit)? = null,
) {
    val store = container.connectionStore
    val environments by store.environments.collectAsStateWithLifecycle()
    val activeId by store.activeEnvironmentId.collectAsStateWithLifecycle()
    val status by store.connectionStatus.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pendingRemoval by remember { mutableStateOf<SavedEnvironment?>(null) }
    var editingRouteEnv by remember { mutableStateOf<SavedEnvironment?>(null) }
    var routeInput by remember { mutableStateOf("") }
    var routeSaving by remember { mutableStateOf(false) }
    var routeError by remember { mutableStateOf<String?>(null) }
    val colors = ZloTheme.colors

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (environments.isEmpty()) {
            Text("No computers paired yet.", color = colors.textSecondary, modifier = Modifier.padding(vertical = 16.dp))
        }

        environments.forEach { env ->
            val isActive = env.environmentId == activeId
            HostRow(
                env = env,
                isActive = isActive,
                manage = onSelected == null,
                status = if (isActive) status else null,
                onSelect = {
                    scope.launch {
                        if (!isActive) store.setActiveEnvironment(env.environmentId)
                        onSelected?.invoke()
                    }
                },
                onEditRoute = {
                    editingRouteEnv = env
                    routeInput = env.primaryUrl.orEmpty()
                    routeError = null
                },
                onRemove = { pendingRemoval = env },
            )
            if (isActive && onSelected == null && (status is ConnectionStatus.Error || status is ConnectionStatus.AuthError)) {
                Text(if (status is ConnectionStatus.AuthError) "Scan a new QR code below to restore access."
                    else "Check that ZLO is running and Tailscale is connected on both devices.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
            }
        }
    }

    editingRouteEnv?.let { env ->
        AlertDialog(
            onDismissRequest = { if (!routeSaving) editingRouteEnv = null },
            title = { Text("Change address or port") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Enter the new Tailscale address or port for ${env.label} (e.g. https://mac.tailnet.ts.net:8443).",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    OutlinedTextField(
                        value = routeInput,
                        onValueChange = { routeInput = it; routeError = null },
                        singleLine = true,
                        enabled = !routeSaving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    routeError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = colors.statusFailed)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !routeSaving && routeInput.isNotBlank(),
                    onClick = {
                        val parsed = PairingLinkParser.parse(routeInput)
                        val origin = (parsed as? PairingInput.Target)?.origin
                        if (origin == null) {
                            routeError = (parsed as? PairingInput.Invalid)?.reason ?: "Invalid address."
                            return@TextButton
                        }
                        val smart = container.pairingService as? SmartPairingCapable
                        if (smart == null) {
                            routeError = "Can’t change the address right now."
                            return@TextButton
                        }
                        routeSaving = true
                        scope.launch {
                            smart.addOrPrioritizeRoute(env.environmentId, origin)
                                .onSuccess {
                                    routeSaving = false
                                    editingRouteEnv = null
                                    store.setActiveEnvironment(env.environmentId)
                                }
                                .onFailure { e ->
                                    routeSaving = false
                                    routeError = e.message ?: "Could not reach ZLO at $origin."
                                }
                        }
                    },
                ) { Text(if (routeSaving) "Verifying…" else "Verify and save") }
            },
            dismissButton = {
                TextButton(enabled = !routeSaving, onClick = { editingRouteEnv = null }) { Text("Cancel") }
            },
        )
    }

    pendingRemoval?.let { env ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Remove ${env.label}?") },
            text = {
                Text(
                    "This only removes the computer from this phone. To end access on the computer too, revoke this phone in Paired devices on another device first.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemoval = null
                    scope.launch { store.removeEnvironment(env.environmentId) }
                }) { Text("Remove", color = colors.statusFailed) }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HostRow(
    env: SavedEnvironment,
    isActive: Boolean,
    manage: Boolean,
    status: ConnectionStatus?,
    onSelect: () -> Unit,
    onEditRoute: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = ZloTheme.colors
    val url = (status as? ConnectionStatus.Live)?.activeRouteUrl ?: env.primaryUrl.orEmpty()
    var menu by remember(env.environmentId) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = !manage || !isActive, onClick = onSelect)
            .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Computer, null, tint = colors.textSecondary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(env.label, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium)
                    if (isActive) Icon(Icons.Rounded.Check, "Selected", Modifier.size(16.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusDot(statusColorFor(status, isActive, colors), size = 7.dp)
                    Text(if (isActive) statusLabelFor(status) else "Paired", color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall)
                }
                Text(url.removePrefix("https://").removePrefix("http://"), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            }
        }
        if (manage) Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreHoriz, "Manage ${env.label}", tint = colors.textSecondary)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = colors.surfaceElevated) {
                DropdownMenuItem(text = { Text("Change address or port") }, onClick = { menu = false; onEditRoute() })
                DropdownMenuItem(text = { Text("Remove computer", color = colors.danger) }, onClick = { menu = false; onRemove() })
            }
        }
    }
}
