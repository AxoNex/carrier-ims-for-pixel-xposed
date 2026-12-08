package io.github.axonex.carrierims.xposed

import android.content.Context
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import io.github.axonex.carrierims.settings.CarrierSettings
import io.github.axonex.carrierims.settings.Feature
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Makes the IMS stack *re-try* instead of merely re-reading the carrier config.
 *
 * Why this exists: applying a config override is not enough for voice. The IMS stack
 * (ImsStack / ImsService) only registers while its internal state machine says "go": a
 * failed registration parks it in a deregistered state and it waits for an external
 * trigger (IMS PDN change, SIM power cycle, carrier config change). That is why toggling
 * the SIM in Settings sometimes made VoLTE come up: it forced a teardown, and the next
 * attempt saw the already-overridden config.
 *
 * This object provides that trigger automatically, in two situations:
 *  - right after the VoIMS provisioning flag was written once per subscription (boot path);
 *  - after the user flipped one of the switches that change IMS capabilities (settings path).
 *
 * Both paths go through [kickOne], which first asks the refactored phone app to re-apply
 * the IMS service config and falls back to `ITelephony.resetIms(slot)` when that entry
 * point is unavailable. Kicks are debounced and rate limited: a carrier config read must
 * never turn into a storm of IMS restarts.
 */
internal object ImsRestarter {

    /** Let the config change broadcast settle before touching the IMS stack. */
    private const val AFTER_PROVISIONING_MS = 1_500L

    /** Coalesce a burst of switch flips (and the config reads they cause) into one kick. */
    private const val AFTER_SETTINGS_MS = 2_500L

    /** Never kick more often than this, no matter which path asks. */
    private const val MIN_INTERVAL_MS = 5_000L

    private val gate = Any()

    @Volatile
    private var scheduled = false

    @Volatile
    private var lastKickAt = 0L

    @Volatile
    private var scheduler: ScheduledThreadPoolExecutor? = null

    /** Subscriptions whose boot-time kick already ran in this process. */
    private val kickedForProvisioning = ConcurrentHashMap.newKeySet<Int>()

    /** Called once per subscription right after the VoIMS opt-in write succeeded. */
    fun onProvisioned(module: XposedInterface, subId: Int) {
        if (subId < 0) return
        if (!kickedForProvisioning.add(subId)) return
        if (!schedule(module, AFTER_PROVISIONING_MS, "provisioning subId=$subId")) {
            // Rate limited: forget the attempt so a later provisioning event retries it.
            kickedForProvisioning.remove(subId)
        }
    }

    /** Called when the user toggled one of the [Feature.affectsIms] switches. */
    fun onImsSettingsChanged(module: XposedInterface) {
        schedule(module, AFTER_SETTINGS_MS, "settings")
    }

    /** Called by [ImsMonitor] when a subscription lost its registration. */
    fun onRegistrationLost(module: XposedInterface) {
        schedule(module, 0L, "watchdog")
    }

    /** True when the two snapshots differ in a way that changes IMS capabilities. */
    fun imsAffectingChanged(old: CarrierSettings, new: CarrierSettings): Boolean =
        Feature.entries.any { it.affectsIms && old.isEnabled(it) != new.isEnabled(it) }

    /** Milliseconds since the last kick, or [Long.MAX_VALUE] when none ran in this process. */
    fun millisSinceLastKick(): Long {
        val last = lastKickAt
        if (last == 0L) return Long.MAX_VALUE
        return SystemClock.elapsedRealtime() - last
    }

    /** Stops the worker thread; required before a hot reload may retire this generation. */
    fun shutdownAll() {
        synchronized(gate) {
            scheduler?.shutdownNow()
            scheduler = null
            scheduled = false
        }
        kickedForProvisioning.clear()
        lastKickAt = 0L
    }

    private fun schedule(module: XposedInterface, delayMs: Long, reason: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        synchronized(gate) {
            // A pending kick satisfies this request as well; one restart is enough for both.
            if (scheduled) return true
            if (lastKickAt != 0L && now - lastKickAt < MIN_INTERVAL_MS) return false
            scheduled = true
        }
        return try {
            worker().schedule({ kick(module, reason) }, delayMs, TimeUnit.MILLISECONDS)
            true
        } catch (t: Throwable) {
            synchronized(gate) { scheduled = false }
            Trace.emit(module, Log.WARN, "ims-kick($reason) could not be scheduled", t)
            false
        }
    }

    private fun worker(): ScheduledThreadPoolExecutor {
        scheduler?.let { return it }
        synchronized(gate) {
            scheduler?.let { return it }
            val created = ScheduledThreadPoolExecutor(1) { runnable ->
                Thread(runnable, "carrier-ims-restarter").apply { isDaemon = true }
            }
            created.removeOnCancelPolicy = true
            scheduler = created
            return created
        }
    }

    private fun kick(module: XposedInterface, reason: String) {
        synchronized(gate) {
            scheduled = false
            lastKickAt = SystemClock.elapsedRealtime()
        }
        val context = ContextHolder.obtain(null)
        val phoneIds = activePhoneIds()
        if (phoneIds.isEmpty()) {
            Trace.emit(module, Log.WARN, "ims-kick($reason): no active phone to restart")
            return
        }
        phoneIds.forEach { phoneId ->
            val outcome = kickOne(context, phoneId)
            Trace.emit(module, Log.INFO, "ims-kick($reason) phoneId=$phoneId: $outcome")
            DiagReporter.report("ims-kick", "$reason phoneId=$phoneId $outcome")
        }
    }

    /**
     * Asks the telephone app to hand the (now overridden) configuration to the IMS service
     * again, which rebuilds its feature containers and starts a fresh registration. This is
     * the same refresh the framework performs when the SIM is power cycled, minus the UI.
     */
    private fun kickOne(context: Context?, phoneId: Int): String {
        val viaManager = tryUpdateImsServiceConfig(context, phoneId)
        if (viaManager != null) return viaManager
        return tryResetIms(context, phoneId)
    }

    /**
     * Loads a class through the host process classloader first.
     *
     * The module classloader only sees the boot classpath plus the module APK; classes that
     * live in an apex (`android.telephony.ITelephony` on recent releases) are visible to the
     * phone app but not to us, which is exactly the `ClassNotFoundException` seen in 1.1.1.
     */
    private fun load(context: Context?, name: String): Class<*> {
        val loaders = ArrayList<ClassLoader>(3)
        context?.classLoader?.let { loaders.add(it) }
        loaders.add(javaClass.classLoader)
        loaders.add(ClassLoader.getSystemClassLoader())
        var failure: Throwable? = null
        for (loader in loaders) {
            try {
                return Class.forName(name, false, loader)
            } catch (t: Throwable) {
                failure = t
            }
        }
        throw failure ?: ClassNotFoundException(name)
    }

    private fun tryUpdateImsServiceConfig(context: Context?, phoneId: Int): String? {
        if (context == null) return null
        val methods = try {
            load(context, "android.telephony.ImsManager").methods.filter {
                it.name == "updateImsServiceConfig"
            }
        } catch (t: Throwable) {
            return null
        }
        for (method in methods) {
            val args: Array<Any?> = when (method.parameterCount) {
                3 -> if (
                    method.parameterTypes[0] == Context::class.java &&
                    method.parameterTypes[1] == Int::class.javaPrimitiveType &&
                    method.parameterTypes[2] == Boolean::class.javaPrimitiveType
                ) {
                    arrayOf(context, phoneId, true)
                } else {
                    null
                }
                2 -> if (
                    method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    method.parameterTypes[1] == Boolean::class.javaPrimitiveType
                ) {
                    arrayOf(phoneId, true)
                } else {
                    null
                }
                else -> null
            } ?: continue
            try {
                method.isAccessible = true
                method.invoke(null, *args)
                return "updateImsServiceConfig"
            } catch (t: Throwable) {
                Trace.emit(null, Log.DEBUG, "ims-kick: updateImsServiceConfig(${method.parameterCount}) failed", t)
            }
        }
        return null
    }

    private fun tryResetIms(context: Context?, phoneId: Int): String {
        val binder = try {
            load(context, "android.os.ServiceManager")
                .getMethod("getService", String::class.java)
                .invoke(null, "phone")
        } catch (t: Throwable) {
            "unavailable (ServiceManager: ${t.javaClass.simpleName})"
        }
        if (binder !is IBinder) return binder.toString()

        val interfaces = listOf(
            "android.telephony.ITelephony",
            "com.android.internal.telephony.ITelephony",
        )
        var last: Throwable? = null
        for (name in interfaces) {
            try {
                val telephony = load(context, "$name\$Stub")
                    .getMethod("asInterface", IBinder::class.java)
                    .invoke(null, binder)
                load(context, name)
                    .getMethod("resetIms", Int::class.javaPrimitiveType)
                    .invoke(telephony, phoneId)
                return "resetIms($name)"
            } catch (t: Throwable) {
                last = t
            }
        }
        return "unavailable (${last?.javaClass?.simpleName}: ${last?.message})"
    }

    /**
     * Slots that currently have a SIM. The active subscription list is preferred (it also
     * tells us which slot is live); the modem count is the fallback when the list cannot be
     * read yet, which is normal for the first seconds after boot.
     */
    private fun activePhoneIds(): List<Int> {
        val subIds = try {
            Class.forName("android.telephony.SubscriptionManager")
                .getMethod("getActiveSubIdList")
                .invoke(null) as? IntArray
        } catch (t: Throwable) {
            null
        }
        if (subIds != null && subIds.isNotEmpty()) {
            val phoneIds = subIds.map { phoneIdFor(it) }.filter { it >= 0 }.distinct()
            if (phoneIds.isNotEmpty()) return phoneIds
        }
        val modemCount = try {
            Class.forName("android.telephony.TelephonyManager")
                .getMethod("getActiveModemCount")
                .invoke(null) as Int
        } catch (t: Throwable) {
            1
        }
        return (0 until modemCount).toList()
    }

    private fun phoneIdFor(subId: Int): Int = try {
        Class.forName("android.telephony.SubscriptionManager")
            .getMethod("getPhoneId", Int::class.javaPrimitiveType)
            .invoke(null, subId) as? Int ?: -1
    } catch (t: Throwable) {
        -1
    }
}
