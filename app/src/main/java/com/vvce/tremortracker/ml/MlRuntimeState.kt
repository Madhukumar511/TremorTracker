package com.vvce.tremortracker.ml

/**
 * Explicit runtime execution states for the edge machine learning pipeline.
 * Ensures the UI displays explicit states and never falls back silently.
 */
enum class MlRuntimeState(val displayName: String) {
    NOT_LOADED("Model Not Loaded"),
    LOADED("Model Ready"),
    PROCESSING("Evaluating Model..."),
    COMPLETED("Inference Completed"),
    ERROR("Model Inference Error")
}
