package io.github.axonex.carrierims.diag

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ring buffer of the last [CAPACITY] diagnostic events, persisted in this app's preferences.
 *
 * Broadcasts received from the injected processes append to it, the home screen observes [events].
 */
class DiagStore private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _events = MutableStateFlow(load())

    val events: StateFlow<List<DiagEvent>> = _events.asStateFlow()

    fun append(event: DiagEvent) {
        val updated = (listOf(event) + _events.value).take(CAPACITY)
        _events.value = updated
        write(updated)
    }

    fun clear() {
        _events.value = emptyList()
        prefs.edit().clear().apply()
    }

    fun refresh() {
        _events.value = load()
    }

    private fun load(): List<DiagEvent> {
        val raw = prefs.getString(KEY_EVENTS, null) ?: return emptyList()
        if (raw.isEmpty()) return emptyList()
        return raw.split(RECORD_SEPARATOR).mapNotNull { record ->
            val fields = record.split(FIELD_SEPARATOR)
            if (fields.size != 5) return@mapNotNull null
            DiagEvent(
                time = fields[0].toLongOrNull() ?: return@mapNotNull null,
                pid = fields[1].toIntOrNull() ?: 0,
                event = fields[2],
                detail = fields[3],
                process = fields[4],
            )
        }
    }

    private fun write(events: List<DiagEvent>) {
        val raw = events.joinToString(RECORD_SEPARATOR) { event ->
            listOf(
                event.time.toString(),
                event.pid.toString(),
                sanitize(event.event),
                sanitize(event.detail),
                sanitize(event.process),
            ).joinToString(FIELD_SEPARATOR)
        }
        prefs.edit().putString(KEY_EVENTS, raw).apply()
    }

    /** Separators must not appear in payloads, and newlines would break the settings UI anyway. */
    private fun sanitize(value: String): String =
        value.replace('\n', ' ').replace(FIELD_SEPARATOR, " ").replace(RECORD_SEPARATOR, " ")

    companion object {

        private const val PREFS = "diagnostics"

        private const val KEY_EVENTS = "events"

        private const val CAPACITY = 64

        private const val RECORD_SEPARATOR = "\u001e"

        private const val FIELD_SEPARATOR = "\u001f"

        @Volatile
        private var instance: DiagStore? = null

        fun get(context: Context): DiagStore =
            instance ?: synchronized(this) {
                instance ?: DiagStore(context).also { instance = it }
            }
    }
}
