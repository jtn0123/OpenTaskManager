package com.jtn.opentaskmanager.update

import com.jtn.opentaskmanager.update.UpdateRecord.Companion.DAY_MS
import com.jtn.opentaskmanager.update.UpdateRecord.Companion.HOUR_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateStoreTest {
    private val now = 1_800_000_000_000L
    private val update = testUpdate(byteArrayOf(1))

    @Test
    fun theFirstCheckIsDue() {
        assertTrue(UpdateRecord().isCheckDue(now))
    }

    @Test
    fun waitsADayAfterAnAnswerAndAnHourAfterAFailure() {
        val waits = mapOf(
            UpdateCheckResult.UpToDate to DAY_MS,
            UpdateCheckResult.Available(update) to DAY_MS,
            UpdateCheckResult.Failed(UpdateFailure.RATE_LIMITED) to DAY_MS,
            UpdateCheckResult.Failed(UpdateFailure.NETWORK) to HOUR_MS,
            UpdateCheckResult.Failed(UpdateFailure.NOT_FOUND) to HOUR_MS,
            UpdateCheckResult.Failed(UpdateFailure.INVALID_RESPONSE) to HOUR_MS,
        )
        waits.forEach { (result, wait) ->
            val record = UpdateRecord().after(result, now)
            assertFalse(record.isCheckDue(now))
            assertFalse(record.isCheckDue(now + wait - 1))
            assertTrue(record.isCheckDue(now + wait))
        }
    }

    @Test
    fun aCheckInTheFutureCountsAsDue() {
        val record = UpdateRecord().after(UpdateCheckResult.UpToDate, now)
        assertTrue(record.isCheckDue(now - 1))
        assertTrue(record.isCheckDue(0L))
    }

    @Test
    fun aFailureKeepsWhatIsKnown() {
        val known = UpdateRecord().after(UpdateCheckResult.Available(update), now)
        val failed = known.after(UpdateCheckResult.Failed(UpdateFailure.NETWORK), now + DAY_MS)
        assertEquals(update, failed.available)
        assertEquals(now, failed.checkedMs)
        assertEquals(now + DAY_MS, failed.attemptMs)
    }

    @Test
    fun aTapOnUpdateDoesNotCountForTheNextVersion() {
        val waiting = UpdateRecord(available = update, waitingForPermissionMs = now)
        assertEquals(now, waiting.after(UpdateCheckResult.Available(update), now).waitingForPermissionMs)
        val newer = update.copy(versionCode = 3)
        assertEquals(0L, waiting.after(UpdateCheckResult.Available(newer), now).waitingForPermissionMs)
        assertEquals(0L, waiting.after(UpdateCheckResult.UpToDate, now).waitingForPermissionMs)
    }

    @Test
    fun aRecordSurvivesARestart() {
        val record = UpdateRecord(1, 2, 3, update, 4)
        assertEquals(record, decodeUpdateRecord(updateJson.encodeToString(record)))
    }

    @Test
    fun startsAfreshWithoutAReadableRecord() {
        listOf(null, "", "{", "[]", "{\"attemptMs\":\"soon\"}", "{\"available\":{\"versionCode\":2}}").forEach {
            assertEquals(UpdateRecord(), decodeUpdateRecord(it))
        }
    }
}
