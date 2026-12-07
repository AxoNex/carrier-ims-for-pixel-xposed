package dev.axonex.carrierims.xposed

import android.content.SharedPreferences
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import dev.axonex.carrierims.settings.CarrierSettings
import dev.axonex.carrierims.settings.Remote

/**
 * Read side of the remote preferences group inside the injected processes.
 *
 * The object returned by the framework is a live view: the daemon keeps it in sync with the
 * module app over binder, so every [settings] call observes the configuration the user has
 * selected, without polling and without a second process round trip.
 */
internal object RemoteConfig {

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var available: Boolean = false

    /** Binds once per process; safe to call from every entry point. */
    fun bind(module: XposedModule): Boolean {
        if (prefs != null) return true
        if (module.apiVersion < XposedInterface.API_102) return false
        if (module.frameworkProperties and XposedInterface.PROP_CAP_REMOTE == 0L) return false
        return try {
            prefs = module.getRemotePreferences(Remote.GROUP)
            available = true
            true
        } catch (t: Throwable) {
            module.log(android.util.Log.WARN, CarrierImsModule.TAG, "remote preferences unavailable", t)
            false
        }
    }

    fun isAvailable(): Boolean = available

    /** Current configuration; built-in defaults while the framework has nothing stored yet. */
    fun settings(): CarrierSettings = Remote.read(prefs)
}
