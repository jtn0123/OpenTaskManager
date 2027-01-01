package com.jtn.opentaskmanager.update

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.Serializable

/** What the updater remembers between launches. */
@Serializable
internal data class UpdateRecord(
    /** The last check of any kind, and how long the automatic one waits after it. */
    val attemptMs: Long = 0L,
    val waitMs: Long = 0L,
    /** The last check that got an answer. */
    val checkedMs: Long = 0L,
    val available: AvailableUpdate? = null,
    /** When an install had to stop for the permission. 0 when none is waiting. */
    val waitingForPermissionMs: Long = 0L,
) {
    /** A last check in the future means the clock was changed, so it says nothing. */
    fun isCheckDue(nowMs: Long): Boolean = nowMs < attemptMs || nowMs - attemptMs >= waitMs

    /** A tap on Update was for that update, not for the next one. */
    fun offering(update: AvailableUpdate?): UpdateRecord = copy(
        available = update,
        waitingForPermissionMs = if (update != null && update == available) waitingForPermissionMs else 0L,
    )

    fun after(result: UpdateCheckResult, nowMs: Long): UpdateRecord {
        val checked = copy(attemptMs = nowMs, waitMs = DAY_MS, checkedMs = nowMs)
        return when (result) {
            is UpdateCheckResult.Available -> checked.offering(result.update)
            UpdateCheckResult.UpToDate -> checked.offering(null)
            is UpdateCheckResult.Failed -> copy(
                attemptMs = nowMs,
                waitMs = if (result.reason == UpdateFailure.RATE_LIMITED) DAY_MS else HOUR_MS,
            )
        }
    }

    companion object {
        const val HOUR_MS = 60 * 60 * 1000L
        const val DAY_MS = 24 * HOUR_MS
    }
}

internal interface UpdateStore {
    /**
     * When Android last got an update to install. Android 10 doesn't tell: it has no created time,
     * and its updated time is always 0. Apart from the record, which only the main thread changes.
     */
    var committedMs: Long

    fun load(): UpdateRecord

    fun save(record: UpdateRecord)
}

internal class PreferencesUpdateStore(context: Context) : UpdateStore {
    private val preferences by lazy { context.getSharedPreferences("updates", Context.MODE_PRIVATE) }

    override var committedMs: Long
        get() = preferences.getLong(COMMITTED, 0L)
        set(value) = preferences.edit { putLong(COMMITTED, value) }

    override fun load(): UpdateRecord = decodeUpdateRecord(preferences.getString(KEY, null))

    override fun save(record: UpdateRecord) = preferences.edit { putString(KEY, updateJson.encodeToString(record)) }

    private companion object {
        const val KEY = "record"
        const val COMMITTED = "committedMs"
    }
}

/** Starts afresh when there is nothing saved, or nothing readable. */
internal fun decodeUpdateRecord(saved: String?): UpdateRecord = try {
    saved?.let { updateJson.decodeFromString<UpdateRecord>(it) } ?: UpdateRecord()
} catch (_: IllegalArgumentException) {
    UpdateRecord()
}
