package com.jtn.opentaskmanager.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Settings used by the foreground companion. Android owns the real store. */
interface CompanionSettings {
    val connectionFlow: Flow<MacConnectionSettings>
    val alertsFlow: Flow<AlertSettings>
    val wireGuardFlow: Flow<WireGuardSettings>
    val themeFlow: Flow<ThemeMode>

    suspend fun currentConnection(): MacConnectionSettings = connectionFlow.first()
    suspend fun currentWireGuard(): WireGuardSettings = wireGuardFlow.first()
    suspend fun currentCachedOverview(): CachedOverviewSnapshot
    suspend fun saveConnection(settings: MacConnectionSettings)
    suspend fun disconnect()
    suspend fun saveAlerts(alerts: AlertSettings)
    suspend fun saveTheme(mode: ThemeMode)
    suspend fun saveWireGuard(settings: WireGuardSettings)
    suspend fun clearWireGuard()
    suspend fun saveCachedError(message: String)
    suspend fun saveCachedOverview(
        overview: CompanionOverview,
        lastPersistMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean
}
