package io.github.axonex.carrierims.xposed

import android.content.Context
import android.content.Intent
import android.os.Process
import android.util.Log
import io.github.axonex.carrierims.diag.DiagChannel
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.Executors

/**
 * Delivers diagnostics from the injected processes to the settings app.
 *
 * Three channels were tried before settling on a broadcast:
 *  - our own files: unreadable from the phone uid;
 *  - the framework remote preferences: read only on the injected side;
 *  - our ContentProvider: rejected because uid 1001 does not own the authority and
 *    `ActivityManager` matches providers by calling package.
 *
 * A plain broadcast from the phone process needs no permission and no shared trust; the app
 * only listens while its UI is visible, which is the only moment the data matters.
 *
 * All sends are fire-and-forget on one daemon thread, and a carrier config read never waits
 * for them.
 */
internal object DiagReporter {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "carrier-ims-diag").apply { isDaemon = true }
    }

    @Volatile
    private var appPackage: String = ""

    @Volatile
    private var processName: String = ""

    @Volatile
    private var lastFailureLoggedAt: Long = 0L

    /**
     * Echoed in every packet; the receiver drops packets carrying another value. Empty until
     * the app has stored its token, which happens on first launch and then persists.
     */
    @Volatile
    private var token: String = ""

    fun setToken(value: String) {
        token = value
    }

    /** The module instance, only used to write failures where the manager can see them. */
    @Volatile
    private var module: XposedInterface? = null

    private val pendingGate = Any()

    /** Events that happened before the process context existed; flushed on the first send. */
    private val pending: java.util.ArrayDeque<Pair<String, String>> = java.util.ArrayDeque()

    private const val MAX_PENDING = 8

    fun init(module: XposedInterface, process: String) {
        this.module = module
        appPackage = module.moduleApplicationInfo.packageName
        processName = process
    }

    /** Alias kept for the existing call sites: the owning package is not needed any more. */
    fun host(@Suppress("UNUSED_PARAMETER") packageName: String) = Unit

    fun report(event: String, detail: String = "") {
        executor.execute { send(DiagChannel.TYPE_EVENT, event, detail) }
    }

    /** Publishes the latest registration sample for the home screen status line. */
    fun publishStatus(sample: String) {
        executor.execute {
            val context = ContextHolder.obtain(null)
            if (context == null) {
                logFailure(null)
                return@execute
            }
            val intent = Intent(DiagChannel.ACTION).apply {
                setPackage(appPackage)
                putExtra(DiagChannel.EXTRA_TYPE, DiagChannel.TYPE_STATUS)
                putExtra(DiagChannel.EXTRA_STATE, sample)
                putExtra(DiagChannel.EXTRA_TOKEN, token)
                putExtra(DiagChannel.EXTRA_TIME, System.currentTimeMillis())
            }
            try {
                context.sendBroadcast(intent)
            } catch (t: Throwable) {
                logFailure(t)
            }
        }
    }

    private fun send(type: String, event: String, detail: String) {
        val context = ContextHolder.obtain(null)
        if (context == null || appPackage.isEmpty()) {
            // No Context yet (the process is still starting) or the app package is unknown.
            // Queue instead of dropping; the next successful send flushes the queue.
            synchronized(pendingGate) {
                if (pending.size >= MAX_PENDING) pending.removeFirst()
                pending.addLast(event to detail)
            }
            logFailure(null)
            return
        }
        flush(context)
        broadcast(context, type, event, detail)
    }

    private fun flush(context: Context) {
        val queued = synchronized(pendingGate) {
            val snapshot = pending.toList()
            pending.clear()
            snapshot
        }
        queued.forEach { (name, text) -> broadcast(context, DiagChannel.TYPE_EVENT, name, text) }
    }

    private fun broadcast(context: Context, type: String, event: String, detail: String) {
        val intent = Intent(DiagChannel.ACTION).apply {
            setPackage(appPackage)
            putExtra(DiagChannel.EXTRA_TYPE, type)
            putExtra(DiagChannel.EXTRA_EVENT, event)
            putExtra(DiagChannel.EXTRA_DETAIL, detail)
            putExtra(DiagChannel.EXTRA_PROCESS, processName)
            putExtra(DiagChannel.EXTRA_PID, Process.myPid())
            putExtra(DiagChannel.EXTRA_TOKEN, token)
            putExtra(DiagChannel.EXTRA_TIME, System.currentTimeMillis())
        }
        try {
            context.sendBroadcast(intent)
        } catch (t: Throwable) {
            logFailure(t)
        }
    }

    private fun logFailure(t: Throwable?) {
        val now = System.currentTimeMillis()
        if (now - lastFailureLoggedAt <= 60_000L) return
        lastFailureLoggedAt = now
        val message = "diagnostics broadcast unavailable for '$processName'"
        Trace.emit(module, Log.WARN, if (t == null) "$message: no Context" else message, t)
    }
}
