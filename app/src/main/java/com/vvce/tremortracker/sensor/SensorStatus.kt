package com.vvce.tremortracker.sensor

data class HardwareSensorInfo(
    val name: String,
    val vendor: String,
    val version: Int,
    val maxRange: Float,
    val resolution: Float,
    val powerMa: Float,
    val minDelayUs: Int,
    val isAvailable: Boolean
) {
    val estimatedMaxFrequencyHz: Float
        get() = if (minDelayUs > 0) 1_000_000f / minDelayUs else 0f
}

data class SensorStatus(
    val hasAccelerometer: Boolean,
    val hasGyroscope: Boolean,
    val accelerometerInfo: HardwareSensorInfo?,
    val gyroscopeInfo: HardwareSensorInfo?,
    val isSampling: Boolean = false,
    val currentSamplingRateHz: Float = 0f
)
