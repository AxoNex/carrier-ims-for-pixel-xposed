package io.github.axonex.carrierims.xposed

import android.content.Context
import android.telephony.TelephonyManager

/**
 * Best-effort "is IMS registered on this subscription" read.
 *
 * The answer lives in hidden telephony APIs. Depending on the Android release the read is
 * available as `TelephonyManager.isImsRegistered(subId)`, as a no-argument variant, or on
 * the `Phone` object the telephony app keeps per slot. `com.android.phone` is a platform
 * app, so hidden interfaces are reachable; the probe still tries the candidates in order,
 * remembers the one that worked and reports "unknown" instead of guessing.
 */
internal object ImsStatusProbe {

    const val REGISTERED = "registered"

    const val DEREGISTERED = "deregistered"

    const val UNKNOWN = "unknown"

    private const val TELEPHONY = "telephony"

    private const val PHONE = "phone"

    @Volatile
    private var preferred: String? = null

    /**
     * @param context any context usable in the host process (only its system service lookup
     * is used, so a system context is fine)
     * @param slot the SIM slot the subscription currently sits in
     * @param subId the subscription to ask about
     */
    fun classify(context: Context?, slot: Int, subId: Int): String {
        val order = buildList {
            preferred?.let(::add)
            if (TELEPHONY !in this) add(TELEPHONY)
            if (PHONE !in this) add(PHONE)
        }
        for (candidate in order) {
            val registered = when (candidate) {
                TELEPHONY -> viaTelephonyManager(context, subId)
                PHONE -> viaPhoneFactory(slot)
                else -> null
            } ?: continue
            preferred = candidate
            return if (registered) REGISTERED else DEREGISTERED
        }
        return UNKNOWN
    }

    private fun viaTelephonyManager(context: Context?, subId: Int): Boolean? {
        val manager = try {
            context?.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        } catch (t: Throwable) {
            null
        } ?: return null
        return invokeBoolean(manager, subId)
    }

    private fun viaPhoneFactory(slot: Int): Boolean? {
        val phone = try {
            Class.forName("com.android.internal.telephony.PhoneFactory")
                .getMethod("getPhone", Int::class.javaPrimitiveType)
                .invoke(null, slot)
        } catch (t: Throwable) {
            null
        } ?: return null
        return invokeBoolean(phone, -1)
    }

    /**
     * Calls the first `isImsRegistered` overload that accepts the receiver. A wrong overload
     * throws [IllegalArgumentException] and is simply skipped.
     */
    private fun invokeBoolean(receiver: Any, subId: Int): Boolean? {
        val methods = try {
            receiver.javaClass.methods.filter { it.name == "isImsRegistered" }
        } catch (t: Throwable) {
            return null
        }
        for (method in methods) {
            try {
                method.isAccessible = true
                val value = when (method.parameterCount) {
                    0 -> method.invoke(receiver)
                    1 -> method.invoke(receiver, subId)
                    else -> continue
                }
                if (value is Boolean) return value
            } catch (t: Throwable) {
                // Not this overload (or hidden API refused it); try the next one.
            }
        }
        return null
    }
}
