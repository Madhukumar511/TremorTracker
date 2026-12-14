package com.vvce.tremortracker.ui.components

/**
 * Pure Kotlin data processing utility for Power Spectral Density (PSD) visualization.
 * Ensures data robustness:
 * - Keeps only positive, finite frequency and power points (rejects NaN, +/- Infinity, <= 0 power).
 * - Detects flat/zero/unusable power signals.
 * - Decimates dense spectrums (e.g. Welch PSD with 128+ bins) to a clean target number of visible bars (e.g. 36).
 * - Preserves peak characteristics and spectral distribution across frequencies.
 */
object SpectrumProcessor {

    const val DEFAULT_TARGET_BARS = 36
    const val MIN_POWER_THRESHOLD = 1e-9f
    const val MIN_VISUALIZED_HZ = 1f
    const val MAX_VISUALIZED_HZ = 15f

    /**
     * Sanitizes and decimates a list of (frequencyHz, power) points.
     * Returns an empty list if no usable finite positive spectral points exist.
     */
    fun sanitizeAndDecimate(
        rawSpectrum: List<Pair<Float, Float>>,
        targetBars: Int = DEFAULT_TARGET_BARS
    ): List<Pair<Float, Float>> {
        if (rawSpectrum.isEmpty()) return emptyList()

        // Keep the displayed band consistent with the chart's frequency axis.
        val validPoints = rawSpectrum.filter { (freq, power) ->
            freq.isFinite() && freq in MIN_VISUALIZED_HZ..MAX_VISUALIZED_HZ &&
                power.isFinite() && power > 0f
        }.sortedBy { it.first }

        if (validPoints.isEmpty()) return emptyList()

        // Step 2: Check if maximum power meets minimum threshold to prevent scaling noise
        val maxPower = validPoints.maxOf { it.second }
        if (maxPower < MIN_POWER_THRESHOLD) return emptyList()

        // Step 3: Decimate if number of points exceeds targetBars
        if (validPoints.size <= targetBars) {
            return validPoints
        }

        val decimated = mutableListOf<Pair<Float, Float>>()
        val bucketStep = validPoints.size.toDouble() / targetBars

        for (bucketIndex in 0 until targetBars) {
            val startIdx = (bucketIndex * bucketStep).toInt()
            val endIdx = ((bucketIndex + 1) * bucketStep).toInt().coerceAtMost(validPoints.size)
            if (startIdx < endIdx) {
                var sumFreq = 0.0
                var sumPower = 0.0
                val count = endIdx - startIdx
                for (i in startIdx until endIdx) {
                    sumFreq += validPoints[i].first
                    sumPower += validPoints[i].second
                }
                val avgFreq = (sumFreq / count).toFloat()
                val avgPower = (sumPower / count).toFloat()
                decimated.add(Pair(avgFreq, avgPower))
            }
        }

        return decimated
    }
}
