package dev.axonex.carrierims.xposed

import android.content.Context
import android.os.Bundle
import android.os.Process
import android.net.Uri
import android.util.Log
import dev.axonex.carrierims.diag.DiagProvider
import java.util.concurrent.Executors

/**
 * Writes diagnostics from the injected processes into this app's [DiagProvider].
 *
 * Why not just log? Inside `com.android.phone` the module cannot write our files, the
 * framework remote preferences are read only, and on some builds logcat buffers are simply
 * not readable from a PC. The provider gives the home screen a direct view of what the hooks
 * actually did, which is the difference between "module loaded" and "overrides reached IMS".
 *
 * All calls are fire-and-forget on one daemon thread: a carrier config read must never block
 * on a binder round trip to an app that may still be cold starting.
 */
internal object DiagReporter {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "carrier-ims-diag").apply { isDaemon = true }
    }

    @Volatile
    private var authority: String? = null

    @Volatile
    private var processName: String = ""

    @Volatile
    private var lastFailureLoggedAt: Long = 0L

    fun init(modulePackageName: String, process: String) {
        authority = DiagProvider.authorityFor(modulePackageName)
        processName = process
    }

    fun report(event: String, detail: String = "") {
        val target = authority ?: return
        executor.execute {
            val context = ContextHolder.obtain(null) ?: return@execute
            val extras = Bundle().apply {
                putLong(DiagProvider.EXTRA_TIME, System.currentTimeMillis())
                putString(DiagProvider.EXTRA_EVENT, event)
                putString(DiagProvider.EXTRA_DETAIL, detail)
                putString(DiagProvider.EXTRA_PROCESS, processName)
                putInt(DiagProvider.EXTRA_PID, Process.myPid())
            }
            try {
                context.contentResolver.call(Uri.parse("content://$target"), DiagProvider.METHOD_EVENT, null, extras)
            } catch (t: Throwable) {
                // Never let diagnostics break the hook path; log the failure at most once a minute.
                val now = System.currentTimeMillis()
                if (now - lastFailureLoggedAt > 60_000L) {
                    lastFailureLoggedAt = now
                    Log.w(CarrierImsModule.TAG, "diagnostics sink unavailable", t)
                }
            }
        }
    }
}
