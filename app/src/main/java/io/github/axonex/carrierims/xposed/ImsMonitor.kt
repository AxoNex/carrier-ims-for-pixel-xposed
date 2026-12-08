package io.github.axonex.carrierims.xposed

import android.os.SystemClock
import android.util.Log
import io.github.axonex.carrierims.settings.Feature
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Watches the IMS registration of every active subscription and feeds the status line of the
 * home screen.
 *
 * When the watchdog switch is on, a subscription that *was* registered and then lost the
 * registration makes the IMS stack try again: that is the one case a config override cannot
 * fix by itself, because the stack is event driven and nothing would trigger a new attempt.
 * Boot-time failure is left to [ImsRestarter.onProvisioned], so the two never compete.
 *
 * The sample runs on its own daemon thread and only reads; a carrier config read path must
 * never wait for it.
 */
internal object ImsMonitor {

    /** Give the telephony stack a moment to start before the first sample. */
    private const val FIRST_SAMPLE_MS = 4_000L

    private const val POLL_INTERVAL_MS = 15_000L

    /** A watchdog retry must not fight the provisioning kick: at most one per minute. */
    private const val MIN_KICK_INTERVAL_MS = 60_000L

    /** A kick tears the registration down for a moment; do not read that as a new loss. */
    private const val POST_KICK_SUPPRESS_MS = 30_000L

    private val gate = Any()

    @Volatile
    private var scheduler: ScheduledThreadPoolExecutor? = null

    @Volatile
    private var module: XposedInterface? = null

    @Volatile
    private var lastKickAt = 0L

    /** Last classification per slot, used to detect a registration that was lost. */
    private val lastBySlot = ConcurrentHashMap<Int, String>()

    fun start(module: XposedInterface) {
        this.module = module
        synchronized(gate) {
            if (scheduler != null) return
            val created = ScheduledThreadPoolExecutor(1) { runnable ->
                Thread(runnable, "carrier-ims-monitor").apply { isDaemon = true }
            }
            created.removeOnCancelPolicy = true
            created.scheduleWithFixedDelay(
                { sample("poll") },
                FIRST_SAMPLE_MS,
                POLL_INTERVAL_MS,
                TimeUnit.MILLISECONDS,
            )
            scheduler = created
        }
        Trace.emit(module, Log.INFO, "ims-monitor started (sample every ${POLL_INTERVAL_MS / 1000}s)")
    }

    /** One immediate sample; the settings UI asks for it when it is opened. */
    fun refreshNow(reason: String) {
        val executor = scheduler ?: return
        try {
            executor.execute { sample(reason) }
        } catch (t: Throwable) {
            // The executor may already be shut down by a hot reload; the next generation
            // starts a fresh monitor.
        }
    }

    fun shutdown() {
        synchronized(gate) {
            scheduler?.shutdownNow()
            scheduler = null
        }
        lastBySlot.clear()
        lastKickAt = 0L
    }

    private fun sample(reason: String) {
        val module = module ?: return
        val context = ContextHolder.obtain(null)
        val subscriptions = activeSubscriptions()
        if (subscriptions.isEmpty()) {
            DiagReporter.publishStatus("")
            return
        }
        val states = LinkedHashMap<Int, String>()
        var changed = false
        var lost = false
        for ((slot, subId) in subscriptions) {
            val state = ImsStatusProbe.classify(context, slot, subId)
            val previous = lastBySlot.put(slot, state)
            states[slot] = state
            if (previous != state) changed = true
            if (previous == ImsStatusProbe.REGISTERED && state == ImsStatusProbe.DEREGISTERED) {
                lost = true
            }
        }
        if (changed || reason != "poll") {
            DiagReporter.publishStatus(
                states.entries.joinToString(";") { entry -> "${entry.key}:${entry.value}" },
            )
        }
        if (!lost) return
        if (!watchdogEnabled()) return
        // The provisioning kick (or a settings kick) just restarted the IMS stack; the
        // deregistered sample right after it is expected and must not trigger another kick.
        if (ImsRestarter.millisSinceLastKick() < POST_KICK_SUPPRESS_MS) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastKickAt < MIN_KICK_INTERVAL_MS) return
        lastKickAt = now
        val slots = states.filterValues { it == ImsStatusProbe.DEREGISTERED }.keys
            .joinToString(",")
        Trace.emit(
            module,
            Log.INFO,
            "ims-monitor: registration lost on slot(s) $slots, asking the IMS stack to register again",
        )
        DiagReporter.report("ims-monitor", "registration lost on slot(s) $slots")
        ImsRestarter.onRegistrationLost(module)
    }

    private fun watchdogEnabled(): Boolean = try {
        RemoteConfig.settings().isEnabled(Feature.IMS_MONITOR)
    } catch (t: Throwable) {
        false
    }

    /**
     * Slot/subscription pairs that can have an IMS registration. The active subscription
     * list is preferred; the modem count is the fallback for the first seconds after boot,
     * when the subscription list itself is not ready yet.
     */
    private fun activeSubscriptions(): List<Pair<Int, Int>> {
        val subIds = try {
            Class.forName("android.telephony.SubscriptionManager")
                .getMethod("getActiveSubIdList")
                .invoke(null) as? IntArray
        } catch (t: Throwable) {
            null
        }
        if (subIds != null && subIds.isNotEmpty()) {
            val mapped = subIds.map { subId -> slotFor(subId) to subId }
                .filter { it.first >= 0 }
                .distinctBy { it.first }
            if (mapped.isNotEmpty()) return mapped
        }
        val modems = try {
            Class.forName("android.telephony.TelephonyManager")
                .getMethod("getActiveModemCount")
                .invoke(null) as Int
        } catch (t: Throwable) {
            1
        }
        return (0 until modems).map { slot -> slot to -1 }
    }

    private fun slotFor(subId: Int): Int = try {
        Class.forName("android.telephony.SubscriptionManager")
            .getMethod("getSlotIndex", Int::class.javaPrimitiveType)
            .invoke(null, subId) as? Int ?: -1
    } catch (t: Throwable) {
        -1
    }
}
