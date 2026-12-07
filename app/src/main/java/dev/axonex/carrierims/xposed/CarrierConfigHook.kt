package dev.axonex.carrierims.xposed

import android.os.PersistableBundle
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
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
 */
internal class CarrierConfigHook(
    private val module: XposedModule,
    private val processName: String,
) {

    private val provisioning = ImsProvisioning.create(module)
    private val refreshNotifier = ConfigRefreshNotifier(::logError)

    fun install(param: PackageReadyParam) {
        val loaderClass = try {
            Class.forName(LOADER_CLASS, false, param.classLoader)
        } catch (t: Throwable) {
            log(Log.ERROR, "carrier config loader is missing", t)
            return
        }
        val targets = targetsOf(loaderClass)
        if (targets.isEmpty()) {
            log(Log.ERROR, "no carrier config entry points found; declared: ${describe(loaderClass)}", null)
            return
        }
        targets.forEach { method ->
            try {
                module.hook(method)
                    .setPriority(XposedInterface.PRIORITY_HIGHEST)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("carrier-config:" + method.name)
                    .intercept(::intercept)
            } catch (t: Throwable) {
                log(Log.ERROR, "cannot hook ${method.name}", t)
            }
        }
        log(
            Log.INFO,
            "hooked ${targets.size} entry point(s): " + targets.joinToString { it.name } +
                ", framework=" + frameworkLabel(),
            null,
        )
    }

    private fun targetsOf(loaderClass: Class<*>): List<Method> {
        val declared = try {
            loaderClass.declaredMethods.toList()
        } catch (t: Throwable) {
            emptyList()
        }
        val candidates = (declared + loaderClass.methods.toList()).distinct()
        return ENTRY_POINTS.mapNotNull { name ->
            candidates.firstOrNull { method ->
                method.name == name &&
                    !Modifier.isStatic(method.modifiers) &&
                    method.returnType == PersistableBundle::class.java
            }
        }
    }

    private fun intercept(chain: XposedInterface.Chain): Any? {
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

    private fun log(priority: Int, message: String, throwable: Throwable?) {
        module.log(priority, TAG, message, throwable)
    }

    private fun logError(message: String, throwable: Throwable?) {
        module.log(Log.WARN, TAG, message, throwable)
    }

    companion object {
        const val TAG = "CarrierImsX"

        private const val LOADER_CLASS = "com.android.phone.CarrierConfigLoader"

        /**
         * The three public binder entry points. `getConfigForSubId` and
         * `getConfigSubsetForSubIdWithFeature` delegate to the `...WithFeature` call, and
         * the subset variant filters keys afterwards, so all three are patched: applying
         * the overrides twice is idempotent, applying them only once is not always enough.
         */
        private val ENTRY_POINTS = listOf(
            "getConfigForSubIdWithFeature",
            "getConfigForSubId",
            "getConfigSubsetForSubIdWithFeature",
        )
    }
}
