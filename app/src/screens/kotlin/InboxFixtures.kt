package com.zlo.mobile

import com.zlo.mobile.core.model.*
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow

internal fun inboxFixture(mode: String, base: FakeAppContainer): AppContainer {
    val sample = base.repository.inboxState.value
    val snapshot = when (mode) {
        "loading" -> InboxListResponse()
        "long" -> sample.copy(
            profiles = sample.profiles.map { it.copy(displayName = "Mobile development and release engineering") },
            rows = sample.rows.map { it.copy(title = "Review the full migration checklist for every supported device before the next release and update the rollout notes") },
        )
        else -> sample
    }
    return object : AppContainer by base {
        override val repository = object : ZloRepository by base.repository {
            override val inboxState = MutableStateFlow(snapshot)
            override val cachedInboxLoaded = MutableStateFlow(mode != "loading")
            override val pendingAgentRequests = MutableStateFlow(
                if (mode == "loading") emptyList() else base.repository.pendingAgentRequests.value,
            )

            override suspend fun refreshInbox(): Result<InboxListResponse> = when (mode) {
                "loading" -> awaitCancellation()
                "error" -> Result.failure(IllegalStateException("Offline"))
                else -> Result.success(snapshot)
            }
        }
    }
}
