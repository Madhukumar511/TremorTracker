"""
PhysioNet PADS (Parkinson's Disease Smartwatch Dataset) Ingestion Pipeline
DOI: 10.13026/0w13-6t75, License: CC BY-NC-SA 4.0

Streams raw tri-axial accelerometer timeseries from open PhysioNet S3 repository:
- Tasks: 'Relaxed' (rest tremor) and 'StretchHold' (postural tremor)
- 100 Hz tri-axial acceleration in g, converted to m/s^2 (9.80665 m/s^2 per g)
- Magnitude computed, resampled to uniform 50.0 Hz grid (matching Android TimestampResampler)
- Filtered through 0.5 Hz highpass drift and 3-12 Hz Butterworth cascade (matching Android DSP)
- Segmented into 5.0-second sliding windows with 50% overlap (2.5s step)
- Extracts exact 6-feature vector matching Android contract:
  1. dominant_frequency_hz [3-12 Hz]
  2. tremor_band_power (3-8 Hz power)
  3. tremor_band_power_ratio (3-8 Hz / 0.5-12 Hz)
  4. rms_acceleration
  5. jerk
  6. spectral_entropy
- Ground truth labels from clinical assessment:
  0: Control / Low Risk (Healthy controls)
  1: Elevated Tremor Risk (Parkinson's Disease cohort)
"""

import urllib.request
import io
import os
import json
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import numpy as np
import pandas as pd

BASE_S3_URL = "https://physionet-open.s3.amazonaws.com/parkinsons-disease-smartwatch/1.0.0"


class BiquadFilter:
    def __init__(self, b0, b1, b2, a1, a2):
        self.b0 = float(b0)
        self.b1 = float(b1)
        self.b2 = float(b2)
        self.a1 = float(a1)
        self.a2 = float(a2)
        self.z1 = 0.0
        self.z2 = 0.0

    def process(self, x):
        y = self.b0 * x + self.z1
        self.z1 = self.b1 * x - self.a1 * y + self.z2
        self.z2 = self.b2 * x - self.a2 * y
        return y

    def filter(self, x_arr):
        self.reset()
        y_arr = np.empty_like(x_arr, dtype=np.float64)
        for i in range(len(x_arr)):
            y_arr[i] = self.process(float(x_arr[i]))
        return y_arr

    def reset(self):
        self.z1 = 0.0
        self.z2 = 0.0

    @classmethod
    def create_lowpass(cls, cutoff_hz, fs):
        k = np.tan(np.pi * cutoff_hz / fs)
        k2 = k * k
        sqrt2 = 1.4142135623730951
        norm = 1.0 / (1.0 + sqrt2 * k + k2)
        b0 = k2 * norm
        b1 = 2.0 * b0
        b2 = b0
        a1 = 2.0 * (k2 - 1.0) * norm
        a2 = (1.0 - sqrt2 * k + k2) * norm
        return cls(b0, b1, b2, a1, a2)

    @classmethod
    def create_highpass(cls, cutoff_hz, fs):
        k = np.tan(np.pi * cutoff_hz / fs)
        k2 = k * k
        sqrt2 = 1.4142135623730951
        norm = 1.0 / (1.0 + sqrt2 * k + k2)
        b0 = 1.0 * norm
        b1 = -2.0 * b0
        b2 = b0
        a1 = 2.0 * (k2 - 1.0) * norm
        a2 = (1.0 - sqrt2 * k + k2) * norm
        return cls(b0, b1, b2, a1, a2)


class ButterworthFilter:
    def __init__(self, fs=50.0, drift_cutoff=0.5, bp_low=3.0, bp_high=12.0):
        self.fs = fs
        self.drift_hp = BiquadFilter.create_highpass(drift_cutoff, fs)
        self.stage1_hp = BiquadFilter.create_highpass(bp_low, fs)
        self.stage2_lp = BiquadFilter.create_lowpass(bp_high, fs)

    def process(self, raw_signal):
        if len(raw_signal) == 0:
            return np.array([], dtype=np.float64)
        mean = float(np.mean(raw_signal))
        centered = raw_signal - mean
        self.drift_hp.reset()
        drift_removed = self.drift_hp.filter(centered)
        self.stage1_hp.reset()
        self.stage2_lp.reset()
        high_passed = self.stage1_hp.filter(drift_removed)
        return self.stage2_lp.filter(high_passed)


def compute_psd(signal, fs=50.0, segment_duration=2.0):
    n = len(signal)
    if n < 2:
        return np.array([]), np.array([])
    segment_len = max(16, min(n, int(round(segment_duration * fs))))
    step = max(1, int(round(segment_len * 0.5)))
    n_fft = 128
    while n_fft < max(segment_len, 128):
        n_fft *= 2

    denom = max(1, segment_len - 1)
    hann = 0.5 * (1.0 - np.cos(2.0 * np.pi * np.arange(segment_len) / denom))
    s2 = np.sum(hann ** 2)
    if s2 <= 0:
        s2 = 1.0

    num_bins = (n_fft // 2) + 1
    psd_sum = np.zeros(num_bins, dtype=np.float64)
    count = 0
    start = 0
    while start + segment_len <= n:
        sub = signal[start : start + segment_len] * hann
        fft_vals = np.fft.rfft(sub, n=n_fft)
        mag_sq = np.abs(fft_vals) ** 2
        scale = 2.0 / (fs * s2)
        mag_sq *= scale
        mag_sq[0] *= 0.5
        mag_sq[-1] *= 0.5
        psd_sum += mag_sq
        count += 1
        start += step

    if count == 0:
        return np.array([]), np.array([])
    psd = psd_sum / count
    freqs = np.fft.rfftfreq(n_fft, d=1.0 / fs)
    return freqs, psd


def find_dominant_frequency(freqs, psd, f_min=3.0, f_max=12.0):
    mask = (freqs >= f_min) & (freqs <= f_max)
    if not np.any(mask):
        return f_min
    peak_idx = np.argmax(psd[mask])
    return float(freqs[mask][peak_idx])


def integrate_band_power(freqs, psd, f_min, f_max):
    if len(freqs) < 2 or len(psd) < 2:
        return 0.0
    total = 0.0
    for i in range(len(freqs) - 1):
        f0, f1 = freqs[i], freqs[i + 1]
        o_start = max(f0, f_min)
        o_end = min(f1, f_max)
        if o_start < o_end:
            df = o_end - o_start
            alpha0 = (o_start - f0) / (f1 - f0) if f1 > f0 else 0.0
            alpha1 = (o_end - f0) / (f1 - f0) if f1 > f0 else 1.0
            p0 = psd[i] + alpha0 * (psd[i + 1] - psd[i])
            p1 = psd[i] + alpha1 * (psd[i + 1] - psd[i])
            total += 0.5 * (p0 + p1) * df
    return max(0.0, float(total))


def compute_spectral_entropy(freqs, psd, f_min=0.5, f_max=12.0):
    mask = (freqs >= f_min) & (freqs <= f_max)
    band_powers = psd[mask]
    sum_p = np.sum(band_powers)
    if len(band_powers) <= 1 or sum_p <= 1e-12:
        return 0.0
    probs = band_powers / sum_p
    pos = probs > 0
    entropy = -np.sum(probs[pos] * np.log(probs[pos]))
    max_entropy = np.log(len(band_powers))
    if max_entropy <= 0:
        return 0.0
    return float(np.clip(entropy / max_entropy, 0.0, 1.0))


def extract_window_features(window_sig, fs=50.0):
    n = len(window_sig)
    rms_acc = float(np.sqrt(np.mean(window_sig ** 2)))
    diffs = (window_sig[1:] - window_sig[:-1]) * fs
    jerk_rms = float(np.sqrt(np.mean(diffs ** 2)))

    freqs, psd = compute_psd(window_sig, fs=fs)
    dom_freq = find_dominant_frequency(freqs, psd, 3.0, 12.0)
    tremor_power = integrate_band_power(freqs, psd, 3.0, 8.0)
    total_power = integrate_band_power(freqs, psd, 0.5, 12.0)
    ratio = tremor_power / total_power if total_power > 0 else 0.0
    entropy = compute_spectral_entropy(freqs, psd, 0.5, 12.0)

    return {
        "dominant_frequency_hz": float(dom_freq),
        "tremor_band_power": float(tremor_power),
        "tremor_band_power_ratio": float(np.clip(ratio, 0.0, 1.0)),
        "rms_acceleration": float(rms_acc),
        "jerk": float(jerk_rms),
        "spectral_entropy": float(entropy)
    }


def download_file_list():
    url = f"{BASE_S3_URL}/preprocessed/file_list.csv"
    req = urllib.request.Request(url, headers={"User-Agent": "TremorTracker-ML/1.0"})
    with urllib.request.urlopen(req, timeout=15) as resp:
        return pd.read_csv(io.BytesIO(resp.read()))


def download_timeseries(subject_id, task, wrist):
    # Subject IDs are 3-digit strings, e.g. "001"
    url = f"{BASE_S3_URL}/movement/timeseries/{subject_id}_{task}_{wrist}.txt"
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "TremorTracker-ML/1.0"})
        with urllib.request.urlopen(req, timeout=10) as resp:
            content = resp.read().decode("utf-8").strip()
            if not content:
                return None
            lines = content.split("\n")
            data = np.array([[float(v) for v in l.split(",")] for l in lines], dtype=np.float64)
            return data
    except Exception as e:
        return None


def process_subject_timeseries(data, filter_engine, target_fs=50.0, window_sec=5.0, step_sec=2.5):
    """
    Takes (N, 7) raw timeseries:
    data[:, 0] is timestamp in seconds
    data[:, 1:4] is accelerometer X, Y, Z in g
    """
    if data is None or len(data) < 100:
        return []

    t = data[:, 0]
    # Check monotonicity
    if np.any(np.diff(t) <= 0):
        # Sort by timestamp
        idx = np.argsort(t)
        t = t[idx]
        data = data[idx]

    # Convert g to m/s^2 (1 g = 9.80665 m/s^2)
    accel_ms2 = data[:, 1:4] * 9.80665
    mag = np.linalg.norm(accel_ms2, axis=1)

    # Resample to uniform 50.0 Hz grid
    t_start = t[0]
    t_end = t[-1]
    duration = t_end - t_start
    if duration < window_sec:
        return []

    n_samples = int(np.floor(duration * target_fs + 1e-9)) + 1
    uniform_t = np.linspace(t_start, t_start + (n_samples - 1) / target_fs, n_samples)
    uniform_mag = np.interp(uniform_t, t, mag)

    # Apply Butterworth drift + bandpass filter
    filtered_mag = filter_engine.process(uniform_mag)

    # Window into 5.0s segments (250 samples) with 2.5s step (125 samples)
    window_samples = int(round(window_sec * target_fs))
    step_samples = int(round(step_sec * target_fs))

    windows_features = []
    start = 0
    while start + window_samples <= len(filtered_mag):
        w_sig = filtered_mag[start : start + window_samples]
        feat = extract_window_features(w_sig, fs=target_fs)
        windows_features.append(feat)
        start += step_samples

    return windows_features


def _ingest_single_subject(args):
    sid, cond, label, target_fs, window_sec, step_sec = args
    filter_engine = ButterworthFilter(fs=target_fs, drift_cutoff=0.5, bp_low=3.0, bp_high=12.0)
    tasks = ["Relaxed", "StretchHold"]
    wrists = ["LeftWrist", "RightWrist"]
    subj_records = []
    for task in tasks:
        for wrist in wrists:
            ts_data = download_timeseries(sid, task, wrist)
            if ts_data is not None:
                feats_list = process_subject_timeseries(
                    ts_data, filter_engine, target_fs=target_fs, window_sec=window_sec, step_sec=step_sec
                )
                for w_idx, feat in enumerate(feats_list):
                    subj_records.append({
                        "subject_id": sid,
                        "condition": cond,
                        "task": task,
                        "wrist": wrist,
                        "window_idx": w_idx,
                        "dominant_frequency_hz": feat["dominant_frequency_hz"],
                        "tremor_band_power": feat["tremor_band_power"],
                        "tremor_band_power_ratio": feat["tremor_band_power_ratio"],
                        "rms_acceleration": feat["rms_acceleration"],
                        "jerk": feat["jerk"],
                        "spectral_entropy": feat["spectral_entropy"],
                        "label": label,
                    })
    return sid, cond, subj_records


def ingest_pads_cohort(n_subjects_per_class=None, output_csv="data/pads_features.csv", max_workers=12):
    os.makedirs(os.path.dirname(output_csv), exist_ok=True)
    print("Fetching PADS subject manifest from PhysioNet...")
    file_list = download_file_list()

    hc_df = file_list[file_list["condition"] == "Healthy"].copy()
    pd_df = file_list[file_list["condition"] == "Parkinson's"].copy()

    print(f"Total available: {len(hc_df)} Healthy Controls, {len(pd_df)} Parkinson's patients.")

    if n_subjects_per_class is not None:
        hc_selected = hc_df.head(n_subjects_per_class)
        pd_selected = pd_df.head(n_subjects_per_class)
    else:
        hc_selected = hc_df
        pd_selected = pd_df

    selected_subjects = []
    for _, row in hc_selected.iterrows():
        sid = f"{int(row['id']):03d}"
        selected_subjects.append((sid, "Healthy", 0))

    for _, row in pd_selected.iterrows():
        sid = f"{int(row['id']):03d}"
        selected_subjects.append((sid, "Parkinson's", 1))

    print(f"Ingesting cohort of {len(selected_subjects)} subjects ({len(hc_selected)} HC, {len(pd_selected)} PD) with {max_workers} workers...")

    work_items = [(sid, cond, label, 50.0, 5.0, 2.5) for sid, cond, label in selected_subjects]
    results_by_sid = {}

    with ThreadPoolExecutor(max_workers=max_workers) as executor:
        futures = {executor.submit(_ingest_single_subject, item): item[0] for item in work_items}
        completed = 0
        for fut in as_completed(futures):
            sid, cond, subj_records = fut.result()
            results_by_sid[sid] = (cond, subj_records)
            completed += 1
            if completed % 25 == 0 or completed == len(work_items):
                print(f"  Progress: {completed}/{len(work_items)} subjects processed...")

    records = []
    successful_subjects = set()
    for sid, cond, _ in selected_subjects:
        _, subj_records = results_by_sid[sid]
        if subj_records:
            successful_subjects.add(sid)
            records.extend(subj_records)

    df_out = pd.DataFrame(records)
    df_out.to_csv(output_csv, index=False)
    print(f"\nIngestion Complete!")
    print(f"Saved {len(df_out)} feature windows across {len(successful_subjects)} subjects to {output_csv}.")
    print("Class distribution (windows):")
    print(df_out["label"].value_counts())
    print("Class distribution (subjects):")
    print(df_out.groupby("label")["subject_id"].nunique())
    return df_out


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Ingest PhysioNet PADS cohort features.")
    parser.add_argument("--n-per-class", type=int, default=None, help="Limit subjects per class (default: all)")
    parser.add_argument("--output", default="data/pads_features.csv", help="Output CSV path")
    parser.add_argument("--workers", type=int, default=12, help="Download worker threads")
    args = parser.parse_args()
    ingest_pads_cohort(n_subjects_per_class=args.n_per_class, output_csv=args.output, max_workers=args.workers)
