package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.data.model.TremorSeverityBand

/**
 * End-to-end Digital Signal Processing pipeline for inertial sensor tremor assessment.
 *
 * Coordinates:
 * 1. Sensor stream validation (monotonic timestamps, jitter, finite values).
 * 2. Uniform temporal resampling.
 * 3. Gravity DC and low-frequency drift removal (0.5 Hz high-pass).
 * 4. 3-12 Hz Butterworth bandpass filtering.
 * 5. 5-second sliding windowing with 50% overlap.
 * 6. Multi-domain temporal and spectral feature extraction.
 * 7. Non-diagnostic baseline rule classification.
 */
object TremorDspPipeline {

    const val DEFAULT_TARGET_SAMPLING_RATE_HZ = 50.0f

    /**
     * Processes a complete recorded session of SynchronizedImuSample objects.
     */
    fun processSession(
        samples: List<SynchronizedImuSample>,
        targetFs: Float = DEFAULT_TARGET_SAMPLING_RATE_HZ,
        personalBaselinePower: Float? = null
    ): SessionDspResult {
        // Step 1: Validation
        val validation = SensorDataValidator.validate(samples)
        if (!validation.isValid) {
            return SessionDspResult(
                validation = validation,
                windows = emptyList(),
                aggregateFeatures = null,
                dominantFrequencyHz = null,
                tremorBandPower = null,
                tremorBandPowerRatio = null,
                rmsAcceleration = null,
                jerk = null,
                spectralEntropy = null,
                tremorIndex = null,
                baselineRuleClassification = TremorClassification.INCONCLUSIVE,
                severityBand = TremorSeverityBand.UNKNOWN,
                psdSpectrum = emptyList(),
                filteredWaveformMagnitude = FloatArray(0)
            )
        }

        // Step 2: Uniform Resampling
        val resampled = TimestampResampler.resampleMagnitude(samples, targetFs)

        // Step 3: Butterworth Filtering (Drift high-pass + 3-12 Hz bandpass)
        val filter = ButterworthFilter(samplingRateHz = resampled.samplingRateHz)
        val filteredMagnitude = filter.process(resampled.values)

        // Step 4: 5s / 50% Overlap Window Segmentation
        val dspWindows = WindowSegmenter.segment(resampled, filteredMagnitude)

        // Step 5: Window Feature Extraction & Baseline Classification
        val windowResults = mutableListOf<WindowAnalysisResult>()
        for (w in dspWindows) {
            val (features, _) = FeatureExtractor.extractFeatures(
                filteredSignal = w.filteredSamples,
                samplingRateHz = w.samplingRateHz,
                personalBaselinePower = personalBaselinePower
            )
            val (classification, severity) = BaselineTremorClassifier.classify(
                features = features,
                isValidTrial = true
            )
            windowResults.add(
                WindowAnalysisResult(
                    windowIndex = w.windowIndex,
                    startTimestampNs = w.startTimestampNs,
                    endTimestampNs = w.endTimestampNs,
                    features = features,
                    baselineRuleClassification = classification,
                    severityBand = severity
                )
            )
        }

        // Step 6: Session-Level Feature Extraction & PSD Spectrum
        val (sessionFeatures, sessionPsd) = FeatureExtractor.extractFeatures(
            filteredSignal = filteredMagnitude,
            samplingRateHz = resampled.samplingRateHz,
            personalBaselinePower = personalBaselinePower
        )

        val (sessionClassification, sessionSeverity) = BaselineTremorClassifier.classify(
            features = sessionFeatures,
            isValidTrial = true
        )

        // Step 7: Isolate Tremor Spikes & Filter Gross Artifacts (walking, phone drops)
        val spikeReport = TremorSpikeDetector.analyzeWindows(
            windows = windowResults,
            totalDurationSeconds = validation.durationSeconds
        )

        return SessionDspResult(
            validation = validation,
            windows = windowResults,
            aggregateFeatures = sessionFeatures,
            dominantFrequencyHz = sessionFeatures.dominantFrequencyHz,
            tremorBandPower = sessionFeatures.tremorBandPower,
            tremorBandPowerRatio = sessionFeatures.tremorBandPowerRatio,
            rmsAcceleration = sessionFeatures.rmsAcceleration,
            jerk = sessionFeatures.jerk,
            spectralEntropy = sessionFeatures.spectralEntropy,
            tremorIndex = sessionFeatures.tremorIndex,
            baselineRuleClassification = sessionClassification,
            severityBand = sessionSeverity,
            psdSpectrum = sessionPsd.toPointList(),
            filteredWaveformMagnitude = filteredMagnitude,
            spikeReport = spikeReport
        )
    }
}
