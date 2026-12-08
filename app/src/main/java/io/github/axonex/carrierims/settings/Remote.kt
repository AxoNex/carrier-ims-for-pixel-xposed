package io.github.axonex.carrierims.settings

import android.content.SharedPreferences

/**
 * Wire format of the preferences group shared between the settings UI and the injected
 * module.
 *
 * The UI process writes the group through the framework service
 * (`XposedService.getRemotePreferences`); the module reads the same group inside
 * `com.android.phone` with `XposedInterface.getRemotePreferences`. The framework keeps the
 * values in its daemon database, pushes every change to the injected processes and serves
 * the last write after reboots and app updates - that is the whole reason the settings are
 * stored there instead of in a plain SharedPreferences file or a ContentProvider.
 *
 * Every key is a flat primitive so the daemon can serialize it without custom classes.
 */
object Remote {

    const val GROUP = "carrier_ims"

    /** Monotonic stamp: lets both sides notice that the configuration actually changed. */
    const val KEY_VERSION = "version"

    /**
     * Stamp written by the settings UI when it wants a fresh IMS status sample. The value
     * itself is only a timestamp; the injected side reacts to the write, not to the number.
     */
    const val KEY_STATUS_PING = "status.ping"

    /**
     * Shared secret for the diagnostics broadcast. The app generates it once and stores it
     * here; the injected process echoes it in every packet so the receiver can tell our
     * broadcast from one sent by another app.
     */
    const val KEY_TOKEN = "status.token"

    private const val FEATURE_PREFIX = "feature."
    private const val THRESHOLD_PREFIX = "threshold."

    fun featureKey(feature: Feature): String = FEATURE_PREFIX + feature.id

    fun thresholdKey(index: Int): String = THRESHOLD_PREFIX + index

    /**
     * Live read of the group.
     *
     * A null prefs object (framework without remote preferences support) yields the
     * built-in defaults, which are also what a freshly installed module should do.
     */
    fun read(prefs: SharedPreferences?): CarrierSettings {
        if (prefs == null) return CarrierSettings.defaults()
        val enabled = Feature.entries.filterTo(LinkedHashSet()) { feature ->
            prefs.getBoolean(featureKey(feature), feature.defaultEnabled)
        }
        val defaults = NrThresholds.Default
        val thresholds = NrThresholds(
            poor = prefs.getInt(thresholdKey(0), defaults.poor),
            moderate = prefs.getInt(thresholdKey(1), defaults.moderate),
            good = prefs.getInt(thresholdKey(2), defaults.good),
            great = prefs.getInt(thresholdKey(3), defaults.great),
        )
        val version = prefs.getLong(KEY_VERSION, 0L)
        return CarrierSettings(enabled, thresholds.clamped(), version)
    }

    /** Writes the whole group. The framework diffing means only changed keys travel over binder. */
    fun write(editor: SharedPreferences.Editor, settings: CarrierSettings): SharedPreferences.Editor {
        editor.putLong(KEY_VERSION, settings.version)
        Feature.entries.forEach { feature ->
            editor.putBoolean(featureKey(feature), settings.isEnabled(feature))
        }
        val thresholds = settings.thresholds
        editor.putInt(thresholdKey(0), thresholds.poor)
        editor.putInt(thresholdKey(1), thresholds.moderate)
        editor.putInt(thresholdKey(2), thresholds.good)
        editor.putInt(thresholdKey(3), thresholds.great)
        return editor
    }
}
