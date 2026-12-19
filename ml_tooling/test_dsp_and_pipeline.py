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
    FEATURE_NAMES_3AXIS,
    compute_psd,
    extract_3axis_window_features,
    extract_window_features,
    process_3axis_stream,
    process_subject_timeseries,
)
from export_onnx import MAX_ONNX_BYTES, validate_model_contract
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
    # Horizontal 5 Hz tremor orthogonal to 1g Z-axis gravity: vector magnitude would attenuate it,
    # whereas 3-axis SO(3)-invariant DSP must preserve it cleanly.
    ax = (0.5 / 9.80665) * np.sin(2.0 * np.pi * 5.0 * t)
    ay = np.zeros_like(t)
    az = np.ones_like(t)
    data = np.column_stack([t, ax, ay, az, np.zeros_like(t), np.zeros_like(t), np.zeros_like(t)])

    engine = ButterworthFilter(fs=fs, drift_cutoff=0.5, bp_low=3.0, bp_high=12.0)
    windows = process_subject_timeseries(data, engine, target_fs=50.0, window_sec=5.0, step_sec=2.5)

    # 15s at 50 Hz = 750 samples -> 5s (250) with 2.5s (125) step -> 5 windows
    assert len(windows) == 5
    for w in windows:
        assert set(w.keys()) == set(FEATURE_NAMES_3AXIS)
        assert 4.5 <= w["dominant_frequency_hz"] <= 5.5
        assert 0.8 <= w["tremor_band_power_ratio"] <= 1.0
        assert 0.0 <= w["spectral_entropy_broad"] <= 1.0
        assert w["rms_acceleration_3d"] > 0.25
        assert w["jerk_3d"] > 5.0
        assert w["tremor_band_power"] > 0.05
        assert w["axis_polarization"] > 0.90


def test_band_power_baseline_predictions():
    n_features = len(FEATURE_COLUMNS)
    baseline = BandPowerThresholdBaseline(num_classes=2).fit(np.zeros((2, n_features)))
    # Key columns checked by BandPowerThresholdBaseline:
    # idx 0 = dominant_frequency_hz, idx 3 = tremor_band_power_ratio, idx 17 = tremor_band_power
    X = np.zeros((3, n_features), dtype=np.float32)
    X[0, 0], X[0, 3], X[0, 17] = 4.5, 0.05, 0.001   # low motion -> 0
    X[1, 0], X[1, 3], X[1, 17] = 5.2, 0.85, 0.250   # rhythmic 3-8 Hz -> 1
    X[2, 0], X[2, 3], X[2, 17] = 9.5, 0.20, 0.100   # outside 3-8 Hz -> 0
    preds = baseline.predict(X)
    assert list(preds) == [0, 1, 0]


def _extract_probe_features(ax, ay, az, fs=50.0):
    dx, dy, dz, fx, fy, fz = process_3axis_stream(ax, ay, az, fs=fs)
    feat = extract_3axis_window_features(dx[-250:], dy[-250:], dz[-250:], fx[-250:], fy[-250:], fz[-250:], fs=fs)
    return [feat[col] for col in FEATURE_COLUMNS]


@pytest.mark.parametrize("onnx_path", [
    "app/src/main/assets/tremor_classifier.onnx",
    "models/tremor_classifier.onnx",
])
def test_packaged_onnx_model_contract_and_inference(onnx_path):
    assert os.path.exists(onnx_path), f"Missing ONNX artifact: {onnx_path}"
    assert os.path.getsize(onnx_path) <= MAX_ONNX_BYTES, f"ONNX model exceeds 1 MiB budget: {os.path.getsize(onnx_path)} bytes"
    model = onnx.load(onnx_path)
    onnx.checker.check_model(model)
    validate_model_contract(model, onnx, expected_classes=2, expected_features=len(FEATURE_COLUMNS))

    df = pd.read_csv("data/tremor_vs_voluntary_features.csv")
    X_sample = df[FEATURE_COLUMNS].iloc[:10].to_numpy(dtype=np.float32)

    sess = ort.InferenceSession(onnx_path)
    labels, probs = sess.run(["label", "probabilities"], {"float_input": X_sample})

    assert labels.shape == (10,)
    assert probs.shape == (10, 2)
    assert np.all(np.isfinite(probs))
    assert np.all((probs >= 0.0) & (probs <= 1.0))
    assert np.allclose(probs.sum(axis=1), 1.0, atol=1e-5)
    assert set(np.unique(labels)).issubset({0, 1})

    # Verify real 3-axis DSP waveform probes through the exported ONNX classifier.
    t = np.arange(0.0, 10.0, 1.0 / 50.0)
    rng = np.random.default_rng(7)
    probes = np.array([
        # 0: Quiescent noise on static gravity -> 0
        _extract_probe_features(rng.normal(0, 0.004, len(t)), rng.normal(0, 0.004, len(t)), 9.81 + rng.normal(0, 0.004, len(t))),
        # 1: Hand-held physiological micro-tremor -> 0
        _extract_probe_features(0.035 * np.sin(2 * np.pi * 5.2 * t), rng.normal(0, 0.005, len(t)), 9.81 + rng.normal(0, 0.005, len(t))),
        # 2: Voluntary walking (2 Hz fundamental + small 4 Hz harmonic) -> 0
        _extract_probe_features(0.8 * np.sin(2 * np.pi * 2.0 * t), 0.5 * np.sin(2 * np.pi * 2.0 * t + 0.5), 9.81 + 2.4 * np.sin(2 * np.pi * 2.0 * t) + 0.25 * np.sin(2 * np.pi * 4.0 * t)),
        # 3: Observable horizontal 5 Hz tremor orthogonal to gravity -> 1
        _extract_probe_features(0.45 * np.sin(2 * np.pi * 5.0 * t), np.zeros_like(t), np.full_like(t, 9.81)),
        # 4: Mixed 3-axis strong PD resting tremor -> 1
        _extract_probe_features(0.9 * np.sin(2 * np.pi * 4.8 * t), 0.6 * np.sin(2 * np.pi * 4.8 * t + 0.4), 9.81 + 0.5 * np.sin(2 * np.pi * 4.8 * t)),
        # 5: Vigorous 5 Hz tremor -> 1
        _extract_probe_features(2.5 * np.sin(2 * np.pi * 5.1 * t), 1.5 * np.sin(2 * np.pi * 5.1 * t + 0.2), 9.81 + np.sin(2 * np.pi * 5.1 * t)),
    ], dtype=np.float32)

    c_labels, c_probs = sess.run(["label", "probabilities"], {"float_input": probes})
    assert int(c_labels[0]) == 0
    assert int(c_labels[1]) == 0
    assert int(c_labels[2]) == 0
    assert int(c_labels[3]) == 1
    assert int(c_labels[4]) == 1
    assert int(c_labels[5]) == 1
    assert float(c_probs[3, 1]) > 0.70
    assert float(c_probs[4, 1]) > 0.85
