package dev.vagcan.dash.data

import java.net.URI
import java.util.Locale

/**
 * Validated local-network `.vagprofile` transfer URL produced by `vagcan export-profile --qr`.
 *
 * Always log and display [redactedUrl] (never [rawUrl] or [token]) so the secret transfer token
 * cannot leak into logs, crash reports, or UI error banners.
 */
data class ParsedImportUrl(
    val rawUrl: String,
    val host: String,
    val port: Int,
    val token: String,
    val sha256: String?,
    val redactedUrl: String,
) {
    override fun toString(): String = "ParsedImportUrl($redactedUrl)"
}

/**
 * Strict validator for local-network `.vagprofile` transfer URLs:
 * `http://<private-or-shared-or-linklocal-or-loopback-ipv4>:<port>/p/<VIN>?t=<4..32-hex>`
 * (both `/p/<VIN>` and legacy `/profile/<VIN>` paths are accepted, and an optional
 * `&sha256=<64-hex>` parameter is also accepted while normal transfers carry the SHA-256
 * digest in the `X-Vagcan-Sha256` HTTP response header).
 *
 * Rejects public IPv4 addresses, RFC 2544 TUN ranges, DNS hostnames, non-HTTP schemes, unexpected
 * paths, userinfo, fragments, and missing/duplicate/non-hex query parameters without ever echoing
 * the secret `t=` token in error messages.
 */
object QrImportUrl {
    const val EXPECTED_PATH_PREFIX = "/p/"
    private val ACCEPTED_PATH_PREFIXES = listOf("/p/", "/profile/")
    private const val MIN_TOKEN_HEX_LENGTH = 4
    private const val MAX_TOKEN_HEX_LENGTH = 32
    private const val SHA256_HEX_LENGTH = 64
    private const val MAX_PROFILE_NAME_LENGTH = 32

    fun parse(raw: String): Result<ParsedImportUrl> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Import URL is empty"))
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("Import URL is malformed"))
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http") {
            return Result.failure(
                IllegalArgumentException("Import URL must use http:// on a local network"),
            )
        }

        if (uri.rawFragment != null) {
            return Result.failure(IllegalArgumentException("Import URL must not include a fragment"))
        }

        if (uri.rawUserInfo != null) {
            return Result.failure(IllegalArgumentException("Import URL must not include credentials"))
        }

        val authority = uri.rawAuthority
            ?: return Result.failure(IllegalArgumentException("Import URL is missing host and port"))
        if (authority.contains('@')) {
            return Result.failure(IllegalArgumentException("Import URL must not include credentials"))
        }

        val colonIndex = authority.indexOf(':')
        if (colonIndex <= 0 || colonIndex != authority.lastIndexOf(':')) {
            return Result.failure(
                IllegalArgumentException("Import URL must include a literal IPv4 host and explicit port"),
            )
        }

        val host = authority.substring(0, colonIndex)
        val portText = authority.substring(colonIndex + 1)

        val octets = parseStrictIpv4(host)
            ?: return Result.failure(
                IllegalArgumentException("Import URL host must be a literal local IPv4 address"),
            )
        if (!isAllowedLanIpv4(octets)) {
            return Result.failure(
                IllegalArgumentException(
                    "Unreachable host $host — use a local network IPv4 address",
                ),
            )
        }

        val port = parsePort(portText)
            ?: return Result.failure(IllegalArgumentException("Import URL port must be in 1..65535"))

        val rawPath = uri.rawPath.orEmpty()
        val (matchedPrefix, profileName) = parseProfilePath(rawPath)
            ?: return Result.failure(
                IllegalArgumentException("Import URL path must be $EXPECTED_PATH_PREFIX<VIN>"),
            )

        val rawQuery = uri.rawQuery
            ?: return Result.failure(IllegalArgumentException("Import URL is missing required query parameters"))

        val params = parseStrictQuery(rawQuery)
            ?: return Result.failure(
                IllegalArgumentException("Import URL query parameters are malformed or duplicated"),
            )

        val token = params["t"]
            ?: return Result.failure(IllegalArgumentException("Import URL is missing transfer token"))
        val sha256Raw = params["sha256"]

        val expectedParamCount = if (sha256Raw != null) 2 else 1
        if (params.size != expectedParamCount) {
            return Result.failure(IllegalArgumentException("Import URL contains unexpected query parameters"))
        }

        if (!isHexInRange(token, MIN_TOKEN_HEX_LENGTH, MAX_TOKEN_HEX_LENGTH)) {
            return Result.failure(
                IllegalArgumentException("Import URL transfer token must be $MIN_TOKEN_HEX_LENGTH–$MAX_TOKEN_HEX_LENGTH hex characters"),
            )
        }
        val sha256 = if (sha256Raw != null) {
            if (!isExactHex(sha256Raw, SHA256_HEX_LENGTH)) {
                return Result.failure(IllegalArgumentException("Import URL sha256 digest must be 64 hex characters"))
            }
            sha256Raw.lowercase(Locale.ROOT)
        } else {
            null
        }

        val redactedUrl = "http://$host:$port$matchedPrefix$profileName"
        val normalizedRaw = if (sha256 != null) {
            "$redactedUrl?t=$token&sha256=$sha256"
        } else {
            "$redactedUrl?t=$token"
        }
        return Result.success(
            ParsedImportUrl(
                rawUrl = normalizedRaw,
                host = host,
                port = port,
                token = token,
                sha256 = sha256,
                redactedUrl = redactedUrl,
            ),
        )
    }

    private fun parseStrictIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3) return null
            if (part.length > 1 && part[0] == '0') return null
            if (!part.all { it in '0'..'9' }) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }

    private fun isAllowedLanIpv4(octets: IntArray): Boolean {
        val o0 = octets[0]
        val o1 = octets[1]
        return when {
            o0 == 10 -> true // RFC 1918 10.0.0.0/8
            o0 == 172 && o1 in 16..31 -> true // RFC 1918 172.16.0.0/12
            o0 == 192 && o1 == 168 -> true // RFC 1918 192.168.0.0/16
            o0 == 100 && o1 in 64..127 -> true // RFC 6598 shared address space 100.64.0.0/10
            o0 == 169 && o1 == 254 -> true // RFC 3927 link-local 169.254.0.0/16
            o0 == 127 -> true // RFC 1122 loopback 127.0.0.0/8
            else -> false
        }
    }

    private fun parsePort(portText: String): Int? {
        if (portText.isEmpty() || portText.length > 5) return null
        if (portText.length > 1 && portText[0] == '0') return null
        if (!portText.all { it in '0'..'9' }) return null
        val port = portText.toIntOrNull() ?: return null
        return port.takeIf { it in 1..65535 }
    }

    private fun parseStrictQuery(rawQuery: String): Map<String, String>? {
        if (rawQuery.isEmpty()) return null
        val result = LinkedHashMap<String, String>()
        for (segment in rawQuery.split('&')) {
            if (segment.isEmpty()) return null
            val eq = segment.indexOf('=')
            if (eq <= 0 || eq != segment.lastIndexOf('=')) return null
            val key = segment.substring(0, eq)
            val value = segment.substring(eq + 1)
            if (value.isEmpty()) return null
            if (result.containsKey(key)) return null
            result[key] = value
        }
        return result
    }

    private fun parseProfilePath(rawPath: String): Pair<String, String>? {
        val prefix = ACCEPTED_PATH_PREFIXES.firstOrNull { rawPath.startsWith(it) } ?: return null
        val name = rawPath.removePrefix(prefix)
        if (name.isEmpty() || name.length > MAX_PROFILE_NAME_LENGTH) return null
        if (!name.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }) {
            return null
        }
        return prefix to name
    }

    private fun isHexInRange(value: String, minLength: Int, maxLength: Int): Boolean =
        value.length in minLength..maxLength && value.all { ch ->
            ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
        }

    private fun isExactHex(value: String, expectedLength: Int): Boolean =
        isHexInRange(value, expectedLength, expectedLength)
}
