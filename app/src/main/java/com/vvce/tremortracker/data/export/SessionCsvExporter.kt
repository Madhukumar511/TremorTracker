package com.vvce.tremortracker.data.export

import com.vvce.tremortracker.data.local.entity.RawSensorRecordEntity
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.SynchronizedImuSample

object SessionCsvExporter {

    fun toSynchronizedSamples(records: List<RawSensorRecordEntity>): List<SynchronizedImuSample> {
        return records.map { r ->
            SynchronizedImuSample(
                timestampNs = r.timestampNs,
                accelX = r.accelX,
                accelY = r.accelY,
                accelZ = r.accelZ,
                accelAccuracy = r.accelAccuracy,
                gyroX = r.gyroX,
                gyroY = r.gyroY,
                gyroZ = r.gyroZ,
                gyroAccuracy = r.gyroAccuracy,
                gyroTimestampNs = r.gyroTimestampNs
            )
        }
    }

    fun buildCsv(session: TestSessionEntity, records: List<RawSensorRecordEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("# session_id=${session.id},test_type=${session.testType.name},timestamp_ms=${session.timestamp},sampling_hz=${session.effectiveSamplingRateHz}")
        sb.appendLine("timestamp_ns,accel_x,accel_y,accel_z,accel_accuracy,gyro_x,gyro_y,gyro_z,gyro_accuracy,gyro_timestamp_ns")
        for (r in records) {
            sb.append(r.timestampNs).append(',')
            sb.append(r.accelX).append(',')
            sb.append(r.accelY).append(',')
            sb.append(r.accelZ).append(',')
            sb.append(r.accelAccuracy).append(',')
            sb.append(r.gyroX?.toString() ?: "").append(',')
            sb.append(r.gyroY?.toString() ?: "").append(',')
            sb.append(r.gyroZ?.toString() ?: "").append(',')
            sb.append(r.gyroAccuracy?.toString() ?: "").append(',')
            sb.append(r.gyroTimestampNs?.toString() ?: "").append('\n')
        }
        return sb.toString()
    }
}
