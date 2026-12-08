package io.github.axonex.carrierims.diag

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Registration state of one subscription slot, as reported by the injected module. */
data class ImsSlotState(val slot: Int, val state: String)

/** Latest registration sample: when it was taken and what each active slot reported. */
data class ImsStatus(val time: Long, val slots: List<ImsSlotState>)

/**
 * Latest IMS registration sample published by `com.android.phone`.
 *
 * Unlike [DiagStore] this keeps only the newest value - it is state, not history - and
 * persists it so the status line still renders after the app process was killed.
 */
class ImsStatusStore private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _status = MutableStateFlow(load())

    val status: StateFlow<ImsStatus?> = _status.asStateFlow()

    fun publish(state: String, time: Long) {
        // An empty state is meaningful: the monitor samples and finds no active subscription,
        // which is different from "no sample yet".
        val value = ImsStatus(time, parse(state))
        if (value == _status.value) return
        _status.value = value
        prefs.edit().putLong(KEY_TIME, time).putString(KEY_STATE, state).apply()
    }

    fun refresh() {
        _status.value = load()
    }

    private fun load(): ImsStatus? {
        val raw = prefs.getString(KEY_STATE, null) ?: return null
        return ImsStatus(prefs.getLong(KEY_TIME, 0L), parse(raw))
    }

    /** `slot:state;slot:state`, produced by the injected monitor. */
    private fun parse(raw: String): List<ImsSlotState> = raw.split(';').mapNotNull { entry ->
        val separator = entry.indexOf(':')
        if (separator <= 0) return@mapNotNull null
        val slot = entry.substring(0, separator).toIntOrNull() ?: return@mapNotNull null
        val state = entry.substring(separator + 1)
        if (state.isEmpty()) return@mapNotNull null
        ImsSlotState(slot, state)
    }

    companion object {

        private const val PREFS = "ims_status"

        private const val KEY_STATE = "state"

        private const val KEY_TIME = "time"

        @Volatile
        private var instance: ImsStatusStore? = null

        fun get(context: Context): ImsStatusStore =
            instance ?: synchronized(this) {
                instance ?: ImsStatusStore(context).also { instance = it }
            }
    }
}
