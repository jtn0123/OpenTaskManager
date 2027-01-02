package com.jtn.opentaskmanager.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.util.Base64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun TestScope.store(cipher: SettingsCipher = ReversibleCipher): Pair<SettingsStore, File> {
        val file = File(temporary.newFolder(), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
        return SettingsStore(dataStore, cipher) to file
    }

    @Test fun roundTripAndEncryptedSecrets() = runTest {
        val (store, file) = store()
        val connection = MacConnectionSettings("https://192.0.2.1:8847", "test-bearer-secret", "a".repeat(64), "Test Mac", "Model", true)
        val alerts = AlertSettings(true, 15, false, 75, false, false, false)
        val wireGuard = WireGuardSettings(true, "Test profile", "test-private-config")
        store.saveConnection(connection)
        store.saveAlerts(alerts)
        store.saveTheme(ThemeMode.LIGHT)
        store.saveWireGuard(wireGuard)
        assertEquals(connection, store.currentConnection())
        assertEquals(alerts, store.currentAlerts())
        assertEquals(ThemeMode.LIGHT, store.themeFlow.first())
        assertEquals(wireGuard, store.currentWireGuard())
        assertTrue(store.isPairedQuick())
        assertTrue(store.usesWireGuardQuick())
        val bytes = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(bytes.contains(connection.token))
        assertFalse(bytes.contains(wireGuard.configText))
        assertTrue(bytes.contains(ReversibleCipher.encrypt(connection.token)))
        assertTrue(bytes.contains(ReversibleCipher.encrypt(wireGuard.configText)))
    }

    @Test fun disconnectClearsCacheAlertsAndHomeNetworks() = runTest {
        val (store) = store()
        store.saveConnection(MacConnectionSettings("https://192.0.2.1", "token"))
        store.saveWireGuard(WireGuardSettings(true, "Test", "config"))
        store.rememberHomeNetwork("test-network")
        store.setActiveAlertKeys(setOf("offline", "cpu"))
        store.saveCachedOverview(CompanionOverview(), nowMs = 10)
        store.saveCachedError("error")
        assertTrue(store.isHomeNetwork("test-network"))
        assertEquals(setOf("offline", "cpu"), store.getActiveAlertKeys())
        assertEquals("error", store.currentCachedOverview().lastError)
        store.disconnect()
        assertEquals(MacConnectionSettings(), store.currentConnection())
        assertEquals(CachedOverviewSnapshot(), store.currentCachedOverview())
        assertTrue(store.getActiveAlertKeys().isEmpty())
        assertFalse(store.isHomeNetwork("test-network"))
        assertFalse(store.isPairedQuick())
    }

    @Test fun cacheThrottleAndErrorBypass() = runTest {
        val (store) = store()
        val first = CompanionOverview(timestampMs = 1)
        val second = first.copy(timestampMs = 2)
        assertTrue(store.saveCachedOverview(first, nowMs = 30_000))
        assertFalse(store.saveCachedOverview(second, lastPersistMs = 30_000, nowMs = 59_999))
        assertEquals(first, store.currentCachedOverview().overview)
        assertTrue(store.saveCachedOverview(second, lastPersistMs = 30_000, nowMs = 60_000))
        store.saveCachedError("friendly error")
        assertTrue(store.saveCachedOverview(first, lastPersistMs = 60_000, nowMs = 60_001))
        assertEquals(CachedOverviewSnapshot(first, 60_001), store.currentCachedOverview())
    }

    @Test fun savedReadingCannotReplaceCache() = runTest {
        val (store) = store()
        val live = CompanionOverview(timestampMs = 1)
        store.saveCachedOverview(live, nowMs = 100)
        assertFalse(store.saveCachedOverview(live.copy(sampleAgeSeconds = 60.0), nowMs = 200))
        assertEquals(CachedOverviewSnapshot(live, 100), store.currentCachedOverview())
    }

    @Test fun unreadableCipherLeavesConnectionUnpaired() = runTest {
        val cipher = object : SettingsCipher {
            override fun encrypt(plainText: String) = ReversibleCipher.encrypt(plainText)
            override fun decrypt(encoded: String) = ""
        }
        val (store) = store(cipher)
        store.saveConnection(MacConnectionSettings("https://192.0.2.1", "token"))
        store.saveWireGuard(WireGuardSettings(true, "Test", "config"))
        assertFalse(store.currentConnection().isPaired)
        assertFalse(store.currentWireGuard().hasConfig)
    }
}

private object ReversibleCipher : SettingsCipher {
    override fun encrypt(plainText: String): String = Base64.getEncoder().encodeToString(plainText.toByteArray())
    override fun decrypt(encoded: String): String = String(Base64.getDecoder().decode(encoded))
}
