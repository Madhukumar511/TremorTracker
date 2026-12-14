package com.vvce.tremortracker.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

class OnnxModelRunnerTest {

    private fun createEmptyAssetLoader(): ModelAssetLoader {
        return object : ModelAssetLoader {
            override fun listAssets(): Array<String> = emptyArray()
            override fun openAsset(fileName: String): ByteArray {
                throw FileNotFoundException("Asset $fileName not found")
            }
        }
    }

    @Test
    fun testModelFileNotFoundWhenAssetMissing() {
        val loader = createEmptyAssetLoader()
        val runner = OnnxModelRunner(loader, "tremor_classifier.onnx")

        assertEquals(ModelLifecycleState.ModelFileNotFound, runner.state)

        val result = runner.runInference(floatArrayOf(5.0f, 0.05f, 0.6f, 0.2f, 1.5f, 0.4f))
        assertEquals(InferenceResult.ModelNotLoaded, result)

        runner.close()
        assertEquals(ModelLifecycleState.Uninitialized, runner.state)
    }

    @Test
    fun testInferenceRejectedWhenModelNotLoaded() {
        val loader = createEmptyAssetLoader()
        val runner = OnnxModelRunner(loader, "nonexistent.onnx")

        val result = runner.runInference(floatArrayOf(5.0f, 0.05f, 0.6f))
        assertEquals(InferenceResult.ModelNotLoaded, result)

        val windowedResult = runner.runWindowedInference(listOf(floatArrayOf(5.0f, 0.05f, 0.6f, 0.2f, 1.5f, 0.4f)))
        assertEquals(InferenceResult.ModelNotLoaded, windowedResult)

        runner.close()
        assertEquals(ModelLifecycleState.Uninitialized, runner.state)
    }
}
