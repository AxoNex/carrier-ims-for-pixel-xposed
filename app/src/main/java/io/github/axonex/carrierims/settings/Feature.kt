package io.github.axonex.carrierims.settings

import androidx.annotation.StringRes
import io.github.axonex.carrierims.R

/**
 * Every switch the module can flip.
 *
 * The identifiers are also the keys used by [io.github.axonex.carrierims.config.SettingsCodec]
 * when the settings travel from the UI process to the injected processes, so they must
 * stay stable across releases.
 *
 * [affectsIms] marks the switches whose value is baked into IMS capabilities: flipping one
 * of them changes what the IMS stack must advertise (voice, video, Wi-Fi calling, UT), so
 * the injected side has to ask the stack to register again instead of only re-reading the
 * carrier config.
 */
enum class Feature(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val summaryRes: Int,
    val defaultEnabled: Boolean,
    val affectsIms: Boolean = false,
) {
    VOLTE(
        id = "volte",
        titleRes = R.string.feature_volte,
        summaryRes = R.string.feature_volte_summary,
        defaultEnabled = true,
        affectsIms = true,
    ),
    VILTE(
        id = "vilte",
        titleRes = R.string.feature_vilte,
        summaryRes = R.string.feature_vilte_summary,
        defaultEnabled = true,
        affectsIms = true,
    ),
    VOWIFI(
        id = "vowifi",
        titleRes = R.string.feature_vowifi,
        summaryRes = R.string.feature_vowifi_summary,
        defaultEnabled = true,
        affectsIms = true,
    ),
    VONR(
        id = "vonr",
        titleRes = R.string.feature_vonr,
        summaryRes = R.string.feature_vonr_summary,
        defaultEnabled = true,
        affectsIms = true,
    ),
    NR5G(
        id = "nr5g",
        titleRes = R.string.feature_nr5g,
        summaryRes = R.string.feature_nr5g_summary,
        defaultEnabled = true,
    ),
    NR5G_SIGNAL(
        id = "nr5g_signal",
        titleRes = R.string.feature_nr5g_signal,
        summaryRes = R.string.feature_nr5g_signal_summary,
        defaultEnabled = true,
    ),
    NR5G_PLUS(
        id = "nr5g_plus",
        titleRes = R.string.feature_nr5g_plus,
        summaryRes = R.string.feature_nr5g_plus_summary,
        defaultEnabled = true,
    ),
    LTE_AS_4G(
        id = "lte_as_4g",
        titleRes = R.string.feature_lte_as_4g,
        summaryRes = R.string.feature_lte_as_4g_summary,
        defaultEnabled = false,
    ),
    CROSS_SIM(
        id = "cross_sim",
        titleRes = R.string.feature_cross_sim,
        summaryRes = R.string.feature_cross_sim_summary,
        defaultEnabled = true,
        affectsIms = true,
    ),
    UT(
        id = "ut",
        titleRes = R.string.feature_ut,
        summaryRes = R.string.feature_ut_summary,
        defaultEnabled = true,
        affectsIms = true,
    ),
    CAPTIVE_PORTAL(
        id = "captive_portal",
        titleRes = R.string.feature_captive_portal,
        summaryRes = R.string.feature_captive_portal_summary,
        defaultEnabled = false,
    ),
    IMS_MONITOR(
        id = "ims_monitor",
        titleRes = R.string.feature_ims_monitor,
        summaryRes = R.string.feature_ims_monitor_summary,
        defaultEnabled = true,
    ),
    ;

    companion object {
        private val byId = entries.associateBy(Feature::id)

        fun fromId(id: String): Feature? = byId[id]
    }
}
