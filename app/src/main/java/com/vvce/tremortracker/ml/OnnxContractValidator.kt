package com.vvce.tremortracker.ml

/**
 * Pure Kotlin contract validation helper for ONNX models and inference outputs.
 * Enforces the agreed interface specification verified on the PhysioNet PADS dataset:
 * - Input node name: "float_input"
 * - Input tensor shape: [1, 18] or [-1, 18] (batch size 1 or dynamic, 18 SO(3)-invariant features)
 * - Feature vector: 18 finite float32 values matching Python FEATURE_NAMES_3AXIS in exact order & bounds:
 *   [3-12 Hz, >=0, >=0, 0-1, 0-1, >=0, >=0, >=0, >=0, 0-1, 0-1, >=0, 0-1, 0-1, 0-1, -1..1, 0-1, >=0]
 * - Output nodes: BOTH "label" AND "probabilities" must be present.
 * - Output shapes:
 *   - "label": rank 1 [1] / [-1], rank 2 [1, 1] / [-1, 1], or scalar []
 *   - "probabilities": rank 2 [1, 2] or [-1, 2] (batch size 1 or dynamic, 2 classes)
 * - Output class index: 0..1 (0: Control / Low Risk, 1: Elevated Tremor Risk)
 * - Output probabilities: FloatArray of size 2, all finite, in [0.0, 1.0], summing ~ 1.0
 */
object OnnxContractValidator {
    const val EXPECTED_INPUT_NAME = "float_input"
    const val EXPECTED_FEATURE_COUNT = 18
    const val EXPECTED_CLASS_COUNT = 2
    const val EXPECTED_OUTPUT_LABEL = "label"
    const val EXPECTED_OUTPUT_PROBABILITIES = "probabilities"

    const val CLASS_CONTROL_INDEX = 0
    const val CLASS_ELEVATED_INDEX = 1

    const val LABEL_CONTROL = "Control / Low Risk"
    const val LABEL_ELEVATED = "Elevated Tremor Risk"

    val CLASS_LABELS = listOf(LABEL_CONTROL, LABEL_ELEVATED)

    fun getLabelForClass(classIndex: Int): String {
        return when (classIndex) {
            CLASS_CONTROL_INDEX -> LABEL_CONTROL
            CLASS_ELEVATED_INDEX -> LABEL_ELEVATED
            else -> "Class $classIndex"
        }
    }

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data class Invalid(val reason: String) : ValidationResult
    }

    /**
     * Validates that the model's input node matches the confirmed schema name, rank, and dimensions.
     */
    fun validateInputNode(name: String, shape: LongArray): ValidationResult {
        if (name != EXPECTED_INPUT_NAME) {
            return ValidationResult.Invalid(
                "Input node name '$name' does not match confirmed contract '$EXPECTED_INPUT_NAME'"
            )
        }
        if (shape.size != 2) {
            return ValidationResult.Invalid(
                "Input tensor rank must be 2 [batch, $EXPECTED_FEATURE_COUNT], but found rank ${shape.size} (${shape.contentToString()})"
            )
        }
        val batchDim = shape[0]
        if (batchDim != 1L && batchDim != -1L) {
            return ValidationResult.Invalid(
                "Input batch dimension must be 1 or -1 (dynamic), but found $batchDim"
            )
        }
        val featureDim = shape[1]
        if (featureDim != EXPECTED_FEATURE_COUNT.toLong()) {
            return ValidationResult.Invalid(
                "Input feature dimension must be $EXPECTED_FEATURE_COUNT, but found $featureDim"
            )
        }
        return ValidationResult.Valid
    }

    /**
     * Validates input feature vector before passing into ONNX runtime.
     */
    fun validateFeatures(features: FloatArray): ValidationResult {
        if (features.size != EXPECTED_FEATURE_COUNT) {
            return ValidationResult.Invalid(
                "Input feature length (${features.size}) does not match expected schema ($EXPECTED_FEATURE_COUNT)"
            )
        }
        for (i in features.indices) {
            val v = features[i]
            if (!v.isFinite()) {
                return ValidationResult.Invalid("Feature at index $i is non-finite: $v")
            }
            val isInRange = when (i) {
                0 -> v in 3.0f..12.0f
                1, 2, 5, 6, 7, 8, 11, 17 -> v >= 0.0f
                3, 4, 9, 10, 12, 13, 14, 16 -> v in 0.0f..1.0f
                15 -> v in -1.0f..1.0f
                else -> false
            }
            if (!isInRange) {
                return ValidationResult.Invalid("Feature at index $i is outside its contract range: $v")
            }
        }
        return ValidationResult.Valid
    }

    /**
     * Validates that BOTH required output nodes ("label" AND "probabilities") are present.
     */
    fun validateOutputNames(outputNames: Set<String>): ValidationResult {
        if (outputNames.isEmpty()) {
            return ValidationResult.Invalid("ONNX model declares zero output nodes")
        }
        val hasLabel = outputNames.contains(EXPECTED_OUTPUT_LABEL)
        val hasProbabilities = outputNames.contains(EXPECTED_OUTPUT_PROBABILITIES)
        if (!hasLabel || !hasProbabilities) {
            val missing = mutableListOf<String>()
            if (!hasLabel) missing.add("'$EXPECTED_OUTPUT_LABEL'")
            if (!hasProbabilities) missing.add("'$EXPECTED_OUTPUT_PROBABILITIES'")
            return ValidationResult.Invalid(
                "Model outputs $outputNames missing required output node(s): ${missing.joinToString(", ")}"
            )
        }
        return ValidationResult.Valid
    }

    /**
     * Validates output tensor shapes for label and probabilities nodes from model metadata.
     * Documented shapes for 2-class verified model:
     * - 'label': rank 1 [1] or [-1], rank 2 [1, 1] or [-1, 1], or scalar []
     * - 'probabilities': rank 2 [1, 2] or [-1, 2]
     */
    fun validateOutputShapes(labelShape: LongArray?, probabilitiesShape: LongArray?): ValidationResult {
        if (labelShape == null) {
            return ValidationResult.Invalid("Missing metadata shape for output node '$EXPECTED_OUTPUT_LABEL'")
        }
        val isLabelShapeValid = when (labelShape.size) {
            0 -> true // scalar
            1 -> labelShape[0] == 1L || labelShape[0] == -1L
            2 -> (labelShape[0] == 1L || labelShape[0] == -1L) && labelShape[1] == 1L
            else -> false
        }
        if (!isLabelShapeValid) {
            return ValidationResult.Invalid(
                "Output '$EXPECTED_OUTPUT_LABEL' shape ${labelShape.contentToString()} is invalid; expected rank 1 [1] / [-1] or scalar []"
            )
        }

        if (probabilitiesShape == null) {
            return ValidationResult.Invalid("Missing metadata shape for output node '$EXPECTED_OUTPUT_PROBABILITIES'")
        }
        if (probabilitiesShape.size != 2) {
            return ValidationResult.Invalid(
                "Output '$EXPECTED_OUTPUT_PROBABILITIES' rank must be 2 [batch, 2], but found rank ${probabilitiesShape.size} (${probabilitiesShape.contentToString()})"
            )
        }
        val probBatch = probabilitiesShape[0]
        if (probBatch != 1L && probBatch != -1L) {
            return ValidationResult.Invalid(
                "Output '$EXPECTED_OUTPUT_PROBABILITIES' batch dimension must be 1 or -1 (dynamic), but found $probBatch"
            )
        }
        val probClasses = probabilitiesShape[1]
        if (probClasses != EXPECTED_CLASS_COUNT.toLong()) {
            return ValidationResult.Invalid(
                "Output '$EXPECTED_OUTPUT_PROBABILITIES' class dimension must be $EXPECTED_CLASS_COUNT, but found $probClasses"
            )
        }

        return ValidationResult.Valid
    }

    /**
     * Validates inference results produced by the model:
     * - Class index must be within range 0..1 (0: Control / Low Risk, 1: Elevated Tremor Risk)
     * - Probabilities array must be present, have length 2, finite values in [0.0, 1.0], and valid sum
     */
    fun validateInferenceOutput(
        classIndex: Int?,
        probabilities: FloatArray?
    ): ValidationResult {
        if (classIndex == null) {
            return ValidationResult.Invalid("Model output did not produce a valid predicted class index")
        }
        if (classIndex !in 0 until EXPECTED_CLASS_COUNT) {
            return ValidationResult.Invalid(
                "Predicted class index $classIndex is out of valid range [0..${EXPECTED_CLASS_COUNT - 1}]"
            )
        }
        if (probabilities == null) {
            return ValidationResult.Invalid("Model output missing required probability tensor")
        }
        if (probabilities.size != EXPECTED_CLASS_COUNT) {
            return ValidationResult.Invalid(
                "Probability array length is ${probabilities.size}, expected $EXPECTED_CLASS_COUNT"
            )
        }
        var sum = 0f
        for (i in probabilities.indices) {
            val p = probabilities[i]
            if (!p.isFinite()) {
                return ValidationResult.Invalid("Probability at index $i is non-finite: $p")
            }
            if (p < 0.0f || p > 1.0f) {
                return ValidationResult.Invalid("Probability at index $i ($p) is outside [0.0, 1.0]")
            }
            sum += p
        }
        if (sum !in 0.85f..1.15f) {
            return ValidationResult.Invalid(
                "Softmax probabilities sum to ${String.format(java.util.Locale.US, "%.3f", sum)}, expected ~1.0"
            )
        }
        return ValidationResult.Valid
    }
}
