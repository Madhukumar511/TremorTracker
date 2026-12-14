package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.SynchronizedImuSample
import kotlin.math.sqrt

/**
 * Validates hardware sensor streams for continuity, strict monotonicity, sampling rate consistency,
 * numeric integrity, and complete IMU tuples.
 */
object SensorDataValidator {

    const val MIN_REQUIRED_DURATION_SECONDS = 5.0f
    const val MIN_ACCEPTABLE_RATE_HZ = 25.0f
    const val MAX_ACCEPTABLE_RATE_HZ = 250.0f
    const val MAX_ALLOWED_JITTER_STD_DEV_MS = 50.0f
    const val MAX_ALLOWED_GAP_MS = 250.0 // Rejects sensor stall or dropped frames > 250 ms

    /**
     * Validates a sequence of SynchronizedImuSample records.
     */
    fun validate(samples: List<SynchronizedImuSample>): ValidationResult {
        if (samples.isEmpty()) {
            return ValidationResult(
                isValid = false,
                sampleCount = 0,
                meanSamplingRateHz = 0f,
                jitterStdDevMs = 0f,
                durationSeconds = 0f,
                errorMessage = "Sensor sample list is empty."
            )
        }

        if (samples.size < 10) {
            return ValidationResult(
                isValid = false,
                sampleCount = samples.size,
                meanSamplingRateHz = 0f,
                jitterStdDevMs = 0f,
                durationSeconds = 0f,
                errorMessage = "Insufficient sample count (${samples.size}); minimum 10 required."
            )
        }

        val startNs = samples.first().timestampNs
        val endNs = samples.last().timestampNs
        val totalDurationNs = endNs - startNs

        if (totalDurationNs <= 0) {
            return ValidationResult(
                isValid = false,
                sampleCount = samples.size,
                meanSamplingRateHz = 0f,
                jitterStdDevMs = 0f,
                durationSeconds = 0f,
                errorMessage = "Total trial duration is non-positive ($totalDurationNs ns)."
            )
        }

        val durationSeconds = totalDurationNs.toDouble() / 1_000_000_000.0

        if (durationSeconds < MIN_REQUIRED_DURATION_SECONDS) {
            return ValidationResult(
                isValid = false,
                sampleCount = samples.size,
                meanSamplingRateHz = 0f,
                jitterStdDevMs = 0f,
                durationSeconds = durationSeconds.toFloat(),
                errorMessage = String.format(
                    "Trial duration (%.2fs) is shorter than minimum required 5.0s window.",
                    durationSeconds
                )
            )
        }

        val n = samples.size
        var sumDtMs = 0.0
        var sumSqDtMs = 0.0
        val dtCount = n - 1

        for (i in 0 until n) {
            val s = samples[i]

            // Check finite accelerometer values
            if (!s.accelX.isFinite() || !s.accelY.isFinite() || !s.accelZ.isFinite()) {
                return ValidationResult(
                    isValid = false,
                    sampleCount = n,
                    meanSamplingRateHz = 0f,
                    jitterStdDevMs = 0f,
                    durationSeconds = durationSeconds.toFloat(),
                    errorMessage = "Non-finite accelerometer value detected at index $i."
                )
            }

            // Check gyroscope tuple completeness: must be all-null or all-present and finite
            val hasAnyGyro = s.gyroX != null || s.gyroY != null || s.gyroZ != null
            val hasAllGyro = s.gyroX != null && s.gyroY != null && s.gyroZ != null

            if (hasAnyGyro && !hasAllGyro) {
                return ValidationResult(
                    isValid = false,
                    sampleCount = n,
                    meanSamplingRateHz = 0f,
                    jitterStdDevMs = 0f,
                    durationSeconds = durationSeconds.toFloat(),
                    errorMessage = "Partial gyroscope tuple at index $i: all gyro axes must be present if any is specified."
                )
            }

            if (hasAllGyro) {
                if (!s.gyroX!!.isFinite() || !s.gyroY!!.isFinite() || !s.gyroZ!!.isFinite()) {
                    return ValidationResult(
                        isValid = false,
                        sampleCount = n,
                        meanSamplingRateHz = 0f,
                        jitterStdDevMs = 0f,
                        durationSeconds = durationSeconds.toFloat(),
                        errorMessage = "Non-finite gyroscope value detected at index $i."
                    )
                }
            }

            // Monotonicity and interval checks between adjacent samples
            if (i < dtCount) {
                val next = samples[i + 1]
                val dtNs = next.timestampNs - s.timestampNs

                if (dtNs <= 0) {
                    return ValidationResult(
                        isValid = false,
                        sampleCount = n,
                        meanSamplingRateHz = 0f,
                        jitterStdDevMs = 0f,
                        durationSeconds = durationSeconds.toFloat(),
                        errorMessage = "Non-monotonic timestamp detected at index $i -> ${i + 1} ($dtNs ns)."
                    )
                }

                val dtMs = dtNs.toDouble() / 1_000_000.0

                if (dtMs > MAX_ALLOWED_GAP_MS) {
                    return ValidationResult(
                        isValid = false,
                        sampleCount = n,
                        meanSamplingRateHz = 0f,
                        jitterStdDevMs = 0f,
                        durationSeconds = durationSeconds.toFloat(),
                        errorMessage = String.format(
                            "Sensor dropout gap (%.1f ms) at index %d exceeds maximum allowable bound (%.1f ms).",
                            dtMs, i, MAX_ALLOWED_GAP_MS
                        )
                    )
                }

                sumDtMs += dtMs
                sumSqDtMs += dtMs * dtMs
            }
        }

        val meanDtMs = sumDtMs / dtCount
        val varianceDtMs = (sumSqDtMs / dtCount) - (meanDtMs * meanDtMs)
        val jitterStdDevMs = if (varianceDtMs > 0.0) sqrt(varianceDtMs).toFloat() else 0.0f

        val meanFs = (dtCount.toDouble() / durationSeconds).toFloat()

        if (meanFs < MIN_ACCEPTABLE_RATE_HZ || meanFs > MAX_ACCEPTABLE_RATE_HZ) {
            return ValidationResult(
                isValid = false,
                sampleCount = n,
                meanSamplingRateHz = meanFs,
                jitterStdDevMs = jitterStdDevMs,
                durationSeconds = durationSeconds.toFloat(),
                errorMessage = String.format(
                    "Observed sampling rate (%.1f Hz) outside acceptable range [%.1f - %.1f Hz].",
                    meanFs, MIN_ACCEPTABLE_RATE_HZ, MAX_ACCEPTABLE_RATE_HZ
                )
            )
        }

        if (jitterStdDevMs > MAX_ALLOWED_JITTER_STD_DEV_MS) {
            return ValidationResult(
                isValid = false,
                sampleCount = n,
                meanSamplingRateHz = meanFs,
                jitterStdDevMs = jitterStdDevMs,
                durationSeconds = durationSeconds.toFloat(),
                errorMessage = String.format(
                    "Timestamp jitter standard deviation (%.2f ms) exceeds allowable threshold (%.1f ms).",
                    jitterStdDevMs, MAX_ALLOWED_JITTER_STD_DEV_MS
                )
            )
        }

        return ValidationResult(
            isValid = true,
            sampleCount = n,
            meanSamplingRateHz = meanFs,
            jitterStdDevMs = jitterStdDevMs,
            durationSeconds = durationSeconds.toFloat(),
            errorMessage = null
        )
    }
}
