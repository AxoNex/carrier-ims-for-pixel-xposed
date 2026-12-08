package dev.axonex.carrierims.xposed

import android.content.SharedPreferences
import dev.axonex.carrierims.settings.CarrierSettings
import dev.axonex.carrierims.settings.Remote
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

/**
 * Read side of the remote preferences group inside the injected processes.
 *
 * The object returned by the framework is a live view: the daemon keeps it in sync with the
 * module app over binder. A listener invalidates the decoded snapshot whenever the framework
 * pushes an update, so hot paths (carrier config is queried a lot) don't re-decode a bundle
 * that did not change.
 *
 * [release] detaches that listener before a hot reload retires the current module generation.
 */
internal object RemoteConfig {

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    @Volatile
    private var available: Boolean = false

    @Volatile
    private var cached: CarrierSettings? = null

    /**
     * Binds once per process; safe to call from every entry point.
     *
     * [onImsSettingsChanged] is invoked when the framework pushes a preferences change that
     * flips an IMS-relevant switch; the caller uses it to make the IMS stack register again.
     * [onStatusRefresh] is invoked when the settings UI asks for a fresh IMS status sample.
     * Both callbacks run on the framework's listener thread and must only hand work off.
     */
    fun bind(
        module: XposedModule,
        onImsSettingsChanged: ((CarrierSettings, CarrierSettings) -> Unit)? = null,
        onStatusRefresh: (() -> Unit)? = null,
    ): Boolean {
        if (prefs != null) return true
        val apiVersion = module.apiVersion
        if (apiVersion < XposedInterface.API_102) {
            Trace.emit(
                module,
                android.util.Log.WARN,
                "framework API $apiVersion does not expose remote preferences (API 102 required)",
            )
            return false
        }
        val properties = module.frameworkProperties
        if (properties and XposedInterface.PROP_CAP_REMOTE == 0L) {
            Trace.emit(
                module,
                android.util.Log.WARN,
                "framework does not report the remote preferences capability " +
                    "(properties=0x" + java.lang.Long.toHexString(properties) + ")",
            )
            return false
        }
        return try {
            val group = module.getRemotePreferences(Remote.GROUP)
            val changeListener =
                SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    when {
                        key == Remote.KEY_STATUS_PING -> onStatusRefresh?.invoke()
                        // Our own status samples travel through this group as well; they must
                        // not invalidate the decoded settings snapshot on every poll.
                        key != null && key.startsWith("status.") -> Unit
                        else -> {
                            // The snapshot is invalidated either way; only a change the user can
                            // see (the switch actually flipped) triggers an IMS restart.
                            val previous = cached
                            cached = null
                            if (previous != null && onImsSettingsChanged != null) {
                                try {
                                    val current = Remote.read(group)
                                    if (ImsRestarter.imsAffectingChanged(previous, current)) {
                                        onImsSettingsChanged(previous, current)
                                    }
                                } catch (t: Throwable) {
                                    // A half-written bundle must not break the notification path;
                                    // the next carrier config read decodes it again and retries.
                                }
                            }
                        }
                    }
                }
            group.registerOnSharedPreferenceChangeListener(changeListener)
            listener = changeListener
            prefs = group
            available = true
            val entries = try {
                group.all.size
            } catch (t: Throwable) {
                -1
            }
            Trace.emit(
                module,
                android.util.Log.INFO,
                "remote preferences group '${Remote.GROUP}' bound ($entries entries)",
            )
            true
        } catch (t: Throwable) {
            Trace.emit(module, android.util.Log.WARN, "remote preferences unavailable", t)
            false
        }
    }

    fun isAvailable(): Boolean = available

    /**
     * Publishes one registration sample for the settings UI.
     *
     * The sample travels through the same remote preferences group the settings already use,
     * because the ContentProvider channel was rejected from this process (the phone uid does
     * not own the provider authority). The UI polls the group while it is visible.
     */
    fun publishStatus(sample: String, time: Long): Boolean {
        val group = prefs ?: return false
        return try {
            group.edit()
                .putString(Remote.KEY_STATUS_SAMPLE, sample)
                .putLong(Remote.KEY_STATUS_TIME, time)
                .apply()
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Detaches from the framework; called on the old generation before a hot reload. */
    fun release() {
        val current = prefs
        val changeListener = listener
        if (current != null && changeListener != null) {
            try {
                current.unregisterOnSharedPreferenceChangeListener(changeListener)
            } catch (t: Throwable) {
                // The framework may have dropped the view already; nothing to clean up then.
            }
        }
        listener = null
        prefs = null
        available = false
        cached = null
    }

    /** Current configuration; built-in defaults while the framework has nothing stored yet. */
    fun settings(): CarrierSettings {
        cached?.let { return it }
        val value = Remote.read(prefs)
        cached = value
        return value
    }
}
