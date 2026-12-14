# TremorTracker

**TremorTracker** is a native Android application for real-time motor-tremor monitoring using smartphone inertial sensors, digital signal processing (DSP), and on-device machine learning via ONNX Runtime.

> **Disclaimer:** TremorTracker is an investigational motor-monitoring tool for educational and research purposes. It is **not** a clinical diagnostic device and must not be used to diagnose Parkinson's disease or any other medical condition.

---

## Key Features

- **Real-Time Sensor Capture:** Records tri-axial accelerometer (and gyroscope when available) streams via Android `SensorManager` across guided resting, postural, and monitoring protocols.
- **Signal Quality Validation:** Checks sample count, monotonic timestamps, finite values, sampling rate stability, and timestamp gaps—marking poor-quality recordings as inconclusive rather than producing misleading metrics.
- **Pure-Kotlin DSP Pipeline:**
  - Movement magnitude computation and uniform 50 Hz timestamp resampling.
  - Butterworth band-pass filtering (3–12 Hz) to remove gravity/DC offset, drift, and high-frequency noise.
  - Five-second sliding windows with 50% overlap.
  - Welch Power Spectral Density (PSD) estimation with Hann windowing and FFT.
- **On-Device ML Inference:** Runs a compact `tremor_classifier.onnx` model offline using ONNX Runtime Mobile alongside an explainable DSP baseline rule.
- **Local History & Export:** Persists session results locally in Room/SQLite with trend charts, spectrum/waveform visualizations, and CSV export (`SessionCsvExporter`).

---

## Architecture Overview

```text
Android Accelerometer / Gyroscope
              │
              ▼
       SensorDataManager
              │
              ▼
  Validation & 50 Hz Resampling
              │
              ▼
  Butterworth Band-Pass Filter (3–12 Hz)
              │
              ▼
   5-Second Overlapping Windows
              │
              ▼
  Welch PSD & 6 DSP Features
       │                │
       ▼                ▼
 Explainable DSP     ONNX Model
   Baseline       (tremor_classifier.onnx)
       │                │
       └───────┬────────┘
               ▼
   Jetpack Compose Result UI
               │
               ▼
      Room / SQLite History
```

---

## Technology Stack

### Android Application (`app/`)
- **Language & UI:** Kotlin 2.0.21, Jetpack Compose (BOM `2024.11.00`), Material 3, Navigation Compose
- **Build & SDK:** Android Gradle Plugin `8.7.3`, `compileSdk 35`, `targetSdk 35`, `minSdk 26`, Java 21
- **Concurrency & Persistence:** Kotlin Coroutines `1.9.0`, Room `2.6.1` (KSP)
- **Edge ML:** ONNX Runtime Android (`com.microsoft.onnxruntime:onnxruntime-android:1.20.0`)

### Offline ML & DSP Tooling (`ml_tooling/`)
- **Python Stack:** NumPy, SciPy, Pandas, scikit-learn, `onnx`, `onnxruntime`, `skl2onnx`, `pytest`
- **Model:** `RandomForest (Depth-3 Subject-Balanced)` exported to ONNX (`app/src/main/assets/tremor_classifier.onnx` and `models/tremor_classifier.onnx`)
- **Validation:** Subject-disjoint Stratified 5-Fold Cross-Validation (`16,860` windows across `104` subjects combining MONIPAR and PhysioNet PADS Healthy Controls), with metrics recorded in `models/evaluation_report.json`.

---

## Extracted DSP Features

Each 5-second resampled window produces 6 `Float32` features shared between the Kotlin DSP pipeline and the Python training pipeline:

1. `dominant_frequency_hz` — Peak Welch PSD frequency in 3.0–12.0 Hz (Hz)
2. `tremor_band_power` — Integrated Welch PSD power in 3.0–8.0 Hz ((m/s²)²)
3. `tremor_band_power_ratio` — Ratio of 3.0–8.0 Hz power to 0.5–12.0 Hz power
4. `rms_acceleration` — RMS of 3–12 Hz filtered acceleration magnitude (m/s²)
5. `jerk` — RMS finite-difference derivative of filtered acceleration at 50 Hz (m/s³)
6. `spectral_entropy` — Normalized Shannon spectral entropy in 0.5–12.0 Hz

---

## Repository Structure

```text
TremorTracker/
├── app/                     # Android application (Kotlin, Compose, DSP, Room, ONNX Runtime)
│   └── src/
│       ├── main/            # App source, resources, and bundled tremor_classifier.onnx
│       └── test/            # Unit tests for DSP, ML contract/runner, Room schema, CSV export, UI
├── ml_tooling/              # Offline Python dataset ingestion, training, evaluation, and ONNX export
│   └── README.md            # Detailed ML tooling & dataset schema instructions
├── models/                  # Exported ONNX model and evaluation_report.json
├── build.gradle.kts         # Root Gradle build configuration
└── settings.gradle.kts      # Gradle module configuration
```

---

## Getting Started

### Android App

1. Open the repository in **Android Studio** (JDK 21, Android SDK 35), or use the Gradle wrapper from the terminal:
   ```bash
   # Run unit tests
   ./gradlew test

   # Build debug APK
   ./gradlew assembleDebug
   ```
2. Install on an Android device (API 26+) with an accelerometer to capture live sensor recordings.

### Offline ML & DSP Pipeline

See [ml_tooling/README.md](ml_tooling/README.md) for virtual environment setup, dataset ingestion, subject-wise cross-validation, ONNX export, and `pytest` verification.
