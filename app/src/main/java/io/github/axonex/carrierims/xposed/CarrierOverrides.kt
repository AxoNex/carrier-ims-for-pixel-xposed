package io.github.axonex.carrierims.xposed

import android.os.Build
import android.os.PersistableBundle
import io.github.axonex.carrierims.settings.CarrierSettings
import io.github.axonex.carrierims.settings.Feature

/**
 * Merges the user configuration into a carrier config bundle.
 *
 * This mirrors the mapping of the Shizuku based project key by key, but instead of
 * *writing* a config it patches what the telephony stack is about to return, so no
 * privileged permission and no persistent override is involved.
 */
internal object CarrierOverrides {

    fun apply(target: PersistableBundle, settings: CarrierSettings) {
        if (settings.isEnabled(Feature.VOLTE)) {
            target.putBoolean(CarrierConfigKeys.CARRIER_VOLTE_AVAILABLE, true)
            target.putBoolean(CarrierConfigKeys.EDITABLE_ENHANCED_4G_LTE, true)
            target.putBoolean(CarrierConfigKeys.HIDE_ENHANCED_4G_LTE, false)
            target.putBoolean(CarrierConfigKeys.HIDE_LTE_PLUS_DATA_ICON, false)
        }
        if (settings.anyEnabled(Feature.VOLTE, Feature.VOWIFI)) {
            target.putBoolean(CarrierConfigKeys.SHOW_IMS_REGISTRATION_STATUS, true)
        }
        if (settings.isEnabled(Feature.VILTE)) {
            target.putBoolean(CarrierConfigKeys.CARRIER_VT_AVAILABLE, true)
        }
        if (settings.isEnabled(Feature.VOWIFI)) {
            target.putBoolean(CarrierConfigKeys.CARRIER_WFC_IMS_AVAILABLE, true)
            target.putBoolean(CarrierConfigKeys.CARRIER_WFC_SUPPORTS_WIFI_ONLY, true)
            target.putBoolean(CarrierConfigKeys.EDITABLE_WFC_MODE, true)
            target.putBoolean(CarrierConfigKeys.EDITABLE_WFC_ROAMING_MODE, true)
            target.putBoolean(CarrierConfigKeys.SHOW_WIFI_CALLING_ICON_IN_STATUS_BAR, true)
            target.putInt(CarrierConfigKeys.WFC_SPN_FORMAT_IDX, CarrierConfigKeys.WFC_SPN_FORMAT_IDX_VALUE)
        }
        if (settings.isEnabled(Feature.UT)) {
            target.putBoolean(CarrierConfigKeys.CARRIER_SUPPORTS_SS_OVER_UT, true)
        }
        if (settings.isEnabled(Feature.CROSS_SIM)) {
            target.putBoolean(CarrierConfigKeys.CARRIER_CROSS_SIM_IMS_AVAILABLE, true)
            target.putBoolean(CarrierConfigKeys.ENABLE_CROSS_SIM_CALLING_ON_OPPORTUNISTIC_DATA, true)
        }
        if (settings.isEnabled(Feature.LTE_AS_4G)) {
            target.putBoolean(CarrierConfigKeys.SHOW_4G_FOR_LTE_DATA_ICON, true)
        }
        if (settings.isEnabled(Feature.VONR) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            target.putBoolean(CarrierConfigKeys.VONR_ENABLED, true)
            target.putBoolean(CarrierConfigKeys.VONR_SETTING_VISIBILITY, true)
        }
        if (settings.isEnabled(Feature.NR5G)) {
            target.putIntArray(
                CarrierConfigKeys.CARRIER_NR_AVAILABILITIES,
                intArrayOf(CarrierConfigKeys.NR_AVAILABILITY_NSA, CarrierConfigKeys.NR_AVAILABILITY_SA),
            )
        }
        if (settings.isEnabled(Feature.NR5G_SIGNAL)) {
            target.putIntArray(CarrierConfigKeys.NR_SSRSRP_THRESHOLDS, settings.thresholds.asArray)
        }
        // NR advanced (5G+/5GA) only makes sense together with the 5G capability itself.
        if (settings.anyEnabled(Feature.NR5G) && settings.isEnabled(Feature.NR5G_PLUS)) {
            target.putInt(
                CarrierConfigKeys.NR_ADVANCED_THRESHOLD_BANDWIDTH_KHZ,
                CarrierConfigKeys.NR_ADVANCED_THRESHOLD_BANDWIDTH_VALUE,
            )
            target.putBoolean(CarrierConfigKeys.INCLUDE_LTE_FOR_NR_ADVANCED_THRESHOLD_BANDWIDTH, false)
            target.putIntArray(
                CarrierConfigKeys.ADDITIONAL_NR_ADVANCED_BANDS,
                CarrierConfigKeys.ADDITIONAL_NR_ADVANCED_BANDS_VALUE,
            )
            target.putString(
                CarrierConfigKeys.FIVE_G_ICON_CONFIGURATION,
                CarrierConfigKeys.FIVE_G_ICON_CONFIGURATION_VALUE,
            )
            target.putInt(CarrierConfigKeys.NR_ADVANCED_CAPABLE_PCO_ID, CarrierConfigKeys.NR_ADVANCED_CAPABLE_PCO_ID_VALUE)
        }
    }

    /** Names of the keys the module can touch, for the diagnostics log. */
    val managedKeys: List<String> = listOf(
        CarrierConfigKeys.CARRIER_VOLTE_AVAILABLE,
        CarrierConfigKeys.EDITABLE_ENHANCED_4G_LTE,
        CarrierConfigKeys.HIDE_ENHANCED_4G_LTE,
        CarrierConfigKeys.HIDE_LTE_PLUS_DATA_ICON,
        CarrierConfigKeys.SHOW_IMS_REGISTRATION_STATUS,
        CarrierConfigKeys.CARRIER_VT_AVAILABLE,
        CarrierConfigKeys.CARRIER_WFC_IMS_AVAILABLE,
        CarrierConfigKeys.CARRIER_WFC_SUPPORTS_WIFI_ONLY,
        CarrierConfigKeys.EDITABLE_WFC_MODE,
        CarrierConfigKeys.EDITABLE_WFC_ROAMING_MODE,
        CarrierConfigKeys.SHOW_WIFI_CALLING_ICON_IN_STATUS_BAR,
        CarrierConfigKeys.WFC_SPN_FORMAT_IDX,
        CarrierConfigKeys.CARRIER_SUPPORTS_SS_OVER_UT,
        CarrierConfigKeys.CARRIER_CROSS_SIM_IMS_AVAILABLE,
        CarrierConfigKeys.ENABLE_CROSS_SIM_CALLING_ON_OPPORTUNISTIC_DATA,
        CarrierConfigKeys.SHOW_4G_FOR_LTE_DATA_ICON,
        CarrierConfigKeys.VONR_ENABLED,
        CarrierConfigKeys.VONR_SETTING_VISIBILITY,
        CarrierConfigKeys.CARRIER_NR_AVAILABILITIES,
        CarrierConfigKeys.NR_SSRSRP_THRESHOLDS,
        CarrierConfigKeys.NR_ADVANCED_THRESHOLD_BANDWIDTH_KHZ,
        CarrierConfigKeys.INCLUDE_LTE_FOR_NR_ADVANCED_THRESHOLD_BANDWIDTH,
        CarrierConfigKeys.ADDITIONAL_NR_ADVANCED_BANDS,
        CarrierConfigKeys.FIVE_G_ICON_CONFIGURATION,
        CarrierConfigKeys.NR_ADVANCED_CAPABLE_PCO_ID,
    )
}
