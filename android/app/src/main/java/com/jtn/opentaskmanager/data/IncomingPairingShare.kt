package com.jtn.opentaskmanager.data

/** A launch share is consumed only on the original creation, never on restoration. */
fun incomingPairingShare(
    isRecreation: Boolean,
    action: String?,
    mimeType: String?,
    text: String?,
): String? = if (!isRecreation && action == "android.intent.action.SEND" && mimeType == "text/plain") {
    text?.trim()?.takeIf { it.isNotEmpty() }
} else null
