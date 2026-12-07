package dev.axonex.carrierims.xposed

import android.util.Log
import io.github.libxposed.api.XposedModule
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
