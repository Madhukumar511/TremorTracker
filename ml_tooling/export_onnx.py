#!/usr/bin/env python3
"""
ONNX Model Exporter for TremorTracker Mobile Edge Inference.

Strictly enforces the 18-feature 3-axis SO(3) rotation-invariant Android contract:
- Input tensor name: 'float_input'
- Shape: [batch_size, 18] (Float32)
  Features (in exact order):
   0: dominant_frequency_hz
   1: log_tremor_band_power
   2: log_low_band_power
   3: tremor_band_power_ratio
   4: core_band_power_ratio
   5: log_low_to_tremor_ratio
   6: rms_acceleration_3d
   7: rms_drift_3d
   8: jerk_3d
   9: spectral_entropy_broad
  10: spectral_entropy_tremor
  11: peak_prominence
  12: peak_sharpness
  13: spectral_flatness
  14: axis_polarization
  15: autocorr_peak_3d
  16: temporal_stationarity
  17: tremor_band_power
- Outputs:
  - 'label': Int64[batch_size]
  - 'probabilities': Float32[batch_size, num_classes] (ZipMap disabled)
"""

import os
import sys

EXPECTED_FEATURE_COUNT = 18
MAX_ONNX_BYTES = 1_048_576  # 1 MiB budget for fast mobile loading & runtime


def validate_model_contract(onnx_model, onnx, expected_classes: int = 2, expected_features: int = EXPECTED_FEATURE_COUNT):
    """Reject exported graphs that do not match the Android ONNX contract."""
    graph = onnx_model.graph
    inputs = {value.name: value for value in graph.input}
    outputs = {value.name: value for value in graph.output}

    if set(inputs) != {"float_input"}:
        raise ValueError(f"Expected only input 'float_input', got {sorted(inputs)}")
    if set(outputs) != {"label", "probabilities"}:
        raise ValueError(f"Expected outputs 'label' and 'probabilities', got {sorted(outputs)}")

    def tensor_signature(value):
        tensor_type = value.type.tensor_type
        shape = tuple(
            dim.dim_value if dim.HasField("dim_value") else None
            for dim in tensor_type.shape.dim
        )
        return tensor_type.elem_type, shape

    input_type, input_shape = tensor_signature(inputs["float_input"])
    if (
        input_type != onnx.TensorProto.FLOAT
        or len(input_shape) != 2
        or input_shape[0] not in (None, 1)
        or input_shape[1] != expected_features
    ):
        raise ValueError(f"Invalid float_input signature: type={input_type}, shape={input_shape}")

    label_type, label_shape = tensor_signature(outputs["label"])
    if (
        label_type != onnx.TensorProto.INT64
        or label_shape not in ((), (None,), (1,), (None, 1), (1, 1))
    ):
        raise ValueError(f"Invalid label signature: type={label_type}, shape={label_shape}")

    probabilities_type, probabilities_shape = tensor_signature(outputs["probabilities"])
    if (
        probabilities_type != onnx.TensorProto.FLOAT
        or len(probabilities_shape) != 2
        or probabilities_shape[0] not in (None, 1)
        or probabilities_shape[1] != expected_classes
    ):
        raise ValueError(
            f"Invalid probabilities signature: type={probabilities_type}, shape={probabilities_shape}, expected class dim={expected_classes}"
        )


def export_model_to_onnx(
    model,
    output_path: str = "app/src/main/assets/tremor_classifier.onnx",
    expected_classes: int = None,
    expected_features: int = EXPECTED_FEATURE_COUNT,
    max_bytes: int = MAX_ONNX_BYTES,
):
    from teacher_distillation import (
        DistilledMLPStudent,
        HybridDistilledStudent,
        export_distilled_mlp_to_onnx,
        export_hybrid_distilled_to_onnx,
    )

    if isinstance(model, HybridDistilledStudent):
        return export_hybrid_distilled_to_onnx(
            model, output_path=output_path, expected_features=expected_features, max_bytes=max_bytes
        )
    if isinstance(model, DistilledMLPStudent):
        model_onnx, sz = export_distilled_mlp_to_onnx(model, output_path=output_path, max_bytes=max_bytes)
        print(f"[SUCCESS] DistilledMLP ONNX model exported ({sz / 1024:.1f} KB) at: {output_path}")
        return model_onnx, sz

    try:
        from skl2onnx import convert_sklearn
        from skl2onnx.common.data_types import FloatTensorType, Int64TensorType
        import onnx
    except ImportError:
        print("[ERROR] skl2onnx and onnx are required for model export.")
        print("    pip install -r ml_tooling/requirements.txt")
        sys.exit(1)

    if expected_classes is None:
        if hasattr(model, "classes_"):
            expected_classes = len(model.classes_)
        elif hasattr(model, "steps") and hasattr(model.steps[-1][1], "classes_"):
            expected_classes = len(model.steps[-1][1].classes_)
        else:
            expected_classes = 2

    initial_type = [("float_input", FloatTensorType([None, expected_features]))]

    if hasattr(model, "steps"):
        final_estimator = model.steps[-1][1]
        options = {type(final_estimator): {"zipmap": False}}
    else:
        options = {type(model): {"zipmap": False}}

    print(f"[*] Converting model ({model.__class__.__name__}) with {expected_classes} classes, {expected_features} features to ONNX...")
    onnx_model = convert_sklearn(
        model,
        initial_types=initial_type,
        options=options,
        final_types=[
            ("label", Int64TensorType([None])),
            ("probabilities", FloatTensorType([None, expected_classes])),
        ],
        target_opset=15,
    )

    onnx.checker.check_model(onnx_model)
    validate_model_contract(onnx_model, onnx, expected_classes=expected_classes, expected_features=expected_features)

    raw_bytes = onnx_model.SerializeToString()
    if max_bytes is not None and len(raw_bytes) > max_bytes:
        raise ValueError(f"Exported ONNX size ({len(raw_bytes)} bytes) exceeds {max_bytes}-byte budget.")

    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)
    with open(output_path, "wb") as f:
        f.write(raw_bytes)

    print(f"[SUCCESS] ONNX model exported ({len(raw_bytes) / 1024:.1f} KB) at: {output_path}")

    graph = onnx_model.graph
    print("\n--- Model Graph Signature ---")
    for inp in graph.input:
        shape = [d.dim_param or d.dim_value for d in inp.type.tensor_type.shape.dim]
        print(f"Input: name='{inp.name}', shape={shape}")
    for out in graph.output:
        shape = [d.dim_param or d.dim_value for d in out.type.tensor_type.shape.dim]
        print(f"Output: name='{out.name}', shape={shape}")


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "--help":
        print("Usage: python3 export_onnx.py <model.joblib> [output.onnx]")
        sys.exit(0)
    print("Run via train_and_evaluate.py or pass a trained model artifact.")
