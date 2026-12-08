package dev.axonex.carrierims.xposed

import android.util.Log
import dev.axonex.carrierims.settings.CarrierSettings
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import java.util.concurrent.ConcurrentHashMap

/**
 * libxposed entry point (declared in `META-INF/xposed/java_init.list`).
 *
 * The module does no work of its own: every scope gets exactly the hook set it needs, and
 * the user configuration is read from the framework remote preferences group written by the
 * settings UI (see [RemoteConfig]).
 *
 * Hot reload (API 102) is supported: [onHotReloaded] runs in the freshly loaded module
 * instance and re-points every hook this process installed at the new hook logic, so
 * updating the APK no longer requires restarting `com.android.phone` / NetworkStack.
 */
class CarrierImsModule : XposedModule() {

    /** Packages whose hooks are in place; guards the `onPackageReady` fallback. */
    private val hookedPackages = ConcurrentHashMap.newKeySet<String>()

    private val installedPackages = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var processName: String = ""

    /**
     * Canary for the very first stage of the load: this runs when the framework instantiates the
     * entry class, before any callback is dispatched.
     *
     * It deliberately touches nothing but logcat. When both the manager log and the diagnostics
     * card are empty, the question is whether the class was ever created at all; this line
     * answers exactly that and nothing else can.
     */
    init {
        Trace.emit(this, Log.INFO, "entry class instantiated, pid=${android.os.Process.myPid()}")
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName.orEmpty()
        // Only the phone process has an IMS stack to restart when an IMS-relevant switch
        // flips; the network stack scopes have nothing to act on.
        val onImsSettingsChanged: ((CarrierSettings, CarrierSettings) -> Unit)? =
            if (processName == PHONE_PACKAGE) { _, _ ->
                ImsRestarter.onImsSettingsChanged(this)
            } else {
                null
            }
        val bound = RemoteConfig.bind(this, onImsSettingsChanged) {
            // The home screen asks for a fresh sample when it is opened.
            ImsMonitor.refreshNow("ui")
        }
        DiagReporter.init(this, processName)
        // `onHotReloaded` rebuilds this object without replaying the package callbacks, so the
        // reporter must also learn its host package here - otherwise every status sample after
        // a hot reload is dropped and the card keeps saying "waiting for the first sample".
        val diagnosticsPackage = processName.substringBefore(':')
        if (diagnosticsPackage.contains('.')) DiagReporter.host(diagnosticsPackage)
        if (processName == PHONE_PACKAGE) {
            ImsMonitor.start(this)
        }
        DiagReporter.report("module-loaded", describeFramework())
        // Everything below is written to the framework log (visible in the manager's log page)
        // as well as to logcat, so the module can be diagnosed without a computer attached.
        trace(Log.INFO, "loaded into '$processName' pid=${android.os.Process.myPid()} framework=${describeFramework()}")
        trace(
            Log.INFO,
            "framework properties=0x${java.lang.Long.toHexString(frameworkProperties)} " +
                "remote preferences=" + if (bound) "ready" else "unsupported",
        )
        if (bound) {
            val settings = RemoteConfig.settings()
            trace(
                Log.INFO,
                "settings v${settings.version}: " + settings.enabled.joinToString(",") { it.id } +
                    " thresholds=" + settings.thresholds.format(),
            )
        }
    }

    /**
     * Hooks are installed here, before the target app's `Application.onCreate()`.
     *
     * `com.android.phone` decides very early (inside `PhoneApp.onCreate()`) whether VoLTE /
     * VoNR are enabled, and the IMS stack reads the carrier config once while starting. A
     * hook installed in `onPackageReady` is too late for that first decision, which is why
     * the framework may never register. `onPackageLoaded` runs before any app code.
     */
    override fun onPackageLoaded(param: PackageLoadedParam) {
        val packageName = param.packageName
        // Resolve a Context before the app starts so diagnostics work from the first hook.
        ContextHolder.obtain(null)
        trace(Log.INFO, "package loaded: $packageName")
        val installed = when (packageName) {
            PHONE_PACKAGE -> CarrierConfigHook(this, processName).install(param.defaultClassLoader)
            NETWORK_STACK_PACKAGE, GMS_NETWORK_STACK_PACKAGE -> SettingsGlobalHook(this, processName).install()
            else -> emptyList()
        }
        // Diagnostics talk to the app through a ContentProvider, and the provider check is
        // "does this package belong to the calling uid". Injected processes run as the host
        // app's uid, so the reporter has to build its client context from *this* package.
        DiagReporter.host(packageName)
        DiagReporter.report("hooks-installed", "$packageName: ${installed.size} hook(s)")
        if (installed.isNotEmpty()) hookedPackages.add(packageName)
    }

    /** Fallback for frameworks where `onPackageLoaded` did not get the chance to run. */
    override fun onPackageReady(param: PackageReadyParam) {
        val packageName = param.packageName
        if (packageName in hookedPackages) {
            trace(Log.INFO, "package ready: $packageName, hooks already installed")
            return
        }
        if (!installedPackages.add(packageName)) return
        trace(Log.WARN, "package ready: $packageName, installing hooks late")
        val installed = when (packageName) {
            PHONE_PACKAGE -> CarrierConfigHook(this, processName).install(param.classLoader)
            NETWORK_STACK_PACKAGE, GMS_NETWORK_STACK_PACKAGE -> SettingsGlobalHook(this, processName).install()
            else -> {
                trace(Log.INFO, "no hooks for $packageName")
                return
            }
        }
        DiagReporter.host(packageName)
        DiagReporter.report("hooks-installed-late", "$packageName: ${installed.size} hook(s)")
        if (installed.isNotEmpty()) hookedPackages.add(packageName)
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        if (!installedPackages.add("system_server:" + processName)) return
        ContextHolder.obtain(null)
        trace(Log.INFO, "system server starting in '$processName'")
        SettingsGlobalHook(this, processName).install()
    }

    /**
     * Called on the old module instance, right before the framework swaps the module code.
     *
     * Returning `true` retires this generation, so everything this module owns has to be
     * stopped first: the provisioning worker thread and the remote preferences listener are
     * the only resources we hold. The installed hooks are left alone - the framework hands
     * their handles to [onHotReloaded] and we re-point them at the new code there.
     */
    override fun onHotReloading(param: HotReloadingParam): Boolean = try {
        trace(Log.INFO, "hot reload preparing in '$processName'")
        ImsProvisioning.shutdownAll()
        ImsRestarter.shutdownAll()
        ImsMonitor.shutdown()
        RemoteConfig.release()
        true
    } catch (t: Throwable) {
        trace(Log.ERROR, "hot reload rejected in '$processName'", t)
        false
    }

    /**
     * Called on the new module instance inside every process that had hooks installed.
     *
     * The framework passes the handles of the old hooks; the hookers are replaced in place,
     * which keeps the already loaded classes and their caches untouched. Entry points that
     * were not hooked by the previous version are installed for the layers this process was
     * already managing.
     */
    override fun onHotReloaded(param: HotReloadedParam) {
        processName = param.processName.orEmpty()
        ContextHolder.obtain(null)
        // The framework creates a fresh module instance for the new code and only replays
        // `onHotReloaded`, so the diagnostics reporter starts from an empty state here. Without
        // these two calls the reporter has no authority and no host package, which makes every
        // `publishState` a silent no-op until the device is rebooted.
        DiagReporter.init(this, processName)
        val diagnosticsPackage = processName.substringBefore(':')
        if (diagnosticsPackage.contains('.')) DiagReporter.host(diagnosticsPackage)
        val onImsSettingsChanged: ((CarrierSettings, CarrierSettings) -> Unit)? =
            if (processName == PHONE_PACKAGE) { _, _ ->
                ImsRestarter.onImsSettingsChanged(this)
            } else {
                null
            }
        val bound = RemoteConfig.bind(this, onImsSettingsChanged) {
            ImsMonitor.refreshNow("ui")
        }
        if (processName == PHONE_PACKAGE) {
            ImsMonitor.start(this)
        }
        val handles = param.oldHookHandles
        val loader = handles.firstOrNull()?.executable?.declaringClass?.classLoader
        var refreshed = CarrierConfigHook(this, processName).reconcile(handles, loader)
        refreshed += SettingsGlobalHook(this, processName).reconcile(handles, loader)
        if (refreshed > 0) {
            hookedPackages.add(PHONE_PACKAGE)
            hookedPackages.add(NETWORK_STACK_PACKAGE)
            hookedPackages.add(GMS_NETWORK_STACK_PACKAGE)
            hookedPackages.add("system_server:" + processName)
        }
        trace(
            Log.INFO,
            "hot reloaded into '$processName': refreshed $refreshed of ${handles.size} hook(s), " +
                "remote preferences " + (if (bound) "rebuilt" else "unavailable"),
        )
    }

    /**
     * Writes to the framework log and to logcat through [Trace], which also picks the tag a
     * manager-side tag filter lets through (see [Trace] for the Vector case).
     */
    private fun trace(priority: Int, message: String, throwable: Throwable? = null) {
        Trace.emit(this, priority, message, throwable)
    }

    private fun describeFramework(): String = try {
        "${frameworkName} ${frameworkVersion} (api $apiVersion)"
    } catch (t: Throwable) {
        "unknown framework (${t.javaClass.simpleName})"
    }

    companion object {
        const val TAG = Trace.TAG

        const val PHONE_PACKAGE = "com.android.phone"
        const val NETWORK_STACK_PACKAGE = "com.android.networkstack"

        /** Pixel ships the mainline NetworkStack as the GMS variant of the same module. */
        const val GMS_NETWORK_STACK_PACKAGE = "com.google.android.networkstack"
    }
}
