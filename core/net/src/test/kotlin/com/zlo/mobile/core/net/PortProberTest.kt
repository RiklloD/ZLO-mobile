package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.EnvironmentDescriptor
import com.zlo.mobile.core.model.RouteKind
import com.zlo.mobile.core.model.SavedRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortProberTest {
    @Test
    fun tailnetHostWithoutPortExpandsCommonTailscalePortsInPriorityOrder() {
        val candidates = PortProber.candidateOrigins("https://studio-mac.tailabc123.ts.net", hasExplicitPort = false)
        assertEquals(
            listOf(
                "https://studio-mac.tailabc123.ts.net",
                "https://studio-mac.tailabc123.ts.net:8443",
                "https://studio-mac.tailabc123.ts.net:8444",
                "https://studio-mac.tailabc123.ts.net:9443",
                "https://studio-mac.tailabc123.ts.net:10000",
                "https://studio-mac.tailabc123.ts.net:3443",
            ),
            candidates,
        )
    }

    @Test
    fun explicitPortIsRespectedWithoutProbingOtherPorts() {
        val candidates = PortProber.candidateOrigins("https://studio-mac.tailabc123.ts.net:8443", hasExplicitPort = true)
        assertEquals(listOf("https://studio-mac.tailabc123.ts.net:8443"), candidates)
    }

    @Test
    fun tailnetIpWithoutPortExpandsPrivateHttpAndHttpsPorts() {
        val candidates = PortProber.candidateOrigins("http://100.101.102.103", hasExplicitPort = false)
        assertTrue(candidates.contains("http://100.101.102.103:3000"))
        assertTrue(candidates.contains("http://100.101.102.103:3001"))
        assertTrue(candidates.contains("http://100.101.102.103:3002"))
        assertTrue(candidates.contains("https://100.101.102.103:8443"))
    }

    @Test
    fun routesForAndMergeRoutesPreserveTailnetCustomPortAndPrivateAddresses() {
        val descriptor = EnvironmentDescriptor(
            environmentId = "env-1",
            label = "Studio Mac",
            tailnetUrl = "https://studio-mac.tailabc123.ts.net:8443",
            addresses = listOf("http://100.101.102.103:3002"),
        )
        val routes = RealPairingService.routesFor("https://studio-mac.tailabc123.ts.net:8443", descriptor)
        assertEquals(
            listOf(
                SavedRoute(RouteKind.TAILNET, "https://studio-mac.tailabc123.ts.net:8443"),
                SavedRoute(RouteKind.TAILNET, "http://100.101.102.103:3002"),
            ),
            routes,
        )

        val merged = RealPairingService.mergeRoutes(
            existing = listOf(SavedRoute(RouteKind.TAILNET, "https://studio-mac.tailabc123.ts.net")),
            activeOrigin = "https://studio-mac.tailabc123.ts.net:8443",
            d = descriptor,
        )
        assertEquals("https://studio-mac.tailabc123.ts.net:8443", merged.first().url)
        assertTrue(merged.any { it.url == "http://100.101.102.103:3002" })
    }
}
