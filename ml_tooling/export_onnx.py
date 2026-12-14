#!/usr/bin/env python3
"""
ONNX Model Exporter for TremorTracker Mobile Edge Inference.

Strictly adheres to the agreed input/output schema:
- Input tensor name: 'float_input'
- Shape: [batch_size, 6] (Float32)
  Features (in order):
  0: dominant_frequency_hz
  1: tremor_band_power
  2: tremor_band_power_ratio
  3: rms_acceleration
  4: jerk
  5: spectral_entropy
- Outputs:
  - 'label': Int64[batch_size]
  - 'probabilities': Float32[batch_size, num_classes] (ZipMap disabled to produce a dense 2D float tensor
    compatible with onnxruntime-android without map/dictionary reflection)
"""

import os
import sys


def validate_model_contract(onnx_model, onnx, expected_classes: int = 2):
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
        or input_shape[1] != 6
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


def export_model_to_onnx(model, output_path: str = "app/src/main/assets/tremor_classifier.onnx", expected_classes: int = None):
    try:
        from skl2onnx import convert_sklearn
        from skl2onnx.common.data_types import FloatTensorType, Int64TensorType
        import onnx
    except ImportError:
        print("[ERROR] skl2onnx and onnx are required for model export.")
        print("Please install them in an isolated virtual environment:")
        print("    pip install -r ml_tooling/requirements.txt")
        sys.exit(1)

    # Determine class count dynamically from model if not explicitly passed
    if expected_classes is None:
        if hasattr(model, "classes_"):
            expected_classes = len(model.classes_)
        elif hasattr(model, "steps") and hasattr(model.steps[-1][1], "classes_"):
            expected_classes = len(model.steps[-1][1].classes_)
        else:
            expected_classes = 2

    initial_type = [('float_input', FloatTensorType([None, 6]))]

    # Explicitly disable ZipMap on final classifier (supports both standalone and Pipeline)
    if hasattr(model, 'steps'):
        final_estimator = model.steps[-1][1]
        options = {type(final_estimator): {'zipmap': False}}
    else:
        options = {type(model): {'zipmap': False}}

    print(f"[*] Converting model ({model.__class__.__name__}) with {expected_classes} classes to ONNX...")
    onnx_model = convert_sklearn(
        model,
        initial_types=initial_type,
        options=options,
        final_types=[
            ("label", Int64TensorType([None])),
            ("probabilities", FloatTensorType([None, expected_classes])),
        ],
        target_opset=15
    )

    onnx.checker.check_model(onnx_model)
    validate_model_contract(onnx_model, onnx, expected_classes=expected_classes)

    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)
    with open(output_path, "wb") as f:
        f.write(onnx_model.SerializeToString())

    print(f"[SUCCESS] ONNX model successfully exported and validated at: {output_path}")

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
