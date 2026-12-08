package io.github.axonex.carrierims.settings

/**
 * The four SS-RSRP boundaries (in dBm) that map 5G signal bars onto the
 * POOR / MODERATE / GOOD / GREAT buckets understood by the telephony stack.
 *
 * Values must stay strictly ascending, otherwise the framework silently drops the
 * whole array, so every mutation is normalised through [clamped].
 */
data class NrThresholds(
    val poor: Int = Default.poor,
    val moderate: Int = Default.moderate,
    val good: Int = Default.good,
    val great: Int = Default.great,
) {
    val asArray: IntArray
        get() = intArrayOf(poor, moderate, good, great)

    val isValid: Boolean
        get() = poor < moderate && moderate < good && good < great &&
            asArray.all { it in MIN..MAX }

    val isDefault: Boolean
        get() = this == Default

    /** Human readable "‑128 / ‑118 / ‑108 / ‑98" form used by the summary rows. */
    fun format(): String = asArray.joinToString(" / ")

    /**
     * Applies a new value for [index] (0..3) and pushes the remaining boundaries so
     * the array never leaves [MIN]..[MAX] and never loses its ascending order.
     */
    fun withValueAt(index: Int, value: Int): NrThresholds {
        if (index !in 0..3) return this
        val raw = when (index) {
            0 -> copy(poor = value)
            1 -> copy(moderate = value)
            2 -> copy(good = value)
            else -> copy(great = value)
        }
        return raw.clamped()
    }

    fun clamped(): NrThresholds {
        val values = asArray.map { it.coerceIn(MIN, MAX) }.toIntArray()
        for (i in 1..3) {
            if (values[i] <= values[i - 1]) values[i] = values[i - 1] + 1
        }
        if (values[3] > MAX) {
            values[3] = MAX
            for (i in 2 downTo 0) {
                if (values[i] >= values[i + 1]) values[i] = values[i + 1] - 1
            }
        }
        return NrThresholds(values[0], values[1], values[2], values[3])
    }

    companion object {
        const val MIN = -140
        const val MAX = -44

        /** China mainland preset used by the reference project. */
        val Default = NrThresholds(poor = -128, moderate = -118, good = -108, great = -98)

        fun fromArray(values: IntArray?): NrThresholds {
            if (values == null || values.size < 4) return Default
            return NrThresholds(values[0], values[1], values[2], values[3]).clamped()
        }
    }
}
