package com.zlo.mobile.feature.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingLinkParserTest {
    private fun target(raw: String) = PairingLinkParser.parse(raw) as? PairingInput.Target
        ?: error("expected Target for '$raw', got ${PairingLinkParser.parse(raw)}")

    @Test
    fun httpsPairLinkWithCode() {
        assertEquals(
            PairingInput.Target("https://studio.tailabc123.ts.net", code = "7KQ2-M9XD-4TRA"),
            PairingLinkParser.parse(" https://studio.tailabc123.ts.net/pair#code=7kq2-m9xd-4tra "),
        )
        assertEquals(
            PairingInput.Target("https://box.ts.net:8443", code = "7KQ2-M9XD-4TRA", hasExplicitPort = true),
            PairingLinkParser.parse("https://Box.ts.net:8443/pair#code=7KQ2M9XD4TRA"),
        )
    }

    @Test
    fun zloSchemeLinks() {
        assertEquals(
            PairingInput.Target("https://box.ts.net:8443", code = "7KQ2-M9XD-4TRA", hasExplicitPort = true),
            PairingLinkParser.parse("zlo://pair?url=https%3A%2F%2Fbox.ts.net%3A8443&code=7KQ2-M9XD-4TRA"),
        )
        assertEquals(
            PairingInput.Target("https://studio.tail1.ts.net", code = "7KQ2-M9XD-4TRA"),
            PairingLinkParser.parse("zlo://pair?host=studio.tail1.ts.net#code=7kq2m9xd4tra"),
        )
        assertEquals(
            PairingInput.Target("http://100.101.2.3:3002", legacyToken = "abc", hasExplicitPort = true),
            PairingLinkParser.parse("zlo://pair?host=100.101.2.3:3002&token=abc"),
        )
        assertEquals(PairingInput.BareCode("7KQ2-M9XD-4TRA"), PairingLinkParser.parse("zlo://pair?code=7KQ2-M9XD-4TRA"))
        assertTrue(PairingLinkParser.parse("zlo://pair") is PairingInput.Invalid)
    }

    @Test
    fun legacyTokenLinks() {
        assertEquals(
            PairingInput.Target("http://127.0.0.1:3000", legacyToken = "t", hasExplicitPort = true),
            PairingLinkParser.parse("http://127.0.0.1:3000#a=b&token=t"),
        )
        assertEquals(
            PairingInput.Target("https://box.example", legacyToken = "t0k"),
            PairingLinkParser.parse("https://box.example#token=t0k"),
        )
    }

    @Test
    fun bareMagicDnsNamesGetHttps() {
        assertEquals(
            PairingInput.Target("https://studio-mac.tail123.ts.net:8443", hasExplicitPort = true),
            PairingLinkParser.parse("studio-mac.tail123.ts.net:8443"),
        )
        assertEquals(PairingInput.Target("https://studio.tail1.ts.net"), PairingLinkParser.parse("studio.tail1.ts.net/"))
        assertEquals(
            PairingInput.Target("https://studio.tail1.ts.net", code = "7KQ2-M9XD-4TRA"),
            PairingLinkParser.parse("studio.tail1.ts.net/pair#code=7KQ2-M9XD-4TRA"),
        )
    }

    @Test
    fun rawIpsAndLocalhostGetHttp() {
        assertEquals(PairingInput.Target("http://100.101.2.3:3002", hasExplicitPort = true), PairingLinkParser.parse("100.101.2.3:3002"))
        assertEquals(PairingInput.Target("http://127.0.0.1:3000", hasExplicitPort = true), PairingLinkParser.parse("127.0.0.1:3000"))
        assertEquals(PairingInput.Target("http://localhost:3000", hasExplicitPort = true), PairingLinkParser.parse("localhost:3000"))
        assertEquals(PairingInput.Target("http://localhost"), PairingLinkParser.parse("localhost"))
        assertEquals(PairingInput.Target("http://10.0.2.2:3000", hasExplicitPort = true), PairingLinkParser.parse("10.0.2.2:3000"))
        assertEquals(PairingInput.Target("http://[::1]:3000", hasExplicitPort = true), PairingLinkParser.parse("[::1]:3000"))
    }

    @Test
    fun bareCodes() {
        assertEquals(PairingInput.BareCode("7KQ2-M9XD-4TRA"), PairingLinkParser.parse("7kq2m9xd4tra"))
        assertEquals(PairingInput.BareCode("7KQ2-M9XD-4TRA"), PairingLinkParser.parse("7KQ2 M9XD 4TRA"))
        assertEquals(PairingInput.BareCode("7KQ2-M9XD-4TRA"), PairingLinkParser.parse("7KQ2-M9XD-4TRA"))
    }

    @Test
    fun invalidInputs() {
        assertTrue(PairingLinkParser.parse("") is PairingInput.Invalid)
        assertTrue(PairingLinkParser.parse(null) is PairingInput.Invalid)
        assertTrue(PairingLinkParser.parse("ftp://box.ts.net") is PairingInput.Invalid)
        assertTrue(PairingLinkParser.parse("https://box.ts.net/pair#code=short") is PairingInput.Invalid)
        assertTrue(PairingLinkParser.parse("7KQ2-M9XD") is PairingInput.Invalid)
        assertTrue(PairingLinkParser.parse("studio") is PairingInput.Invalid)
        assertTrue(PairingLinkParser.parse("https://user@box.ts.net") is PairingInput.Invalid)
    }

    @Test
    fun secretsAreRedactedInToString() {
        val t = target("https://box.ts.net#token=SECRET")
        assertFalse(t.toString().contains("SECRET"))
        assertFalse(PairingLinkParser.parse("7KQ2-M9XD-4TRA").toString().contains("7KQ2"))
    }

    @Test
    fun codeInputFormatting() {
        assertEquals("7KQ2", PairingLinkParser.formatCodeInput("7kq2"))
        assertEquals("7KQ2-M", PairingLinkParser.formatCodeInput("7kq2m"))
        assertEquals("7KQ2-M9XD-4TRA", PairingLinkParser.formatCodeInput("7kq2-m9xd-4tra-extra"))
        assertEquals("7KQ2-M9XD", PairingLinkParser.formatCodeInput("7k q2!m9 xd"))
        assertTrue(PairingLinkParser.isCompleteCode("7KQ2-M9XD-4TRA"))
        assertFalse(PairingLinkParser.isCompleteCode("7KQ2-M9XD-4TR"))
    }

    @Test
    fun shortNameWithKnownTailnetSuffixAndPortOverride() {
        val parsed = PairingLinkParser.parse("studio-mac", knownTailnetSuffix = "tailabc123.ts.net")
        assertEquals(
            PairingInput.Target("https://studio-mac.tailabc123.ts.net", hasExplicitPort = false),
            parsed,
        )
        val withPort = PairingLinkParser.withPortOverride(parsed as PairingInput.Target, "8443")
        assertEquals(
            PairingInput.Target("https://studio-mac.tailabc123.ts.net:8443", hasExplicitPort = true),
            withPort,
        )
        assertEquals("8443", PairingLinkParser.displayPort(withPort.origin))
        assertEquals("443", PairingLinkParser.displayPort("https://studio-mac.tailabc123.ts.net"))
        assertEquals(
            "tailabc123.ts.net",
            PairingLinkParser.extractTailnetSuffix(listOf("https://studio-mac.tailabc123.ts.net:8443")),
        )
    }
}
