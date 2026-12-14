package com.zlo.mobile.feature.connect

import org.junit.Assert.assertEquals
import org.junit.Test

class ScanStepTest {
    private val origin = "https://studio-mac.tailabc123.ts.net:8443"

    @Test
    fun `a scan walks from camera to connected`() {
        assertEquals(ScanStep.Idle, scanStepFor(ConnectUiState()))
        assertEquals(ScanStep.Scanning, scanStepFor(ConnectUiState(scannerOpen = true)))
        assertEquals(
            ScanStep.Working("Finding studio-mac.tailabc123.ts.net:8443…"),
            scanStepFor(ConnectUiState(origin = origin, busy = ConnectBusy.PROBING)),
        )
        assertEquals(
            ScanStep.Working("Pairing with studio-mac.tailabc123.ts.net:8443…"),
            scanStepFor(ConnectUiState(origin = origin, busy = ConnectBusy.PAIRING_CODE)),
        )
        assertEquals(
            ScanStep.Connected("Studio Mac"),
            scanStepFor(ConnectUiState(origin = origin, connectedLabel = "Studio Mac")),
        )
    }

    @Test
    fun `an error wins over every other step`() {
        val error = ConnectErrorUi("Code expired", "Scan a fresh one.")
        assertEquals(
            ScanStep.Failed(error),
            scanStepFor(ConnectUiState(origin = origin, scannerOpen = true, error = error)),
        )
    }
}
