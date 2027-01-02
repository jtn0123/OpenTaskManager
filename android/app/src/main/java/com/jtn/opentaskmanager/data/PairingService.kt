package com.jtn.opentaskmanager.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface PairOutcome {
    data class Paired(val settings: MacConnectionSettings, val ping: CompanionPing) : PairOutcome
    data class NeedsTrust(val link: PairingLink, val probe: CertificateProbe) : PairOutcome
}

/**
 * Verifies TLS certificate pinning and the companion bearer token via `/api/v1/ping`
 * before anything is persisted.
 */
class PairingService(
    private val probeCert: suspend (String) -> CertificateProbe = { url ->
        withContext(Dispatchers.IO) { TlsPinning.probeServerCertificate(url) }
    },
    private val verifyPing: suspend (MacConnectionSettings) -> CompanionPing = { settings ->
        CompanionApi.fromSettings(settings).ping()
    },
) {
    suspend fun pair(link: PairingLink, trustedFingerprint: String? = null): PairOutcome {
        require(link.baseUrl.startsWith("https://", ignoreCase = true)) {
            "Pairing requires HTTPS. Copy a new pairing link from your Mac."
        }
        val pinnedSha: String = if (trustedFingerprint != null) {
            trustedFingerprint.trim().lowercase().replace(":", "")
        } else {
            val probe = probeCert(link.baseUrl)
            val expected = link.expectedCertSha256
            if (expected == null) {
                return PairOutcome.NeedsTrust(link = link, probe = probe)
            }
            if (!probe.sha256Hex.equals(expected, ignoreCase = true)) {
                throw CertificateMismatchException(expected = expected, actual = probe.sha256Hex)
            }
            probe.sha256Hex
        }
        require(pinnedSha.matches(Regex("[0-9a-f]{64}"))) {
            "The certificate fingerprint is invalid. Copy a new pairing link from your Mac."
        }

        val candidate = MacConnectionSettings(
            baseUrl = link.baseUrl,
            token = link.token,
            certSha256 = pinnedSha,
        )
        val ping = verifyPing(candidate)
        val finalSettings = candidate.copy(
            hostName = ping.hostName,
            modelName = ping.modelName,
            controlsAllowed = ping.controlsAllowed,
        )
        return PairOutcome.Paired(settings = finalSettings, ping = ping)
    }
}
