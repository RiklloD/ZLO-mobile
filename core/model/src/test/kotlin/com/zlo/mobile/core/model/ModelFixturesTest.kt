package com.zlo.mobile.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelFixturesTest {
    private val json = ZloJson.instance

    @Test
    fun decodesLiveEnvironmentDescriptorFixture() {
        val raw = """
            {
              "environment_id": "98f9a4cd-dda6-4f74-b5d0-664ad6f7bcee",
              "label": "Studio Mac",
              "server_version": "1.2.0",
              "protocol_version": 1,
              "pairing": ["one_time_code", "tailnet_identity"],
              "tailnet_url": "https://studio-mac.tail123.ts.net:8443",
              "build_commit": "10a2eb161797d347200c41d467b98f43b8bbb08f",
              "self_update": true,
              "addresses": ["http://100.101.102.103:3002"],
              "peer_links": true,
              "future_field": "ignored"
            }
        """.trimIndent()
        val d = json.decodeFromString<EnvironmentDescriptor>(raw)
        assertEquals("98f9a4cd-dda6-4f74-b5d0-664ad6f7bcee", d.environmentId)
        assertEquals(1, d.protocolVersion)
        assertEquals(listOf(PairingMethod.ONE_TIME_CODE, PairingMethod.TAILNET_IDENTITY), d.pairing)
        assertEquals(listOf("http://100.101.102.103:3002"), d.addresses)
        assertTrue(d.peerLinks)
    }

    @Test
    fun decodesLiveInboxFixtureAndUnknownEnumValuesGracefully() {
        val raw = """
            {
              "last_used_profile_id": "zlo-mobile",
              "profiles": [
                {
                  "display_name": "zlo mobile",
                  "folder": "/Users/me/Dev/ZLO mobile",
                  "git_branch": "main",
                  "last_used_at": 1797247295257,
                  "profile_id": "zlo-mobile",
                  "section": "Dev"
                }
              ],
              "rows": [
                {
                  "automation": false,
                  "engines": [
                    {"model": "gemini-4-neon", "provider": "antigravity", "runtime_id": "antigravity"},
                    {"model": "claude-fable-5-2", "provider": "claude-cli", "runtime_id": "claude-cli"}
                  ],
                  "last_activity_at": 1797247069213,
                  "profile_id": "zlo-mobile",
                  "state": "working",
                  "status": "working",
                  "thread_id": "d6f10cf3-428c-52aa-8010-cd9573744bfe",
                  "working_since": 1797247069290
                }
              ]
            }
        """.trimIndent()
        val inbox = json.decodeFromString<InboxListResponse>(raw)
        assertEquals("zlo-mobile", inbox.lastUsedProfileId)
        assertEquals(1, inbox.rows.size)
        assertEquals(InboxState.WORKING, inbox.rows[0].state)
        assertEquals(InboxStatus.WORKING, inbox.rows[0].status)
        assertEquals(2, inbox.rows[0].engines.size)
        assertEquals("Dev", inbox.profiles[0].section)
    }

    @Test
    fun decodesLiveQueueAndExternalRunDetection() {
        val cliQueue = json.decodeFromString<QueueDoc>(
            """
            {
              "activeRunId": "c10664e3-7af4-4f19-b27c-bb538cc4aece",
              "compacting": false,
              "held": false,
              "holdReason": null,
              "items": [],
              "running": true,
              "runtime": "antigravity",
              "threadId": "d6f10cf3-428c-52aa-8010-cd9573744bfe"
            }
            """.trimIndent(),
        )
        assertTrue(cliQueue.isExternalRun)
        assertNull(cliQueue.holdReason)

        val nativeQueue = cliQueue.copy(runtime = "ironclaw")
        assertFalse(nativeQueue.isExternalRun)
    }

    @Test
    fun submitAckLandedMatchesZloClientRules() {
        val steered = SubmitAck(outcome = "deferred_busy", delivery = SubmitDelivery.STEERED)
        assertEquals(LandedDelivery.STEERED, steered.landed())

        val waiting = SubmitAck(
            outcome = "deferred_busy",
            delivery = SubmitDelivery.STEERED,
            waitingForTurn = true,
        )
        assertEquals(LandedDelivery.STEERED_WAITING, waiting.landed())

        val queued = SubmitAck(outcome = "deferred_busy", delivery = SubmitDelivery.QUEUED)
        assertEquals(LandedDelivery.QUEUED, queued.landed())

        val refused = SubmitAck(outcome = "rejected_busy")
        assertEquals(LandedDelivery.REFUSED, refused.landed())

        val olderGateway = SubmitAck(outcome = "deferred_busy")
        assertEquals(LandedDelivery.UNCONFIRMED, olderGateway.landed())
    }
}
