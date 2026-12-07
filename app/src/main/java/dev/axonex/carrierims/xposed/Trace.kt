package dev.axonex.carrierims.xposed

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
        val tag = tagOf(module)
        val text = PREFIX + message
        try {
            if (throwable == null) {
                module?.log(priority, tag, text)
            } else {
                module?.log(priority, tag, text, throwable)
            }
        } catch (_: Throwable) {
            // The framework log is best effort; logcat below must still run.
        }
        try {
            if (throwable == null) {
                Log.println(priority, tag, text)
            } else {
                Log.println(priority, tag, "$text: $throwable")
            }
        } catch (_: Throwable) {
        }
    }

    private fun tagOf(module: XposedInterface?): String = try {
        val name = module?.frameworkName.orEmpty()
        if (name.contains("Vector", ignoreCase = true)) VECTOR_TAG else TAG
    } catch (_: Throwable) {
        TAG
    }
}
