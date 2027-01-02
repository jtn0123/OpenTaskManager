package com.jtn.opentaskmanager.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.jtn.opentaskmanager.remote.HomeNetworkMemory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class MacConnectionSettings(
    val baseUrl: String = "",
    val token: String = "",
    val certSha256: String = "",
    val hostName: String = "",
    val modelName: String = "",
    val controlsAllowed: Boolean = false,
) {
    val isPaired: Boolean get() = baseUrl.isNotBlank() && token.isNotBlank()
}

data class AlertSettings(
    val backgroundChecksEnabled: Boolean = false,
    val checkIntervalMinutes: Int = 30,
    val alertOnHighCpu: Boolean = true,
    val cpuThresholdPercent: Int = 90,
    val alertOnMemoryPressure: Boolean = true,
    val alertOnThermalPressure: Boolean = true,
    val alertOnOffline: Boolean = true,
)

data class WireGuardSettings(
    val enabled: Boolean = false,
    val configName: String = "",
    val configText: String = "",
) {
    val hasConfig: Boolean get() = configText.isNotBlank()
}

enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "System"),
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
    ;

    companion object {
        fun fromId(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

data class CachedOverviewSnapshot(
    val overview: CompanionOverview? = null,
    val fetchedAtMs: Long = 0L,
    val lastError: String? = null,
)

class SettingsStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SettingsCipher,
) : CompanionSettings {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private data class RawConnectionPrefs(
        val baseUrl: String,
        val tokenEnc: String,
        val certSha256: String,
        val hostName: String,
        val modelName: String,
        val controlsAllowed: Boolean,
    )

    private data class RawWireGuardPrefs(
        val enabled: Boolean,
        val configName: String,
        val configEnc: String,
    )

    override val connectionFlow: Flow<MacConnectionSettings> = dataStore.data
        .map { prefs ->
            RawConnectionPrefs(
                baseUrl = prefs[KEY_BASE_URL].orEmpty(),
                tokenEnc = prefs[KEY_TOKEN_ENC].orEmpty(),
                certSha256 = prefs[KEY_CERT_SHA].orEmpty(),
                hostName = prefs[KEY_HOST_NAME].orEmpty(),
                modelName = prefs[KEY_MODEL_NAME].orEmpty(),
                controlsAllowed = prefs[KEY_CONTROLS_ALLOWED] ?: false,
            )
        }
        .distinctUntilChanged()
        .map { raw ->
            MacConnectionSettings(
                baseUrl = raw.baseUrl,
                token = cipher.decrypt(raw.tokenEnc),
                certSha256 = raw.certSha256,
                hostName = raw.hostName,
                modelName = raw.modelName,
                controlsAllowed = raw.controlsAllowed,
            )
        }

    override val alertsFlow: Flow<AlertSettings> = dataStore.data
        .map { prefs ->
            AlertSettings(
                backgroundChecksEnabled = prefs[KEY_BG_ENABLED] ?: false,
                checkIntervalMinutes = prefs[KEY_BG_INTERVAL] ?: 30,
                alertOnHighCpu = prefs[KEY_ALERT_CPU] ?: true,
                cpuThresholdPercent = prefs[KEY_ALERT_CPU_PCT] ?: 90,
                alertOnMemoryPressure = prefs[KEY_ALERT_MEMORY] ?: true,
                alertOnThermalPressure = prefs[KEY_ALERT_THERMAL] ?: true,
                alertOnOffline = prefs[KEY_ALERT_OFFLINE] ?: true,
            )
        }
        .distinctUntilChanged()

    override val wireGuardFlow: Flow<WireGuardSettings> = dataStore.data
        .map { prefs ->
            RawWireGuardPrefs(
                enabled = prefs[KEY_WG_ENABLED] ?: false,
                configName = prefs[KEY_WG_NAME].orEmpty(),
                configEnc = prefs[KEY_WG_CONF_ENC].orEmpty(),
            )
        }
        .distinctUntilChanged()
        .map { raw ->
            WireGuardSettings(
                enabled = raw.enabled,
                configName = raw.configName,
                configText = cipher.decrypt(raw.configEnc),
            )
        }

    override val themeFlow: Flow<ThemeMode> = dataStore.data
        .map { prefs -> ThemeMode.fromId(prefs[KEY_THEME]) }
        .distinctUntilChanged()

    /** Fast pairing check that avoids Keystore decryption (safe for widgets & Hub binder thread). */
    suspend fun isPairedQuick(): Boolean {
        val prefs = dataStore.data.first()
        return !prefs[KEY_BASE_URL].isNullOrBlank() && !prefs[KEY_TOKEN_ENC].isNullOrBlank()
    }

    /** Whether the VPN is on with a saved profile, also without Keystore decryption. */
    suspend fun usesWireGuardQuick(): Boolean {
        val prefs = dataStore.data.first()
        return prefs[KEY_WG_ENABLED] == true && !prefs[KEY_WG_CONF_ENC].isNullOrBlank()
    }

    val cachedOverviewFlow: Flow<CachedOverviewSnapshot> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_CACHED_OVERVIEW].orEmpty()
        val parsed = if (raw.isNotBlank()) runCatching { json.decodeFromString<CompanionOverview>(raw) }.getOrNull() else null
        CachedOverviewSnapshot(
            overview = parsed,
            fetchedAtMs = prefs[KEY_CACHED_AT_MS] ?: 0L,
            lastError = prefs[KEY_CACHED_ERROR]?.takeIf { it.isNotBlank() },
        )
    }

    override suspend fun currentConnection(): MacConnectionSettings = connectionFlow.first()
    suspend fun currentAlerts(): AlertSettings = alertsFlow.first()
    override suspend fun currentWireGuard(): WireGuardSettings = wireGuardFlow.first()
    override suspend fun currentCachedOverview(): CachedOverviewSnapshot = cachedOverviewFlow.first()

    override suspend fun saveConnection(settings: MacConnectionSettings) {
        dataStore.edit { prefs ->
            prefs[KEY_BASE_URL] = settings.baseUrl
            prefs[KEY_TOKEN_ENC] = cipher.encrypt(settings.token)
            prefs[KEY_CERT_SHA] = settings.certSha256
            prefs[KEY_HOST_NAME] = settings.hostName
            prefs[KEY_MODEL_NAME] = settings.modelName
            prefs[KEY_CONTROLS_ALLOWED] = settings.controlsAllowed
            prefs.forgetHomeNetworks()
        }
    }

    override suspend fun disconnect() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_BASE_URL)
            prefs.remove(KEY_TOKEN_ENC)
            prefs.remove(KEY_CERT_SHA)
            prefs.remove(KEY_HOST_NAME)
            prefs.remove(KEY_MODEL_NAME)
            prefs.remove(KEY_CONTROLS_ALLOWED)
            prefs.remove(KEY_CACHED_OVERVIEW)
            prefs.remove(KEY_CACHED_AT_MS)
            prefs.remove(KEY_CACHED_ERROR)
            prefs.remove(KEY_ACTIVE_ALERTS)
            prefs.forgetHomeNetworks()
        }
    }

    override suspend fun saveAlerts(alerts: AlertSettings) {
        dataStore.edit { prefs ->
            prefs[KEY_BG_ENABLED] = alerts.backgroundChecksEnabled
            prefs[KEY_BG_INTERVAL] = alerts.checkIntervalMinutes
            prefs[KEY_ALERT_CPU] = alerts.alertOnHighCpu
            prefs[KEY_ALERT_CPU_PCT] = alerts.cpuThresholdPercent
            prefs[KEY_ALERT_MEMORY] = alerts.alertOnMemoryPressure
            prefs[KEY_ALERT_THERMAL] = alerts.alertOnThermalPressure
            prefs[KEY_ALERT_OFFLINE] = alerts.alertOnOffline
        }
    }

    override suspend fun saveWireGuard(settings: WireGuardSettings) {
        dataStore.edit { prefs ->
            prefs[KEY_WG_ENABLED] = settings.enabled
            prefs[KEY_WG_NAME] = settings.configName
            prefs[KEY_WG_CONF_ENC] = cipher.encrypt(settings.configText)
            if (!settings.enabled) prefs.forgetHomeNetworks()
        }
    }

    override suspend fun clearWireGuard() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_WG_ENABLED)
            prefs.remove(KEY_WG_NAME)
            prefs.remove(KEY_WG_CONF_ENC)
            prefs.forgetHomeNetworks()
        }
    }

    /** Whether the Mac has answered directly on the network with this signature. */
    suspend fun isHomeNetwork(signature: String): Boolean =
        signature in dataStore.data.first().homeNetworks()

    /** Kept only while remote access is on, the one thing that uses it. */
    suspend fun rememberHomeNetwork(signature: String) {
        val current = dataStore.data.first()
        if (current[KEY_WG_ENABLED] != true || current.homeNetworks().isLatest(signature)) return
        dataStore.edit { prefs ->
            if (prefs[KEY_WG_ENABLED] != true) return@edit
            val updated = prefs.homeNetworks().remembering(signature)
            prefs[KEY_HOME_SALT] = updated.saltHex
            prefs[KEY_HOME_HASHES] = updated.hashes.joinToString(",")
        }
    }

    private fun Preferences.homeNetworks() = HomeNetworkMemory(
        saltHex = this[KEY_HOME_SALT].orEmpty(),
        hashes = this[KEY_HOME_HASHES].orEmpty().split(',').filter { it.isNotEmpty() },
    )

    private fun MutablePreferences.forgetHomeNetworks() {
        remove(KEY_HOME_SALT)
        remove(KEY_HOME_HASHES)
    }

    override suspend fun saveTheme(mode: ThemeMode) {
        dataStore.edit { prefs -> prefs[KEY_THEME] = mode.id }
    }

    override suspend fun saveCachedOverview(
        overview: CompanionOverview,
        lastPersistMs: Long?,
        nowMs: Long,
    ): Boolean {
        if (overview.isSavedReading) return false
        var saved = false
        dataStore.edit { prefs ->
            if (lastPersistMs != null && !shouldPersistOverview(nowMs, lastPersistMs, prefs[KEY_CACHED_ERROR] != null)) {
                return@edit
            }
            saved = true
            prefs[KEY_CACHED_OVERVIEW] = json.encodeToString(overview)
            prefs[KEY_CACHED_AT_MS] = nowMs
            prefs.remove(KEY_CACHED_ERROR)
            prefs[KEY_HOST_NAME] = overview.hostName
            prefs[KEY_MODEL_NAME] = overview.modelName
            prefs[KEY_CONTROLS_ALLOWED] = overview.controlsAllowed
        }
        return saved
    }

    override suspend fun saveCachedError(message: String) {
        dataStore.edit { prefs ->
            prefs[KEY_CACHED_ERROR] = message
        }
    }

    suspend fun getActiveAlertKeys(): Set<String> {
        val raw = dataStore.data.first()[KEY_ACTIVE_ALERTS].orEmpty()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    suspend fun setActiveAlertKeys(keys: Set<String>) {
        dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_ALERTS] = keys.sorted().joinToString(",")
        }
    }

    private companion object {
        val KEY_BASE_URL = stringPreferencesKey("base_url")
        val KEY_TOKEN_ENC = stringPreferencesKey("token_enc")
        val KEY_CERT_SHA = stringPreferencesKey("cert_sha256")
        val KEY_HOST_NAME = stringPreferencesKey("host_name")
        val KEY_MODEL_NAME = stringPreferencesKey("model_name")
        val KEY_CONTROLS_ALLOWED = booleanPreferencesKey("controls_allowed")

        val KEY_BG_ENABLED = booleanPreferencesKey("bg_enabled")
        val KEY_BG_INTERVAL = intPreferencesKey("bg_interval_min")
        val KEY_ALERT_CPU = booleanPreferencesKey("alert_cpu")
        val KEY_ALERT_CPU_PCT = intPreferencesKey("alert_cpu_pct")
        val KEY_ALERT_MEMORY = booleanPreferencesKey("alert_memory")
        val KEY_ALERT_THERMAL = booleanPreferencesKey("alert_thermal")
        val KEY_ALERT_OFFLINE = booleanPreferencesKey("alert_offline")

        val KEY_WG_ENABLED = booleanPreferencesKey("wg_enabled")
        val KEY_WG_NAME = stringPreferencesKey("wg_name")
        val KEY_WG_CONF_ENC = stringPreferencesKey("wg_conf_enc")

        val KEY_HOME_SALT = stringPreferencesKey("home_network_salt")
        val KEY_HOME_HASHES = stringPreferencesKey("home_network_hashes")

        val KEY_THEME = stringPreferencesKey("theme_mode")

        val KEY_CACHED_OVERVIEW = stringPreferencesKey("cached_overview_json")
        val KEY_CACHED_AT_MS = longPreferencesKey("cached_at_ms")
        val KEY_CACHED_ERROR = stringPreferencesKey("cached_error")
        val KEY_ACTIVE_ALERTS = stringPreferencesKey("active_alert_keys")
    }
}
