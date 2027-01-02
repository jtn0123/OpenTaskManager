package com.jtn.opentaskmanager.data

import kotlinx.serialization.SerializationException

enum class ConnectionIssue(val title: String, val message: String) {
    UNREACHABLE("Can’t reach your Mac", "Check that your Mac is awake and reachable over Wi-Fi or VPN."),
    KEY_REFUSED("Pair again", "Your Mac refused this key. Disconnect in Settings and scan the new QR code."),
    CERTIFICATE("Can’t verify your Mac", "Check the certificate in Settings → Phone on your Mac."),
    NO_READINGS("Waiting for readings", "Your Mac is reachable but couldn’t provide readings. Try again in a moment."),
}

fun connectionIssue(error: Exception): ConnectionIssue = when {
    error is KeyRefusedException -> ConnectionIssue.KEY_REFUSED
    error is ApiException || error is ControlsDisabledException || error is SerializationException -> ConnectionIssue.NO_READINGS
    isCertificateFailure(error) -> ConnectionIssue.CERTIFICATE
    else -> ConnectionIssue.UNREACHABLE
}

/** What a saved [message] becomes once the Mac has answered, even with an error: it is no longer out of reach. */
fun savedIssueAfterAnswer(message: String?): ConnectionIssue? = when {
    message.isNullOrBlank() -> null
    else -> savedConnectionIssue(message)?.takeIf { it != ConnectionIssue.UNREACHABLE } ?: ConnectionIssue.NO_READINGS
}

fun savedConnectionIssue(message: String?): ConnectionIssue? = ConnectionIssue.entries.firstOrNull { it.message == message }
