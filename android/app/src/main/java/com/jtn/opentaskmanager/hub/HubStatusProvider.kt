package com.jtn.opentaskmanager.hub

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.jtn.opentaskmanager.OpenTaskManagerApplication
import kotlinx.coroutines.runBlocking

/**
 * Exposes a single read-only status row (`level`, `text`, `as_of_ms`) from the local cache
 * for Justin's `com.jtn.hub` launcher app. No network calls or secrets on the binder thread.
 */
class HubStatusProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val app = checkNotNull(context)
        if (!HubApp.isHub(app.packageManager, callingPackage)) {
            throw SecurityException("Only the Hub app may read OpenTaskManager status.")
        }
        val status = runBlocking {
            // Providers are created before Application.onCreate; resolve only when queried.
            val application = checkNotNull(app.applicationContext as? OpenTaskManagerApplication) {
                "Hub status requires OpenTaskManagerApplication."
            }
            val store = application.settingsStore
            val paired = store.isPairedQuick()
            val cached = store.currentCachedOverview()
            computeHubStatus(paired, cached)
        }
        return MatrixCursor(COLUMNS, 1).apply {
            addRow(arrayOf<Any?>(status.level.id, status.text, status.asOfMs))
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("Read-only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read-only")

    private companion object {
        val COLUMNS = arrayOf("level", "text", "as_of_ms")
    }
}
