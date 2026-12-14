package com.zlo.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val ZLO_PROTOCOL_VERSION = 1

@Serializable
enum class PairingMethod {
    @SerialName("one_time_code")
    ONE_TIME_CODE,

    @SerialName("tailnet_identity")
    TAILNET_IDENTITY,

    UNKNOWN,
}

@Serializable
data class EnvironmentDescriptor(
    @SerialName("environment_id") val environmentId: String,
    val label: String,
    @SerialName("server_version") val serverVersion: String = "",
    @SerialName("protocol_version") val protocolVersion: Int = ZLO_PROTOCOL_VERSION,
    val pairing: List<PairingMethod> = emptyList(),
    @SerialName("tailnet_url") val tailnetUrl: String? = null,
    @SerialName("build_commit") val buildCommit: String? = null,
    @SerialName("self_update") val selfUpdate: Boolean = false,
    val addresses: List<String> = emptyList(),
    @SerialName("peer_links") val peerLinks: Boolean = false,
)

@Serializable
data class PairClient(
    val label: String,
    val os: String = "Android",
    @SerialName("app_version") val appVersion: String = "0.1.0",
)

@Serializable
data class PairCodeRequest(
    val code: String,
    val client: PairClient,
)

@Serializable
data class PairTailnetRequest(
    val client: PairClient,
)

@Serializable
data class PairedDevice(
    @SerialName("environment_id") val environmentId: String,
    @SerialName("device_id") val deviceId: String,
    val token: String,
)

@Serializable
data class DeviceRecord(
    @SerialName("device_id") val deviceId: String,
    val label: String,
    val os: String = "",
    @SerialName("app_version") val appVersion: String = "",
    @SerialName("paired_by") val pairedBy: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("revoked_at") val revokedAt: String? = null,
    val current: Boolean = false,
)

@Serializable
data class DeviceListResponse(
    val devices: List<DeviceRecord> = emptyList(),
)

@Serializable
data class PairingCodeIssued(
    val code: String,
    @SerialName("expires_at") val expiresAt: String,
)

@Serializable
enum class RouteKind {
    TAILNET,
    DIRECT,
    LOCAL_DEV,
}

@Serializable
data class SavedRoute(
    val kind: RouteKind,
    val url: String,
)

@Serializable
data class SavedEnvironment(
    val environmentId: String,
    val label: String,
    val routes: List<SavedRoute>,
    val deviceId: String? = null,
    val legacyToken: Boolean = false,
    val serverVersion: String? = null,
    val lastConnectedAt: Long? = null,
    val allowInsecureLocal: Boolean = false,
) {
    val primaryUrl: String?
        get() = routes.firstOrNull { it.kind == RouteKind.TAILNET }?.url
            ?: routes.firstOrNull()?.url
}

@Serializable
data class PeerLinkSummary(
    @SerialName("environment_id") val environmentId: String,
    val label: String,
    val urls: List<String> = emptyList(),
    val access: String = "operate",
    val preference: String = "normal",
    val revoked: Boolean = false,
)

@Serializable
data class PeerLinksResponse(
    val links: List<PeerLinkSummary> = emptyList(),
)

sealed interface ConnectionStatus {
    data object Disconnected : ConnectionStatus
    data class Connecting(val environmentLabel: String) : ConnectionStatus
    data class Live(
        val environment: SavedEnvironment,
        val activeRouteUrl: String,
    ) : ConnectionStatus

    data class Reconnecting(
        val environment: SavedEnvironment,
        val attempt: Int,
        val delaySeconds: Int,
        val reason: String? = null,
    ) : ConnectionStatus

    data class AuthError(
        val environment: SavedEnvironment,
        val message: String,
    ) : ConnectionStatus

    data class Error(
        val environment: SavedEnvironment?,
        val message: String,
    ) : ConnectionStatus
}
