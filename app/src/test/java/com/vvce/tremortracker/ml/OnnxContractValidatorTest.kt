package com.vvce.tremortracker.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnnxContractValidatorTest {

    @Test
    fun testValidInputNodeAccepted() {
        val resFixedBatch = OnnxContractValidator.validateInputNode("float_input", longArrayOf(1, 6))
        assertTrue(resFixedBatch is OnnxContractValidator.ValidationResult.Valid)

        val resDynamicBatch = OnnxContractValidator.validateInputNode("float_input", longArrayOf(-1, 6))
        assertTrue(resDynamicBatch is OnnxContractValidator.ValidationResult.Valid)
    }

    @Test
    fun testInvalidInputNodeNameRejected() {
        val res = OnnxContractValidator.validateInputNode("input_0", longArrayOf(1, 6))
        assertTrue(res is OnnxContractValidator.ValidationResult.Invalid)
        val reason = (res as OnnxContractValidator.ValidationResult.Invalid).reason
        assertTrue(reason.contains("Input node name 'input_0' does not match"))
    }

    @Test
    fun testInvalidInputTensorRankRejected() {
        val res1D = OnnxContractValidator.validateInputNode("float_input", longArrayOf(6))
        assertTrue(res1D is OnnxContractValidator.ValidationResult.Invalid)

        val res3D = OnnxContractValidator.validateInputNode("float_input", longArrayOf(1, 6, 1))
        assertTrue(res3D is OnnxContractValidator.ValidationResult.Invalid)
    }

    @Test
    fun testInvalidBatchDimensionRejected() {
        val res = OnnxContractValidator.validateInputNode("float_input", longArrayOf(2, 6))
        assertTrue(res is OnnxContractValidator.ValidationResult.Invalid)
        val reason = (res as OnnxContractValidator.ValidationResult.Invalid).reason
        assertTrue(reason.contains("Input batch dimension must be 1 or -1"))
    }

    @Test
    fun testMismatchedFeatureCountRejected() {
        val res5 = OnnxContractValidator.validateInputNode("float_input", longArrayOf(1, 5))
        assertTrue(res5 is OnnxContractValidator.ValidationResult.Invalid)

        val res7 = OnnxContractValidator.validateInputNode("float_input", longArrayOf(1, 7))
        assertTrue(res7 is OnnxContractValidator.ValidationResult.Invalid)
    }

    @Test
    fun testValidFeatureVectorAccepted() {
        val validFeatures = floatArrayOf(5.2f, 0.15f, 0.72f, 0.45f, 2.1f, 0.38f)
        val res = OnnxContractValidator.validateFeatures(validFeatures)
        assertTrue(res is OnnxContractValidator.ValidationResult.Valid)
    }

    @Test
    fun testMismatchedFeatureVectorSizeRejected() {
        val shortFeatures = floatArrayOf(5.2f, 0.15f, 0.72f)
        val res = OnnxContractValidator.validateFeatures(shortFeatures)
        assertTrue(res is OnnxContractValidator.ValidationResult.Invalid)
        val reason = (res as OnnxContractValidator.ValidationResult.Invalid).reason
        assertTrue(reason.contains("Input feature length (3) does not match expected schema (6)"))
    }

    @Test
    fun testNonFiniteFeatureValuesRejected() {
        val nanFeatures = floatArrayOf(5.2f, Float.NaN, 0.72f, 0.45f, 2.1f, 0.38f)
        val resNan = OnnxContractValidator.validateFeatures(nanFeatures)
        assertTrue(resNan is OnnxContractValidator.ValidationResult.Invalid)

        val infFeatures = floatArrayOf(5.2f, 0.15f, Float.POSITIVE_INFINITY, 0.45f, 2.1f, 0.38f)
        val resInf = OnnxContractValidator.validateFeatures(infFeatures)
        assertTrue(resInf is OnnxContractValidator.ValidationResult.Invalid)
    }

    @Test
    fun testOutOfRangeFeatureValuesRejected() {
        val validFeatures = floatArrayOf(5.2f, 0.15f, 0.72f, 0.45f, 2.1f, 0.38f)
        val invalidValues = floatArrayOf(12.1f, -0.01f, 1.01f, -0.01f, -0.01f, -0.01f)

        for (index in validFeatures.indices) {
            val features = validFeatures.copyOf()
            features[index] = invalidValues[index]
            assertTrue(
                "Feature at index $index should be rejected",
                OnnxContractValidator.validateFeatures(features) is OnnxContractValidator.ValidationResult.Invalid
            )
        }
    }

    @Test
    fun testBothOutputNodesRequired() {
        // Both 'label' and 'probabilities' present -> Valid
        val resBoth = OnnxContractValidator.validateOutputNames(setOf("label", "probabilities"))
        assertTrue(resBoth is OnnxContractValidator.ValidationResult.Valid)

        // Only 'label' present -> Invalid (missing probabilities)
        val resLabelOnly = OnnxContractValidator.validateOutputNames(setOf("label"))
        assertTrue(resLabelOnly is OnnxContractValidator.ValidationResult.Invalid)
        val reasonLabelOnly = (resLabelOnly as OnnxContractValidator.ValidationResult.Invalid).reason
        assertTrue(reasonLabelOnly.contains("probabilities"))

        // Only 'probabilities' present -> Invalid (missing label)
        val resProbOnly = OnnxContractValidator.validateOutputNames(setOf("probabilities"))
        assertTrue(resProbOnly is OnnxContractValidator.ValidationResult.Invalid)
        val reasonProbOnly = (resProbOnly as OnnxContractValidator.ValidationResult.Invalid).reason
        assertTrue(reasonProbOnly.contains("label"))

        // Neither present -> Invalid
        val resEmpty = OnnxContractValidator.validateOutputNames(emptySet())
        assertTrue(resEmpty is OnnxContractValidator.ValidationResult.Invalid)
    }

    @Test
    fun testValidOutputShapesAccepted() {
        // Rank 1 label [1] and rank 2 probabilities [1, 2]
        val res1 = OnnxContractValidator.validateOutputShapes(longArrayOf(1), longArrayOf(1, 2))
        assertTrue(res1 is OnnxContractValidator.ValidationResult.Valid)

        // Dynamic batch label [-1] and dynamic batch probabilities [-1, 2]
        val resDynamic = OnnxContractValidator.validateOutputShapes(longArrayOf(-1), longArrayOf(-1, 2))
        assertTrue(resDynamic is OnnxContractValidator.ValidationResult.Valid)

        // Scalar label [] and rank 2 probabilities [1, 2]
        val resScalarLabel = OnnxContractValidator.validateOutputShapes(longArrayOf(), longArrayOf(1, 2))
        assertTrue(resScalarLabel is OnnxContractValidator.ValidationResult.Valid)

        // 2D label [1, 1] and rank 2 probabilities [1, 2]
        val res2DLabel = OnnxContractValidator.validateOutputShapes(longArrayOf(1, 1), longArrayOf(1, 2))
        assertTrue(res2DLabel is OnnxContractValidator.ValidationResult.Valid)
    }

    @Test
    fun testInvalidOutputShapesRejected() {
        // Missing label shape
        val resNullLabel = OnnxContractValidator.validateOutputShapes(null, longArrayOf(1, 2))
        assertTrue(resNullLabel is OnnxContractValidator.ValidationResult.Invalid)

        // Missing probabilities shape
        val resNullProb = OnnxContractValidator.validateOutputShapes(longArrayOf(1), null)
        assertTrue(resNullProb is OnnxContractValidator.ValidationResult.Invalid)

        // Invalid label shape: batch size 2
        val resBadLabelBatch = OnnxContractValidator.validateOutputShapes(longArrayOf(2), longArrayOf(1, 2))
        assertTrue(resBadLabelBatch is OnnxContractValidator.ValidationResult.Invalid)

        // Invalid label shape: rank 3
        val resRank3Label = OnnxContractValidator.validateOutputShapes(longArrayOf(1, 1, 1), longArrayOf(1, 2))
        assertTrue(resRank3Label is OnnxContractValidator.ValidationResult.Invalid)

        // Invalid probabilities rank: 1D [2]
        val res1DProb = OnnxContractValidator.validateOutputShapes(longArrayOf(1), longArrayOf(2))
        assertTrue(res1DProb is OnnxContractValidator.ValidationResult.Invalid)

        // Invalid probabilities batch: 2
        val resBadProbBatch = OnnxContractValidator.validateOutputShapes(longArrayOf(1), longArrayOf(2, 2))
        assertTrue(resBadProbBatch is OnnxContractValidator.ValidationResult.Invalid)

        // Invalid probabilities class count: 3 or 4 instead of 2
        val res3ClassProb = OnnxContractValidator.validateOutputShapes(longArrayOf(1), longArrayOf(1, 3))
        assertTrue(res3ClassProb is OnnxContractValidator.ValidationResult.Invalid)

        val res4ClassProb = OnnxContractValidator.validateOutputShapes(longArrayOf(1), longArrayOf(1, 4))
        assertTrue(res4ClassProb is OnnxContractValidator.ValidationResult.Invalid)
    }

    @Test
    fun testValidInferenceOutputAccepted() {
        // Class 0: Control / Low Risk
        val resControl = OnnxContractValidator.validateInferenceOutput(
            classIndex = 0,
            probabilities = floatArrayOf(0.85f, 0.15f)
        )
        assertTrue(resControl is OnnxContractValidator.ValidationResult.Valid)

        // Class 1: Elevated Tremor Risk
        val resElevated = OnnxContractValidator.validateInferenceOutput(
            classIndex = 1,
            probabilities = floatArrayOf(0.24f, 0.76f)
        )
        assertTrue(resElevated is OnnxContractValidator.ValidationResult.Valid)

        assertEquals("Control / Low Risk", OnnxContractValidator.getLabelForClass(0))
        assertEquals("Elevated Tremor Risk", OnnxContractValidator.getLabelForClass(1))
    }

    @Test
    fun testOutOfRangeClassIndexRejected() {
        val resNegative = OnnxContractValidator.validateInferenceOutput(
            classIndex = -1,
            probabilities = floatArrayOf(0.2f, 0.8f)
        )
        assertTrue(resNegative is OnnxContractValidator.ValidationResult.Invalid)

        val resTooHigh = OnnxContractValidator.validateInferenceOutput(
            classIndex = 2,
            probabilities = floatArrayOf(0.2f, 0.8f)
        )
        assertTrue(resTooHigh is OnnxContractValidator.ValidationResult.Invalid)
    }

    @Test
    fun testNullOrMalformedProbabilitiesRejected() {
        val resNull = OnnxContractValidator.validateInferenceOutput(classIndex = 0, probabilities = null)
        assertTrue(resNull is OnnxContractValidator.ValidationResult.Invalid)

        val resShort = OnnxContractValidator.validateInferenceOutput(
            classIndex = 0,
            probabilities = floatArrayOf(0.5f)
        )
        assertTrue(resShort is OnnxContractValidator.ValidationResult.Invalid)

        val resTooLong = OnnxContractValidator.validateInferenceOutput(
            classIndex = 0,
            probabilities = floatArrayOf(0.3f, 0.3f, 0.4f)
        )
        assertTrue(resTooLong is OnnxContractValidator.ValidationResult.Invalid)

        val resNan = OnnxContractValidator.validateInferenceOutput(
            classIndex = 0,
            probabilities = floatArrayOf(0.5f, Float.NaN)
        )
        assertTrue(resNan is OnnxContractValidator.ValidationResult.Invalid)

        val resOutOfRange = OnnxContractValidator.validateInferenceOutput(
            classIndex = 0,
            probabilities = floatArrayOf(-0.1f, 1.1f)
        )
        assertTrue(resOutOfRange is OnnxContractValidator.ValidationResult.Invalid)

        val resBadSum = OnnxContractValidator.validateInferenceOutput(
            classIndex = 0,
            probabilities = floatArrayOf(0.2f, 0.2f) // sum = 0.4, expected ~1.0
        )
        assertTrue(resBadSum is OnnxContractValidator.ValidationResult.Invalid)
    }
}
