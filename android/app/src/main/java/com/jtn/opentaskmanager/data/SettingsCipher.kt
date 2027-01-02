package com.jtn.opentaskmanager.data

interface SettingsCipher {
    fun encrypt(plainText: String): String

    /** Returns an empty string when the saved secret cannot be read. */
    fun decrypt(encoded: String): String
}
