# ML & DSP Offline Tooling

This directory provides the reproducible ingestion, training, subject-wise cross-validation, and ONNX export pipeline for the TremorTracker project.

## Directory Structure
- `requirements.txt`: Python package requirements for offline model training and ONNX export.
- `ingest_pads.py`: Streams 100 Hz tri-axial accelerometer recordings from PhysioNet PADS (`DOI: 10.13026/0w13-6t75`) and extracts the 6 Android-parity DSP features into `data/pads_features.csv`.
- `ingest_monipar_and_pads.py`: Combines all clinician-labeled active tremor and voluntary exercise recordings from MONIPAR (`Zenodo 8104853`, 25 subjects across 8 exercises with per-sample MDS-UPDRS tremor labels; `MONIPAR_SUBJECTS_DATA.xlsx` verifies zero overlap between supervised and remote subjects) with PhysioNet PADS Healthy Controls (79 subjects) into `data/tremor_vs_voluntary_features.csv` (16,860 windows across 104 subjects, retaining all `severity` grades for unfiltered validation).
- `train_and_evaluate.py`: Benchmarking script enforcing Subject-Wise Stratified Cross-Validation (`StratifiedGroupKFold`) on **all 16,860 unfiltered validation windows**, with per-subject `1/sqrt(count)` weighting and external PADS `Tremor-Dominant PD` vs. `Healthy` validation. Saves metrics to `models/evaluation_report.json`.
- `export_onnx.py`: Exporter converting trained models into `app/src/main/assets/tremor_classifier.onnx` and `models/tremor_classifier.onnx` with ZipMap disabled.
- `test_export_onnx.py` & `test_dsp_and_pipeline.py`: Pytest unit and ONNX integration tests.

## Virtual Environment Setup
```bash
python3 -m venv .venv
source .venv/bin/activate
pip install -r ml_tooling/requirements.txt
```

## Dataset Schema
Required columns in labeled feature CSV files (`data/`):
- `subject_id`: Unique participant identifier (used to keep validation folds subject-disjoint).
- `dominant_frequency_hz`: Peak Welch PSD frequency in 3.0 - 12.0 Hz (`Float32`, Hz).
- `tremor_band_power`: Integrated Welch PSD power in 3.0 - 8.0 Hz (`Float32`, `(m/s^2)^2`).
- `tremor_band_power_ratio`: Ratio of 3.0 - 8.0 Hz power to 0.5 - 12.0 Hz power (`Float32`, `[0, 1]`).
- `rms_acceleration`: RMS of 3 - 12 Hz filtered acceleration magnitude (`Float32`, `m/s^2`).
- `jerk`: RMS finite-difference derivative of filtered acceleration on the uniform 50 Hz grid (`Float32`, `m/s^3`).
- `spectral_entropy`: Normalized Shannon spectral entropy in 0.5 - 12.0 Hz (`Float32`, `[0, 1]`).
- `label`: Integer class label (2-class risk screening):
  - `0`: Control / Low Risk (Non-tremor rest, Healthy Controls, and voluntary exercises)
  - `1`: Elevated Tremor Risk (Clinician-verified active rhythmic tremor episodes)

## Running Ingestion, Benchmarks, Tests, and ONNX Export
```bash
# Build combined MONIPAR + PADS Healthy Controls dataset (16,860 windows, 104 subjects)
.venv/bin/python ml_tooling/ingest_monipar_and_pads.py

# Train, evaluate (subject-disjoint Stratified 5-Fold CV), and export ONNX
.venv/bin/python ml_tooling/train_and_evaluate.py --dataset data/tremor_vs_voluntary_features.csv --export-onnx --onnx-out app/src/main/assets/tremor_classifier.onnx

# Run Python ML & ONNX verification tests
.venv/bin/pytest -v ml_tooling/
```
