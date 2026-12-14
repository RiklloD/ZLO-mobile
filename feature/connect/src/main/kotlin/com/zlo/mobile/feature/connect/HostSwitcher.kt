package com.zlo.mobile.feature.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import com.zlo.mobile.core.net.SmartPairingCapable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.RouteKind
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.ui.components.ProfileMonogram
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = ZloTheme.colors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceCard,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("ZLO computers", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
            Text(
                "Switch which computer this phone monitors.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(4.dp))

            HostList(container = container, onSelected = onDismiss)

            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onScanQr,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Scan QR")
                }
                OutlinedButton(
                    onClick = onAddHost,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Host")
                }
            }
            OutlinedButton(
                onClick = onManageDevices,
                enabled = activeId != null,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Devices, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Manage Paired Devices")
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
    onSelected: () -> Unit = {},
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
            Text("No computers paired yet.", color = colors.textTertiary, modifier = Modifier.padding(vertical = 16.dp))
        }

        environments.forEach { env ->
            val isActive = env.environmentId == activeId
            HostRow(
                env = env,
                isActive = isActive,
                status = if (isActive) status else null,
                onSelect = {
                    scope.launch {
                        if (!isActive) store.setActiveEnvironment(env.environmentId)
                        onSelected()
                    }
                },
                onEditRoute = {
                    editingRouteEnv = env
                    routeInput = env.primaryUrl.orEmpty()
                    routeError = null
                },
                onRemove = { pendingRemoval = env },
            )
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
                            routeError = "Route update is unavailable."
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
                ) { Text(if (routeSaving) "Verifying…" else "Save & Verify") }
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
                    "This phone forgets the computer and its device token. To revoke the token on the computer too, " +
                        "use Manage Paired Devices there (or from another device) first.",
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
    status: ConnectionStatus?,
    onSelect: () -> Unit,
    onEditRoute: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = ZloTheme.colors
    val shape = RoundedCornerShape(16.dp)
    val routeUrl = (status as? ConnectionStatus.Live)?.activeRouteUrl ?: env.primaryUrl.orEmpty()
    val routeKind = env.routes.firstOrNull { it.url == routeUrl }?.kind
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isActive) 1.dp else 0.5.dp,
                color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else colors.hairline,
                shape = shape,
            )
            .background(if (isActive) colors.surfaceElevated else colors.surfaceCard, shape)
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProfileMonogram(name = env.label, size = 40.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusDot(statusColorFor(status, isActive, colors))
                Text(
                    env.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isActive) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Active", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                }
            }
            MonoText(routeUrl.removePrefix("https://").removePrefix("http://"))
            val meta = listOfNotNull(
                if (isActive) statusLabelFor(status) else null,
                routeKind?.let { kindLabel(it) },
                env.serverVersion?.let { "ZLO $it" },
                if (env.legacyToken) "legacy token" else null,
            ).joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.labelSmall, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onEditRoute) {
            Icon(Icons.Rounded.Tune, contentDescription = "Change port for ${env.label}", tint = colors.textTertiary)
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove ${env.label}", tint = colors.textTertiary)
        }
    }
}

private fun kindLabel(kind: RouteKind) = when (kind) {
    RouteKind.TAILNET -> "Tailnet"
    RouteKind.DIRECT -> "Direct"
    RouteKind.LOCAL_DEV -> "Local dev"
}
