package com.vvce.tremortracker.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import com.vvce.tremortracker.data.model.RawSensorEvent
import com.vvce.tremortracker.data.model.SynchronizedImuSample
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.sqrt

data class StreamQuality(
    val totalSamples: Int,
    val durationSeconds: Float,
    val effectiveFrequencyHz: Float,
    val isStrictlyMonotonic: Boolean,
    val hasFiniteValues: Boolean,
    val maxGapMs: Float,
    val rmsJitterMs: Float,
    val gyroPairedCount: Int,
    val gyroUnpairedCount: Int,
    val isAcceptableForAnalysis: Boolean,
    val rejectionReason: String? = null
)

/**
 * Manages native Android hardware sensors (Tri-axial Accelerometer & Gyroscope).
 * Features:
 * - Direct SensorEventListener integration targeting 50-100 Hz.
 * - Explicit timestamp-based pairing between Accelerometer and Gyroscope events (20ms tolerance).
 * - Explicit nullability for gyroscope data when sensor is unavailable or unsynchronized.
 * - Thread-safe pre-allocated session buffer (O(1) append, zero O(n^2) CopyOnWriteArrayList copies).
 * - Rigorous stream quality validation:
 *   - Minimum 5.0-second window duration (matching DSP 5s sliding window requirement).
 *   - Strictly monotonic nanosecond timestamps.
 *   - Finite float validation (no NaN or Inf).
 *   - Dynamic cadence calculation from actual elapsed time (adapts to 50 Hz or 100 Hz).
 *   - Gap detection (rejects streams with intervals > 100 ms).
 *   - RMS jitter evaluation relative to nominal cadence.
 * - Hardware registration verification (does not report sampling true if registration fails).
 */
class SensorDataManager(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val _sensorStatus = MutableStateFlow(buildInitialStatus())
    val sensorStatus: StateFlow<SensorStatus> = _sensorStatus.asStateFlow()

    // Shared flow emitting paired samples for UI oscilloscope without per-event coroutine allocation
    private val _liveSamples = MutableSharedFlow<SynchronizedImuSample>(
        replay = 1,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val liveSamples: SharedFlow<SynchronizedImuSample> = _liveSamples.asSharedFlow()

    // Preallocated recording buffer
    private val recordingLock = Any()
    private val sessionBuffer = ArrayList<SynchronizedImuSample>(3000)
    @Volatile
    private var isRecordingSession = false

    // Sliding window buffer for real-time waveform UI (last 150 points)
    private val slidingLock = Any()
    private val slidingWindow = ArrayDeque<SynchronizedImuSample>(150)
    private var slidingVersion = 0L

    // Timestamp pairing state (pairing window tolerance: 20 milliseconds = 20,000,000 ns)
    private val pairingToleranceNs = 20_000_000L
    @Volatile
    private var latestGyroEvent: RawSensorEvent? = null

    // Sampling rate measurement
    private var sampleCounter = 0
    private var lastRateCalcTimeNs = 0L
    private var lastReportedRateHz = 0f
    @Volatile
    private var activeHighRate = false

    // Background HandlerThread so 50-400 Hz sensor interrupts never run on the Main UI thread
    private val sensorControlLock = Any()
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null

    private fun getOrCreateSensorHandler(): Handler {
        val existing = sensorHandler
        if (existing != null && sensorThread?.isAlive == true) return existing
        val thread = HandlerThread("ImuSensorThread", Process.THREAD_PRIORITY_MORE_FAVORABLE).apply {
            start()
        }
        sensorThread = thread
        return Handler(thread.looper).also { sensorHandler = it }
    }

    private fun buildInitialStatus(): SensorStatus {
        return SensorStatus(
            hasAccelerometer = accelerometer != null,
            hasGyroscope = gyroscope != null,
            accelerometerInfo = accelerometer?.let {
                HardwareSensorInfo(
                    name = it.name,
                    vendor = it.vendor,
                    version = it.version,
                    maxRange = it.maximumRange,
                    resolution = it.resolution,
                    powerMa = it.power,
                    minDelayUs = it.minDelay,
                    isAvailable = true
                )
            },
            gyroscopeInfo = gyroscope?.let {
                HardwareSensorInfo(
                    name = it.name,
                    vendor = it.vendor,
                    version = it.version,
                    maxRange = it.maximumRange,
                    resolution = it.resolution,
                    powerMa = it.power,
                    minDelayUs = it.minDelay,
                    isAvailable = true
                )
            },
            isSampling = false,
            currentSamplingRateHz = 0f
        )
    }

    /**
     * Registers hardware sensor listeners for accelerometer and gyroscope.
     * Idempotent when already sampling at the requested rate to avoid redundant IPC calls.
     * Only sets isSampling = true if hardware is present and registration succeeds.
     */
    fun startListening(highRate: Boolean = false): Boolean = synchronized(sensorControlLock) {
        if (_sensorStatus.value.isSampling && activeHighRate == highRate) {
            return@synchronized true
        }
        if (_sensorStatus.value.isSampling) {
            sensorManager.unregisterListener(this)
        }

        val accel = accelerometer ?: run {
            _sensorStatus.value = _sensorStatus.value.copy(isSampling = false)
            return@synchronized false
        }

        val delayUs = if (highRate) {
            SensorManager.SENSOR_DELAY_FASTEST
        } else {
            // SENSOR_DELAY_GAME targets ~20ms = 50 Hz
            SensorManager.SENSOR_DELAY_GAME
        }

        val handler = getOrCreateSensorHandler()
        val accelSuccess = sensorManager.registerListener(this, accel, delayUs, handler)
        if (!accelSuccess) {
            _sensorStatus.value = _sensorStatus.value.copy(isSampling = false)
            return@synchronized false
        }

        gyroscope?.let {
            sensorManager.registerListener(this, it, delayUs, handler)
        }

        activeHighRate = highRate
        sampleCounter = 0
        lastRateCalcTimeNs = 0L
        lastReportedRateHz = 0f
        _sensorStatus.value = _sensorStatus.value.copy(isSampling = true)
        true
    }

    /**
     * Unregisters hardware listeners to conserve battery when idle or backgrounded.
     */
    fun stopListening() = synchronized(sensorControlLock) {
        if (!_sensorStatus.value.isSampling) return@synchronized
        sensorManager.unregisterListener(this)
        sampleCounter = 0
        lastRateCalcTimeNs = 0L
        lastReportedRateHz = 0f
        _sensorStatus.value = _sensorStatus.value.copy(
            isSampling = false,
            currentSamplingRateHz = 0f
        )
    }

    fun release() = synchronized(sensorControlLock) {
        stopListening()
        sensorHandler = null
        sensorThread?.quitSafely()
        sensorThread = null
    }

    /**
     * Synchronously begins session recording into the preallocated buffer.
     */
    fun startSessionRecording() {
        synchronized(recordingLock) {
            sessionBuffer.clear()
            isRecordingSession = true
        }
    }

    /**
     * Synchronously concludes session recording and returns an immutable snapshot list.
     */
    fun stopSessionRecording(): List<SynchronizedImuSample> {
        synchronized(recordingLock) {
            isRecordingSession = false
            val collected = ArrayList(sessionBuffer)
            sessionBuffer.clear()
            return collected
        }
    }

    /**
     * Returns current number of buffered samples during an active recording session.
     */
    fun getCurrentSessionSampleCount(): Int {
        synchronized(recordingLock) {
            return sessionBuffer.size
        }
    }

    /**
     * Evaluates stream quality of a recorded buffer with rigorous criteria:
     * - Minimum 5.0 seconds duration (matching DSP window size).
     * - Strictly monotonic timestamps.
     * - Finite accelerometer and gyroscope values.
     * - Actual nominal cadence derivation (handles 50-100 Hz).
     * - Maximum interval gap <= 100 ms (no dropped frames).
     * - RMS jitter threshold <= 15 ms.
     */
    fun evaluateQuality(samples: List<SynchronizedImuSample>): StreamQuality {
        return evaluateStreamQuality(samples)
    }

    companion object {
        fun evaluateStreamQuality(samples: List<SynchronizedImuSample>): StreamQuality {
            if (samples.size < 2) {
                return StreamQuality(
                    totalSamples = samples.size,
                    durationSeconds = 0f,
                    effectiveFrequencyHz = 0f,
                    isStrictlyMonotonic = false,
                    hasFiniteValues = false,
                    maxGapMs = 0f,
                    rmsJitterMs = 0f,
                    gyroPairedCount = 0,
                    gyroUnpairedCount = samples.size,
                    isAcceptableForAnalysis = false,
                    rejectionReason = "Insufficient samples: only ${samples.size} samples collected"
                )
            }

            val durationNs = samples.last().timestampNs - samples.first().timestampNs
            val durationSec = durationNs / 1_000_000_000.0f

            // Inspect all samples to derive true data quality metrics regardless of duration
            var isMonotonic = true
            var isFinite = true
            var maxGapNs = 0L
            var sumSquaredJitterNs = 0.0

            val nominalDtNs = if (samples.size > 1 && durationNs > 0L) {
                durationNs / (samples.size - 1).toDouble()
            } else {
                0.0
            }

            for (i in 0 until samples.size) {
                val sample = samples[i]
                if (!sample.accelX.isFinite() || !sample.accelY.isFinite() || !sample.accelZ.isFinite()) {
                    isFinite = false
                }
                if (sample.gyroX != null && !sample.gyroX.isFinite()) isFinite = false
                if (sample.gyroY != null && !sample.gyroY.isFinite()) isFinite = false
                if (sample.gyroZ != null && !sample.gyroZ.isFinite()) isFinite = false

                if (i > 0) {
                    val dt = sample.timestampNs - samples[i - 1].timestampNs
                    if (dt <= 0) {
                        isMonotonic = false
                    }
                    if (dt > maxGapNs) {
                        maxGapNs = dt
                    }
                    val jitter = dt - nominalDtNs
                    sumSquaredJitterNs += jitter * jitter
                }
            }

            val effectiveFs = if (durationSec > 0f) (samples.size - 1) / durationSec else 0f
            val maxGapMs = (maxGapNs / 1_000_000.0).toFloat()
            val rmsJitterMs = if (samples.size > 1 && sumSquaredJitterNs >= 0.0) {
                (sqrt(sumSquaredJitterNs / (samples.size - 1)) / 1_000_000.0).toFloat()
            } else {
                0f
            }

            val pairedCount = samples.count { it.hasGyroscope }
            val unpairedCount = samples.size - pairedCount

            val hasAcceptableDuration = durationSec >= 5.0f
            val hasAcceptableSampleCount = samples.size >= 200 // e.g. 5s @ 40+ Hz
            val isRateValid = effectiveFs in 25.0f..250.0f
            val hasNoExcessiveGap = maxGapMs <= 100.0f // Gap <= 100ms
            val hasAcceptableJitter = rmsJitterMs <= 15.0f

            val isAcceptable = hasAcceptableDuration && isMonotonic && isFinite &&
                hasAcceptableSampleCount && isRateValid && hasNoExcessiveGap && hasAcceptableJitter

            val rejectionReason = when {
                !isFinite -> "Stream contains invalid non-finite sensor values (NaN or Inf)"
                !isMonotonic -> "Stream contains non-monotonic or duplicated timestamps"
                !hasAcceptableDuration -> "Trial duration too short: ${String.format("%.1f", durationSec)}s (minimum 5.0s required for 5s DSP windowing)"
                !hasAcceptableSampleCount -> "Insufficient sample count (${samples.size} samples, minimum 200 required for 5s window)"
                !isRateValid -> "Effective sampling frequency (${String.format("%.1f", effectiveFs)} Hz) out of valid bounds [25 - 250 Hz]"
                !hasNoExcessiveGap -> "Sensor stream gap detected: max gap of ${String.format("%.1f", maxGapMs)} ms exceeds 100 ms limit"
                !hasAcceptableJitter -> "Excessive sampling jitter: RMS jitter ${String.format("%.1f", rmsJitterMs)} ms exceeds 15 ms limit"
                else -> null
            }

            return StreamQuality(
                totalSamples = samples.size,
                durationSeconds = durationSec,
                effectiveFrequencyHz = effectiveFs,
                isStrictlyMonotonic = isMonotonic,
                hasFiniteValues = isFinite,
                maxGapMs = maxGapMs,
                rmsJitterMs = rmsJitterMs,
                gyroPairedCount = pairedCount,
                gyroUnpairedCount = unpairedCount,
                isAcceptableForAnalysis = isAcceptable,
                rejectionReason = rejectionReason
            )
        }
    }

    /**
     * Returns a thread-safe snapshot of recent sliding window samples for waveform visualization.
     */
    fun getRecentSamplesSnapshot(): List<SynchronizedImuSample> {
        synchronized(slidingLock) {
            return ArrayList(slidingWindow)
        }
    }

    /**
     * Returns a new snapshot only if at least one sample arrived since [lastVersion].
     * Avoids redundant ArrayList allocations and UI recompositions when sensors are idle.
     */
    fun getRecentSamplesSnapshotIfUpdated(lastVersion: Long): Pair<Long, List<SynchronizedImuSample>>? {
        synchronized(slidingLock) {
            if (slidingVersion == lastVersion) return null
            return Pair(slidingVersion, ArrayList(slidingWindow))
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val timestamp = event.timestamp

        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                latestGyroEvent = RawSensorEvent(
                    timestampNs = timestamp,
                    sensorType = Sensor.TYPE_GYROSCOPE,
                    accuracy = event.accuracy,
                    x = event.values[0],
                    y = event.values[1],
                    z = event.values[2]
                )
            }

            Sensor.TYPE_ACCELEROMETER -> {
                val gyro = latestGyroEvent
                // Explicit timestamp pairing within tolerance window
                val isGyroPaired = gyro != null && abs(timestamp - gyro.timestampNs) <= pairingToleranceNs

                val sample = SynchronizedImuSample(
                    timestampNs = timestamp,
                    accelX = event.values[0],
                    accelY = event.values[1],
                    accelZ = event.values[2],
                    accelAccuracy = event.accuracy,
                    gyroX = if (isGyroPaired) gyro!!.x else null,
                    gyroY = if (isGyroPaired) gyro!!.y else null,
                    gyroZ = if (isGyroPaired) gyro!!.z else null,
                    gyroAccuracy = if (isGyroPaired) gyro!!.accuracy else null,
                    gyroTimestampNs = if (isGyroPaired) gyro!!.timestampNs else null
                )

                // Update sliding window buffer for UI rendering
                synchronized(slidingLock) {
                    if (slidingWindow.size >= 150) {
                        slidingWindow.removeFirst()
                    }
                    slidingWindow.addLast(sample)
                    slidingVersion++
                }

                // Append to active trial recording buffer
                if (isRecordingSession) {
                    synchronized(recordingLock) {
                        if (isRecordingSession) {
                            sessionBuffer.add(sample)
                        }
                    }
                }

                // Calculate sampling frequency every 50 samples, emitting only on meaningful change
                sampleCounter++
                if (sampleCounter >= 50) {
                    if (lastRateCalcTimeNs > 0L) {
                        val elapsedNs = timestamp - lastRateCalcTimeNs
                        if (elapsedNs > 0) {
                            val hz = (sampleCounter.toDouble() * 1_000_000_000.0 / elapsedNs.toDouble()).toFloat()
                            if (abs(hz - lastReportedRateHz) >= 0.5f) {
                                lastReportedRateHz = hz
                                _sensorStatus.value = _sensorStatus.value.copy(currentSamplingRateHz = hz)
                            }
                        }
                    }
                    lastRateCalcTimeNs = timestamp
                    sampleCounter = 0
                }

                if (_liveSamples.subscriptionCount.value > 0) {
                    _liveSamples.tryEmit(sample)
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        // Track accuracy transitions if required
    }
}
