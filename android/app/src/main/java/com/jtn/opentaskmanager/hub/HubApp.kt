package com.jtn.opentaskmanager.hub

import android.content.pm.PackageManager

/**
 * Recognizes Justin's `com.jtn.hub` launcher app by its signing certificate SHA-256,
 * matching PVE Monitor and dsdr.
 */
internal object HubApp {
    private val PACKAGES = setOf("com.jtn.hub", "com.jtn.hub.debug")
    private const val CERTIFICATE = "9a3ba1fbd81f962ff3fa5eed02b641f724e8efb9e4b3089aa6cc0077628ebdb5"

    fun isHub(packages: PackageManager, caller: String?): Boolean = isHub(caller) { name, cert ->
        packages.hasSigningCertificate(name, cert, PackageManager.CERT_INPUT_SHA256)
    }

    internal fun isHub(caller: String?, signedWith: (String, ByteArray) -> Boolean): Boolean =
        caller != null && caller in PACKAGES && signedWith(caller, hexToBytes(CERTIFICATE))

    private fun hexToBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { idx ->
        hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
    }
}
