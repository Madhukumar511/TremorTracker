package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.data.model.TremorSeverityBand

/**
 * Transparent, non-diagnostic baseline heuristic rule classifier.
 *
 * Provides a deterministic baseline against which machine learning models are evaluated.
 * Strictly non-diagnostic: categorizes observed physical kinematics as low activity,
 * periodic rhythmic motion within 3-8 Hz, or irregular broadband motion.
 */
object BaselineTremorClassifier {

    const val LOW_MOTION_RMS_THRESHOLD = 0.10f
    const val LOW_MOTION_POWER_THRESHOLD = 0.02f
    const val RHYTHMIC_POWER_RATIO_THRESHOLD = 0.40f
    const val RHYTHMIC_MIN_TREMOR_POWER = 0.05f
    const val TREMOR_BAND_MIN_HZ = 3.0f
    const val TREMOR_BAND_MAX_HZ = 8.0f

    /**
     * Classifies a feature set using the transparent spectral band-power baseline rule.
     */
    fun classify(
        features: TremorFeatures,
        isValidTrial: Boolean = true
    ): Pair<TremorClassification, TremorSeverityBand> {
        if (!isValidTrial) {
            return Pair(TremorClassification.INCONCLUSIVE, TremorSeverityBand.UNKNOWN)
        }

        // Rule 1: Negligible motion / steady baseline
        if (features.rmsAcceleration < LOW_MOTION_RMS_THRESHOLD &&
            features.tremorBandPower < LOW_MOTION_POWER_THRESHOLD
        ) {
            val severity = if (features.tremorIndex != null) {
                TremorSeverityBand.fromScore(features.tremorIndex)
            } else {
                TremorSeverityBand.UNKNOWN
            }
            return Pair(TremorClassification.LOW_MOTION, severity)
        }

        // Rule 2: Rhythmic periodic motion concentrated in 3-8 Hz band
        val isDominantInBand = features.dominantFrequencyHz in TREMOR_BAND_MIN_HZ..TREMOR_BAND_MAX_HZ
        val hasHighBandPowerRatio = features.tremorBandPowerRatio >= RHYTHMIC_POWER_RATIO_THRESHOLD
        val hasSignificantTremorPower = features.tremorBandPower >= RHYTHMIC_MIN_TREMOR_POWER

        val classification = if (isDominantInBand && hasHighBandPowerRatio && hasSignificantTremorPower) {
            TremorClassification.RHYTHMIC_MOTION
        } else {
            TremorClassification.IRREGULAR_MOTION
        }

        val severity = if (features.tremorIndex != null) {
            TremorSeverityBand.fromScore(features.tremorIndex)
        } else {
            TremorSeverityBand.UNKNOWN
        }

        return Pair(classification, severity)
    }
}
