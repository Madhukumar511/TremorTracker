import unittest
from types import SimpleNamespace

from export_onnx import validate_model_contract


class Dimension:
    def __init__(self, value=None):
        self.dim_value = value or 0
        self._has_value = value is not None

    def HasField(self, name):
        return name == "dim_value" and self._has_value


def tensor(name, element_type, shape):
    dimensions = [Dimension(value) for value in shape]
    return SimpleNamespace(
        name=name,
        type=SimpleNamespace(
            tensor_type=SimpleNamespace(
                elem_type=element_type,
                shape=SimpleNamespace(dim=dimensions),
            )
        ),
    )


def model(output_names=("label", "probabilities"), probability_shape=(None, 2), feature_count=18):
    inputs = [tensor("float_input", 1, (None, feature_count))]
    outputs = [
        tensor(output_names[0], 7, (None,)),
        tensor(output_names[1], 1, probability_shape),
    ]
    return SimpleNamespace(graph=SimpleNamespace(input=inputs, output=outputs))


class TensorProto:
    FLOAT = 1
    INT64 = 7


class ExportContractTest(unittest.TestCase):
    def test_accepts_android_contract(self):
        validate_model_contract(model(), SimpleNamespace(TensorProto=TensorProto), expected_classes=2)

    def test_rejects_output_names_runtime_cannot_consume(self):
        with self.assertRaises(ValueError):
            validate_model_contract(
                model(("output_label", "output_probability")),
                SimpleNamespace(TensorProto=TensorProto),
                expected_classes=2,
            )

    def test_rejects_wrong_probability_class_count(self):
        with self.assertRaises(ValueError):
            validate_model_contract(
                model(probability_shape=(None, 5)),
                SimpleNamespace(TensorProto=TensorProto),
                expected_classes=2,
            )

    def test_rejects_legacy_6_feature_input_shape(self):
        with self.assertRaises(ValueError):
            validate_model_contract(
                model(feature_count=6),
                SimpleNamespace(TensorProto=TensorProto),
                expected_classes=2,
            )
