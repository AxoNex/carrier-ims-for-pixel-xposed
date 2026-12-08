package io.github.axonex.carrierims.xposed

/**
 * Carrier config keys used by the module, written as raw strings on purpose: several of
 * them are `@hide` in the public SDK, and the injected code must keep compiling against
 * the module's own `compileSdk` without pulling hidden-API stubs into the build.
 */
internal object CarrierConfigKeys {

    // IMS voice / video / supplementary services
    const val CARRIER_VOLTE_AVAILABLE = "carrier_volte_available_bool"
    const val CARRIER_VT_AVAILABLE = "carrier_vt_available_bool"
    const val CARRIER_SUPPORTS_SS_OVER_UT = "carrier_supports_ss_over_ut_bool"

    // Wi-Fi calling
    const val CARRIER_WFC_IMS_AVAILABLE = "carrier_wfc_ims_available_bool"
    const val CARRIER_WFC_SUPPORTS_WIFI_ONLY = "carrier_wfc_supports_wifi_only_bool"
    const val EDITABLE_WFC_MODE = "editable_wfc_mode_bool"
    const val EDITABLE_WFC_ROAMING_MODE = "editable_wfc_roaming_mode_bool"
    const val SHOW_WIFI_CALLING_ICON_IN_STATUS_BAR = "show_wifi_calling_icon_in_status_bar_bool"
    const val WFC_SPN_FORMAT_IDX = "wfc_spn_format_idx_int"

    // Enhanced 4G / LTE icon
    const val EDITABLE_ENHANCED_4G_LTE = "editable_enhanced_4g_lte_bool"
    const val HIDE_ENHANCED_4G_LTE = "hide_enhanced_4g_lte_bool"
    const val HIDE_LTE_PLUS_DATA_ICON = "hide_lte_plus_data_icon_bool"
    const val SHOW_4G_FOR_LTE_DATA_ICON = "show_4g_for_lte_data_icon_bool"
    const val SHOW_IMS_REGISTRATION_STATUS = "show_ims_registration_status_bool"

    // 5G
    const val VONR_ENABLED = "vonr_enabled_bool"
    const val VONR_SETTING_VISIBILITY = "vonr_setting_visibility_bool"
    const val CARRIER_NR_AVAILABILITIES = "carrier_nr_availabilities_int_array"
    const val NR_SSRSRP_THRESHOLDS = "5g_nr_ssrsrp_thresholds_int_array"

    // 5G+ (NR advanced) indication
    const val NR_ADVANCED_THRESHOLD_BANDWIDTH_KHZ = "nr_advanced_threshold_bandwidth_khz_int"
    const val INCLUDE_LTE_FOR_NR_ADVANCED_THRESHOLD_BANDWIDTH =
        "include_lte_for_nr_advanced_threshold_bandwidth_bool"
    const val ADDITIONAL_NR_ADVANCED_BANDS = "additional_nr_advanced_bands_int_array"
    const val FIVE_G_ICON_CONFIGURATION = "5g_icon_configuration_string"
    const val NR_ADVANCED_CAPABLE_PCO_ID = "nr_advanced_capable_pco_id_int"

    // Cross-SIM calling
    const val CARRIER_CROSS_SIM_IMS_AVAILABLE = "carrier_cross_sim_ims_available_bool"
    const val ENABLE_CROSS_SIM_CALLING_ON_OPPORTUNISTIC_DATA =
        "enable_cross_sim_calling_on_opportunistic_data_bool"

    // Values
    const val NR_AVAILABILITY_NSA = 1
    const val NR_AVAILABILITY_SA = 2
    const val NR_ADVANCED_THRESHOLD_BANDWIDTH_VALUE = 110_000
    const val WFC_SPN_FORMAT_IDX_VALUE = 6
    const val NR_ADVANCED_CAPABLE_PCO_ID_VALUE = 0

    val ADDITIONAL_NR_ADVANCED_BANDS_VALUE = intArrayOf(1, 3, 8, 28, 41, 78, 79)

    const val FIVE_G_ICON_CONFIGURATION_VALUE =
        "connected_mmwave:5G_Plus,connected:5G,connected_rrc_idle:5G," +
            "not_restricted_rrc_idle:5G,not_restricted_rrc_con:5G"
}
