package dev.axonex.carrierims.xposed

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/**
 * Makes `com.android.phone` re-read its carrier configuration after the user flipped a
 * switch, without waiting for a reboot.
 *
 * Every consumer (Phone, ImsResolver, ...) caches the bundle it got from
 * `CarrierConfigLoader` and only refreshes on `ACTION_CARRIER_CONFIG_CHANGED`, so the
 * hook emits that broadcast once per (subscription, settings version).
 */
internal class ConfigRefreshNotifier(private val log: (String, Throwable?) -> Unit) {

    private val notified = ConcurrentHashMap<Int, Long>()
    private val gate = Any()

    @Volatile
    private var lastNotifyAt = 0L

    fun notifyIfChanged(context: Context?, loader: Any?, subId: Int, version: Long) {
        if (subId < 0 || version <= 0L) return
        if (notified[subId] == version) return
        synchronized(gate) {
            if (notified[subId] == version) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastNotifyAt < MIN_INTERVAL_MS) return
            lastNotifyAt = now
            notified[subId] = version
        }
        if (notifyViaLoader(loader, subId)) return
        notifyViaBroadcast(context, subId)
    }

    /** Preferred path: the loader emits the broadcast with the exact extra its consumers expect. */
    private fun notifyViaLoader(loader: Any?, subId: Int): Boolean {
        if (loader == null) return false
        return try {
            loader.javaClass
                .getDeclaredMethod("notifyConfigChangedForSubId", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
                .invoke(loader, subId)
            true
        } catch (t: Throwable) {
            log("notifyConfigChangedForSubId unavailable, falling back to a broadcast", t)
            false
        }
    }

    private fun notifyViaBroadcast(context: Context?, subId: Int) {
        if (context == null) return
        try {
            // Sent as the current user: the phone process that caches the configuration is
            // per-user, and the receive-side permission is the one it already holds.
            val intent = Intent(ACTION_CARRIER_CONFIG_CHANGED)
                .putExtra(EXTRA_SUBSCRIPTION_INDEX, subId)
            context.sendBroadcast(intent, READ_PHONE_STATE)
        } catch (t: Throwable) {
            log("carrier config refresh broadcast failed", t)
        }
    }

    companion object {
        private const val MIN_INTERVAL_MS = 2_000L

        // Values of CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED and
        // CarrierConfigManager.EXTRA_SUBSCRIPTION_INDEX, both @hide in the public SDK.
        private const val ACTION_CARRIER_CONFIG_CHANGED = "android.telephony.action.CARRIER_CONFIG_CHANGED"
        private const val EXTRA_SUBSCRIPTION_INDEX = "android.telephony.extra.SUBSCRIPTION_INDEX"
        private const val READ_PHONE_STATE = "android.permission.READ_PHONE_STATE"
    }
}
