package com.zlo.mobile.feature.connect

import com.zlo.mobile.core.net.RealPairingService
import com.zlo.mobile.core.net.TransportRules
import java.net.URLDecoder

/** What a person typed, pasted, scanned or opened as a deep link on the Connect screen. */
sealed interface PairingInput {
    /** A computer's origin, optionally with a one-time code or a legacy master token. */
    data class Target(
        val origin: String,
        val code: String? = null,
        val legacyToken: String? = null,
        val hasExplicitPort: Boolean = false,
    ) : PairingInput {
        override fun toString(): String =
            "Target(origin=$origin, hasExplicitPort=$hasExplicitPort, code=${code?.let { "<redacted>" }}, legacyToken=${legacyToken?.let { "<redacted>" }})"
    }

    /** Just a pairing code (`7KQ2-M9XD-4TRA`); the address comes from elsewhere. */
    data class BareCode(val code: String) : PairingInput {
        override fun toString(): String = "BareCode(<redacted>)"
    }

    data class Invalid(val reason: String) : PairingInput
}

/**
 * Parses every way a ZLO address or pairing link reaches the phone:
 *
 * - `https://host[:port]/pair#code=XXXX-XXXX-XXXX` (QR / shared link)
 * - `zlo://pair?url=https://host:8443&code=…` (also `host=`, `origin=`, `token=`)
 * - `http(s)://host:port#token=…` (legacy master-token link)
 * - bare MagicDNS names `name.tailnet.ts.net[:8443]` → `https://`
 * - raw IPs / localhost `100.x.y.z:3002`, `127.0.0.1:3000` → `http://`
 * - a bare code `7kq2m9xd4tra` → [PairingInput.BareCode]
 */
object PairingLinkParser {
    /**
     * Parses with optional fallback [knownTailnetSuffix] (e.g. `tailabc123.ts.net`), so a user
     * typing a short machine name like `studio` or `studio:8443` resolves seamlessly.
     */
    fun parse(raw: String?, knownTailnetSuffix: String? = null): PairingInput {
        val input = raw?.trim().orEmpty()
        if (input.isEmpty()) return PairingInput.Invalid("Enter your computer's Tailscale name or a pairing link.")

        if (input.startsWith("zlo:", ignoreCase = true)) return parseZloScheme(input)

        if (input.contains("://")) {
            val scheme = input.substringBefore("://").lowercase()
            if (scheme != "http" && scheme != "https") {
                return PairingInput.Invalid("Only https:// and http:// addresses are supported.")
            }
            return fromUrl(input)
        }

        // No scheme: a bare code, short machine name with known tailnet suffix, or a bare host[:port].
        if (!input.any { it == '.' || it == ':' || it == '/' || it == '#' || it == '[' }) {
            RealPairingService.normalizePairingCode(input)?.let { return PairingInput.BareCode(it) }
            if (input.equals("localhost", ignoreCase = true)) {
                return PairingInput.Target("http://localhost", hasExplicitPort = false)
            }
            val suffix = knownTailnetSuffix?.trim()?.trimStart('.')?.takeIf { it.endsWith(".ts.net") }
            if (suffix != null && isHostnameLabel(input)) {
                return fromUrl("https://$input.$suffix")
            }
            val looksLikeCode = input.contains('-') || input.contains(' ') || input.count { it.isLetterOrDigit() } in 10..14
            return if (looksLikeCode) {
                PairingInput.Invalid("A pairing code has 12 letters and digits, like 7KQ2-M9XD-4TRA.")
            } else {
                PairingInput.Invalid("Use the full Tailscale name, like name.tailnet.ts.net.")
            }
        }
        val host = hostPart(input)
        val suffix = knownTailnetSuffix?.trim()?.trimStart('.')?.takeIf { it.endsWith(".ts.net") }
        if (suffix != null && !host.contains('.') && !host.equals("localhost", ignoreCase = true) && isHostnameLabel(host)) {
            val remainder = input.substring(host.length)
            return fromUrl("https://$host.$suffix$remainder")
        }
        val scheme = if (isRawIpOrLocal(host)) "http" else "https"
        return fromUrl("$scheme://$input")
    }

    /** Applies an explicit [portOverride] (digits, e.g. `"8443"`) to a parsed [Target] if present. */
    fun withPortOverride(target: PairingInput.Target, portOverride: String): PairingInput.Target {
        val port = portOverride.trim().toIntOrNull()
        if (port == null || port !in 1..65535) return target
        val scheme = target.origin.substringBefore("://")
        val host = TransportRules.hostOf(target.origin)
        val formattedHost = if (host.contains(':')) "[$host]" else host
        val isDefault = (scheme == "https" && port == 443) || (scheme == "http" && port == 80)
        val newOrigin = if (isDefault) "$scheme://$formattedHost" else "$scheme://$formattedHost:$port"
        return target.copy(origin = newOrigin, hasExplicitPort = true)
    }

    /** Extracts a `.tailxxxx.ts.net` suffix from existing saved URLs, if any. */
    fun extractTailnetSuffix(urls: Iterable<String>): String? {
        for (url in urls) {
            val host = TransportRules.hostOf(url).lowercase()
            if (host.endsWith(".ts.net")) {
                val firstDot = host.indexOf('.')
                if (firstDot > 0) return host.substring(firstDot + 1)
            }
        }
        return null
    }

    /** Extracts the explicit port text (e.g. `"8443"`) from a URL if non-default, else null. */
    fun displayPort(origin: String): String {
        val authority = origin.substringAfter("://", origin).substringBefore('/')
        val afterBracket = if (authority.startsWith("[")) authority.substringAfter("]", "") else authority
        val port = afterBracket.substringAfter(':', "").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        return port ?: if (origin.startsWith("https://")) "443" else "80"
    }

    /** Typing helper: keeps Crockford characters, uppercases, inserts dashes → `XXXX-XXXX-XXXX`. */
    fun formatCodeInput(raw: String): String {
        val clean = raw.uppercase().filter { it in CODE_ALPHABET }.take(12)
        return clean.chunked(4).joinToString("-")
    }

    fun isCompleteCode(formatted: String): Boolean = RealPairingService.normalizePairingCode(formatted) != null

    // ------------------------------------------------------------------

    private fun fromUrl(url: String): PairingInput {
        val origin = TransportRules.normalizeOrigin(url)
            ?: return PairingInput.Invalid("That doesn't look like a computer's address.")
        val explicitPort = hasExplicitPortInUrl(url)
        val params = fragmentAndQueryParams(url)
        params["code"]?.let { rawCode ->
            val code = RealPairingService.normalizePairingCode(rawCode)
                ?: return PairingInput.Invalid("The link's pairing code is incomplete. It should look like 7KQ2-M9XD-4TRA.")
            return PairingInput.Target(origin, code = code, hasExplicitPort = explicitPort)
        }
        params["token"]?.takeIf { it.isNotBlank() }?.let {
            return PairingInput.Target(origin, legacyToken = it, hasExplicitPort = explicitPort)
        }
        return PairingInput.Target(origin, hasExplicitPort = explicitPort)
    }

    private fun hasExplicitPortInUrl(url: String): Boolean {
        val authority = url.substringAfter("://", url).split('/', '?', '#').first()
        val afterHost = if (authority.startsWith("[")) authority.substringAfter(']', "") else authority
        val port = afterHost.substringAfter(':', "")
        return port.isNotEmpty() && port.all(Char::isDigit)
    }

    private fun isHostnameLabel(s: String): Boolean =
        s.length in 2..63 &&
            s.first().isLetterOrDigit() &&
            s.last().isLetterOrDigit() &&
            s.all { it.isLetterOrDigit() || it == '-' }

    private fun parseZloScheme(input: String): PairingInput {
        val params = fragmentAndQueryParams(input)
        val address = params["url"] ?: params["origin"] ?: params["host"]
            ?: input.substringAfter("://", "").substringAfter("pair/", "").split('?', '#').first().takeIf { it.isNotBlank() }
        val code = params["code"]?.let {
            RealPairingService.normalizePairingCode(it)
                ?: return PairingInput.Invalid("The link's pairing code is incomplete.")
        }
        val token = params["token"]?.takeIf { it.isNotBlank() }
        if (address.isNullOrBlank()) {
            return code?.let { PairingInput.BareCode(it) } ?: PairingInput.Invalid("The zlo:// link has no computer address.")
        }
        return when (val target = parse(address)) {
            is PairingInput.Target -> target.copy(
                code = code ?: target.code,
                legacyToken = if (code == null) token ?: target.legacyToken else null,
            )
            is PairingInput.BareCode -> PairingInput.Invalid("The zlo:// link has no computer address.")
            is PairingInput.Invalid -> target
        }
    }

    /** `key=value` pairs from both `?query` and `#fragment` (fragment wins). */
    private fun fragmentAndQueryParams(url: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        val beforeFragment = url.substringBefore('#')
        val query = if (beforeFragment.contains('?')) beforeFragment.substringAfter('?') else ""
        val fragment = if (url.contains('#')) url.substringAfter('#') else ""
        for (part in listOf(query, fragment)) {
            part.split('&').filter { it.contains('=') }.forEach { kv ->
                val key = kv.substringBefore('=').trim().lowercase()
                val value = runCatching { URLDecoder.decode(kv.substringAfter('='), "UTF-8") }
                    .getOrDefault(kv.substringAfter('=')).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) out[key] = value
            }
        }
        return out
    }

    private fun hostPart(noScheme: String): String {
        val authority = noScheme.split('/', '?', '#').first()
        if (authority.startsWith("[")) return authority.substringAfter('[').substringBefore(']')
        return authority.substringBefore(':')
    }

    private fun isRawIpOrLocal(host: String): Boolean {
        val h = host.lowercase()
        if (h == "localhost" || h.contains(':')) return true // localhost or IPv6 literal
        val parts = h.split('.')
        return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() <= 255 }
    }

    private const val CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
}
