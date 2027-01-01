package dev.vagcan.dash.data

import dev.vagcan.dash.core.ChannelSummaryData
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.DecodedDtcData
import dev.vagcan.dash.core.DecodedReadingData
import dev.vagcan.dash.core.GuardLimitsData
import dev.vagcan.dash.core.LinkPieceData
import dev.vagcan.dash.core.LinkReassemblerHandle
import dev.vagcan.dash.core.MobileCoreBridge
import dev.vagcan.dash.core.ProfileHandle
import dev.vagcan.dash.core.ProfileSummaryData
import dev.vagcan.dash.core.SubscriptionPriorityData
import dev.vagcan.dash.core.UnitSummaryData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread

class QrImportUrlTest {
    private val validToken = "a1b2c3"
    private val validSha256 = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
    private val upperSha256 = validSha256.uppercase()
    private val samplePath = "/p/SIMVIN00000000001"
    private val legacySamplePath = "/profile/SIMVIN00000000001"

    @Test
    fun acceptsValidPrivateLinkLocalAndLoopbackIpv4Urls() {
        val validHosts = listOf(
            "192.168.1.42",
            "10.0.0.5",
            "172.16.4.10",
            "172.31.255.1",
            "100.64.0.10",
            "169.254.1.2",
            "127.0.0.1",
        )

        for (host in validHosts) {
            // Compact QR URL without sha256 query parameter (SHA-256 delivered via X-Vagcan-Sha256 header).
            val compactRaw = "  http://$host:8765$samplePath?t=$validToken  "
            val compactResult = QrImportUrl.parse(compactRaw)
            assertTrue("expected valid compact URL for $host, got: ${compactResult.exceptionOrNull()}", compactResult.isSuccess)
            val compact = compactResult.getOrThrow()
            assertEquals(host, compact.host)
            assertEquals(8765, compact.port)
            assertEquals(validToken, compact.token)
            assertNull(compact.sha256)
            assertEquals("http://$host:8765$samplePath", compact.redactedUrl)
            assertFalse("toString must never leak token", compact.toString().contains(validToken))

            // Legacy `/profile/<VIN>` path with optional explicit sha256 query parameter remains supported.
            val raw = "  http://$host:8765$legacySamplePath?t=$validToken&sha256=$upperSha256  "
            val result = QrImportUrl.parse(raw)
            assertTrue("expected valid URL for $host, got: ${result.exceptionOrNull()}", result.isSuccess)
            val parsed = result.getOrThrow()
            assertEquals(host, parsed.host)
            assertEquals(8765, parsed.port)
            assertEquals(validToken, parsed.token)
            assertEquals(validSha256, parsed.sha256)
            assertEquals("http://$host:8765$legacySamplePath", parsed.redactedUrl)
            assertFalse("redactedUrl must omit query params", parsed.redactedUrl.contains("?"))
            assertFalse("toString must never leak token", parsed.toString().contains(validToken))
        }
    }

    @Test
    fun rejectsPublicIpsDnsSchemesWrongPathsPortsAndMalformedQueryWithoutLeakingToken() {
        val secretToken = "deadbeef"
        val invalidUrls = listOf(
            // Public IPv4 & RFC 2544 FakeIP TUN
            "http://8.8.8.8:8765$samplePath?t=$secretToken",
            "http://198.18.0.1:8765$samplePath?t=$secretToken",
            "http://100.63.255.254:8765$samplePath?t=$secretToken",
            "http://100.128.0.1:8765$samplePath?t=$secretToken",
            "http://172.32.0.1:8765$samplePath?t=$secretToken",
            "http://172.15.255.254:8765$samplePath?t=$secretToken",
            "http://192.169.1.1:8765$samplePath?t=$secretToken",
            "http://0.0.0.0:8765$samplePath?t=$secretToken",
            // Leading-zero octal ambiguity
            "http://010.0.0.1:8765$samplePath?t=$secretToken",
            // DNS hostnames
            "http://example.com:8765$samplePath?t=$secretToken",
            "http://laptop.local:8765$samplePath?t=$secretToken",
            // Wrong schemes
            "https://192.168.1.42:8765$samplePath?t=$secretToken",
            "ftp://192.168.1.42:8765$samplePath?t=$secretToken",
            // Wrong paths
            "http://192.168.1.42:8765/other?t=$secretToken",
            "http://192.168.1.42:8765/p/?t=$secretToken",
            "http://192.168.1.42:8765/p/..?t=$secretToken",
            "http://192.168.1.42:8765/profile/?t=$secretToken",
            "http://192.168.1.42:8765/profile/..?t=$secretToken",
            "http://192.168.1.42:8765$samplePath/extra?t=$secretToken",
            "http://192.168.1.42:8765$legacySamplePath/extra?t=$secretToken",
            // Missing / bad ports
            "http://192.168.1.42$samplePath?t=$secretToken",
            "http://192.168.1.42:0$samplePath?t=$secretToken",
            "http://192.168.1.42:70000$samplePath?t=$secretToken",
            // Userinfo & fragments
            "http://user:pass@192.168.1.42:8765$samplePath?t=$secretToken",
            "http://192.168.1.42:8765$samplePath?t=$secretToken#frag",
            // Missing / short / non-hex / duplicate query params
            "http://192.168.1.42:8765$samplePath?sha256=$validSha256",
            "http://192.168.1.42:8765$samplePath?t=abc",
            "http://192.168.1.42:8765$samplePath?t=gggggg",
            "http://192.168.1.42:8765$samplePath?t=$secretToken&sha256=abcd",
            "http://192.168.1.42:8765$samplePath?t=$secretToken&sha256=${"z".repeat(64)}",
            "http://192.168.1.42:8765$samplePath?t=$secretToken&t=$secretToken",
            "http://192.168.1.42:8765$samplePath?t=$secretToken&sha256=$validSha256&sha256=$validSha256",
            "http://192.168.1.42:8765$samplePath?t=$secretToken&extra=1",
            "",
        )

        for (raw in invalidUrls) {
            val result = QrImportUrl.parse(raw)
            assertTrue("expected rejection for: $raw", result.isFailure)
            val msg = result.exceptionOrNull()?.message.orEmpty()
            assertFalse("error message must never echo secret token: $msg", msg.contains(secretToken))
        }
    }

    @Test
    fun profileImporterEnforcesSizeCapRefusesRedirectsAndRedactsErrors() {
        val importer = ProfileImporter(maxBytes = 16)

        // SAF bounded stream read
        val small = byteArrayOf(1, 2, 3, 4)
        assertArrayEquals(small, importer.readFromInputStream(ByteArrayInputStream(small)).getOrThrow())
        assertTrue(importer.readFromInputStream(ByteArrayInputStream(ByteArray(0))).isFailure)
        assertTrue(importer.readFromInputStream(ByteArrayInputStream(ByteArray(17))).isFailure)

        // Loopback HTTP redirect must be refused without following and without leaking token
        val secretToken = "abcdef"
        ServerSocket(0).use { server ->
            val port = server.localPort
            val worker = thread {
                server.accept().use { socket ->
                    socket.getInputStream().read(ByteArray(1024))
                    val resp = "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:$port/other\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    socket.getOutputStream().write(resp.toByteArray())
                    socket.getOutputStream().flush()
                }
            }
            val url = "http://127.0.0.1:$port$samplePath?t=$secretToken"
            val result = importer.downloadFromLanUrl(url)
            worker.join(2_000)
            assertTrue(result.isFailure)
            val err = result.exceptionOrNull()?.message.orEmpty()
            assertTrue("expected redacted URL in error, got: $err", err.contains("http://127.0.0.1:$port$samplePath"))
            assertFalse("error must never echo token, got: $err", err.contains(secretToken))
        }

        // Compact URL picks up X-Vagcan-Sha256 response header for internal Rust verification
        ServerSocket(0).use { server ->
            val port = server.localPort
            val payload = byteArrayOf(0x1f, 0x8b.toByte(), 0x08, 0x00)
            val worker = thread {
                server.accept().use { socket ->
                    socket.getInputStream().read(ByteArray(1024))
                    val head = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/gzip\r\n" +
                        "Content-Length: ${payload.size}\r\n" +
                        "X-Vagcan-Sha256: $upperSha256\r\n" +
                        "Connection: close\r\n\r\n"
                    socket.getOutputStream().write(head.toByteArray())
                    socket.getOutputStream().write(payload)
                    socket.getOutputStream().flush()
                }
            }
            val url = "http://127.0.0.1:$port$samplePath?t=$secretToken"
            val downloaded = importer.downloadFromLanUrl(url).getOrThrow()
            worker.join(2_000)
            assertArrayEquals(payload, downloaded.bytes)
            assertEquals(validSha256, downloaded.expectedSha256)
        }

        // Compact URL without X-Vagcan-Sha256 response header must be rejected (never skip SHA-256)
        ServerSocket(0).use { server ->
            val port = server.localPort
            val payload = byteArrayOf(0x1f, 0x8b.toByte(), 0x08, 0x00)
            val worker = thread {
                server.accept().use { socket ->
                    socket.getInputStream().read(ByteArray(1024))
                    val head = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/gzip\r\n" +
                        "Content-Length: ${payload.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    socket.getOutputStream().write(head.toByteArray())
                    socket.getOutputStream().write(payload)
                    socket.getOutputStream().flush()
                }
            }
            val url = "http://127.0.0.1:$port$samplePath?t=$secretToken"
            val result = importer.downloadFromLanUrl(url)
            worker.join(2_000)
            assertTrue("expected failure when X-Vagcan-Sha256 header is missing", result.isFailure)
            assertFalse(result.exceptionOrNull()?.message.orEmpty().contains(secretToken))
        }
    }

    @Test
    fun profileRepositoryVerifiesPersistsAtomicallyAndRejectsInvalidVins() {
        val tempDir = Files.createTempDirectory("vagcan-profiles-test").toFile()
        try {
            val closedHandles = mutableListOf<String>()
            val fakeCore = FakeMobileCoreBridge(
                onClose = { vin -> closedHandles.add(vin) },
            )
            val repo = ProfileRepository(tempDir, fakeCore, clockMs = { 1_700_000_000_000L })

            // Invalid bundle rejected before touching disk
            val bad = repo.importBundle(byteArrayOf(0x00), expectedSha256 = "wrong")
            assertTrue(bad.isFailure)
            assertTrue(repo.listProfiles().isEmpty())

            // Valid bundle imported & persisted atomically
            val bytes1 = "SYNTHVIN000000001".toByteArray()
            val entry1 = repo.importBundle(bytes1, expectedSha256 = validSha256).getOrThrow()
            assertEquals("SYNTHVIN000000001", entry1.meta.vin)
            assertEquals("SYNTHVIN000000001", repo.activeVin())
            assertEquals(1, repo.listProfiles().size)

            // Import second VIN closes previous handle cleanly
            val bytes2 = "SYNTHVIN000000002".toByteArray()
            val entry2 = repo.importBundle(bytes2, expectedSha256 = validSha256).getOrThrow()
            assertEquals("SYNTHVIN000000002", entry2.meta.vin)
            assertEquals(listOf("SYNTHVIN000000001"), closedHandles)

            // Path traversal VINs rejected
            assertTrue(ProfileRepository.validateVin("../escape").isFailure)
            assertTrue(ProfileRepository.validateVin("a/b").isFailure)
            assertTrue(ProfileRepository.validateVin("a\\b").isFailure)
            assertTrue(ProfileRepository.validateVin("").isFailure)
            assertTrue(repo.selectActive("../escape").isFailure)

            // Reload from a fresh repository instance reads offline storage
            val repoReloaded = ProfileRepository(tempDir, fakeCore, clockMs = { 1_700_000_000_000L })
            val loaded = repoReloaded.loadActive().getOrThrow()
            assertNotNull(loaded)
            assertEquals("SYNTHVIN000000002", loaded!!.meta.vin)

            // Deleting active profile promotes remaining profile
            assertTrue(repoReloaded.deleteProfile("SYNTHVIN000000002").getOrThrow())
            assertEquals("SYNTHVIN000000001", repoReloaded.activeVin())
            assertEquals(1, repoReloaded.listProfiles().size)

            // Deleting last profile leaves activeVin null
            assertTrue(repoReloaded.deleteProfile("SYNTHVIN000000001").getOrThrow())
            assertNull(repoReloaded.activeVin())
            assertNull(repoReloaded.loadActive().getOrThrow())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private class FakeMobileCoreBridge(
        private val onClose: (String) -> Unit = {},
    ) : MobileCoreBridge {
        override fun guardLimits(): GuardLimitsData = GuardLimitsData(64, 32, 20, 1)
        override fun encodeHello(): ByteArray = byteArrayOf(1)
        override fun encodeUnsubscribe(sub: Int): ByteArray = byteArrayOf(2)
        override fun encodeReadDtcPdu(statusMask: Int): ByteArray = byteArrayOf(0x19, 0x02, statusMask.toByte())
        override fun encodeSubscribe(
            sub: Int,
            requestId: Int,
            responseId: Int,
            did: Int,
            periodMs: Int,
            priority: SubscriptionPriorityData,
        ): Result<ByteArray> = Result.success(byteArrayOf(3))

        override fun encodeRequest(seq: Int, requestId: Int, responseId: Int, pdu: ByteArray): Result<ByteArray> =
            Result.success(byteArrayOf(4))

        override fun newReassembler(): LinkReassemblerHandle = object : LinkReassemblerHandle {
            override fun push(chunk: ByteArray): List<LinkPieceData> = emptyList()
            override fun reset() {}
            override fun close() {}
        }

        override fun loadProfile(gzipBytes: ByteArray, expectedSha256: String?): Result<ProfileHandle> {
            val vin = gzipBytes.decodeToString()
            if (expectedSha256 == "wrong" || vin.isBlank()) {
                return Result.failure(IllegalArgumentException("invalid synthetic bundle"))
            }
            val sha = expectedSha256 ?: "0".repeat(64)
            return Result.success(
                object : ProfileHandle {
                    override fun summary(): ProfileSummaryData = ProfileSummaryData(
                        vin = vin,
                        exportedAt = "2026-12-31T14:00:00Z",
                        sourceKind = "odis",
                        project = "SYNTH",
                        language = "en",
                        faultLanguage = "en",
                        sha256 = sha,
                        unitCount = 1,
                        channelCount = 2,
                        dtcCount = 1,
                        hasDashPlan = false,
                    )

                    override fun units(): List<UnitSummaryData> = emptyList()
                    override fun channelsForUnit(requestId: Int): List<ChannelSummaryData> = emptyList()
                    override fun allChannels(): List<ChannelSummaryData> = emptyList()
                    override fun dashSeed(): DashSeedData? = null
                    override fun decodeReadingPdu(requestId: Int, did: Int, pdu: ByteArray): Result<List<DecodedReadingData>> =
                        Result.success(emptyList())

                    override fun decodeDtcPdu(requestId: Int, pdu: ByteArray): Result<List<DecodedDtcData>> =
                        Result.success(emptyList())

                    override fun close() {
                        onClose(vin)
                    }
                },
            )
        }
    }
}
