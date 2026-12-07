package dev.axonex.carrierims.xposed

import android.content.ContentResolver
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Makes Android probe a reachable endpoint instead of `connectivitycheck.gstatic.com`.
 *
 * Three layers are covered, because AOSP has more than one reader and releases differ:
 *  - `com.android.server.connectivity.NetworkMonitor$Dependencies.getSetting(Context, String,
 *    String)` in `com.android.networkstack` is the path the captive portal probe actually takes
 *    (called twice, in the NetworkMonitor constructor);
 *  - `Settings.Global.getString` / `getStringForUser` is the primitive underneath it and is
 *    also called by OEM forks that skip the dependencies helper;
 *  - `ConnectivitySettingsManager.getCaptivePortalHttpUrl` is a public module API that some
 *    builds call directly.
 *
 * The hook is installed in `com.android.networkstack` and in `system_server`; the broadcast
 * scope in the manifest decides which processes get it.
 */
internal class SettingsGlobalHook(
    private val module: XposedModule,
    private val processName: String,
) {

    fun install() {
        var installed = 0
        installed += hookNetworkMonitorDependencies()
        installed += hookSettingsGlobal()
        installed += hookConnectivitySettingsManager()
        if (installed == 0) {
            module.log(Log.WARN, CarrierImsModule.TAG, "no captive portal entry point hookable in $processName")
        } else {
            module.log(Log.INFO, CarrierImsModule.TAG, "captive portal hooks installed in $processName ($installed)")
        }
    }

    /**
     * The probe path itself: `NetworkMonitor` asks its dependencies object for the two settings
     * while it is being constructed, and the result is what gets cached for the lifetime of one
     * network. Returning the URL here also defeats an OEM resource overlay, because the call
     * never reaches `Settings.Global`.
     */
    private fun hookNetworkMonitorDependencies(): Int {
        val dependencies = try {
            Class.forName("com.android.server.connectivity.NetworkMonitor\$Dependencies")
        } catch (t: Throwable) {
            return 0
        }
        var count = 0
        for (method in dependencies.declaredMethods) {
            if (method.name != "getSetting") continue
            if (method.returnType != String::class.java) continue
            val params = method.parameterTypes
            if (params.size != 3) continue
            if (params[0] != android.content.Context::class.java) continue
            if (params[1] != String::class.java) continue
            if (params[2] != String::class.java) continue
            hook(method, "network-monitor:getSetting")
            count++
        }
        return count
    }

    private fun hookSettingsGlobal(): Int {
        val global = try {
            Class.forName("android.provider.Settings\$Global")
        } catch (t: Throwable) {
            return 0
        }
        var count = 0
        for (method in global.declaredMethods) {
            if (method.name != "getString" && method.name != "getStringForUser") continue
            if (!Modifier.isStatic(method.modifiers)) continue
            if (method.returnType != String::class.java) continue
            val params = method.parameterTypes
            if (params.size < 2) continue
            if (params[0] != ContentResolver::class.java) continue
            if (params[1] != String::class.java) continue
            if (params.size > 3) continue
            hook(method, "settings-global:${method.name}/${params.size}")
            count++
        }
        return count
    }

    private fun hookConnectivitySettingsManager(): Int {
        val manager = try {
            Class.forName("android.net.ConnectivitySettingsManager")
        } catch (t: Throwable) {
            return 0
        }
        var count = 0
        for (method in manager.declaredMethods) {
            if (!Modifier.isStatic(method.modifiers)) continue
            if (method.returnType != String::class.java) continue
            // AOSP versions 34-37 take a Context here, not a ContentResolver.
            if (method.parameterTypes.firstOrNull() == null) continue
            val url = urlForMethod(method.name) ?: continue
            hook(method, "connectivity-settings:${method.name}")
            count++
        }
        return count
    }

    private fun urlForMethod(name: String): String? = when (name) {
        "getCaptivePortalHttpUrl" -> HTTP_URL
        "getCaptivePortalHttpsUrl" -> HTTPS_URL
        else -> null
    }

    private fun hook(method: Method, id: String) {
        try {
            module.hook(method)
                .setPriority(XposedInterface.PRIORITY_DEFAULT)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId(id)
                .intercept { chain -> intercept(chain) }
        } catch (t: Throwable) {
            module.log(Log.WARN, CarrierImsModule.TAG, "cannot hook $id: $t")
        }
    }

    private fun intercept(chain: XposedInterface.Chain): Any? {
        val override = try {
            resolveOverride(chain)
        } catch (t: Throwable) {
            null
        }
        return override ?: chain.proceed()
    }

    private fun resolveOverride(chain: XposedInterface.Chain): String? {
        val args = chain.args
        val value = when (chain.executable.name) {
            "getCaptivePortalHttpUrl" -> HTTP_URL
            "getCaptivePortalHttpsUrl" -> HTTPS_URL
            else -> {
                val key = args.getOrNull(1) as? String ?: return null
                urlForKey(key) ?: return null
            }
        }
        val settings = RemoteConfig.settings()
        if (!settings.isEnabled(dev.axonex.carrierims.settings.Feature.CAPTIVE_PORTAL)) return null
        return value
    }

    private fun urlForKey(key: String): String? = when (key) {
        "captive_portal_http_url" -> HTTP_URL
        "captive_portal_https_url" -> HTTPS_URL
        else -> null
    }

    companion object {
        private const val HTTP_URL = "http://connectivitycheck.gstatic.cn/generate_204"
        private const val HTTPS_URL = "https://www.google.cn/generate_204"
    }
}
