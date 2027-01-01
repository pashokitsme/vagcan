package dev.vagcan.dash.data

import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Raw compressed `.vagprofile` bytes acquired from LAN HTTP download or SAF file selection,
 * ready for Rust SHA-256 + schema verification inside [ProfileRepository].
 */
data class ImportedBundleBytes(
    val bytes: ByteArray,
    val expectedSha256: String?,
    val sourceLabel: String,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (
            other is ImportedBundleBytes &&
                bytes.contentEquals(other.bytes) &&
                expectedSha256 == other.expectedSha256 &&
                sourceLabel == other.sourceLabel
            )

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + (expectedSha256?.hashCode() ?: 0)
        result = 31 * result + sourceLabel.hashCode()
        return result
    }
}

/**
 * Acquires `.vagprofile` bundle bytes from either a validated LAN QR/manual URL (blocking
 * redirects and capping downloads at 16 MiB) or an Android Storage Access Framework stream.
 *
 * All errors reference only [ParsedImportUrl.redactedUrl] and never leak `?t=` tokens.
 */
class ProfileImporter(
    private val maxBytes: Int = MAX_BUNDLE_BYTES,
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = READ_TIMEOUT_MS,
) {
    fun downloadFromLanUrl(rawUrl: String): Result<ImportedBundleBytes> {
        val parsed = QrImportUrl.parse(rawUrl).getOrElse { return Result.failure(it) }

        var connection: HttpURLConnection? = null
        return try {
            val conn = (URL(parsed.rawUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                useCaches = false
                setRequestProperty("Accept", "application/gzip, application/octet-stream")
                clientDeviceName()?.let { setRequestProperty(HEADER_VAGCAN_CLIENT, it) }
            }
            connection = conn

            val code = conn.responseCode
            if (code in 300..399) {
                return Result.failure(
                    IOException("HTTP $code redirect refused for ${parsed.redactedUrl}"),
                )
            }
            if (code != HttpURLConnection.HTTP_OK) {
                return Result.failure(
                    IOException("HTTP $code downloading ${parsed.redactedUrl}"),
                )
            }

            val declaredLength = conn.contentLengthLong
            if (declaredLength > maxBytes) {
                return Result.failure(
                    IOException("Profile download exceeds ${maxBytes / (1024 * 1024)} MiB limit (${parsed.redactedUrl})"),
                )
            }

            val headerShaRaw = conn.getHeaderField(HEADER_VAGCAN_SHA256)?.trim()
            val headerSha = if (!headerShaRaw.isNullOrEmpty()) {
                if (!isExactSha256Hex(headerShaRaw)) {
                    return Result.failure(
                        IOException("Malformed $HEADER_VAGCAN_SHA256 response header for ${parsed.redactedUrl}"),
                    )
                }
                headerShaRaw.lowercase(Locale.ROOT)
            } else {
                null
            }
            if (parsed.sha256 != null && headerSha != null && !headerSha.equals(parsed.sha256, ignoreCase = true)) {
                return Result.failure(
                    IOException("SHA-256 response header mismatch for ${parsed.redactedUrl}"),
                )
            }
            val expectedSha256 = parsed.sha256 ?: headerSha
                ?: return Result.failure(
                    IOException("Missing $HEADER_VAGCAN_SHA256 integrity header for ${parsed.redactedUrl}"),
                )

            val bytes = conn.inputStream.use { stream ->
                readBounded(stream, maxBytes)
            }.getOrElse { err ->
                val detail = sanitizeErrorDetail(err, parsed.token)
                return Result.failure(
                    IOException("Download failed for ${parsed.redactedUrl}: $detail"),
                )
            }

            Result.success(
                ImportedBundleBytes(
                    bytes = bytes,
                    expectedSha256 = expectedSha256,
                    sourceLabel = parsed.redactedUrl,
                ),
            )
        } catch (e: Exception) {
            val detail = sanitizeErrorDetail(e, parsed.token)
            Result.failure(IOException("Download failed for ${parsed.redactedUrl}: $detail"))
        } finally {
            connection?.disconnect()
        }
    }

    fun readFromInputStream(stream: InputStream): Result<ByteArray> =
        readBounded(stream, maxBytes)

    private fun readBounded(stream: InputStream, limit: Int): Result<ByteArray> {
        return try {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) {
                    return Result.failure(
                        IOException("Profile bundle exceeds maximum size of $limit bytes"),
                    )
                }
                out.write(buffer, 0, read)
            }
            if (total == 0) {
                return Result.failure(IOException("Profile bundle is empty"))
            }
            Result.success(out.toByteArray())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun sanitizeErrorDetail(error: Throwable, secretToken: String): String {
        val rawMessage = error.message?.trim().orEmpty()
        if (rawMessage.isEmpty()) return error.javaClass.simpleName
        val withoutQuery = rawMessage.substringBefore('?')
        return if (withoutQuery.contains(secretToken, ignoreCase = true)) {
            error.javaClass.simpleName
        } else {
            withoutQuery
        }
    }

    companion object {
        const val MAX_BUNDLE_BYTES = 16 * 1024 * 1024
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 15_000
        private const val HEADER_VAGCAN_SHA256 = "X-Vagcan-Sha256"
        private const val HEADER_VAGCAN_CLIENT = "X-Vagcan-Client"

        private fun clientDeviceName(): String? {
            val raw = runCatching { Build.MODEL }.getOrNull()?.trim().orEmpty()
            val clean = raw.filter { it.code in 0x20..0x7e }.trim().take(64)
            return clean.ifEmpty { null }
        }

        private fun isExactSha256Hex(value: String): Boolean =
            value.length == 64 && value.all { ch ->
                ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
            }
    }
}
