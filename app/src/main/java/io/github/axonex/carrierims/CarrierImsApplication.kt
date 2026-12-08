package io.github.axonex.carrierims

import android.app.Application
import io.github.axonex.carrierims.settings.SettingsStore
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/**
 * The settings app half of the module.
 *
 * The Xposed manager hands this process a binder to its daemon through the provider that
 * the `service` library merges into the manifest; [SettingsStore] uses it to read and write
 * the remote preferences group the injected `com.android.phone` process watches.
 */
class CarrierImsApplication : Application(), XposedServiceHelper.OnServiceListener {

    override fun onCreate() {
        super.onCreate()
        SettingsStore.get(this)
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        SettingsStore.get(this).attach(service)
    }

    override fun onServiceDied(service: XposedService) {
        SettingsStore.get(this).detach()
    }
}
