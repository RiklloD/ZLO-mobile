package com.zlo.mobile.feature.connect

import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.ConnectionStore
import com.zlo.mobile.core.model.DeviceRecord
import com.zlo.mobile.core.model.EnvironmentDescriptor
import com.zlo.mobile.core.model.PairClient
import com.zlo.mobile.core.model.PairingCodeIssued
import com.zlo.mobile.core.model.PairingMethod
import com.zlo.mobile.core.model.PairingService
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ZloError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScanStepTest {
    private val origin = "https://studio-mac.tailabc123.ts.net:8443"

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a scan walks from camera to connected`() {
        assertEquals(ScanStep.Idle, scanStepFor(ConnectUiState()))
        assertEquals(ScanStep.Scanning, scanStepFor(ConnectUiState(scannerOpen = true)))
        assertEquals(
            ScanStep.Working("Finding studio-mac…"),
            scanStepFor(ConnectUiState(origin = origin, busy = ConnectBusy.PROBING)),
        )
        assertEquals(
            ScanStep.Working("Pairing with studio-mac…"),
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

    @Test
    fun `a typed address finds the computer and pairs with the Tailscale login by itself`() {
        val pairing = FakePairing(listOf(PairingMethod.TAILNET_IDENTITY, PairingMethod.ONE_TIME_CODE))
        val vm = ConnectViewModel(pairing, FakeStore(), client)

        vm.onAddressChange("studio-mac.tailabc123.ts.net")
        vm.submitAddress()

        assertEquals(listOf("tailnet"), pairing.calls)
        assertEquals(ScanStep.Connected("Studio Mac"), scanStepFor(vm.state.value))
    }

    @Test
    fun `a typed address asks for the code when one-click is not offered`() {
        val pairing = FakePairing(listOf(PairingMethod.ONE_TIME_CODE))
        val vm = ConnectViewModel(pairing, FakeStore(), client)

        vm.onAddressChange("100.101.102.103")
        vm.submitAddress()

        assertEquals(emptyList<String>(), pairing.calls)
        assertEquals(ScanStep.NeedsCode("Studio Mac"), scanStepFor(vm.state.value))

        vm.onCodeChange("7kq2m9xd4tra")
        assertEquals(listOf("code:7KQ2-M9XD-4TRA"), pairing.calls)
        assertEquals(ScanStep.Connected("Studio Mac"), scanStepFor(vm.state.value))
    }

    @Test
    fun `a refused Tailscale login falls back to the code`() {
        val pairing = FakePairing(
            listOf(PairingMethod.TAILNET_IDENTITY, PairingMethod.ONE_TIME_CODE),
            tailnetError = ZloError.Refused("not_owner", "Not the owner."),
        )
        val vm = ConnectViewModel(pairing, FakeStore(), client)

        vm.onAddressChange("studio-mac.tailabc123.ts.net")
        vm.submitAddress()

        assertEquals(ScanStep.NeedsCode("Studio Mac"), scanStepFor(vm.state.value))
    }

    @Test
    fun `an address without the Tailscale login asks for the code`() {
        val pairing = FakePairing(
            listOf(PairingMethod.TAILNET_IDENTITY, PairingMethod.ONE_TIME_CODE),
            tailnetError = ZloError.NotFound("Not found"),
        )
        val vm = ConnectViewModel(pairing, FakeStore(), client)

        vm.onAddressChange("studio-mac.tailabc123.ts.net")
        vm.submitAddress()

        assertEquals(ScanStep.NeedsCode("Studio Mac"), scanStepFor(vm.state.value))
    }

    @Test
    fun `a deep link waits for one confirm tap`() {
        val pairing = FakePairing(listOf(PairingMethod.TAILNET_IDENTITY, PairingMethod.ONE_TIME_CODE))
        val vm = ConnectViewModel(pairing, FakeStore(), client)

        vm.handleDeepLink("$origin/pair#code=7KQ2-M9XD-4TRA")

        assertEquals(emptyList<String>(), pairing.calls)
        assertEquals(ScanStep.Confirm("Studio Mac", "studio-mac.tailabc123.ts.net"), scanStepFor(vm.state.value))

        vm.confirmPairing()
        assertEquals(listOf("code:7KQ2-M9XD-4TRA"), pairing.calls)
    }

    private val client = PairClient(label = "Test phone", os = "Android", appVersion = "test")

    private class FakePairing(
        private val methods: List<PairingMethod>,
        private val tailnetError: Throwable? = null,
    ) : PairingService {
        val calls = mutableListOf<String>()
        private fun env() = SavedEnvironment("env-1", "Studio Mac", emptyList()) to "token"

        override suspend fun probeDescriptor(origin: String) =
            Result.success(EnvironmentDescriptor(environmentId = "env-1", label = "Studio Mac", pairing = methods))

        override suspend fun pairByTailnet(origin: String, client: PairClient): Result<Pair<SavedEnvironment, String>> {
            calls += "tailnet"
            return tailnetError?.let { Result.failure(it) } ?: Result.success(env())
        }

        override suspend fun pairWithCode(origin: String, code: String, client: PairClient): Result<Pair<SavedEnvironment, String>> {
            calls += "code:$code"
            return Result.success(env())
        }

        override suspend fun pairWithLegacyToken(origin: String, token: String): Result<Pair<SavedEnvironment, String>> {
            calls += "token"
            return Result.success(env())
        }

        override suspend fun listDevices(): Result<List<DeviceRecord>> = Result.success(emptyList())
        override suspend fun revokeDevice(deviceId: String): Result<Unit> = Result.success(Unit)
        override suspend fun mintPairingCode(): Result<PairingCodeIssued> = Result.failure(UnsupportedOperationException())
    }

    private class FakeStore : ConnectionStore {
        override val environments: StateFlow<List<SavedEnvironment>> = MutableStateFlow(emptyList())
        override val activeEnvironmentId: StateFlow<String?> = MutableStateFlow(null)
        override val connectionStatus: StateFlow<ConnectionStatus> = MutableStateFlow(ConnectionStatus.Disconnected)
        override suspend fun saveEnvironment(env: SavedEnvironment, token: String) = Unit
        override suspend fun setActiveEnvironment(environmentId: String) = Unit
        override suspend fun removeEnvironment(environmentId: String) = Unit
        override suspend fun getToken(environmentId: String): String? = null
        override suspend fun setAllowInsecureHost(environmentId: String, allow: Boolean) = Unit
    }
}
