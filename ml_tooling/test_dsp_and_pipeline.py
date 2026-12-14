import os
import sys
import numpy as np
import pandas as pd
import onnx
import onnxruntime as ort
import pytest

sys.path.insert(0, os.path.dirname(__file__))

from ingest_pads import (
    ButterworthFilter,
    compute_psd,
    extract_window_features,
    process_subject_timeseries,
)
from export_onnx import validate_model_contract
from train_and_evaluate import BandPowerThresholdBaseline, FEATURE_COLUMNS


def test_butterworth_filter_attenuates_drift_and_high_freq():
    fs = 50.0
    t = np.arange(0, 10.0, 1.0 / fs)
    engine = ButterworthFilter(fs=fs, drift_cutoff=0.5, bp_low=3.0, bp_high=12.0)

    # 1 Hz drift + 9.81 gravity offset -> heavily attenuated
    sig_1hz = 9.81 + 1.0 * np.sin(2.0 * np.pi * 1.0 * t)
    out_1hz = engine.process(sig_1hz)[100:]
    rms_1hz = np.sqrt(np.mean(out_1hz ** 2))

    # 5 Hz tremor -> preserved in passband
    sig_5hz = 9.81 + 1.0 * np.sin(2.0 * np.pi * 5.0 * t)
    out_5hz = engine.process(sig_5hz)[100:]
    rms_5hz = np.sqrt(np.mean(out_5hz ** 2))

    # 22 Hz noise -> attenuated above 12 Hz
    sig_22hz = 9.81 + 1.0 * np.sin(2.0 * np.pi * 22.0 * t)
    out_22hz = engine.process(sig_22hz)[100:]
    rms_22hz = np.sqrt(np.mean(out_22hz ** 2))

    assert rms_5hz > 0.55
    assert rms_1hz < 0.25 * rms_5hz
    assert rms_22hz < 0.25 * rms_5hz


def test_welch_psd_and_windowing_on_synthetic_5hz_tremor():
    fs = 50.0
    duration = 15.0
    t = np.arange(0, duration, 1.0 / fs)
    # Put the oscillation on the gravity axis so vector magnitude retains 5 Hz.
    ax = np.zeros_like(t)
    ay = np.zeros_like(t)
    az = 1.0 + (0.15 * np.sin(2.0 * np.pi * 5.0 * t))
    data = np.column_stack([t, ax, ay, az, np.zeros_like(t), np.zeros_like(t), np.zeros_like(t)])

    engine = ButterworthFilter(fs=fs, drift_cutoff=0.5, bp_low=3.0, bp_high=12.0)
    windows = process_subject_timeseries(data, engine, target_fs=50.0, window_sec=5.0, step_sec=2.5)

    # 15s at 50 Hz = 750 samples -> 5s (250) with 2.5s (125) step -> 5 windows
    assert len(windows) == 5
    for w in windows:
        assert 4.5 <= w["dominant_frequency_hz"] <= 5.5
        assert 0.0 <= w["tremor_band_power_ratio"] <= 1.0
        assert 0.0 <= w["spectral_entropy"] <= 1.0
        assert w["rms_acceleration"] > 0.0
        assert w["jerk"] > 0.0
        assert w["tremor_band_power"] > 0.0


def test_band_power_baseline_predictions():
    baseline = BandPowerThresholdBaseline(num_classes=2).fit(np.zeros((2, 6)))
    # [dom_freq, power, ratio, rms, jerk, entropy]
    X = np.array([
        [4.5, 0.001, 0.05, 0.02, 0.15, 0.90],  # low motion -> 0
        [5.2, 0.250, 0.85, 0.65, 4.20, 0.40],  # rhythmic 3-8 Hz -> 1
        [9.5, 0.100, 0.20, 0.80, 5.00, 0.85],  # outside 3-8 Hz -> 0
    ], dtype=np.float32)
    preds = baseline.predict(X)
    assert list(preds) == [0, 1, 0]


@pytest.mark.parametrize("onnx_path", [
    "app/src/main/assets/tremor_classifier.onnx",
    "models/tremor_classifier.onnx",
])
def test_packaged_onnx_model_contract_and_inference(onnx_path):
    assert os.path.exists(onnx_path), f"Missing ONNX artifact: {onnx_path}"
    model = onnx.load(onnx_path)
    onnx.checker.check_model(model)
    validate_model_contract(model, onnx, expected_classes=2)

    csv_path = (
        "data/tremor_vs_voluntary_features.csv"
        if os.path.exists("data/tremor_vs_voluntary_features.csv")
        else "data/pads_features.csv"
    )
    df = pd.read_csv(csv_path)
    X_sample = df[FEATURE_COLUMNS].iloc[:10].to_numpy(dtype=np.float32)

    sess = ort.InferenceSession(onnx_path)
    labels, probs = sess.run(["label", "probabilities"], {"float_input": X_sample})

    assert labels.shape == (10,)
    assert probs.shape == (10, 2)
    assert np.all(np.isfinite(probs))
    assert np.all((probs >= 0.0) & (probs <= 1.0))
    assert np.allclose(probs.sum(axis=1), 1.0, atol=1e-5)
    assert set(np.unique(labels)).issubset({0, 1})

    # Verify canonical quiescent vs rhythmic tremor vectors matching Android OnnxModelRunnerRealArtifactTest
    # plus low-activity hand-held micro-tremor probes (~0.001 (m/s^2)^2) which must NOT false-alarm.
    canonical = np.array([
        [4.5, 0.001, 0.05, 0.02, 0.15, 0.90],   # broadband quiescent -> 0
        [5.0, 0.001, 0.65, 0.05, 0.90, 0.60],   # hand-held resting micro-tremor -> 0
        [5.0, 0.001, 0.90, 0.04, 0.80, 0.40],   # worst-case narrow 0.001 micro-tremor -> 0
        [5.0, 0.015, 0.80, 0.18, 3.00, 0.48],   # mild observable rhythmic tremor -> 1
        [5.2, 0.25, 0.85, 0.65, 4.2, 0.40],     # strong rhythmic tremor -> 1
        [5.0, 1.50, 0.85, 1.80, 15.0, 0.40],    # vigorous 5 Hz shaking (>0.935) -> 1
    ], dtype=np.float32)
    c_labels, c_probs = sess.run(["label", "probabilities"], {"float_input": canonical})
    assert int(c_labels[0]) == 0
    assert int(c_labels[1]) == 0
    assert int(c_labels[2]) == 0
    assert int(c_labels[3]) == 1
    assert int(c_labels[4]) == 1
    assert int(c_labels[5]) == 1
    assert float(c_probs[4, 1]) > 0.5
