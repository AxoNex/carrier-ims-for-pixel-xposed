package dev.axonex.carrierims.xposed

import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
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

    private val installedPackages = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var processName: String = ""

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName.orEmpty()
        val bound = RemoteConfig.bind(this)
        log(
            Log.INFO,
            TAG,
            "loaded into '$processName' via ${describeFramework()}" +
                if (bound) ", remote preferences ready" else ", built-in defaults in use",
        )
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val packageName = param.packageName
        if (!installedPackages.add(packageName)) return
        log(Log.INFO, TAG, "package ready: $packageName")
        when (packageName) {
            PHONE_PACKAGE -> CarrierConfigHook(this, processName).install(param)
            NETWORK_STACK_PACKAGE, GMS_NETWORK_STACK_PACKAGE -> SettingsGlobalHook(this, processName).install()
            else -> log(Log.INFO, TAG, "no hooks for $packageName")
        }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        if (!installedPackages.add("system_server:" + processName)) return
        log(Log.INFO, TAG, "system server starting in '$processName'")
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
        log(Log.INFO, TAG, "hot reload preparing in '$processName'")
        ImsProvisioning.shutdownAll()
        RemoteConfig.release()
        true
    } catch (t: Throwable) {
        log(Log.ERROR, TAG, "hot reload rejected in '$processName'", t)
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
        val bound = RemoteConfig.bind(this)
        val handles = param.oldHookHandles
        val loader = handles.firstOrNull()?.executable?.declaringClass?.classLoader
        var refreshed = CarrierConfigHook(this, processName).reconcile(handles, loader)
        refreshed += SettingsGlobalHook(this, processName).reconcile(handles, loader)
        log(
            Log.INFO,
            TAG,
            "hot reloaded into '$processName': refreshed $refreshed of ${handles.size} hook(s), " +
                "remote preferences " + (if (bound) "rebuilt" else "unavailable"),
        )
    }

    private fun describeFramework(): String = try {
        "${frameworkName} ${frameworkVersion} (api $apiVersion)"
    } catch (t: Throwable) {
        "unknown framework (${t.javaClass.simpleName})"
    }

    companion object {
        const val TAG = "CarrierImsX"

        const val PHONE_PACKAGE = "com.android.phone"
        const val NETWORK_STACK_PACKAGE = "com.android.networkstack"

        /** Pixel ships the mainline NetworkStack as the GMS variant of the same module. */
        const val GMS_NETWORK_STACK_PACKAGE = "com.google.android.networkstack"
    }
}
