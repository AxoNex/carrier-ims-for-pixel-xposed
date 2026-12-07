package dev.axonex.carrierims.xposed

import android.content.Context
import android.os.Bundle
import android.os.Process
import android.net.Uri
import android.util.Log
import dev.axonex.carrierims.diag.DiagProvider
import io.github.libxposed.api.XposedInterface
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

    /** The module instance, only used to write failures where the manager can see them. */
    @Volatile
    private var module: XposedInterface? = null

    /**
     * Package name of the app that actually owns this process (`com.android.phone`,
     * `com.android.networkstack`, ...).
     *
     * Needed because `ContentProvider` acquisition is checked as "does this package belong to
     * the calling uid". The injected process runs as the host's uid (1001 for the phone), while
     * our own package belongs to the app uid, and the system context reports the package
     * `android` (uid 1000). Only a context created for the *host* package satisfies
     * `ActivityManager` -- otherwise the call dies with
     * `SecurityException: Given calling package android does not match caller's uid 1001`.
     */
    @Volatile
    private var hostPackage: String = ""

    fun host(packageName: String) {
        hostPackage = packageName
    }

    fun init(module: XposedInterface, process: String) {
        this.module = module
        authority = DiagProvider.authorityFor(module.moduleApplicationInfo.packageName)
        processName = process
    }

    fun report(event: String, detail: String = "") {
        val target = authority ?: return
        executor.execute {
            val base = ContextHolder.obtain(null)
            if (base == null) {
                // No Context means no provider call is possible in this process. Say so once a
                // minute, because the manager log is the only place a user can see it.
                logFailure(null)
                return@execute
            }
            val host = hostPackage
            val context = try {
                if (host.isEmpty()) base else base.createPackageContext(host, Context.CONTEXT_IGNORE_SECURITY)
            } catch (t: Throwable) {
                logFailure(t)
                return@execute
            }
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
                logFailure(t)
            }
        }
    }

    private fun logFailure(t: Throwable?) {
        val now = System.currentTimeMillis()
        if (now - lastFailureLoggedAt <= 60_000L) return
        lastFailureLoggedAt = now
        val message = "diagnostics sink unavailable for '$processName'"
        Trace.emit(module, Log.WARN, if (t == null) "$message: no Context" else message, t)
    }
}

