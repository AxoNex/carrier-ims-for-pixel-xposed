package io.github.axonex.carrierims.settings

/**
 * Immutable snapshot of everything the user configured.
 *
 * [version] is a monotonically increasing stamp: the injected side compares it with the
 * version it last saw to know when the telephony stack should refresh its cached
 * carrier configuration.
 */
data class CarrierSettings(
    val enabled: Set<Feature>,
    val thresholds: NrThresholds,
    val version: Long,
) {
    fun isEnabled(feature: Feature): Boolean = feature in enabled

    fun anyEnabled(vararg features: Feature): Boolean = features.any { it in enabled }

    fun withEnabled(feature: Feature, enabledNow: Boolean): CarrierSettings = copy(
        enabled = if (enabledNow) enabled + feature else enabled - feature,
    )

    fun withThresholds(value: NrThresholds): CarrierSettings = copy(thresholds = value)

    /** Stamps the snapshot with a version that always moves forward. */
    fun stamped(): CarrierSettings {
        val next = maxOf(System.currentTimeMillis(), version + 1)
        return copy(version = next)
    }

    companion object {
        fun defaults(): CarrierSettings = CarrierSettings(
            enabled = Feature.entries.filter { it.defaultEnabled }.toSet(),
            thresholds = NrThresholds.Default,
            version = 0L,
        )
    }
}
