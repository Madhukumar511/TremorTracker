package com.vvce.tremortracker.dsp

import kotlin.math.roundToInt

/**
 * Segments continuous resampled and filtered signals into 5.0-second sliding analysis windows
 * with 50% overlap (2.5-second step).
 */
object WindowSegmenter {

    const val WINDOW_DURATION_SECONDS = 5.0f
    const val OVERLAP_RATIO = 0.50f

    /**
     * Splits resampled raw and filtered signals into sliding windows.
     * Enforces length matching across timestamps, raw samples, and filtered samples.
     */
    fun segment(
        resampledRaw: ResampledSignal,
        filteredSignal: FloatArray
    ): List<DspWindow> {
        require(resampledRaw.values.size == filteredSignal.size) {
            "Raw signal length (${resampledRaw.values.size}) and filtered signal length (${filteredSignal.size}) must match."
        }
        require(resampledRaw.timestampsNs.size == resampledRaw.values.size) {
            "Timestamps length (${resampledRaw.timestampsNs.size}) and raw values length (${resampledRaw.values.size}) must match."
        }

        val fs = resampledRaw.samplingRateHz
        require(fs > 0f) { "Sampling rate must be positive." }

        val windowSamples = (WINDOW_DURATION_SECONDS * fs).roundToInt()
        val stepSamples = (windowSamples * (1.0f - OVERLAP_RATIO)).roundToInt().coerceAtLeast(1)

        val totalSamples = filteredSignal.size
        if (totalSamples < windowSamples) {
            return emptyList()
        }

        val windows = mutableListOf<DspWindow>()
        var startIdx = 0
        var windowIndex = 0

        while (startIdx + windowSamples <= totalSamples) {
            val endIdx = startIdx + windowSamples

            val rawWindow = FloatArray(windowSamples)
            val filteredWindow = FloatArray(windowSamples)

            System.arraycopy(resampledRaw.values, startIdx, rawWindow, 0, windowSamples)
            System.arraycopy(filteredSignal, startIdx, filteredWindow, 0, windowSamples)

            val startTs = resampledRaw.timestampsNs[startIdx]
            val endTs = resampledRaw.timestampsNs[endIdx - 1]

            windows.add(
                DspWindow(
                    windowIndex = windowIndex++,
                    startTimestampNs = startTs,
                    endTimestampNs = endTs,
                    rawSamples = rawWindow,
                    filteredSamples = filteredWindow,
                    samplingRateHz = fs
                )
            )

            startIdx += stepSamples
        }

        return windows
    }

    /**
     * Splits tri-axial 0.5 Hz drift-removed (dx, dy, dz) and 3-12 Hz filtered (fx, fy, fz) signals
     * into 5-second windows with 50% overlap.
     */
    fun segmentTriAxial(
        resampled: TriAxialResampledSignal,
        dx: FloatArray,
        dy: FloatArray,
        dz: FloatArray,
        fx: FloatArray,
        fy: FloatArray,
        fz: FloatArray
    ): List<TriAxialDspWindow> {
        val totalSamples = resampled.size
        require(
            dx.size == totalSamples && dy.size == totalSamples && dz.size == totalSamples &&
                fx.size == totalSamples && fy.size == totalSamples && fz.size == totalSamples
        ) {
            "All tri-axial drift-removed and filtered arrays must match resampled length ($totalSamples)."
        }

        val fs = resampled.samplingRateHz
        require(fs > 0f) { "Sampling rate must be positive." }

        val windowSamples = (WINDOW_DURATION_SECONDS * fs).roundToInt()
        val stepSamples = (windowSamples * (1.0f - OVERLAP_RATIO)).roundToInt().coerceAtLeast(1)
        if (totalSamples < windowSamples) {
            return emptyList()
        }

        val windows = mutableListOf<TriAxialDspWindow>()
        var startIdx = 0
        var windowIndex = 0

        while (startIdx + windowSamples <= totalSamples) {
            val endIdx = startIdx + windowSamples
            windows.add(
                TriAxialDspWindow(
                    windowIndex = windowIndex++,
                    startTimestampNs = resampled.timestampsNs[startIdx],
                    endTimestampNs = resampled.timestampsNs[endIdx - 1],
                    driftRemovedX = dx.copyOfRange(startIdx, endIdx),
                    driftRemovedY = dy.copyOfRange(startIdx, endIdx),
                    driftRemovedZ = dz.copyOfRange(startIdx, endIdx),
                    filteredX = fx.copyOfRange(startIdx, endIdx),
                    filteredY = fy.copyOfRange(startIdx, endIdx),
                    filteredZ = fz.copyOfRange(startIdx, endIdx),
                    samplingRateHz = fs
                )
            )
            startIdx += stepSamples
        }

        return windows
    }
}
