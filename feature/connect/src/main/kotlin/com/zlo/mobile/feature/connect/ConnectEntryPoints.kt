package com.zlo.mobile.feature.connect

import androidx.compose.runtime.Composable
import com.zlo.mobile.core.model.AppContainer

/**
 * First run and "add a computer": scan the computer's QR or type its Tailscale address; the
 * app finds it, pairs (Tailscale login, else a pairing code) and connects.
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
 * The Computers section: pair a computer in place (scan or address) and switch or edit the
 * paired computers.
 */
@Composable
fun ComputersScreen(
    container: AppContainer,
    onManageDevices: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenInbox: () -> Unit,
) = ComputersScreenImpl(container, onManageDevices, onOpenNotifications, onOpenInbox)
