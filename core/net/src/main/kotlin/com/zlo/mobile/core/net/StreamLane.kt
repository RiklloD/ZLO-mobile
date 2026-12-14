package com.zlo.mobile.core.net

import okhttp3.Call
import java.util.UUID

/**
 * One SSE slot. ZLO caps SSE at 3 per user across desktop + web + mobile, so the app
 * holds exactly two lanes: one for the open thread, one for the inbox.
 *
 * A lane keeps one `connection_id` for its whole life and hands out monotonically
 * increasing `connection_generation`s. A new subscription [claim]s the lane: the
 * previous subscriber's in-flight call is cancelled at once and its next
 * [nextGeneration] returns null, so it stops instead of reconnecting. The server
 * likewise supersedes older generations of the same `connection_id` (HTTP 204).
 */
class StreamLane(prefix: String) {
    val connectionId: String = "$prefix-${UUID.randomUUID().toString().replace("-", "")}"

    private val lock = Any()
    private var owner = 0L
    private var generation = 0L
    private var activeCall: Call? = null

    /** Takes over the lane; returns the subscription token. */
    fun claim(): Long = synchronized(lock) {
        owner += 1
        activeCall?.cancel()
        activeCall = null
        owner
    }

    fun isCurrent(subscription: Long): Boolean = synchronized(lock) { owner == subscription }

    /** The next generation for [subscription], or null once it has been superseded or stopped. */
    fun nextGeneration(subscription: Long): Long? = synchronized(lock) {
        if (owner != subscription) null else ++generation
    }

    /** Registers the call carrying [subscription]; cancels it at once if the lane moved on. */
    fun attach(subscription: Long, call: Call): Boolean = synchronized(lock) {
        if (owner != subscription) {
            call.cancel()
            false
        } else {
            activeCall = call
            true
        }
    }

    fun detach(call: Call) = synchronized(lock) {
        if (activeCall === call) activeCall = null
    }

    /** Ends [subscription] if it still owns the lane (its collector went away). */
    fun release(subscription: Long) = synchronized(lock) {
        if (owner == subscription) {
            owner += 1
            activeCall?.cancel()
            activeCall = null
        }
    }

    /** Stops whoever holds the lane, immediately. */
    fun stop() = synchronized(lock) {
        owner += 1
        activeCall?.cancel()
        activeCall = null
    }

    val currentGeneration: Long get() = synchronized(lock) { generation }
}
