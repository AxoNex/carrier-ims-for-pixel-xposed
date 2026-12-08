package io.github.axonex.carrierims.xposed

import android.os.PersistableBundle
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Intercepts the carrier config reads inside `com.android.phone`.
 *
 * `CarrierConfigLoader` is the binder service every carrier config read funnels through
 * (`CarrierConfigManager` in any process -> `ICarrierConfigLoader` -> this loader), so
 * patching the bundle on its way out covers phone, IMS, settings UI and third party
 * readers at once. Nothing is written to disk and no permission is checked on our side,
 * which is exactly why this survives reboots and app updates.
 *
 * The returned bundle is a fresh merge built per call, so mutating it cannot leak into
 * the loader's own cache (that would keep an override alive after the user disabled it).
 *
 * The class is also a [XposedInterface.Hooker] so a hot reload can hand the same logic to
 * [reconcile], which swaps the hooker of every existing hook handle instead of waiting
 * for the next cold start of the process.
 */
internal class CarrierConfigHook(
    private val module: XposedModule,
    private val processName: String,
) : XposedInterface.Hooker {

    private val provisioning = ImsProvisioning.create(module) { subId ->
        ImsRestarter.onProvisioned(module, subId)
    }
    private val refreshNotifier = ConfigRefreshNotifier(::logError)

    /** Subscriptions that already reported a successful override, to keep logcat readable. */
    private val reportedReads = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    /**
     * Installs the hook and returns its handle so a later hot reload can replace it.
     *
     * Called as early as `onPackageLoaded`, before `PhoneApp.onCreate()` builds the phone
     * objects, so the IMS stack already sees the overrides on its very first read.
     */
    fun install(loader: ClassLoader?): List<HookHandle> {
        val loaderClass = loadLoaderClass(loader)
        val method = funnelOf(loaderClass) ?: run {
            if (loaderClass == null) {
                log(Log.ERROR, "carrier config loader is missing", null)
            } else {
                log(Log.ERROR, "no carrier config funnel found; declared: ${describe(loaderClass)}", null)
            }
            return emptyList()
        }
        log(Log.INFO, "loader surface: ${surface(loaderClass)}", null)
        val handle = hookOne(method) ?: return emptyList()
        log(Log.INFO, "hooked ${method.toGenericString()}", null)
        return listOf(handle)
    }

    /**
     * Hot reload entry point: the framework already swapped the module code, the hooks this
     * process installed are still on the old hookers and are passed in as [oldHandles].
     * The handle of the funnel is re-pointed at the new hooker; if this process somehow has
     * none yet, the funnel is hooked from scratch.
     */
    fun reconcile(oldHandles: List<HookHandle>, loader: ClassLoader?): Int {
        var changed = 0
        for (handle in oldHandles) {
            val executable = handle.executable
            if (!isFunnel(executable)) continue
            try {
                handle.replaceHook(this)
                changed++
            } catch (t: Throwable) {
                log(Log.ERROR, "cannot replace hook for ${executable.name}", t)
            }
        }
        if (changed == 0) {
            val method = funnelOf(loadLoaderClass(loader))
            if (method != null && hookOne(method) != null) changed++
        }
        return changed
    }

    private fun hookOne(method: Method): HookHandle? = try {
        module.hook(method)
            .setPriority(XposedInterface.PRIORITY_HIGHEST)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .setId("carrier-config:" + method.name)
            .intercept(this)
    } catch (t: Throwable) {
        log(Log.ERROR, "cannot hook ${method.name}", t)
        null
    }

    private fun isFunnel(executable: Executable): Boolean =
        executable.declaringClass.name == LOADER_CLASS &&
            executable.name == FUNNEL &&
            executable is Method &&
            !Modifier.isStatic(executable.modifiers) &&
            executable.returnType == PersistableBundle::class.java

    private fun loadLoaderClass(loader: ClassLoader?): Class<*>? = try {
        Class.forName(LOADER_CLASS, false, loader)
    } catch (t: Throwable) {
        null
    }

    /**
     * The single method every carrier config read ends up in: `getConfigForSubId` and
     * `getConfigSubsetForSubIdWithFeature` both call `getConfigForSubIdWithFeature`, which
     * merges the default, carrier app, persistent override and runtime override bundles.
     * Hooking that one method keeps the surface minimal and independent of the callers.
     */
    private fun funnelOf(loaderClass: Class<*>?): Method? {
        val declared = try {
            loaderClass?.declaredMethods?.toList()
        } catch (t: Throwable) {
            null
        } ?: return null
        return declared.firstOrNull { isFunnel(it) }
    }

    /**
     * Every method of the loader that hands a [PersistableBundle] back, as `name/arity`.
     *
     * Logged once per process: if a future Android renames the funnel or splits it in two,
     * the module log shows the new surface instead of only "hook did not install".
     */
    private fun surface(loaderClass: Class<*>?): String = try {
        val methods = loaderClass?.declaredMethods?.toList().orEmpty()
        val readers = methods.filter { it.returnType == PersistableBundle::class.java }
        "${methods.size} methods, ${readers.size} bundle readers: " +
            readers.joinToString { "${it.name}/${it.parameterCount}" }
    } catch (t: Throwable) {
        "<unavailable: ${t.message}>"
    }

    override fun intercept(chain: XposedInterface.Chain): Any? {
        val result = chain.proceed()
        if (result !is PersistableBundle) return result
        val subId = chain.args.firstOrNull { it is Int } as? Int ?: -1
        try {
            val settings = RemoteConfig.settings()
            CarrierOverrides.apply(result, settings)
            provisioning.ensure(settings, subId)
            refreshNotifier.notifyIfChanged(
                context = ContextHolder.obtain(chain.thisObject),
                loader = chain.thisObject,
                subId = subId,
                version = settings.version,
            )
            if (reportedReads.add(subId)) {
                log(
                    Log.INFO,
                    "overrides applied to a config read for subId=$subId " +
                        "(version=${settings.version}, features=${settings.enabled.size})",
                    null,
                )
                DiagReporter.report(
                    "override-applied",
                    "subId=$subId version=${settings.version} features=${settings.enabled.size}",
                )
            }
        } catch (t: Throwable) {
            log(Log.WARN, "carrier config override failed for subId=$subId", t)
        }
        return result
    }

    private fun frameworkLabel(): String = "${frameworkName()} ${frameworkVersion()}"

    private fun frameworkName(): String = try {
        module.frameworkName
    } catch (t: Throwable) {
        "unknown"
    }

    private fun frameworkVersion(): String = try {
        module.frameworkVersion
    } catch (t: Throwable) {
        "unknown"
    }

    private fun describe(clazz: Class<*>): String = try {
        (clazz.declaredMethods.toList() + clazz.methods.toList())
            .distinct()
            .filter { it.returnType == PersistableBundle::class.java }
            .joinToString { it.toGenericString() }
    } catch (t: Throwable) {
        "<unavailable: ${t.message}>"
    }

    /** Framework log plus logcat, through [Trace] so a manager tag filter cannot hide it. */
    private fun log(priority: Int, message: String, throwable: Throwable?) {
        Trace.emit(module, priority, message, throwable)
    }

    private fun logError(message: String, throwable: Throwable?) = log(Log.WARN, message, throwable)

    companion object {
        const val TAG = "CarrierImsX"

        const val LOADER_CLASS = "com.android.phone.CarrierConfigLoader"

        /**
         * The one method every read funnels through. Keeping the surface at a single
         * method makes the override independent of which binder entry point a caller
         * happens to use and of entry points added or removed by future releases.
         */
        private const val FUNNEL = "getConfigForSubIdWithFeature"
    }
}
