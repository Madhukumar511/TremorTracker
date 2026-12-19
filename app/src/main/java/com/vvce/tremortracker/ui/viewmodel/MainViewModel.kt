package com.vvce.tremortracker.ui.viewmodel

import android.app.Application
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vvce.tremortracker.TremorTrackerApp
import com.vvce.tremortracker.data.export.SessionCsvExporter
import com.vvce.tremortracker.data.local.AppDatabase
import com.vvce.tremortracker.data.local.entity.RawSensorRecordEntity
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.data.model.TremorSeverityBand
import com.vvce.tremortracker.data.remote.TremorCloudRepository
import com.vvce.tremortracker.data.repository.TremorRepository
import com.vvce.tremortracker.dsp.SessionDspResult
import com.vvce.tremortracker.dsp.TremorDspPipeline
import com.vvce.tremortracker.ml.InferenceResult
import com.vvce.tremortracker.ml.MlRuntimeState
import com.vvce.tremortracker.ml.ModelLifecycleState
import com.vvce.tremortracker.ml.OnnxModelRunner
import com.vvce.tremortracker.sensor.SensorDataManager
import com.vvce.tremortracker.sensor.SensorStatus
import com.vvce.tremortracker.sensor.StreamQuality
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class TestPhase {
    PREPARATION,
    COUNTDOWN,
    ACTIVE_RECORDING,
    ANALYZING,
    RESULT_SUMMARY,
    INCONCLUSIVE_TRIAL
}

data class SensorPowerDecision(
    val shouldSampleSensors: Boolean,
    val shouldPollWaveformUi: Boolean
)

object SensorPowerPolicy {
    fun evaluate(isForeground: Boolean, currentRoute: String?, phase: TestPhase): SensorPowerDecision {
        val isActiveTrial = phase == TestPhase.COUNTDOWN || phase == TestPhase.ACTIVE_RECORDING
        val isLiveRoute = currentRoute == null ||
            currentRoute == "dashboard" ||
            (currentRoute == "guided_test" && phase in listOf(
                TestPhase.PREPARATION,
                TestPhase.COUNTDOWN,
                TestPhase.ACTIVE_RECORDING
            ))

        val shouldSampleSensors = isActiveTrial || (isForeground && isLiveRoute)
        val shouldPollWaveformUi = isForeground && (
            currentRoute == "dashboard" ||
                (currentRoute == "guided_test" && phase == TestPhase.ACTIVE_RECORDING)
            )
        return SensorPowerDecision(
            shouldSampleSensors = shouldSampleSensors,
            shouldPollWaveformUi = shouldPollWaveformUi
        )
    }
}

data class GuidedTestUiState(
    val phase: TestPhase = TestPhase.PREPARATION,
    val selectedProtocol: TestType = TestType.RESTING,
    val countdownRemainingSeconds: Int = 3,
    val testRemainingSeconds: Int = 15,
    val totalTestDurationSeconds: Int = 15,
    val samplesCollectedCount: Int = 0,
    val recordedSamples: List<SynchronizedImuSample> = emptyList(),
    val streamQuality: StreamQuality? = null,
    val dspResult: SessionDspResult? = null,
    val inconclusiveReason: String = "",
    val mlRuntimeState: MlRuntimeState = MlRuntimeState.NOT_LOADED,
    val onnxInferenceResult: InferenceResult? = null,
    val userNotes: String = "",
    val isSavingSession: Boolean = false
)

data class SessionDetailState(
    val session: TestSessionEntity,
    val isLoading: Boolean = true,
    val rawRecords: List<RawSensorRecordEntity> = emptyList(),
    val replaySamples: List<SynchronizedImuSample> = emptyList(),
    val replayedDsp: SessionDspResult? = null,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val sensorManager = SensorDataManager(application.applicationContext)
    val onnxRunner = OnnxModelRunner(application.applicationContext, autoInitialize = false)

    private val app = application as TremorTrackerApp
    private val database = app.database
    val repository = TremorRepository(database.testSessionDao())
    private val pendingSyncPrefs = app.pendingCloudSyncPreferences
    private val cloudRepository = TremorCloudRepository()
    private val sensorControlDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private val _activeUserId = MutableStateFlow("")

    val sensorStatus: StateFlow<SensorStatus> = sensorManager.sensorStatus

    @OptIn(ExperimentalCoroutinesApi::class)
    val allSessions: StateFlow<List<TestSessionEntity>> = _activeUserId
        .flatMapLatest { uid ->
            if (uid.isBlank()) flowOf(emptyList()) else repository.getSessionsForUser(uid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val latestSession: StateFlow<TestSessionEntity?> = _activeUserId
        .flatMapLatest { uid ->
            if (uid.isBlank()) flowOf(null) else repository.getLatestSessionForUser(uid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val sessionCount: StateFlow<Int> = _activeUserId
        .flatMapLatest { uid ->
            if (uid.isBlank()) flowOf(0) else repository.getSessionCountForUser(uid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val avgRestingTremor: StateFlow<Float?> = _activeUserId
        .flatMapLatest { uid ->
            if (uid.isBlank()) flowOf(null) else repository.getAverageTremorIndexForUser(uid, TestType.RESTING)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val avgPosturalTremor: StateFlow<Float?> = _activeUserId
        .flatMapLatest { uid ->
            if (uid.isBlank()) flowOf(null) else repository.getAverageTremorIndexForUser(uid, TestType.POSTURAL)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _testUiState = MutableStateFlow(GuidedTestUiState())
    val testUiState: StateFlow<GuidedTestUiState> = _testUiState.asStateFlow()

    private val _liveWaveformSamples = MutableStateFlow<List<SynchronizedImuSample>>(emptyList())
    val liveWaveformSamples: StateFlow<List<SynchronizedImuSample>> = _liveWaveformSamples.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _selectedSessionDetail = MutableStateFlow<SessionDetailState?>(null)
    val selectedSessionDetail: StateFlow<SessionDetailState?> = _selectedSessionDetail.asStateFlow()

    val modelLifecycleState: ModelLifecycleState
        get() = onnxRunner.state

    private var activeTestJob: Job? = null
    private var waveformPollingJob: Job? = null
    private var detailLoadJob: Job? = null
    private var sensorPolicyJob: Job? = null
    private var isAppForeground = true
    private var activeRoute: String? = "dashboard"
    private var lastSnapshotVersion = -1L
    @Volatile
    private var syncedUserId: String? = null

    init {
        applySensorPowerPolicy()
        viewModelScope.launch(Dispatchers.Default) {
            onnxRunner.ensureInitialized()
            val readyState = getCurrentMlState()
            withContext(Dispatchers.Main) {
                if (_testUiState.value.phase == TestPhase.PREPARATION) {
                    _testUiState.value = _testUiState.value.copy(mlRuntimeState = readyState)
                }
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun onUserSignedOut() {
        syncedUserId = null
        _activeUserId.value = ""
        activeTestJob?.cancel()
        detailLoadJob?.cancel()
        _selectedSessionDetail.value = null
        val protocol = _testUiState.value.selectedProtocol
        _testUiState.value = GuidedTestUiState(
            selectedProtocol = protocol,
            testRemainingSeconds = protocol.targetDurationSeconds,
            totalTestDurationSeconds = protocol.targetDurationSeconds,
            mlRuntimeState = getCurrentMlState()
        )
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearAll()
            clearExportsCache()
            pendingSyncPrefs.clearLastOwnerUserId()
        }
    }

    fun signOutAndClearLocal(onSignOutComplete: () -> Unit) {
        val currentUser = _activeUserId.value
        syncedUserId = null
        _activeUserId.value = ""
        activeTestJob?.cancel()
        detailLoadJob?.cancel()
        _selectedSessionDetail.value = null
        val protocol = _testUiState.value.selectedProtocol
        _testUiState.value = GuidedTestUiState(
            selectedProtocol = protocol,
            testRemainingSeconds = protocol.targetDurationSeconds,
            totalTestDurationSeconds = protocol.targetDurationSeconds,
            mlRuntimeState = getCurrentMlState()
        )
        viewModelScope.launch(Dispatchers.IO) {
            if (currentUser.isNotBlank()) {
                withTimeoutOrNull(1800L) {
                    cloudRepository.flushPendingOperations(repository, pendingSyncPrefs)
                }
            }
            repository.clearAll()
            clearExportsCache()
            pendingSyncPrefs.clearLastOwnerUserId()
            withContext(Dispatchers.Main) {
                onSignOutComplete()
            }
        }
    }

    private fun clearExportsCache() {
        val exportsDir = File(app.cacheDir, "exports")
        if (exportsDir.exists()) {
            exportsDir.deleteRecursively()
        }
    }

    fun syncWithCloudForUser(userId: String) {
        if (userId.isBlank()) return
        _activeUserId.value = userId
        if (syncedUserId == userId) return
        syncedUserId = userId
        viewModelScope.launch(Dispatchers.IO) {
            cloudRepository.reconcileCloudSessions(
                userId = userId,
                repository = repository,
                pendingPrefs = pendingSyncPrefs
            )
        }
    }

    /**
     * Power-aware sensor policy:
     * - Stops hardware IMU + UI waveform polling when backgrounded (unless an active trial is recording)
     *   or when the user is on History / Diagnostics / post-trial screens that do not display live IMU streams.
     * - Pauses UI polling when backgrounded even during an active pocket trial to avoid wasted redraws.
     */
    fun updateSensorPolicy(isForeground: Boolean, currentRoute: String?) {
        isAppForeground = isForeground
        activeRoute = currentRoute
        applySensorPowerPolicy()
    }

    private fun applySensorPowerPolicy() {
        val decision = SensorPowerPolicy.evaluate(
            isForeground = isAppForeground,
            currentRoute = activeRoute,
            phase = _testUiState.value.phase
        )

        sensorPolicyJob?.cancel()
        sensorPolicyJob = viewModelScope.launch(sensorControlDispatcher) {
            if (decision.shouldSampleSensors) {
                sensorManager.startListening()
            } else {
                sensorManager.stopListening()
            }
        }

        if (decision.shouldPollWaveformUi) {
            if (waveformPollingJob?.isActive != true) {
                startWaveformPolling()
            }
        } else {
            waveformPollingJob?.cancel()
            waveformPollingJob = null
        }
    }

    private fun getCurrentMlState(): MlRuntimeState {
        return when (onnxRunner.state) {
            is ModelLifecycleState.Ready -> MlRuntimeState.LOADED
            is ModelLifecycleState.InitializationError,
            is ModelLifecycleState.SchemaMismatch -> MlRuntimeState.ERROR
            is ModelLifecycleState.ModelFileNotFound,
            is ModelLifecycleState.Uninitialized -> MlRuntimeState.NOT_LOADED
        }
    }

    private fun startWaveformPolling() {
        waveformPollingJob?.cancel()
        waveformPollingJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                val updated = sensorManager.getRecentSamplesSnapshotIfUpdated(lastSnapshotVersion)
                if (updated != null) {
                    lastSnapshotVersion = updated.first
                    _liveWaveformSamples.value = updated.second
                }
                val intervalMs = if (_testUiState.value.phase == TestPhase.ACTIVE_RECORDING) 33L else 65L
                delay(intervalMs)
            }
        }
    }

    fun selectProtocol(protocol: TestType) {
        val currentPhase = _testUiState.value.phase
        if (currentPhase == TestPhase.PREPARATION ||
            currentPhase == TestPhase.RESULT_SUMMARY ||
            currentPhase == TestPhase.INCONCLUSIVE_TRIAL
        ) {
            _testUiState.value = GuidedTestUiState(
                phase = TestPhase.PREPARATION,
                selectedProtocol = protocol,
                testRemainingSeconds = protocol.targetDurationSeconds,
                totalTestDurationSeconds = protocol.targetDurationSeconds,
                mlRuntimeState = getCurrentMlState()
            )
            applySensorPowerPolicy()
        }
    }

    fun startGuidedTest() {
        val protocol = _testUiState.value.selectedProtocol
        activeTestJob?.cancel()

        if (sensorManager.accelerometer == null) {
            _testUiState.value = _testUiState.value.copy(
                phase = TestPhase.INCONCLUSIVE_TRIAL,
                inconclusiveReason = "No hardware accelerometer detected on this device."
            )
            return
        }

        activeTestJob = viewModelScope.launch(Dispatchers.Main) {
            val started = withContext(sensorControlDispatcher) {
                sensorManager.sensorStatus.value.isSampling || sensorManager.startListening()
            }
            if (!started) {
                _testUiState.value = _testUiState.value.copy(
                    phase = TestPhase.INCONCLUSIVE_TRIAL,
                    inconclusiveReason = "Unable to register accelerometer sensor listener."
                )
                return@launch
            }
            // Step 1: Countdown
            _testUiState.value = _testUiState.value.copy(
                phase = TestPhase.COUNTDOWN,
                countdownRemainingSeconds = 3,
                samplesCollectedCount = 0,
                recordedSamples = emptyList(),
                streamQuality = null,
                dspResult = null,
                inconclusiveReason = "",
                mlRuntimeState = getCurrentMlState(),
                onnxInferenceResult = null,
                userNotes = "",
                isSavingSession = false
            )

            for (sec in 3 downTo 1) {
                _testUiState.value = _testUiState.value.copy(countdownRemainingSeconds = sec)
                delay(1000)
            }

            // Step 2: Active Recording
            val duration = protocol.targetDurationSeconds
            sensorManager.startSessionRecording()
            _testUiState.value = _testUiState.value.copy(
                phase = TestPhase.ACTIVE_RECORDING,
                testRemainingSeconds = duration,
                totalTestDurationSeconds = duration,
                samplesCollectedCount = 0
            )
            applySensorPowerPolicy()

            for (sec in duration downTo 1) {
                for (tick in 0 until 4) {
                    _testUiState.value = _testUiState.value.copy(
                        testRemainingSeconds = sec,
                        samplesCollectedCount = sensorManager.getCurrentSessionSampleCount()
                    )
                    delay(250)
                }
            }

            // Step 3: Conclude Recording & transition explicitly to ANALYZING state
            val collectedSamples = sensorManager.stopSessionRecording()
            _testUiState.value = _testUiState.value.copy(
                phase = TestPhase.ANALYZING,
                testRemainingSeconds = 0,
                samplesCollectedCount = collectedSamples.size,
                mlRuntimeState = MlRuntimeState.PROCESSING
            )
            applySensorPowerPolicy()

            withContext(Dispatchers.Default) {
                val quality = sensorManager.evaluateQuality(collectedSamples)

                if (!quality.isAcceptableForAnalysis) {
                    val reason = quality.rejectionReason
                        ?: "Stream quality did not meet evaluation standards."

                    _testUiState.value = _testUiState.value.copy(
                        phase = TestPhase.INCONCLUSIVE_TRIAL,
                        samplesCollectedCount = collectedSamples.size,
                        recordedSamples = collectedSamples,
                        streamQuality = quality,
                        dspResult = null,
                        mlRuntimeState = getCurrentMlState(),
                        inconclusiveReason = reason
                    )
                    withContext(Dispatchers.Main) { applySensorPowerPolicy() }
                } else {
                    // Execute pure Kotlin DSP processing pipeline off Main thread
                    val dspResult = TremorDspPipeline.processSession(collectedSamples)

                    // Ensure ONNX runtime finished background init before running window inference
                    onnxRunner.ensureInitialized()
                    // Execute ONNX inference on each 5-second window off the UI thread and aggregate probabilities
                    val (mlState, onnxResult) = when (val modelState = onnxRunner.state) {
                        is ModelLifecycleState.Ready -> {
                            if (dspResult.windows.isEmpty()) {
                                Pair(
                                    MlRuntimeState.ERROR,
                                    InferenceResult.ExecutionError("No valid 5-second analysis windows available for inference")
                                )
                            } else {
                                val result = onnxRunner.runSessionWindowInference(dspResult.windows)
                                val runtimeState = when (result) {
                                    is InferenceResult.Success -> MlRuntimeState.COMPLETED
                                    is InferenceResult.ExecutionError -> MlRuntimeState.ERROR
                                    is InferenceResult.ModelNotLoaded -> MlRuntimeState.NOT_LOADED
                                }
                                Pair(runtimeState, result)
                            }
                        }
                        is ModelLifecycleState.InitializationError -> {
                            Pair(
                                MlRuntimeState.ERROR,
                                InferenceResult.ExecutionError("Model init error: ${modelState.message}")
                            )
                        }
                        is ModelLifecycleState.SchemaMismatch -> {
                            Pair(
                                MlRuntimeState.ERROR,
                                InferenceResult.ExecutionError("Schema mismatch: ${modelState.reason}")
                            )
                        }
                        is ModelLifecycleState.ModelFileNotFound -> {
                            Pair(MlRuntimeState.NOT_LOADED, InferenceResult.ModelNotLoaded)
                        }
                        is ModelLifecycleState.Uninitialized -> {
                            Pair(MlRuntimeState.NOT_LOADED, InferenceResult.ModelNotLoaded)
                        }
                    }

                    _testUiState.value = _testUiState.value.copy(
                        phase = TestPhase.RESULT_SUMMARY,
                        samplesCollectedCount = collectedSamples.size,
                        recordedSamples = collectedSamples,
                        streamQuality = quality,
                        dspResult = dspResult,
                        mlRuntimeState = mlState,
                        onnxInferenceResult = onnxResult,
                        inconclusiveReason = ""
                    )
                    withContext(Dispatchers.Main) { applySensorPowerPolicy() }
                }
            }
        }
    }

    fun cancelTest() {
        activeTestJob?.cancel()
        sensorManager.stopSessionRecording()
        val protocol = _testUiState.value.selectedProtocol
        _testUiState.value = GuidedTestUiState(
            phase = TestPhase.PREPARATION,
            selectedProtocol = protocol,
            testRemainingSeconds = protocol.targetDurationSeconds,
            totalTestDurationSeconds = protocol.targetDurationSeconds,
            mlRuntimeState = getCurrentMlState()
        )
        applySensorPowerPolicy()
    }

    fun updateNotes(notes: String) {
        _testUiState.value = _testUiState.value.copy(userNotes = notes)
    }

    fun saveCurrentTestSession() {
        val currentState = _testUiState.value
        if (currentState.isSavingSession) return

        val protocol = currentState.selectedProtocol
        val quality = currentState.streamQuality ?: return
        val dsp = currentState.dspResult

        if (!quality.isAcceptableForAnalysis) return

        _testUiState.value = currentState.copy(isSavingSession = true)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val onnx = currentState.onnxInferenceResult as? InferenceResult.Success
                val status = when {
                    onnx != null -> "PROCESSED_ONNX"
                    dsp != null && dsp.validation.isValid -> "DSP_BASELINE_RULE"
                    else -> "CAPTURED_RAW"
                }

                val entity = TestSessionEntity(
                    testType = protocol,
                    durationSeconds = protocol.targetDurationSeconds,
                    sampleCount = currentState.samplesCollectedCount,
                    effectiveSamplingRateHz = quality.effectiveFrequencyHz,
                    hasGyroscopeData = quality.gyroPairedCount > 0,
                    dominantFrequencyHz = dsp?.dominantFrequencyHz,
                    tremorBandPower = dsp?.tremorBandPower,
                    tremorIndex = dsp?.tremorIndex,
                    classification = dsp?.baselineRuleClassification,
                    severityBand = dsp?.severityBand ?: TremorSeverityBand.UNKNOWN,
                    processingStatus = status,
                    notes = currentState.userNotes.trim(),
                    tremorBandPowerRatio = dsp?.tremorBandPowerRatio,
                    rmsAcceleration = dsp?.rmsAcceleration,
                    jerk = dsp?.jerk,
                    spectralEntropy = dsp?.spectralEntropy,
                    mlPredictedLabel = onnx?.predictedLabel,
                    mlElevatedProbability = onnx?.probabilities?.getOrNull(1),
                    mlWindowCount = onnx?.windowCount,
                    mlElevatedWindowCount = onnx?.elevatedWindowsCount,
                    mlLatencyMs = onnx?.executionTimeMs,
                    spikeCount = dsp?.spikeReport?.detectedSpikes?.size,
                    tremorBurdenPercent = dsp?.spikeReport?.tremorBurdenPercent,
                    remoteId = UUID.randomUUID().toString(),
                    ownerUserId = _activeUserId.value
                )

                // Persist session metadata AND raw IMU timestamped frames in SQLite
                repository.saveSessionWithRawData(entity, currentState.recordedSamples)

                // Sync summary + downsampled sensor data to Supabase tremor_records (queued cleanly if offline)
                val cloudSynced = cloudRepository
                    .syncSession(entity, currentState.recordedSamples, pendingSyncPrefs)
                    .isSuccess

                withContext(Dispatchers.Main) {
                    _testUiState.value = GuidedTestUiState(
                        phase = TestPhase.PREPARATION,
                        selectedProtocol = protocol,
                        testRemainingSeconds = protocol.targetDurationSeconds,
                        totalTestDurationSeconds = protocol.targetDurationSeconds,
                        mlRuntimeState = getCurrentMlState()
                    )
                    applySensorPowerPolicy()
                    _statusMessage.value = if (cloudSynced) {
                        "Assessment record saved locally & synced to cloud."
                    } else {
                        "Assessment record saved to local database."
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _testUiState.value = _testUiState.value.copy(isSavingSession = false)
                    _statusMessage.value = "Failed to save record: ${e.localizedMessage ?: "database error"}"
                }
            }
        }
    }

    fun deleteSession(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = repository.getSessionById(id)
            repository.deleteSession(id)
            if (_selectedSessionDetail.value?.session?.id == id) {
                _selectedSessionDetail.value = null
            }
            _statusMessage.value = "Session record deleted."
            if (existing != null) {
                cloudRepository.deleteSessionFromCloud(
                    session = existing,
                    pendingPrefs = pendingSyncPrefs,
                    repository = repository
                )
            }
        }
    }

    fun clearAllSessions() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearAll()
            _selectedSessionDetail.value = null
            val exportsDir = File(getApplication<Application>().cacheDir, "exports")
            if (exportsDir.exists()) {
                exportsDir.deleteRecursively()
            }
            _statusMessage.value = "All saved sessions cleared."
            cloudRepository.clearAllRecords(pendingSyncPrefs)
        }
    }

    fun openSessionDetail(session: TestSessionEntity) {
        detailLoadJob?.cancel()
        _selectedSessionDetail.value = SessionDetailState(session = session, isLoading = true)
        detailLoadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val records = repository.getRawRecordsForSession(session.id)
                val samples = SessionCsvExporter.toSynchronizedSamples(records)
                val replayed = if (samples.size >= 2) {
                    TremorDspPipeline.processSession(samples)
                } else {
                    null
                }
                _selectedSessionDetail.value = SessionDetailState(
                    session = session,
                    isLoading = false,
                    rawRecords = records,
                    replaySamples = samples,
                    replayedDsp = replayed
                )
            } catch (e: Exception) {
                _selectedSessionDetail.value = SessionDetailState(
                    session = session,
                    isLoading = false,
                    errorMessage = e.localizedMessage ?: "Failed to load raw IMU frames"
                )
            }
        }
    }

    fun closeSessionDetail() {
        detailLoadJob?.cancel()
        _selectedSessionDetail.value = null
    }

    suspend fun createExportShareIntent(detail: SessionDetailState): Intent? = withContext(Dispatchers.IO) {
        if (detail.rawRecords.isEmpty()) {
            _statusMessage.value = "No raw IMU frames available to export for this session."
            return@withContext null
        }
        return@withContext try {
            val app = getApplication<Application>()
            val exportsDir = File(app.cacheDir, "exports").apply { mkdirs() }
            val file = File(exportsDir, "tremor_session_${detail.session.id}.csv")
            // Prune stale cached CSV exports so internal storage never accumulates
            exportsDir.listFiles()?.forEach { existing ->
                if (existing.name != file.name) {
                    existing.delete()
                }
            }
            file.writeText(SessionCsvExporter.buildCsv(detail.session, detail.rawRecords))
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "TremorTracker Session #${detail.session.id} Raw IMU CSV")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (e: Exception) {
            _statusMessage.value = "Export failed: ${e.localizedMessage ?: "I/O error"}"
            null
        }
    }

    override fun onCleared() {
        super.onCleared()
        waveformPollingJob?.cancel()
        sensorPolicyJob?.cancel()
        sensorManager.release()
        sensorControlDispatcher.close()
        onnxRunner.close()
    }
}
