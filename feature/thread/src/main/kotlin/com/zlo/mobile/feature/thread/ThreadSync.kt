package com.zlo.mobile.feature.thread

import com.zlo.mobile.core.model.QueueDoc
import com.zlo.mobile.core.model.StreamStatus
import com.zlo.mobile.core.model.TaskView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform

/** How often a CLI-provider run (or an SSE-less fallback) is polled while foregrounded. */
const val CLI_POLL_INTERVAL_MS = 2_500L

/** Subagent-only refresh while the parent run itself is quiet. */
const val TASKS_POLL_INTERVAL_MS = 5_000L

/** Streaming text is coalesced to at most one transcript rebuild per window. */
const val STREAM_THROTTLE_MS = 80L

/**
 * Emits the first value immediately, then at most one value per [periodMillis],
 * always the latest. The last value is never dropped.
 */
fun <T> Flow<T>.throttleLatest(periodMillis: Long): Flow<T> =
    conflate().transform {
        emit(it)
        delay(periodMillis)
    }

enum class PollMode { NONE, FULL, TASKS_ONLY }

/**
 * CLI providers (`runtime != "ironclaw"`) run outside IronClaw's SSE loop, and a
 * 429'd stream falls back to polling: both poll timeline + queue + tasks +
 * agent requests. Polling stops the moment the thread is idle or backgrounded.
 */
fun pollModeFor(
    foreground: Boolean,
    queue: QueueDoc,
    streamStatus: StreamStatus,
    tasks: List<TaskView>,
): PollMode {
    if (!foreground) return PollMode.NONE
    if (queue.isExternalRun) return PollMode.FULL
    val liveTasks = tasks.any { it.status.isLive }
    if (streamStatus == StreamStatus.POLLING_FALLBACK && (queue.running || liveTasks)) return PollMode.FULL
    if (liveTasks) return PollMode.TASKS_ONLY
    return PollMode.NONE
}
