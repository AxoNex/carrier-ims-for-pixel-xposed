package io.github.axonex.carrierims.xposed

import io.github.axonex.carrierims.settings.CarrierSettings
import io.github.axonex.carrierims.settings.Feature
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Some carriers gate VoLTE behind a second layer: the IMS VoIMS opt-in flag has to be
 * enabled through [android.telephony.ims.ProvisioningManager] before the stack registers
 * IMS at all. Carrier config alone cannot fix that, so the config hook piggybacks a
 * one-shot write per subscription.
 *
 * Every member used here is `@SystemApi` (i.e. `@hide` in the public SDK), so it is
 * reached reflectively; the constant values are read from the framework too instead of
 * being hard-coded, because those numbers are internal ABI. Success is confirmed by
 * reading the value back.
 */
internal class ImsProvisioning(
    private val log: (String, Throwable?) -> Unit,
    private val onProvisioned: (Int) -> Unit = {},
) {

    private val settled: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val inFlight: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val attempts = ConcurrentHashMap<Int, Int>()

    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "carrier-ims-provisioning").apply { isDaemon = true }
    }

    init {
        instances += this
    }

    /** Stops the worker thread; required before a hot reload may retire this generation. */
    fun shutdown() {
        instances -= this
        scheduler.shutdownNow()
    }

    fun ensure(settings: CarrierSettings, subId: Int) {
        if (subId < 0) return
        if (!settings.anyEnabled(Feature.VOLTE, Feature.VOWIFI, Feature.UT)) return
        if (settled.contains(subId)) return
        if (!inFlight.add(subId)) return
        schedule(subId, FIRST_DELAY_MS)
    }

    private fun schedule(subId: Int, delayMs: Long) {
        try {
            scheduler.schedule({ attempt(subId) }, delayMs, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            inFlight.remove(subId)
            log("VoIMS opt-in could not be scheduled for subId=$subId", t)
        }
    }

    private fun attempt(subId: Int) {
        try {
            writeVoImsOptIn(subId)
            settled.add(subId)
            inFlight.remove(subId)
            log("VoIMS opt-in enabled for subId=$subId", null)
            // The flag only matters if the IMS stack tries to register again after seeing it;
            // the restarter asks it to do exactly that (see ImsRestarter).
            try {
                onProvisioned(subId)
            } catch (t: Throwable) {
                log("ims restart after provisioning failed for subId=$subId", t)
            }
        } catch (t: Throwable) {
            val attempt = attempts.merge(subId, 1) { previous, increment -> previous + increment } ?: 1
            if (attempt >= MAX_ATTEMPTS) {
                settled.add(subId)
                inFlight.remove(subId)
                log("VoIMS opt-in gave up for subId=$subId after $attempt attempts", t)
            } else {
                if (attempt == 1) {
                    // The value is applied asynchronously by the telephony service, so reading
                    // it back in the same instant still returns -1. Waiting is the point of the
                    // backoff -- retrying in a tight loop only produced ten identical failures.
                    log(
                        "VoIMS opt-in not visible yet for subId=$subId (applied asynchronously), retrying",
                        null,
                    )
                }
                schedule(subId, backoffMillis(attempt))
            }
        }
    }

    private fun backoffMillis(attempt: Int): Long =
        minOf(FIRST_DELAY_MS shl (attempt - 1), MAX_DELAY_MS)

    private fun writeVoImsOptIn(subId: Int) {
        val managerClass = Class.forName("android.telephony.ims.ProvisioningManager")
        val key = managerClass.getField("KEY_VOIMS_OPT_IN_STATUS").getInt(null)
        val enabled = managerClass.getField("PROVISIONING_VALUE_ENABLED").getInt(null)

        val manager = managerClass.getMethod("createForSubscriptionId", Int::class.javaPrimitiveType)
            .invoke(null, subId)
            ?: throw IllegalStateException("ProvisioningManager.createForSubscriptionId returned null")
        val getter = managerClass.getMethod("getProvisioningIntValue", Int::class.javaPrimitiveType)

        if (getter.invoke(manager, key) == enabled) return

        managerClass.getMethod(
            "setProvisioningIntValue",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        ).invoke(manager, key, enabled)

        val after = getter.invoke(manager, key)
        if (after != enabled) throw IllegalStateException("VoIMS opt-in still $after")
    }

    companion object {
        private const val MAX_ATTEMPTS = 8

        /** First verification delay; doubled on every attempt up to [MAX_DELAY_MS]. */
        private const val FIRST_DELAY_MS = 400L
        private const val MAX_DELAY_MS = 8_000L

        /** Every instance created by this generation, so a hot reload can stop them all. */
        private val instances: MutableSet<ImsProvisioning> =
            java.util.Collections.newSetFromMap(ConcurrentHashMap())

        fun shutdownAll() {
            instances.toList().forEach { it.shutdown() }
        }

        fun create(
            module: XposedInterface,
            onProvisioned: (Int) -> Unit = {},
        ): ImsProvisioning = ImsProvisioning(
            log = { message, error ->
                Trace.emit(module, if (error == null) android.util.Log.INFO else android.util.Log.WARN, message, error)
            },
            onProvisioned = onProvisioned,
        )

        const val TAG = "CarrierImsX"
    }
}
