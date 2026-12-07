package dev.axonex.carrierims.xposed

import android.content.ContentResolver
import android.content.Context
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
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
 *
 * Implementing [XposedInterface.Hooker] lets [reconcile] swap the hooker of every existing
 * hook handle after a framework hot reload, without restarting the process.
 */
internal class SettingsGlobalHook(
    private val module: XposedModule,
    private val processName: String,
) : XposedInterface.Hooker {

    fun install(): List<HookHandle> {
        val handles = targets(null).mapNotNull { (method, id) -> hookOne(method, id) }
        if (handles.isEmpty()) {
            log(Log.WARN, "no captive portal entry point hookable in $processName")
        } else {
            log(Log.INFO, "captive portal hooks installed in $processName (${handles.size})")
        }
        return handles
    }

    /**
     * Hot reload entry point. Existing hooks on the classes we manage get this hooker,
     * entry points that were not hooked by the previous version are installed now.
     */
    fun reconcile(oldHandles: List<HookHandle>, loader: ClassLoader?): Int {
        var changed = 0
        val covered = HashSet<Executable>()
        // Only the layers this process was already hooking: a hot reload must not widen the
        // scope (for example by starting to hook Settings.Global inside com.android.phone).
        val layers = HashSet<String>()
        for (handle in oldHandles) {
            val executable = handle.executable
            val layer = executable.declaringClass.name
            if (layer !in MANAGED_CLASSES) continue
            covered += executable
            layers += layer
            try {
                handle.replaceHook(this)
                changed++
            } catch (t: Throwable) {
                module.log(Log.WARN, CarrierImsModule.TAG, "cannot replace hook for ${executable.name}: $t")
            }
        }
        if (layers.isEmpty()) return changed
        for ((method, id) in targets(loader, layers)) {
            if (method in covered) continue
            if (hookOne(method, id) != null) changed++
        }
        return changed
    }

    private fun targets(loader: ClassLoader?, layers: Set<String> = emptySet()): List<Pair<Method, String>> {
        val result = ArrayList<Pair<Method, String>>()
        if (layers.isEmpty() || NETWORK_MONITOR_DEPENDENCIES in layers) {
            load(NETWORK_MONITOR_DEPENDENCIES, loader)?.declaredMethods?.forEach { method ->
                if (isNetworkMonitorGetSetting(method)) result += method to "network-monitor:getSetting"
            }
        }
        if (layers.isEmpty() || SETTINGS_GLOBAL in layers) {
            load(SETTINGS_GLOBAL, loader)?.declaredMethods?.forEach { method ->
                if (isSettingsGlobalString(method)) {
                    result += method to "settings-global:${method.name}/${method.parameterTypes.size}"
                }
            }
        }
        if (layers.isEmpty() || CONNECTIVITY_SETTINGS_MANAGER in layers) {
            load(CONNECTIVITY_SETTINGS_MANAGER, loader)?.declaredMethods?.forEach { method ->
                if (isConnectivitySettingsUrlGetter(method)) {
                    result += method to "connectivity-settings:${method.name}"
                }
            }
        }
        return result
    }

    private fun isNetworkMonitorGetSetting(method: Method): Boolean {
        if (method.name != "getSetting") return false
        if (method.returnType != String::class.java) return false
        val params = method.parameterTypes
        return params.size == 3 &&
            params[0] == Context::class.java &&
            params[1] == String::class.java &&
            params[2] == String::class.java
    }

    private fun isSettingsGlobalString(method: Method): Boolean {
        if (method.name != "getString" && method.name != "getStringForUser") return false
        if (!Modifier.isStatic(method.modifiers)) return false
        if (method.returnType != String::class.java) return false
        val params = method.parameterTypes
        if (params.size < 2 || params.size > 3) return false
        return params[0] == ContentResolver::class.java && params[1] == String::class.java
    }

    private fun isConnectivitySettingsUrlGetter(method: Method): Boolean {
        if (!Modifier.isStatic(method.modifiers)) return false
        if (method.returnType != String::class.java) return false
        // AOSP versions 34-37 take a Context here, not a ContentResolver.
        if (method.parameterTypes.isEmpty()) return false
        return urlForMethod(method.name) != null
    }

    private fun urlForMethod(name: String): String? = when (name) {
        "getCaptivePortalHttpUrl" -> HTTP_URL
        "getCaptivePortalHttpsUrl" -> HTTPS_URL
        else -> null
    }

    private fun load(name: String, loader: ClassLoader?): Class<*>? = try {
        Class.forName(name, false, loader)
    } catch (t: Throwable) {
        null
    }

    private fun hookOne(method: Method, id: String): HookHandle? = try {
        module.hook(method)
            .setPriority(XposedInterface.PRIORITY_DEFAULT)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .setId(id)
            .intercept(this)
    } catch (t: Throwable) {
        module.log(Log.WARN, CarrierImsModule.TAG, "cannot hook $id: $t")
        null
    }

    override fun intercept(chain: XposedInterface.Chain): Any? {
        val override = try {
            resolveOverride(chain)
        } catch (t: Throwable) {
            Log.w(CarrierImsModule.TAG, "captive portal hook failed", t)
            null
        }
        return override ?: chain.proceed()
    }

    private fun resolveOverride(chain: XposedInterface.Chain): String? {
        val name = chain.executable.name
        val value = when (name) {
            "getCaptivePortalHttpUrl" -> HTTP_URL
            "getCaptivePortalHttpsUrl" -> HTTPS_URL
            else -> {
                val key = chain.args.getOrNull(1) as? String ?: return null
                urlForKey(key) ?: return null
            }
        }
        val settings = RemoteConfig.settings()
        if (!settings.isEnabled(dev.axonex.carrierims.settings.Feature.CAPTIVE_PORTAL)) return null
        return value
    }

    /** Framework log plus logcat, so `adb logcat -s CarrierImsX` always shows the state. */
    private fun log(priority: Int, message: String, throwable: Throwable? = null) {
        try {
            if (throwable == null) module.log(priority, CarrierImsModule.TAG, message) else module.log(priority, CarrierImsModule.TAG, message, throwable)
        } catch (_: Throwable) {
        }
        if (throwable == null) Log.println(priority, CarrierImsModule.TAG, message) else Log.println(priority, CarrierImsModule.TAG, "$message: $throwable")
    }

    private fun urlForKey(key: String): String? = when (key) {
        "captive_portal_http_url" -> HTTP_URL
        "captive_portal_https_url" -> HTTPS_URL
        else -> null
    }

    companion object {
        private const val NETWORK_MONITOR_DEPENDENCIES = "com.android.server.connectivity.NetworkMonitor\$Dependencies"
        private const val SETTINGS_GLOBAL = "android.provider.Settings\$Global"
        private const val CONNECTIVITY_SETTINGS_MANAGER = "android.net.ConnectivitySettingsManager"

        private val MANAGED_CLASSES = setOf(
            NETWORK_MONITOR_DEPENDENCIES,
            SETTINGS_GLOBAL,
            CONNECTIVITY_SETTINGS_MANAGER,
        )

        private const val HTTP_URL = "http://connectivitycheck.gstatic.cn/generate_204"
        private const val HTTPS_URL = "https://www.google.cn/generate_204"
    }
}
