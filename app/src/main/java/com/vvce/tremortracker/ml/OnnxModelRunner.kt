package com.vvce.tremortracker.ml

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.vvce.tremortracker.dsp.WindowAnalysisResult
import java.nio.FloatBuffer

/**
 * Abstraction for loading model binary assets from disk, assets, or test fixtures.
 */
interface ModelAssetLoader {
    fun listAssets(): Array<String>
    fun openAsset(fileName: String): ByteArray
}

class AndroidAssetLoader(private val context: Context) : ModelAssetLoader {
    override fun listAssets(): Array<String> {
        return context.assets.list("") ?: emptyArray()
    }

    override fun openAsset(fileName: String): ByteArray {
        return context.assets.open(fileName).use { it.readBytes() }
    }
}

sealed interface ModelLifecycleState {
    data object Uninitialized : ModelLifecycleState
    data class Ready(
        val inputName: String,
        val expectedFeatureCount: Int,
        val outputNames: Set<String>,
        val classCount: Int = OnnxContractValidator.EXPECTED_CLASS_COUNT,
        val modelDescription: String = "ONNX 2-Class Tremor vs. Voluntary Screening Model"
    ) : ModelLifecycleState
    data object ModelFileNotFound : ModelLifecycleState
    data class SchemaMismatch(val reason: String) : ModelLifecycleState
    data class InitializationError(val message: String) : ModelLifecycleState
}

sealed interface InferenceResult {
    data class Success(
        val predictedClassIndex: Int,
        val predictedLabel: String,
        val probabilities: FloatArray?,
        val executionTimeMs: Long,
        val windowCount: Int = 1,
        val elevatedWindowsCount: Int = 0
    ) : InferenceResult {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as Success
            return predictedClassIndex == other.predictedClassIndex &&
                    predictedLabel == other.predictedLabel &&
                    (probabilities?.contentEquals(other.probabilities ?: FloatArray(0)) ?: (other.probabilities == null)) &&
                    executionTimeMs == other.executionTimeMs &&
                    windowCount == other.windowCount &&
                    elevatedWindowsCount == other.elevatedWindowsCount
        }

        override fun hashCode(): Int {
            var result = predictedClassIndex
            result = 31 * result + predictedLabel.hashCode()
            result = 31 * result + (probabilities?.contentHashCode() ?: 0)
            result = 31 * result + executionTimeMs.hashCode()
            result = 31 * result + windowCount
            result = 31 * result + elevatedWindowsCount
            return result
        }
    }

    data class ExecutionError(val message: String) : InferenceResult
    data object ModelNotLoaded : InferenceResult
}

/**
 * Thin Android ONNX Runtime Mobile adapter.
 * Interoperates with models trained and exported on the real PhysioNet PADS dataset:
 * - Dynamically inspects inputInfo/outputInfo rather than hardcoding blind guesses.
 * - Validates input node name, rank, batch, and feature dimension against agreed contract.
 * - Validates both output nodes ('label' AND 'probabilities') and their metadata shapes.
 * - Maps outputs explicitly by name ('label' and 'probabilities') and validates output values.
 * - Flags SchemaMismatch explicitly and immediately cleans up native OrtSession/OrtEnvironment.
 * - Surfaces explicit execution and schema validation errors (no silent null swallowing).
 * - Properly manages and cleans up native ONNX Runtime resources and SessionOptions.
 */
class OnnxModelRunner(
    private val assetLoader: ModelAssetLoader,
    private val modelAssetFileName: String = "tremor_classifier.onnx",
    autoInitialize: Boolean = true
) : AutoCloseable {

    constructor(
        context: Context,
        modelAssetFileName: String = "tremor_classifier.onnx",
        autoInitialize: Boolean = true
    ) : this(AndroidAssetLoader(context), modelAssetFileName, autoInitialize)

    @Volatile
    var state: ModelLifecycleState = ModelLifecycleState.Uninitialized
        private set

    private var ortEnvironment: OrtEnvironment? = null
    private var ortSession: OrtSession? = null

    init {
        if (autoInitialize) {
            initializeSession()
        }
    }

    @Synchronized
    fun ensureInitialized(): ModelLifecycleState {
        if (state is ModelLifecycleState.Uninitialized && ortSession == null) {
            initializeSession()
        }
        return state
    }

    private fun initializeSession() {
        var options: OrtSession.SessionOptions? = null
        try {
            val assetList = assetLoader.listAssets()
            if (!assetList.contains(modelAssetFileName)) {
                state = ModelLifecycleState.ModelFileNotFound
                return
            }

            val env = OrtEnvironment.getEnvironment()
            ortEnvironment = env

            options = OrtSession.SessionOptions()
            val modelBytes = assetLoader.openAsset(modelAssetFileName)
            val session = env.createSession(modelBytes, options)
            ortSession = session

            // Inspect input schema dynamically
            val inputName = session.inputNames.firstOrNull() ?: run {
                cleanUp()
                state = ModelLifecycleState.SchemaMismatch("ONNX model contains no input nodes")
                return
            }

            val inputNodeInfo = session.inputInfo[inputName]
            val tensorInfo = inputNodeInfo?.info as? TensorInfo
            if (tensorInfo == null) {
                cleanUp()
                state = ModelLifecycleState.SchemaMismatch("ONNX input node '$inputName' is not a TensorInfo")
                return
            }

            val shapeValidation = OnnxContractValidator.validateInputNode(inputName, tensorInfo.shape)
            if (shapeValidation is OnnxContractValidator.ValidationResult.Invalid) {
                cleanUp()
                state = ModelLifecycleState.SchemaMismatch(shapeValidation.reason)
                return
            }

            // Validate that BOTH required output nodes ('label' AND 'probabilities') are present
            val outputNamesValidation = OnnxContractValidator.validateOutputNames(session.outputNames)
            if (outputNamesValidation is OnnxContractValidator.ValidationResult.Invalid) {
                cleanUp()
                state = ModelLifecycleState.SchemaMismatch(outputNamesValidation.reason)
                return
            }

            // Validate metadata shapes for both output nodes
            val labelNodeInfo = session.outputInfo[OnnxContractValidator.EXPECTED_OUTPUT_LABEL]
            val labelTensorInfo = labelNodeInfo?.info as? TensorInfo
            val labelShape = labelTensorInfo?.shape

            val probNodeInfo = session.outputInfo[OnnxContractValidator.EXPECTED_OUTPUT_PROBABILITIES]
            val probTensorInfo = probNodeInfo?.info as? TensorInfo
            val probShape = probTensorInfo?.shape

            val outputShapeValidation = OnnxContractValidator.validateOutputShapes(labelShape, probShape)
            if (outputShapeValidation is OnnxContractValidator.ValidationResult.Invalid) {
                cleanUp()
                state = ModelLifecycleState.SchemaMismatch(outputShapeValidation.reason)
                return
            }

            state = ModelLifecycleState.Ready(
                inputName = inputName,
                expectedFeatureCount = OnnxContractValidator.EXPECTED_FEATURE_COUNT,
                outputNames = session.outputNames,
                classCount = OnnxContractValidator.EXPECTED_CLASS_COUNT,
                modelDescription = "ONNX 2-Class Tremor vs. Voluntary Screening Model"
            )
        } catch (e: Throwable) {
            cleanUp()
            state = ModelLifecycleState.InitializationError(e.localizedMessage ?: "Failed to initialize ONNX runtime")
        } finally {
            try {
                options?.close()
            } catch (_: Exception) {}
        }
    }

    /**
     * Executes single inference on one 5-second feature vector.
     * Returns Pair(classIndex, probabilities).
     */
    private fun runSingleInference(
        session: OrtSession,
        env: OrtEnvironment,
        inputName: String,
        features: FloatArray
    ): Pair<Int, FloatArray> {
        val shape = longArrayOf(1, features.size.toLong())
        val buffer = FloatBuffer.wrap(features)
        val inputTensor = OnnxTensor.createTensor(env, buffer, shape)

        return inputTensor.use { tensor ->
            val inputs = mapOf(inputName to tensor)

            session.run(inputs).use { results ->
                var extractedClassIndex: Int? = null
                var extractedProbabilities: FloatArray? = null

                val outputsByName = results.associate { it.key to it.value.value }

                // Explicitly map by output node name 'label'
                val labelValue = outputsByName[OnnxContractValidator.EXPECTED_OUTPUT_LABEL]
                when (labelValue) {
                    is LongArray -> if (labelValue.isNotEmpty()) extractedClassIndex = labelValue[0].toInt()
                    is IntArray -> if (labelValue.isNotEmpty()) extractedClassIndex = labelValue[0]
                    is Long -> extractedClassIndex = labelValue.toInt()
                    is Int -> extractedClassIndex = labelValue
                    is Number -> extractedClassIndex = labelValue.toInt()
                    is Array<*> -> {
                        val first = labelValue.firstOrNull()
                        when (first) {
                            is Long -> extractedClassIndex = first.toInt()
                            is Int -> extractedClassIndex = first
                            is LongArray -> if (first.isNotEmpty()) extractedClassIndex = first[0].toInt()
                            is IntArray -> if (first.isNotEmpty()) extractedClassIndex = first[0]
                            is Number -> extractedClassIndex = first.toInt()
                        }
                    }
                }

                // Explicitly map by output node name 'probabilities'
                val probValue = outputsByName[OnnxContractValidator.EXPECTED_OUTPUT_PROBABILITIES]
                when (probValue) {
                    is Array<*> -> {
                        when (val first = probValue.firstOrNull()) {
                            is FloatArray -> extractedProbabilities = first
                            is DoubleArray -> extractedProbabilities = FloatArray(first.size) { first[it].toFloat() }
                            is Array<*> -> {
                                val probs = FloatArray(first.size)
                                for (i in first.indices) {
                                    probs[i] = (first[i] as? Number)?.toFloat() ?: 0f
                                }
                                extractedProbabilities = probs
                            }
                        }
                    }
                    is FloatArray -> extractedProbabilities = probValue
                    is DoubleArray -> extractedProbabilities = FloatArray(probValue.size) { probValue[it].toFloat() }
                    is List<*> -> {
                        val first = probValue.firstOrNull()
                        if (first is Map<*, *>) {
                            val probs = FloatArray(OnnxContractValidator.EXPECTED_CLASS_COUNT)
                            for (c in 0 until OnnxContractValidator.EXPECTED_CLASS_COUNT) {
                                val p = (first[c.toLong()] ?: first[c]) as? Number
                                probs[c] = p?.toFloat() ?: 0f
                            }
                            extractedProbabilities = probs
                        }
                    }
                }

                val outputValidation = OnnxContractValidator.validateInferenceOutput(
                    extractedClassIndex,
                    extractedProbabilities
                )

                when (outputValidation) {
                    is OnnxContractValidator.ValidationResult.Valid -> {
                        Pair(extractedClassIndex!!, extractedProbabilities!!)
                    }
                    is OnnxContractValidator.ValidationResult.Invalid -> {
                        throw IllegalArgumentException(outputValidation.reason)
                    }
                }
            }
        }
    }

    /**
     * Executes inference on the given feature vector matching the confirmed schema.
     * Maps outputs explicitly by name ('label' and 'probabilities') and validates output values.
     * Returns explicit InferenceResult. Does not fabricate output.
     */
    fun runInference(features: FloatArray): InferenceResult {
        return runWindowedInference(listOf(features))
    }

    /**
     * Executes inference on each valid 5-second DSP window from a session result and
     * aggregates posterior probabilities across all windows using temporal soft-voting.
     * Rejects session-level prediction if the window list is empty.
     */
    fun runSessionWindowInference(windows: List<WindowAnalysisResult>): InferenceResult {
        if (windows.isEmpty()) {
            return InferenceResult.ExecutionError("No valid 5-second analysis windows available for inference")
        }
        val windowFeatures = windows.map { it.features.toOnnxFeatureArray() }
        return runWindowedInference(windowFeatures)
    }

    /**
     * Executes inference on each valid 5-second DSP window and aggregates probabilities
     * across windows with explicit window count and latency.
     * Rejects session-level prediction if window list is empty.
     */
    fun runWindowedInference(windowFeatures: List<FloatArray>): InferenceResult {
        val currentState = state
        if (currentState !is ModelLifecycleState.Ready) {
            return InferenceResult.ModelNotLoaded
        }

        if (windowFeatures.isEmpty()) {
            return InferenceResult.ExecutionError("No valid 5-second analysis windows available for inference")
        }

        val session = ortSession ?: return InferenceResult.ModelNotLoaded
        val env = ortEnvironment ?: return InferenceResult.ModelNotLoaded

        val startTime = System.currentTimeMillis()

        return try {
            val collectedProbabilities = mutableListOf<FloatArray>()
            var elevatedCount = 0

            for ((idx, features) in windowFeatures.withIndex()) {
                val featureValidation = OnnxContractValidator.validateFeatures(features)
                if (featureValidation is OnnxContractValidator.ValidationResult.Invalid) {
                    return InferenceResult.ExecutionError("Window $idx feature validation failed: ${featureValidation.reason}")
                }
                val (classIdx, probs) = runSingleInference(session, env, currentState.inputName, features)
                if (classIdx == OnnxContractValidator.CLASS_ELEVATED_INDEX) {
                    elevatedCount++
                }
                collectedProbabilities.add(probs)
            }

            if (collectedProbabilities.isEmpty()) {
                return InferenceResult.ExecutionError("All window inferences failed to yield probabilities")
            }

            val windowCount = collectedProbabilities.size
            val meanProbabilities = FloatArray(OnnxContractValidator.EXPECTED_CLASS_COUNT)
            for (c in 0 until OnnxContractValidator.EXPECTED_CLASS_COUNT) {
                var sum = 0.0
                for (p in collectedProbabilities) {
                    sum += p[c]
                }
                meanProbabilities[c] = (sum / windowCount).toFloat()
            }

            // Normalize probabilities to strictly sum to 1.0f
            val sumP = meanProbabilities.sum()
            if (sumP > 0f) {
                for (c in meanProbabilities.indices) {
                    meanProbabilities[c] /= sumP
                }
            }

            val finalClassIndex = if (meanProbabilities[OnnxContractValidator.CLASS_ELEVATED_INDEX] >= 0.5f) {
                OnnxContractValidator.CLASS_ELEVATED_INDEX
            } else {
                OnnxContractValidator.CLASS_CONTROL_INDEX
            }

            val finalLabel = OnnxContractValidator.getLabelForClass(finalClassIndex)
            val totalLatency = System.currentTimeMillis() - startTime

            InferenceResult.Success(
                predictedClassIndex = finalClassIndex,
                predictedLabel = finalLabel,
                probabilities = meanProbabilities,
                executionTimeMs = totalLatency,
                windowCount = windowCount,
                elevatedWindowsCount = elevatedCount
            )
        } catch (e: Exception) {
            InferenceResult.ExecutionError("ONNX windowed inference exception: ${e.message}")
        }
    }

    private fun cleanUp() {
        try {
            ortSession?.close()
        } catch (_: Exception) {}
        ortSession = null

        try {
            ortEnvironment?.close()
        } catch (_: Exception) {}
        ortEnvironment = null
    }

    override fun close() {
        cleanUp()
        state = ModelLifecycleState.Uninitialized
    }
}
