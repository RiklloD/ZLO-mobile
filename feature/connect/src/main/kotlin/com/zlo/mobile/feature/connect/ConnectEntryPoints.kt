package com.zlo.mobile.feature.connect

import androidx.compose.runtime.Composable
import com.zlo.mobile.core.model.AppContainer

/**
 * Onboarding / add-host flow: address (typed, scanned, pasted or Local dev) → descriptor
 * probe → One-Click Tailscale Pair, pairing code, or legacy token → saved & connected.
 */
@Composable
fun ConnectScreen(
    container: AppContainer,
    initialDeepLinkUri: String? = null,
    onConnected: () -> Unit,
    onClose: (() -> Unit)? = null,
    startWithScanner: Boolean = false,
) = ConnectScreenImpl(container, initialDeepLinkUri, onConnected, onClose, startWithScanner)

/** Bottom sheet listing paired ZLO computers with live status; switch, remove, add, manage devices. */
@Composable
fun HostSwitcherSheet(
    container: AppContainer,
    onDismiss: () -> Unit,
    onAddHost: () -> Unit,
    onManageDevices: () -> Unit,
    onScanQr: () -> Unit = onAddHost,
) = HostSwitcherSheetImpl(container, onDismiss, onAddHost, onManageDevices, onScanQr)

/** Devices paired with the active computer: revoke others, mint a 5-minute pairing code. */
@Composable
fun DevicesScreen(
    container: AppContainer,
    onBack: () -> Unit,
) = DevicesScreenImpl(container, onBack)

/**
 * The Computers section: scan a computer's QR, watch the connection through, and switch or
 * edit the paired computers.
 */
@Composable
fun ComputersScreen(
    container: AppContainer,
    onEnterAddress: () -> Unit,
    onManageDevices: () -> Unit,
    onOpenInbox: () -> Unit,
) = ComputersScreenImpl(container, onEnterAddress, onManageDevices, onOpenInbox)
