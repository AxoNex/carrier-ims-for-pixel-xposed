package io.github.axonex.carrierims.xposed

import android.content.Context

/**
 * Resolves a usable [Context] from inside a hooked system process.
 *
 * `com.android.phone` has no `Application` we can reach through the Xposed API, so the
 * first choice is the `mContext` field of the object being hooked (the
 * `CarrierConfigLoader`). The `ActivityThread` fallbacks cover the other scopes.
 */
internal object ContextHolder {

    @Volatile
    private var cached: Context? = null

    fun obtain(anchor: Any?): Context? {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val context = fromAnchor(anchor) ?: fromActivityThread()
            if (context != null) cached = context
            return context
        }
    }

    /** Reads the `mContext` field of [anchor] (or of one of its superclasses). */
    private fun fromAnchor(anchor: Any?): Context? {
        if (anchor == null) return null
        var type: Class<*>? = anchor.javaClass
        while (type != null && type != Any::class.java) {
            val field = try {
                type.getDeclaredField("mContext")
            } catch (_: NoSuchFieldException) {
                null
            }
            if (field != null) {
                try {
                    field.isAccessible = true
                    val value = field.get(anchor)
                    if (value is Context) return value
                } catch (_: Throwable) {
                    // fall through to the ActivityThread fallbacks
                }
            }
            type = type.superclass
        }
        return null
    }

    private fun fromActivityThread(): Context? {
        val activityThread = invokeStatic("android.app.ActivityThread", "currentActivityThread")
            ?: return null
        val threadClass = activityThread.javaClass
        (invokeNoArgs(threadClass, activityThread, "getSystemContext") as? Context)?.let { return it }
        return invokeStatic("android.app.ActivityThread", "currentApplication") as? Context
    }

    private fun invokeStatic(className: String, methodName: String): Any? = try {
        Class.forName(className).getMethod(methodName).invoke(null)
    } catch (_: Throwable) {
        null
    }

    private fun invokeNoArgs(type: Class<*>, receiver: Any, methodName: String): Any? = try {
        type.getMethod(methodName).invoke(receiver)
    } catch (_: Throwable) {
        null
    }
}
