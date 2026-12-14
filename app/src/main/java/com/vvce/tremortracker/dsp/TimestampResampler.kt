package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.SynchronizedImuSample

/**
 * Resamples non-uniform hardware sensor event streams onto an exact, uniform time grid
 * via linear interpolation, ensuring consistent sample rates for digital IIR filters and FFTs.
 */
object TimestampResampler {

    const val DEFAULT_TARGET_SAMPLING_RATE_HZ = 50.0f

    /**
     * Resamples the acceleration magnitude of the provided samples to a uniform grid.
     * Enforces strict monotonicity on input timestamps.
     */
    fun resampleMagnitude(
        samples: List<SynchronizedImuSample>,
        targetFs: Float = DEFAULT_TARGET_SAMPLING_RATE_HZ
    ): ResampledSignal {
        require(samples.size >= 2) { "At least 2 samples required for resampling." }
        require(targetFs > 0f) { "Target sampling frequency must be positive." }

        // Strict monotonicity check
        for (i in 0 until samples.size - 1) {
            val t0 = samples[i].timestampNs
            val t1 = samples[i + 1].timestampNs
            require(t1 > t0) {
                "Input samples must have strictly monotonically increasing timestamps ($t0 >= $t1 at index $i)."
            }
        }

        val startNs = samples.first().timestampNs
        val endNs = samples.last().timestampNs
        val totalNs = endNs - startNs

        val stepNs = (1_000_000_000.0 / targetFs).toLong()
        require(stepNs > 0) { "Target sampling step in nanoseconds must be positive." }
        val numUniformSamples = ((totalNs / stepNs) + 1).toInt()

        val uniformTimestamps = LongArray(numUniformSamples)
        val uniformValues = FloatArray(numUniformSamples)

        var srcIndex = 0
        val maxSrcIndex = samples.size - 1

        for (k in 0 until numUniformSamples) {
            val targetNs = startNs + (k * stepNs)
            uniformTimestamps[k] = targetNs

            while (srcIndex < maxSrcIndex - 1 && samples[srcIndex + 1].timestampNs < targetNs) {
                srcIndex++
            }

            if (srcIndex >= maxSrcIndex) {
                uniformValues[k] = samples[maxSrcIndex].accelMagnitude
            } else {
                val t0 = samples[srcIndex].timestampNs
                val t1 = samples[srcIndex + 1].timestampNs
                val v0 = samples[srcIndex].accelMagnitude
                val v1 = samples[srcIndex + 1].accelMagnitude

                if (t1 == t0) {
                    uniformValues[k] = v0
                } else {
                    val alpha = (targetNs - t0).toDouble() / (t1 - t0).toDouble()
                    val clampedAlpha = alpha.coerceIn(0.0, 1.0).toFloat()
                    uniformValues[k] = v0 + clampedAlpha * (v1 - v0)
                }
            }
        }

        return ResampledSignal(
            timestampsNs = uniformTimestamps,
            values = uniformValues,
            samplingRateHz = targetFs
        )
    }
}
