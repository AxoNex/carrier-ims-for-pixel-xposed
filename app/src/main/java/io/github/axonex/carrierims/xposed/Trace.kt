package io.github.axonex.carrierims.xposed

import android.util.Log
import io.github.libxposed.api.XposedInterface

/**
 * The single place that decides where a diagnostic line goes.
 *
 * Two framework behaviours forced this indirection:
 *
 *  - The log a manager shows is not the logcat buffer. Frameworks that produce it run a
 *    `logcat` tail of their own and route entries by tag. Vector's filter keeps exactly
 *    `VectorContext`, `VectorLegacyBridge`, `VectorModuleManager` and `XSharedPreferences`
 *    (plus a `Vector*`/`LSPosed*` prefix set for the verbose file), and *silently drops*
 *    every other tag. A module logging under its own tag is therefore invisible in the
 *    manager no matter what it does.
 *  - `adb logcat` sees every tag, so it remains the fallback channel, but it needs a
 *    computer, which is exactly what the user does not have when reporting a problem.
 *
 * When the framework is known to filter by tag we borrow a whitelisted tag and prefix the
 * text with `carrierims:`, so the line is captured by the manager *and* still greppable.
 */
internal object Trace {

    /** Tag used everywhere else; also the tag `adb logcat -s CarrierImsX` filters on. */
    const val TAG = "CarrierImsX"

    /** One of the tags Vector's native filter always routes to the manager's module log. */
    private const val VECTOR_TAG = "VectorContext"

    private const val PREFIX = "carrierims: "

    fun emit(
        module: XposedInterface?,
        priority: Int,
        message: String,
        throwable: Throwable? = null,
    ) {
        val text = PREFIX + message
        val target = module
        if (target != null && isVector(target)) {
            // Vector's own `log()` is one `Log.println`, and it prefixes the module package, so
            // a single call already produces the captured line. Writing logcat as well would
            // duplicate every message (that is exactly what the first build of this did).
            try {
                if (throwable == null) {
                    target.log(priority, VECTOR_TAG, text)
                } else {
                    target.log(priority, VECTOR_TAG, text, throwable)
                }
                return
            } catch (_: Throwable) {
                // Fall through to the plain logcat write below.
            }
        }
        try {
            if (throwable == null) {
                module?.log(priority, TAG, text)
            } else {
                module?.log(priority, TAG, text, throwable)
            }
        } catch (_: Throwable) {
            // The framework log is best effort; logcat below must still run.
        }
        try {
            if (throwable == null) {
                Log.println(priority, TAG, text)
            } else {
                Log.println(priority, TAG, "$text: $throwable")
            }
        } catch (_: Throwable) {
        }
    }

    private fun isVector(module: XposedInterface?): Boolean = try {
        module?.frameworkName.orEmpty().contains("Vector", ignoreCase = true)
    } catch (_: Throwable) {
        false
    }
}
