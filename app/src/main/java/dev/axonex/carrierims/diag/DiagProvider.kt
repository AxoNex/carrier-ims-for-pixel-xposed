package dev.axonex.carrierims.diag

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * Append-only sink for [DiagEvent]s produced by the injected processes.
 *
 * It is exported without a permission on purpose: the hooks run with the identity of
 * `com.android.phone` / NetworkStack, which cannot be granted a permission of this app.
 * It accepts writes only - nothing readable is exposed.
 */
class DiagProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        when (method) {
            METHOD_EVENT -> {
                if (extras == null) return null
                val event = DiagEvent(
                    time = extras.getLong(EXTRA_TIME, System.currentTimeMillis()),
                    event = extras.getString(EXTRA_EVENT).orEmpty().ifEmpty { "unknown" },
                    detail = extras.getString(EXTRA_DETAIL).orEmpty(),
                    process = extras.getString(EXTRA_PROCESS).orEmpty(),
                    pid = extras.getInt(EXTRA_PID, 0),
                )
                DiagStore.get(context).append(event)
                return null
            }

            METHOD_CLEAR -> {
                DiagStore.get(context).clear()
                return null
            }

            METHOD_STATUS -> {
                if (extras == null) return null
                ImsStatusStore.get(context).publish(
                    state = extras.getString(EXTRA_STATE).orEmpty(),
                    time = extras.getLong(EXTRA_TIME, System.currentTimeMillis()),
                )
                return null
            }
        }
        return null
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {

        const val METHOD_EVENT = "event"

        const val METHOD_CLEAR = "clear"

        /** Latest IMS registration sample; state replaces the previous one instead of stacking. */
        const val METHOD_STATUS = "status"

        const val EXTRA_STATE = "state"

        const val EXTRA_TIME = "time"

        const val EXTRA_EVENT = "event"

        const val EXTRA_DETAIL = "detail"

        const val EXTRA_PROCESS = "process"

        const val EXTRA_PID = "pid"

        fun authorityFor(packageName: String): String = "$packageName.diag"
    }
}
