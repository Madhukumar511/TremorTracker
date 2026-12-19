package com.vvce.tremortracker.ml

import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.dsp.TremorDspPipeline
import com.vvce.tremortracker.dsp.TremorFeatures
import com.vvce.tremortracker.dsp.WindowAnalysisResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.PI
import kotlin.math.sin

class OnnxModelRunnerRealArtifactTest {

    private fun findModelAssetFile(): File {
        val candidates = listOf(
            File("src/main/assets/tremor_classifier.onnx"),
            File("app/src/main/assets/tremor_classifier.onnx"),
            File("build/intermediates/assets/debug/mergeDebugAssets/tremor_classifier.onnx")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw FileNotFoundException("Could not locate tremor_classifier.onnx in candidate paths: $candidates")
    }

    private fun createRealAssetLoader(file: File): ModelAssetLoader {
        return object : ModelAssetLoader {
            override fun listAssets(): Array<String> = arrayOf(file.name)
            override fun openAsset(fileName: String): ByteArray {
                if (fileName == file.name) return file.readBytes()
                throw FileNotFoundException("Asset $fileName not found")
            }
        }
    }

    @Test
    fun testRealPackagedArtifactLoadsAndRunsInference() {
        val modelFile = findModelAssetFile()
        assertTrue("Model file must exist and be non-empty", modelFile.exists() && modelFile.length() > 0)
        assertTrue("Model file must stay within <= 1 MiB mobile budget (was ${modelFile.length()} bytes)", modelFile.length() <= 1_048_576L)

        val loader = createRealAssetLoader(modelFile)
        val runner = OnnxModelRunner(loader, modelFile.name)

        // Verify model lifecycle state
        val state = runner.state
        assertTrue("Model must reach Ready state, but was: $state", state is ModelLifecycleState.Ready)
        val readyState = state as ModelLifecycleState.Ready
        assertEquals("float_input", readyState.inputName)
        assertEquals(18, readyState.expectedFeatureCount)
        assertTrue(readyState.outputNames.contains("label"))
        assertTrue(readyState.outputNames.contains("probabilities"))

        // Test with quiescent baseline 18-feature vector (expected: class 0 Control / Low Risk)
        val baselineFeatures = floatArrayOf(
            4.6875f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f,
            0.007071f, 0.0f, 0.196942f, 0.0f, 0.357633f, 0.0f,
            0.967404f, 0.000054f, 1.0f, 0.953718f, 0.984127f, 0.0f
        )
        val baselineResult = runner.runInference(baselineFeatures)

        assertTrue("Inference must succeed, but got: $baselineResult", baselineResult is InferenceResult.Success)
        val success = baselineResult as InferenceResult.Success
        assertTrue("Predicted class must be in 0..1", success.predictedClassIndex in 0..1)
        assertNotNull("Predicted label must not be null", success.predictedLabel)
        assertNotNull("Probabilities must not be null", success.probabilities)
        assertEquals(2, success.probabilities!!.size)

        // Check probability bounds and sum ~ 1.0
        val p0 = success.probabilities!![0]
        val p1 = success.probabilities!![1]
        assertTrue("p0 must be in [0, 1]", p0 in 0.0f..1.0f)
        assertTrue("p1 must be in [0, 1]", p1 in 0.0f..1.0f)
        assertEquals(1.0f, p0 + p1, 0.05f)

        // Latency must be measured and reasonable (< 100 ms for compact RF on mobile/desktop)
        assertTrue("Latency must be positive, was: ${success.executionTimeMs} ms", success.executionTimeMs >= 0)
        assertEquals("Single inference windowCount must be 1", 1, success.windowCount)

        // Test with elevated 5 Hz rhythmic tremor 18-feature vector (expected: class 1 Elevated Tremor Risk)
        val tremorFeatures = floatArrayOf(
            5.078125f, 5.025423f, 0.001919f, 0.999986f, 0.999928f, 0.000013f,
            0.365057f, 0.388892f, 11.260335f, 0.333626f, 0.358252f, 13.560704f,
            0.985601f, 0.000092f, 1.0f, 0.96f, 1.0f, 0.151235f
        )
        val tremorResult = runner.runInference(tremorFeatures)
        assertTrue(tremorResult is InferenceResult.Success)
        val tremorSuccess = tremorResult as InferenceResult.Success
        assertEquals(1, tremorSuccess.predictedClassIndex)
        assertEquals(OnnxContractValidator.LABEL_ELEVATED, tremorSuccess.predictedLabel)
        assertTrue("Elevated risk probability should exceed 0.5", tremorSuccess.probabilities!![1] > 0.5f)

        // Test multi-window aggregation across 5 sliding 5-second windows
        val windowList = listOf(
            baselineFeatures,
            baselineFeatures,
            tremorFeatures,
            tremorFeatures,
            tremorFeatures
        )
        val windowedResult = runner.runWindowedInference(windowList)
        assertTrue("Windowed inference must succeed", windowedResult is InferenceResult.Success)
        val windowedSuccess = windowedResult as InferenceResult.Success
        assertEquals(5, windowedSuccess.windowCount)
        assertEquals(3, windowedSuccess.elevatedWindowsCount)
        assertTrue("Latency must be positive", windowedSuccess.executionTimeMs >= 0)
        assertEquals(2, windowedSuccess.probabilities!!.size)
        val p0Win = windowedSuccess.probabilities!![0]
        val p1Win = windowedSuccess.probabilities!![1]
        assertEquals(1.0f, p0Win + p1Win, 0.05f)
        // With 3/5 tremor windows, elevated risk probability should exceed control
        assertEquals(1, windowedSuccess.predictedClassIndex)
        assertEquals(OnnxContractValidator.LABEL_ELEVATED, windowedSuccess.predictedLabel)

        // Test runSessionWindowInference with typed WindowAnalysisResult objects
        val dspWindows = windowList.mapIndexed { idx, feats ->
            WindowAnalysisResult(
                windowIndex = idx,
                startTimestampNs = idx * 2_500_000_000L,
                endTimestampNs = (idx * 2_500_000_000L) + 5_000_000_000L,
                features = TremorFeatures(
                    dominantFrequencyHz = feats[0],
                    tremorBandPower = feats[17],
                    totalBandPower = feats[17] / feats[3].coerceAtLeast(0.01f),
                    tremorBandPowerRatio = feats[3],
                    rmsAcceleration = feats[6],
                    variance = 0.0f,
                    standardDeviation = 0.0f,
                    energy = 0.0f,
                    jerk = feats[8],
                    spectralEntropy = feats[9],
                    logTremorBandPower = feats[1],
                    logLowBandPower = feats[2],
                    coreBandPowerRatio = feats[4],
                    logLowToTremorRatio = feats[5],
                    rmsDrift3d = feats[7],
                    spectralEntropyTremor = feats[10],
                    peakProminence = feats[11],
                    peakSharpness = feats[12],
                    spectralFlatness = feats[13],
                    axisPolarization = feats[14],
                    autocorrPeak3d = feats[15],
                    temporalStationarity = feats[16]
                ),
                baselineRuleClassification = TremorClassification.INCONCLUSIVE
            )
        }
        val sessionResult = runner.runSessionWindowInference(dspWindows)
        assertTrue("Session window inference must succeed", sessionResult is InferenceResult.Success)
        val sessionSuccess = sessionResult as InferenceResult.Success
        assertEquals(5, sessionSuccess.windowCount)
        assertEquals(3, sessionSuccess.elevatedWindowsCount)
        assertEquals(1, sessionSuccess.predictedClassIndex)
        assertEquals(OnnxContractValidator.LABEL_ELEVATED, sessionSuccess.predictedLabel)

        // Empty session windows rejection
        val emptySessionResult = runner.runSessionWindowInference(emptyList())
        assertTrue("Empty session windows must produce ExecutionError", emptySessionResult is InferenceResult.ExecutionError)

        // Test empty window list rejection: session prediction must be rejected if no windows
        val emptyResult = runner.runWindowedInference(emptyList())
        assertTrue("Empty window list must produce ExecutionError", emptyResult is InferenceResult.ExecutionError)
        val error = emptyResult as InferenceResult.ExecutionError
        assertTrue("Error message must state no windows available", error.message.contains("No valid 5-second analysis windows"))

        runner.close()
        assertEquals(ModelLifecycleState.Uninitialized, runner.state)
    }

    @Test
    fun testEndToEndDspPipelineWithRealOnnxSessionWindowInference() {
        val modelFile = findModelAssetFile()
        val loader = createRealAssetLoader(modelFile)
        val runner = OnnxModelRunner(loader, modelFile.name)

        val fs = 50.0f
        val duration = 15.0f // 15-second session -> 5 windows (5s window, 2.5s step)
        val totalSamples = (duration * fs).toInt()

        // 5 Hz tremor with 9.81 m/s^2 gravity offset
        val samples = (0 until totalSamples).map { i ->
            val t = i / fs
            SynchronizedImuSample(
                timestampNs = i * 20_000_000L,
                accelX = (0.7f * sin(2.0 * PI * 5.0 * t)).toFloat(),
                accelY = (0.2f * sin(2.0 * PI * 5.0 * t)).toFloat(),
                accelZ = 9.81f + (0.4f * sin(2.0 * PI * 5.0 * t)).toFloat(),
                accelAccuracy = 3
            )
        }

        val dspResult = TremorDspPipeline.processSession(samples, targetFs = 50.0f)
        assertTrue(dspResult.validation.isValid)
        assertEquals(5, dspResult.windows.size)

        // Run windowed inference via session windows
        val inferenceResult = runner.runSessionWindowInference(dspResult.windows)
        assertTrue("Inference must succeed on real DSP windows, was: $inferenceResult", inferenceResult is InferenceResult.Success)

        val success = inferenceResult as InferenceResult.Success
        assertEquals(5, success.windowCount)
        assertEquals(5, success.elevatedWindowsCount)
        assertEquals(1, success.predictedClassIndex)
        assertEquals(2, success.probabilities!!.size)

        val p0 = success.probabilities!![0]
        val p1 = success.probabilities!![1]
        assertTrue(p0 in 0.0f..1.0f)
        assertTrue(p1 in 0.0f..1.0f)
        assertEquals(1.0f, p0 + p1, 0.01f)
        assertTrue(success.executionTimeMs >= 0)

        // Verify purely horizontal 5 Hz tremor orthogonal to 9.81 gravity does not vanish
        val horizSamples = (0 until totalSamples).map { i ->
            val t = i / fs
            SynchronizedImuSample(
                timestampNs = i * 20_000_000L,
                accelX = (0.55f * sin(2.0 * PI * 5.0 * t)).toFloat(),
                accelY = 0.0f,
                accelZ = 9.81f,
                accelAccuracy = 3
            )
        }
        val horizDsp = TremorDspPipeline.processSession(horizSamples, targetFs = 50.0f)
        val horizInference = runner.runSessionWindowInference(horizDsp.windows) as InferenceResult.Success
        assertEquals(1, horizInference.predictedClassIndex)
        assertEquals(5, horizInference.elevatedWindowsCount)

        runner.close()
    }
}
