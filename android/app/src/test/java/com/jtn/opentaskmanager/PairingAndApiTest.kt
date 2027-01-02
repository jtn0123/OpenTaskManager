package com.jtn.opentaskmanager

import com.jtn.opentaskmanager.data.CertificateMismatchException
import com.jtn.opentaskmanager.data.CertificateProbe
import com.jtn.opentaskmanager.data.CompanionApi
import com.jtn.opentaskmanager.data.CompanionPing
import com.jtn.opentaskmanager.data.ControlsDisabledException
import com.jtn.opentaskmanager.data.KeyRefusedException
import com.jtn.opentaskmanager.data.PairOutcome
import com.jtn.opentaskmanager.data.PairingLink
import com.jtn.opentaskmanager.data.PairingService
import com.jtn.opentaskmanager.data.TlsPinning
import com.jtn.opentaskmanager.ui.components.OtmFormat
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingAndApiTest {
    @Test
    fun parsesQrLinkWithTokenAndCertFingerprint() {
        val sha = "a".repeat(64)
        val link = PairingLink.parse("https://192.168.1.42:8847/?t=my-secret-token&ca=$sha")
        assertEquals("https://192.168.1.42:8847", link.baseUrl)
        assertEquals("my-secret-token", link.token)
        assertEquals(sha, link.expectedCertSha256)
    }

    @Test
    fun rejectsPlainHttpForPublicHost() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            PairingLink.parse("http://example.com:8847/?t=secret")
        }
        assertEquals("Pairing requires HTTPS. Copy a new pairing link from your Mac.", error.message)
    }

    @Test
    fun rejectsPlainHttpForPrivateAndLocalHosts() {
        listOf("10.0.0.1", "192.168.0.1", "127.0.0.1", "Mac.local", "mac", "[::1]", "[fd00::1]").forEach { host ->
            val error = assertThrows(IllegalArgumentException::class.java) {
                PairingLink.parse("http://$host:8847/?t=secret")
            }
            assertEquals("Pairing requires HTTPS. Copy a new pairing link from your Mac.", error.message)
        }
    }

    @Test
    fun manualEntryAlwaysUsesHttpsIncludingPastedHttpHosts() {
        listOf("mac.local", "http://mac.local:8847/", "https://mac.local/").forEach { host ->
            val link = PairingLink.manual(host, 8847, " token ")
            assertEquals("https://mac.local:8847", link.baseUrl)
            assertEquals("token", link.token)
        }
        assertEquals("https://example.com:8847", PairingLink.manual("http://example.com", 8847, "token").baseUrl)
        assertEquals("https://[fd00::1]:8847", PairingLink.manual("http://[fd00::1]:8847/", 8847, "token").baseUrl)
    }

    @Test
    fun manualPairingRequiresTrustAndRecordsTheApprovedPin() = runTest {
        val sha = "a".repeat(64)
        val probe = CertificateProbe(sha, TlsPinning.formatFingerprint(sha), "", "TestMac")
        var authenticated = false
        val service = PairingService(
            probeCert = { probe },
            verifyPing = { settings ->
                assertEquals(sha, settings.certSha256)
                authenticated = true
                CompanionPing(hostName = "TestMac")
            },
        )
        val link = PairingLink.manual("mac.local", 8847, "token")
        val needsTrust = service.pair(link) as PairOutcome.NeedsTrust
        assertEquals(probe, needsTrust.probe)
        assertFalse(authenticated)
        val paired = service.pair(needsTrust.link, trustedFingerprint = probe.formattedFingerprint) as PairOutcome.Paired
        assertTrue(authenticated)
        assertEquals(sha, paired.settings.certSha256)
    }

    @Test
    fun pairingServiceRefusesHttpEvenWithAnApprovedPin() = runTest {
        val service = PairingService(
            probeCert = { error("HTTP must not be probed.") },
            verifyPing = { error("The token must not be sent over HTTP.") },
        )
        val error = runCatching {
            service.pair(PairingLink("http://mac.local:8847", "token"), trustedFingerprint = "a".repeat(64))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun pairingServiceRequiresAValidPinBeforeSendingTheToken() = runTest {
        val service = PairingService(verifyPing = { error("A certificate pin is required before authentication.") })
        val link = PairingLink.manual("mac.local", 8847, "token")
        val error = runCatching { service.pair(link, trustedFingerprint = "") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun manualPairingHandlesIpv6AndFormatsUnitsCleanly() {
        val ipv6 = PairingLink.manual("fd7a:115c:a1e0::1", 8847, "secret-token")
        assertEquals("https://[fd7a:115c:a1e0::1]:8847", ipv6.baseUrl)
        assertEquals("secret-token", ipv6.token)

        assertEquals("3200 MHz", OtmFormat.sensorValue(3200.0, "megahertz", null))
        assertEquals("850 MHz", OtmFormat.sensorValue(850.0, "megahertz", null))
        assertEquals("64.0%", OtmFormat.sensorValue(0.64, "fraction", null))
        assertEquals("1.25 A", OtmFormat.sensorValue(1.25, "amperes", null))
        assertEquals("Launched", OtmFormat.humanEventKind("appLaunched"))
        assertEquals("Ended", OtmFormat.humanEventKind("endedByApp"))
        assertEquals("High CPU", OtmFormat.humanEventKind("processBusy"))
    }

    @Test
    fun pairsOverPinnedSelfSignedHttpsAndCallsApi() = runTest {
        val heldCert = HeldCertificate.Builder()
            .commonName("OpenTaskManager")
            .addSubjectAlternativeName("127.0.0.1")
            .addSubjectAlternativeName("localhost")
            .build()
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(heldCert)
            .build()
        val expectedSha = TlsPinning.sha256Hex(heldCert.certificate)

        val server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory())
        server.start()
        try {
            // 1. TLS probe hits /api/v1/ping without token -> 401
            server.enqueue(MockResponse(code = 401, body = """{"ok":false,"message":"Unauthorized"}"""))
            // 2. Authenticated ping -> 200
            server.enqueue(
                MockResponse(
                    code = 200,
                    body = """{"apiVersion":1,"appVersion":"0.1.0","hostName":"TestMac","modelName":"MacBook Pro","chipName":"Apple M5 Pro","osVersion":"15.4","controlsAllowed":true,"isPaused":false}""",
                )
            )
            // 3. Overview request -> 200
            server.enqueue(
                MockResponse(
                    code = 200,
                    body = """{"apiVersion":1,"timestampMs":1700000000000,"uptimeSeconds":3600,"intervalSeconds":1,"isPaused":false,"controlsAllowed":true,"hostName":"TestMac","modelName":"MacBook Pro","chipName":"Apple M5 Pro","osVersion":"15.4","health":{"level":"ok","headline":"Healthy · CPU 12% · Mem 40%","findings":[]},"cpu":{"usage":0.12,"user":0.08,"system":0.04,"coreUsage":[0.1,0.2],"loadAverage":[1.2,1.1,1.0],"physicalCores":10,"logicalCores":10,"tiers":[]},"memory":{"physicalBytes":34359738368,"usedBytes":13743895347,"usedFraction":0.4,"pressure":"normal"},"gpus":[],"disks":[],"volumes":[],"network":[],"power":{"thermalState":"nominal","isLowPowerMode":false},"topProcesses":[],"processCount":210,"threadCount":1400,"history":{"sampleIntervalSeconds":1,"cpu":[0.1,0.12],"memory":[0.39,0.4],"gpu":[],"power":[],"diskRead":[],"diskWrite":[],"networkIn":[],"networkOut":[]},"activeTasks":{"cpuBenchmarkRunning":false,"gpuBenchmarkRunning":false,"diskSpeedRunning":false,"networkQualityRunning":false}}""",
                )
            )

            val baseUrl = server.url("/").toString().trimEnd('/')
            val link = PairingLink.parse("$baseUrl/?t=valid-token&ca=$expectedSha")
            val outcome = PairingService().pair(link)
            assertTrue(outcome is PairOutcome.Paired)
            val paired = outcome as PairOutcome.Paired
            assertEquals("TestMac", paired.settings.hostName)
            assertEquals(expectedSha, paired.settings.certSha256)

            val overview = CompanionApi.fromSettings(paired.settings).overview()
            assertEquals("TestMac", overview.hostName)
            assertEquals(0.12, overview.cpu.usage, 0.0001)
            assertEquals(210, overview.processCount)

            // 4. History, health & pause endpoints round-trip cleanly
            server.enqueue(
                MockResponse(
                    code = 200,
                    body = """{"range":"6h","available":true,"recordedSeconds":7200,"bucketSeconds":60,"points":[{"timestampMs":1700000000000,"cpu":0.22,"memory":0.55}],"events":[{"timestampMs":1700000000000,"kind":"appLaunched","name":"Safari","detail":"com.apple.Safari"}]}""",
                )
            )
            server.enqueue(
                MockResponse(
                    code = 200,
                    body = """{"sources":[{"id":"sampler","name":"System & Process Sampler","status":"healthy","detail":"Sampling live."}]}""",
                )
            )
            server.enqueue(
                MockResponse(
                    code = 200,
                    body = """{"ok":true,"message":"Paused Mac monitoring."}""",
                )
            )
            val api = CompanionApi.fromSettings(paired.settings)
            val history = api.history("6h")
            assertEquals("6h", history.range)
            assertTrue(history.available)
            assertEquals(1, history.points.size)
            assertEquals(1, history.events.size)

            val health = api.health()
            assertEquals("healthy", health.sources.first().status)

            val paused = api.setPaused(true)
            assertTrue(paused.ok)
        } finally {
            server.close()
        }
    }

    @Test
    fun rejectsMismatchedCertFingerprintAndMapsAuthErrors() = runTest {
        val heldCert = HeldCertificate.Builder()
            .commonName("OpenTaskManager")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val serverCerts = HandshakeCertificates.Builder().heldCertificate(heldCert).build()
        val server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory())
        server.start()
        try {
            server.enqueue(MockResponse(code = 401, body = """{"ok":false,"message":"Unauthorized"}"""))
            val baseUrl = server.url("/").toString().trimEnd('/')
            val wrongSha = "0".repeat(64)
            val link = PairingLink.parse("$baseUrl/?t=tok&ca=$wrongSha")
            var threwMismatch = false
            try {
                PairingService().pair(link)
            } catch (_: CertificateMismatchException) {
                threwMismatch = true
            }
            assertTrue(threwMismatch)

            // Also verify 401 and 403 mapping on CompanionApi
            val actualSha = TlsPinning.sha256Hex(heldCert.certificate)
            val client = TlsPinning.clientForPinnedFingerprint(actualSha)
            val api = CompanionApi(baseUrl, "tok", client)

            server.enqueue(MockResponse(code = 401, body = """{"ok":false,"message":"Bad token"}"""))
            var threw401 = false
            try {
                api.ping()
            } catch (_: KeyRefusedException) {
                threw401 = true
            }
            assertTrue(threw401)

            server.enqueue(MockResponse(code = 403, body = """{"ok":false,"message":"Controls disabled"}"""))
            var threw403 = false
            try {
                api.processAction(pid = 999, startTimeMs = null, action = "quit")
            } catch (_: ControlsDisabledException) {
                threw403 = true
            }
            assertTrue(threw403)
        } finally {
            server.close()
        }
    }
}
