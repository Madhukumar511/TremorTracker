package com.vvce.tremortracker.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vvce.tremortracker.MainActivity
import com.vvce.tremortracker.R
import com.vvce.tremortracker.TremorTrackerApp
import com.vvce.tremortracker.data.auth.SupabaseClientProvider
import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.dsp.BackgroundTremorEvaluator
import com.vvce.tremortracker.dsp.TremorDspPipeline
import com.vvce.tremortracker.ml.InferenceResult
import com.vvce.tremortracker.ml.ModelLifecycleState
import com.vvce.tremortracker.ml.OnnxModelRunner
import io.github.jan.supabase.auth.auth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Battery-saving foreground service that performs periodic 2-minute tremor scans
 * followed by a 10-minute completely sensor-free standby interval, alerting only the
 * currently signed-in account owner (with 3x vibration) when high tremor is detected.
 */
class TremorBackgroundMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeScanJob: Job? = null

    private var activeOwnerId: String = ""
    private var activeOwnerLabel: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        val app = applicationContext as TremorTrackerApp
        val bgPrefs = app.backgroundMonitorPreferences

        if (action == ACTION_STOP) {
            cancelScheduledScanAlarm()
            activeScanJob?.cancel()
            bgPrefs.updateRuntimeStatus("Off • Scans 2 min every 10 min")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        // Resolve and validate the account that owns this monitor
        val requestedOwnerId = intent?.getStringExtra(EXTRA_USER_ID)
            ?.ifBlank { null }
            ?: bgPrefs.getBoundOwnerUserId()
        val requestedLabel = intent?.getStringExtra(EXTRA_USER_LABEL)
            ?.ifBlank { null }
            ?: bgPrefs.getBoundOwnerLabel()

        activeOwnerId = requestedOwnerId
        activeOwnerLabel = requestedLabel

        val statusNotification = buildStatusNotification("Preparing 2-min tremor scan…")
        if (!promoteForegroundSafely(statusNotification)) {
            bgPrefs.setEnabled(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val currentAuthUser = SupabaseClientProvider.client?.auth?.currentUserOrNull()?.id
        if (!bgPrefs.isEnabled.value ||
            activeOwnerId.isBlank() ||
            (currentAuthUser != null && currentAuthUser != activeOwnerId)
        ) {
            cancelScheduledScanAlarm()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_START, ACTION_RUN_SCAN -> triggerScanCycle()
        }

        return START_STICKY
    }

    private fun promoteForegroundSafely(notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    STATUS_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
                )
            } else {
                startForeground(STATUS_NOTIFICATION_ID, notification)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun triggerScanCycle() {
        if (activeScanJob?.isActive == true) return
        cancelScheduledScanAlarm()

        val app = applicationContext as TremorTrackerApp
        val bgPrefs = app.backgroundMonitorPreferences
        val scanOwnerId = activeOwnerId
        val scanOwnerLabel = activeOwnerLabel

        activeScanJob = serviceScope.launch {
            val currentSignedIn = SupabaseClientProvider.client?.auth?.currentUserOrNull()?.id
            if (!bgPrefs.isEnabled.value ||
                scanOwnerId.isBlank() ||
                (currentSignedIn != null && currentSignedIn != scanOwnerId)
            ) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }

            bgPrefs.updateRuntimeStatus("Scanning movement (2 min check)…")
            updateStatusNotification("Scanning movement (2-min check)…")

            val samples = captureAccelerometerWindow(SCAN_DURATION_MS)

            // Re-verify account & enabled state after the 2-minute window before analyzing/notifying
            val postSignedIn = SupabaseClientProvider.client?.auth?.currentUserOrNull()?.id
            if (!bgPrefs.isEnabled.value ||
                (postSignedIn != null && postSignedIn != scanOwnerId)
            ) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }

            val dspResult = TremorDspPipeline.processSession(samples)
            val mlResult: InferenceResult? = if (dspResult.validation.isValid && dspResult.windows.isNotEmpty()) {
                OnnxModelRunner(applicationContext, autoInitialize = true).use { runner ->
                    if (runner.state is ModelLifecycleState.Ready) {
                        runner.runSessionWindowInference(dspResult.windows)
                    } else {
                        null
                    }
                }
            } else {
                null
            }

            val assessment = BackgroundTremorEvaluator.evaluate(dspResult, mlResult)
            val finalSignedIn = SupabaseClientProvider.client?.auth?.currentUserOrNull()?.id
            if (assessment.isHighTremor &&
                bgPrefs.isEnabled.value &&
                (finalSignedIn == null || finalSignedIn == scanOwnerId)
            ) {
                sendHighTremorAlertNotification(
                    ownerUserId = scanOwnerId,
                    ownerLabel = scanOwnerLabel,
                    details = assessment.summaryMessage
                )
            }

            // Sensors are already unregistered and wakeLock released -> enter 10-minute battery-saver standby
            if (bgPrefs.isEnabled.value) {
                scheduleNextScanInTenMinutes(bgPrefs)
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    @SuppressLint("WakelockTimeout")
    private suspend fun captureAccelerometerWindow(durationMs: Long): List<SynchronizedImuSample> {
        val sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return emptyList()
        val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return emptyList()

        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "TremorTracker:BgScanWakeLock"
        )?.apply {
            setReferenceCounted(false)
            acquire(durationMs + 15_000L)
        }

        val bufferLock = Any()
        val samples = ArrayList<SynchronizedImuSample>(6500)
        val thread = HandlerThread("BgMonitorSensorThread", Process.THREAD_PRIORITY_BACKGROUND).apply {
            start()
        }
        val handler = Handler(thread.looper)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
                val sample = SynchronizedImuSample(
                    timestampNs = event.timestamp,
                    accelX = event.values[0],
                    accelY = event.values[1],
                    accelZ = event.values[2],
                    accelAccuracy = event.accuracy
                )
                synchronized(bufferLock) {
                    samples.add(sample)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }

        return try {
            val registered = sensorManager.registerListener(
                listener,
                accelerometer,
                SensorManager.SENSOR_DELAY_GAME,
                handler
            )
            if (!registered) {
                emptyList()
            } else {
                delay(durationMs)
                synchronized(bufferLock) {
                    ArrayList(samples)
                }
            }
        } finally {
            runCatching { sensorManager.unregisterListener(listener) }
            runCatching { thread.quitSafely() }
            if (wakeLock?.isHeld == true) {
                runCatching { wakeLock.release() }
            }
        }
    }

    private fun scheduleNextScanInTenMinutes(
        bgPrefs: com.vvce.tremortracker.data.local.BackgroundMonitorPreferences
    ) {
        val nextElapsed = SystemClock.elapsedRealtime() + SLEEP_INTERVAL_MS
        val nextWallTime = System.currentTimeMillis() + SLEEP_INTERVAL_MS
        val formattedTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nextWallTime))

        val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        alarmManager?.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            nextElapsed,
            buildScanAlarmPendingIntent()
        )

        bgPrefs.updateRuntimeStatus("Battery-saver standby • Next scan at $formattedTime")
        updateStatusNotification("Battery-saver standby • Next 2-min scan at $formattedTime")
    }

    private fun cancelScheduledScanAlarm() {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildScanAlarmPendingIntent())
    }

    private fun buildScanAlarmPendingIntent(): PendingIntent {
        val intent = Intent(this, TremorBackgroundMonitorService::class.java).apply {
            action = ACTION_RUN_SCAN
            putExtra(EXTRA_USER_ID, activeOwnerId)
            putExtra(EXTRA_USER_LABEL, activeOwnerLabel)
        }
        return PendingIntent.getService(
            this,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun sendHighTremorAlertNotification(
        ownerUserId: String,
        ownerLabel: String,
        details: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            (ownerUserId.hashCode() and 0x7FFF) + 100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val personTag = ownerLabel.takeIf { it.isNotBlank() } ?: "Your account"
        val publicNotification = NotificationCompat.Builder(this, CHANNEL_ID_HIGH_ALERT)
            .setSmallIcon(R.drawable.ic_tremor_alert)
            .setContentTitle("TremorTracker")
            .setContentText("New personal alert — unlock to view")
            .build()

        val notification = NotificationCompat.Builder(this, CHANNEL_ID_HIGH_ALERT)
            .setSmallIcon(R.drawable.ic_tremor_alert)
            .setContentTitle("High Tremor Alert • $personTag")
            .setContentText(details)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$details. Tap to open TremorTracker and review or run a guided check.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setAutoCancel(true)
            .setVibrate(VIBRATE_3X_PATTERN)
            .setContentIntent(contentPendingIntent)
            .build()

        val notificationManager = getSystemService(NotificationManager::class.java)
        val alertId = ALERT_NOTIFICATION_BASE_ID + (ownerUserId.hashCode() and 0x7FFF)
        notificationManager.notify(alertId, notification)

        // Play exact 3-pulse haptic vibration directly so OEM notification channels cannot collapse it to 1 pulse
        vibrateThreeTimesRespectingDnd(notificationManager)
    }

    private fun vibrateThreeTimesRespectingDnd(notificationManager: NotificationManager) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) return

        val filter = notificationManager.currentInterruptionFilter
        if (filter == NotificationManager.INTERRUPTION_FILTER_NONE ||
            filter == NotificationManager.INTERRUPTION_FILTER_ALARMS
        ) {
            return
        }

        val effect = VibrationEffect.createWaveform(VIBRATE_3X_PATTERN, -1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            val vibrator = vm?.defaultVibrator ?: return
            if (!vibrator.hasVibrator()) return
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_NOTIFICATION)
                .build()
            vibrator.vibrate(effect, attrs)
        } else {
            @Suppress("DEPRECATION")
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            vibrator.vibrate(effect)
        }
    }

    private fun updateStatusNotification(message: String) {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.notify(STATUS_NOTIFICATION_ID, buildStatusNotification(message))
    }

    private fun buildStatusNotification(statusMessage: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, TremorBackgroundMonitorService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID_STATUS)
            .setSmallIcon(R.drawable.ic_tremor_alert)
            .setContentTitle("Background Tremor Monitor")
            .setContentText(statusMessage)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openAppIntent)
            .addAction(0, "Turn Off", stopIntent)
            .build()
    }

    private fun ensureNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)

        val statusChannel = NotificationChannel(
            CHANNEL_ID_STATUS,
            "Background Monitor Status",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Silent status indicator for the 2-min / 10-min battery-saving tremor monitor."
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(statusChannel)

        val alertChannel = NotificationChannel(
            CHANNEL_ID_HIGH_ALERT,
            "High Tremor Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts only the signed-in user with a 3-pulse vibration when high tremor is detected."
            // Channel vibration disabled so explicit 3-pulse Vibrator waveform plays without OEM truncation or double buzz
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(alertChannel)
    }

    override fun onDestroy() {
        cancelScheduledScanAlarm()
        activeScanJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val SCAN_DURATION_MS = 2 * 60 * 1000L   // 2 minutes ON
        const val SLEEP_INTERVAL_MS = 10 * 60 * 1000L // 10 minutes OFF

        // Wait 0ms -> Buzz 400ms -> Pause 220ms -> Buzz 400ms -> Pause 220ms -> Buzz 400ms (3 vibrations)
        val VIBRATE_3X_PATTERN = longArrayOf(0L, 400L, 220L, 400L, 220L, 400L)

        private const val CHANNEL_ID_STATUS = "tremor_bg_status"
        private const val CHANNEL_ID_HIGH_ALERT = "tremor_high_alert_v2"
        private const val STATUS_NOTIFICATION_ID = 1001
        private const val ALERT_NOTIFICATION_BASE_ID = 2000
        private const val ALARM_REQUEST_CODE = 5001

        private const val ACTION_START = "com.vvce.tremortracker.action.START_BG_MONITOR"
        private const val ACTION_RUN_SCAN = "com.vvce.tremortracker.action.RUN_BG_SCAN"
        private const val ACTION_STOP = "com.vvce.tremortracker.action.STOP_BG_MONITOR"
        private const val EXTRA_USER_ID = "extra_user_id"
        private const val EXTRA_USER_LABEL = "extra_user_label"

        fun start(context: Context, userId: String, userLabel: String?): Boolean {
            if (userId.isBlank()) return false
            val intent = Intent(context.applicationContext, TremorBackgroundMonitorService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_USER_ID, userId)
                putExtra(EXTRA_USER_LABEL, userLabel.orEmpty())
            }
            return runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            val pending = PendingIntent.getService(
                appCtx,
                ALARM_REQUEST_CODE,
                Intent(appCtx, TremorBackgroundMonitorService::class.java).apply { action = ACTION_RUN_SCAN },
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pending != null) {
                alarmManager?.cancel(pending)
                pending.cancel()
            }
            appCtx.stopService(Intent(appCtx, TremorBackgroundMonitorService::class.java))
        }

        fun cancelUserAlerts(context: Context) {
            val manager = context.applicationContext.getSystemService(NotificationManager::class.java)
            manager.cancelAll()
        }
    }
}
