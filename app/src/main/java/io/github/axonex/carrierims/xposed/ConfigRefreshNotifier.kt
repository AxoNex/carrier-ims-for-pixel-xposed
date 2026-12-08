package io.github.axonex.carrierims.xposed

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
    private val deferred = ConcurrentHashMap.newKeySet<Int>()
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
        }
        if (notifyViaLoader(loader, subId) || notifyViaBroadcast(context, subId)) {
            // Only remember the version once something was actually delivered. A failed
            // attempt (typically during boot, when the subscription has no phone yet) must be
            // retried on the next read instead of being swallowed for the rest of the session.
            notified[subId] = version
        }
    }

    /** Preferred path: the loader emits the broadcast with the exact extra its consumers expect. */
    private fun notifyViaLoader(loader: Any?, subId: Int): Boolean {
        if (loader == null) return false
        if (!isMappedToPhone(subId)) return false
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

    /**
     * `CarrierConfigLoader.notifyConfigChangedForSubId` resolves the subscription to a phone id
     * first and throws `IllegalArgumentException: Ignore invalid phoneId: 2147483647` when the
     * subscription is not mapped yet (normal for the first seconds after boot). Checking here
     * keeps that expected condition out of the log and lets the next read try again.
     */
    private fun isMappedToPhone(subId: Int): Boolean {
        val phoneId = try {
            Class.forName("android.telephony.SubscriptionManager")
                .getMethod("getPhoneId", Int::class.javaPrimitiveType)
                .invoke(null, subId) as? Int ?: Int.MIN_VALUE
        } catch (t: Throwable) {
            log("SubscriptionManager.getPhoneId unavailable", t)
            return true
        }
        if (phoneId >= 0) return true
        // One line per subscription: this is expected right after boot, and the next read
        // (the caller re-reads a few hundred milliseconds later) usually finds it mapped.
        if (deferred.add(subId)) {
            log("carrier config refresh deferred for subId=$subId: not mapped to a phone yet", null)
        }
        return false
    }

    private fun notifyViaBroadcast(context: Context?, subId: Int): Boolean {
        if (context == null) return false
        return try {
            // Sent as the current user: the phone process that caches the configuration is
            // per-user, and the receive-side permission is the one it already holds.
            val intent = Intent(ACTION_CARRIER_CONFIG_CHANGED)
                .putExtra(EXTRA_SUBSCRIPTION_INDEX, subId)
            context.sendBroadcast(intent, READ_PHONE_STATE)
            true
        } catch (t: Throwable) {
            log("carrier config refresh broadcast failed", t)
            false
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
