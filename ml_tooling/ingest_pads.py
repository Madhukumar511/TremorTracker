"""
PhysioNet PADS (Parkinson's Disease Smartwatch Dataset) Ingestion Pipeline
DOI: 10.13026/0w13-6t75, License: CC BY-NC-SA 4.0

Streams raw tri-axial accelerometer timeseries from open PhysioNet S3 repository:
- Healthy Controls across all 11 assessment tasks (Relaxed, RelaxedTask, StretchHold,
  LiftHold, HoldWeight, PointFinger, DrinkGlas, CrossArms, TouchIndex, TouchNose, Entrainment)
- Tremor-Dominant PD and Essential Tremor across resting/postural hold tasks for
  external clinical validation
- 100 Hz tri-axial acceleration in g converted to m/s^2 (9.80665 m/s^2 per g)
- Anti-aliasing 20 Hz Butterworth low-pass before resampling to uniform 50.0 Hz grid
- Per-axis 0.5 Hz high-pass drift removal (dx, dy, dz) preserving 0.5-3.0 Hz voluntary/gait context,
  plus per-axis 3-12 Hz Butterworth bandpass cascade (fx, fy, fz) eliminating gravity rectification
- Segmented into 5.0-second sliding windows with 50% overlap (2.5s step)
- Extracts exact 18-feature SO(3) rotation-invariant vector matching Android FeatureExtractor
"""

import urllib.request
import io
import os
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import numpy as np
import pandas as pd

BASE_S3_URL = "https://physionet-open.s3.amazonaws.com/parkinsons-disease-smartwatch/1.0.0"

FEATURE_NAMES_3AXIS = [
    "dominant_frequency_hz",
    "log_tremor_band_power",
    "log_low_band_power",
    "tremor_band_power_ratio",
    "core_band_power_ratio",
    "log_low_to_tremor_ratio",
    "rms_acceleration_3d",
    "rms_drift_3d",
    "jerk_3d",
    "spectral_entropy_broad",
    "spectral_entropy_tremor",
    "peak_prominence",
    "peak_sharpness",
    "spectral_flatness",
    "axis_polarization",
    "autocorr_peak_3d",
    "temporal_stationarity",
    "tremor_band_power",
]

PADS_HC_TASKS = [
    "Relaxed",
    "RelaxedTask",
    "StretchHold",
    "LiftHold",
    "HoldWeight",
    "PointFinger",
    "DrinkGlas",
    "CrossArms",
    "TouchIndex",
    "TouchNose",
    "Entrainment",
]
PADS_CLIN_TASKS = ["Relaxed", "RelaxedTask", "StretchHold", "HoldWeight"]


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

    def remove_gravity_and_drift(self, raw_signal):
        if len(raw_signal) == 0:
            return np.array([], dtype=np.float64)
        mean = float(np.mean(raw_signal))
        centered = raw_signal - mean
        self.drift_hp.reset()
        return self.drift_hp.filter(centered)

    def filter_tremor_band(self, drift_removed):
        if len(drift_removed) == 0:
            return np.array([], dtype=np.float64)
        self.stage1_hp.reset()
        self.stage2_lp.reset()
        high_passed = self.stage1_hp.filter(drift_removed)
        return self.stage2_lp.filter(high_passed)

    def process(self, raw_signal):
        drift_removed = self.remove_gravity_and_drift(raw_signal)
        return self.filter_tremor_band(drift_removed)


def process_3axis_stream(ax, ay, az, fs=50.0):
    """Per-axis gravity drift removal (0.5 Hz HPF) and 3-12 Hz tremor bandpass."""
    engine = ButterworthFilter(fs=fs, drift_cutoff=0.5, bp_low=3.0, bp_high=12.0)
    dx = engine.remove_gravity_and_drift(ax)
    fx = engine.filter_tremor_band(dx)
    dy = engine.remove_gravity_and_drift(ay)
    fy = engine.filter_tremor_band(dy)
    dz = engine.remove_gravity_and_drift(az)
    fz = engine.filter_tremor_band(dz)
    return dx, dy, dz, fx, fy, fz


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
    """Legacy 1D 6-feature helper kept for unit-test parity."""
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
        "spectral_entropy": float(entropy),
    }


def extract_3axis_window_features(dx_w, dy_w, dz_w, fx_w, fy_w, fz_w, fs=50.0):
    """
    Extracts the 18 SO(3) rotation-invariant 3-axis features matching Android FeatureExtractor.
    """
    freqs, px_d = compute_psd(dx_w, fs=fs)
    _, py_d = compute_psd(dy_w, fs=fs)
    _, pz_d = compute_psd(dz_w, fs=fs)
    psd_d = px_d + py_d + pz_d

    _, px_f = compute_psd(fx_w, fs=fs)
    _, py_f = compute_psd(fy_w, fs=fs)
    _, pz_f = compute_psd(fz_w, fs=fs)
    psd_f = px_f + py_f + pz_f

    dom_freq = find_dominant_frequency(freqs, psd_f, 3.0, 12.0)
    p_low = integrate_band_power(freqs, psd_d, 0.5, 3.0)
    p_tremor = integrate_band_power(freqs, psd_d, 3.0, 8.0)
    p_core = integrate_band_power(freqs, psd_d, 3.5, 6.5)
    p_high = integrate_band_power(freqs, psd_d, 8.0, 12.0)
    p_tot = p_low + p_tremor + p_high

    ratio_true = float(np.clip(p_tremor / p_tot if p_tot > 0 else 0.0, 0.0, 1.0))
    ratio_core = float(np.clip(p_core / p_tot if p_tot > 0 else 0.0, 0.0, 1.0))
    log_low_to_tremor = float(np.log1p(p_low / max(p_tremor, 1e-9)))

    rms_3d = float(np.sqrt(np.mean(fx_w**2 + fy_w**2 + fz_w**2)))
    rms_drift = float(np.sqrt(np.mean(dx_w**2 + dy_w**2 + dz_w**2)))
    jerk_3d = float(np.sqrt(np.mean(
        ((fx_w[1:] - fx_w[:-1]) * fs)**2 +
        ((fy_w[1:] - fy_w[:-1]) * fs)**2 +
        ((fz_w[1:] - fz_w[:-1]) * fs)**2
    )))

    ent_broad = compute_spectral_entropy(freqs, psd_d, 0.5, 12.0)
    ent_tremor = compute_spectral_entropy(freqs, psd_f, 3.0, 12.0)

    mask_all = (freqs >= 0.5) & (freqs <= 12.0)
    mask_3_12 = (freqs >= 3.0) & (freqs <= 12.0)
    peak_psd = float(np.max(psd_d[mask_3_12])) if np.any(mask_3_12) else 0.0
    med_psd = float(np.median(psd_d[mask_all])) if np.any(mask_all) else 0.0
    peak_prom = float(np.log1p(peak_psd / max(med_psd, 1e-9)))

    p_peak_band = integrate_band_power(freqs, psd_f, max(3.0, dom_freq - 0.8), min(12.0, dom_freq + 0.8))
    p_f_total = integrate_band_power(freqs, psd_f, 3.0, 12.0)
    peak_sharpness = float(np.clip(p_peak_band / p_f_total if p_f_total > 1e-12 else 0.0, 0.0, 1.0))

    bins_3_12 = np.maximum(psd_f[mask_3_12], 1e-15)
    if np.any(mask_3_12) and np.mean(bins_3_12) > 1e-12:
        flatness = float(np.clip(np.exp(np.mean(np.log(bins_3_12))) / np.mean(bins_3_12), 0.0, 1.0))
    else:
        flatness = 1.0

    m_mat = np.column_stack([fx_w, fy_w, fz_w])
    eigvals = np.linalg.eigvalsh((m_mat.T @ m_mat) / len(fx_w))
    s_eig = float(np.sum(eigvals))
    axis_pol = float(np.clip(eigvals[-1] / s_eig if s_eig > 1e-12 else 0.3333, 0.0, 1.0))

    e_total = float(np.sum(fx_w**2 + fy_w**2 + fz_w**2))
    if e_total > 1e-12:
        lag_min = max(1, int(round(fs / 8.5)))
        lag_max = min(len(fx_w) - 2, int(round(fs / 3.0)))
        if lag_max >= lag_min:
            best_ac = max(
                (float(np.dot(fx_w[:-lag], fx_w[lag:]) + np.dot(fy_w[:-lag], fy_w[lag:]) + np.dot(fz_w[:-lag], fz_w[lag:])) / e_total)
                for lag in range(lag_min, lag_max + 1)
            )
            ac_peak = float(np.clip(best_ac, -1.0, 1.0))
        else:
            ac_peak = 0.0
    else:
        ac_peak = 0.0

    mid = len(fx_w) // 2
    e1 = float(np.mean(fx_w[:mid]**2 + fy_w[:mid]**2 + fz_w[:mid]**2))
    e2 = float(np.mean(fx_w[mid:]**2 + fy_w[mid:]**2 + fz_w[mid:]**2))
    hi = max(e1, e2)
    stationarity = float(np.clip(min(e1, e2) / hi if hi > 1e-12 else 1.0, 0.0, 1.0))

    return {
        "dominant_frequency_hz": float(dom_freq),
        "log_tremor_band_power": float(np.log1p(p_tremor * 1000.0)),
        "log_low_band_power": float(np.log1p(p_low * 1000.0)),
        "tremor_band_power_ratio": ratio_true,
        "core_band_power_ratio": ratio_core,
        "log_low_to_tremor_ratio": log_low_to_tremor,
        "rms_acceleration_3d": rms_3d,
        "rms_drift_3d": rms_drift,
        "jerk_3d": jerk_3d,
        "spectral_entropy_broad": float(ent_broad),
        "spectral_entropy_tremor": float(ent_tremor),
        "peak_prominence": peak_prom,
        "peak_sharpness": peak_sharpness,
        "spectral_flatness": flatness,
        "axis_polarization": axis_pol,
        "autocorr_peak_3d": ac_peak,
        "temporal_stationarity": stationarity,
        "tremor_band_power": float(p_tremor),
    }


def download_file_list(dest_csv="data/external/pads_file_list.csv"):
    if os.path.isfile(dest_csv):
        return pd.read_csv(dest_csv)
    url = f"{BASE_S3_URL}/preprocessed/file_list.csv"
    req = urllib.request.Request(url, headers={"User-Agent": "TremorTracker-ML/1.0"})
    with urllib.request.urlopen(req, timeout=15) as resp:
        df = pd.read_csv(io.BytesIO(resp.read()))
    os.makedirs(os.path.dirname(os.path.abspath(dest_csv)), exist_ok=True)
    df.to_csv(dest_csv, index=False)
    return df


def download_timeseries(subject_id, task, wrist):
    url = f"{BASE_S3_URL}/movement/timeseries/{subject_id}_{task}_{wrist}.txt"
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "TremorTracker-ML/1.0"})
        with urllib.request.urlopen(req, timeout=12) as resp:
            content = resp.read().decode("utf-8").strip()
            if not content:
                return None
            lines = content.split("\n")
            return np.array([[float(v) for v in l.split(",")] for l in lines], dtype=np.float64)
    except Exception:
        return None


def resample_3axis_timeseries(data, target_fs=50.0):
    """Resamples (N, >=4) raw timeseries (t, ax_g, ay_g, az_g, ...) onto uniform 50 Hz m/s^2 grid."""
    if data is None or len(data) < 100:
        return None
    t = data[:, 0].astype(np.float64)
    if np.any(np.diff(t) <= 0):
        idx = np.argsort(t)
        t = t[idx]
        data = data[idx]

    acc = data[:, 1:4].astype(np.float64) * 9.80665
    dt_med = float(np.median(np.diff(t)))
    fs_nat = 1.0 / dt_med if dt_med > 0 else target_fs
    if fs_nat > 60.0:
        lp = BiquadFilter.create_lowpass(20.0, fs_nat)
        for ax_i in range(3):
            m0 = float(np.mean(acc[:, ax_i]))
            acc[:, ax_i] = lp.filter(acc[:, ax_i] - m0) + m0

    t_start, t_end = t[0], t[-1]
    duration = t_end - t_start
    if duration < 5.0:
        return None

    n_samples = int(np.floor(duration * target_fs + 1e-9)) + 1
    uniform_t = np.linspace(t_start, t_start + (n_samples - 1) / target_fs, n_samples)
    ax = np.interp(uniform_t, t, acc[:, 0])
    ay = np.interp(uniform_t, t, acc[:, 1])
    az = np.interp(uniform_t, t, acc[:, 2])
    return np.column_stack([ax, ay, az]).astype(np.float32)


def process_subject_timeseries(data, filter_engine, target_fs=50.0, window_sec=5.0, step_sec=2.5):
    """
    Processes (N, >=4) timeseries in g using the 3-axis SO(3)-invariant DSP pipeline.
    Returns list of 18-feature dictionaries per 5s window.
    """
    acc50 = resample_3axis_timeseries(data, target_fs=target_fs)
    if acc50 is None:
        return []
    ax, ay, az = acc50[:, 0].astype(np.float64), acc50[:, 1].astype(np.float64), acc50[:, 2].astype(np.float64)
    dx, dy, dz, fx, fy, fz = process_3axis_stream(ax, ay, az, fs=target_fs)

    window_samples = int(round(window_sec * target_fs))
    step_samples = int(round(step_sec * target_fs))
    windows_features = []
    start = 0
    while start + window_samples <= len(fx):
        feat = extract_3axis_window_features(
            dx[start : start + window_samples],
            dy[start : start + window_samples],
            dz[start : start + window_samples],
            fx[start : start + window_samples],
            fy[start : start + window_samples],
            fz[start : start + window_samples],
            fs=target_fs,
        )
        windows_features.append(feat)
        start += step_samples
    return windows_features


def ensure_pads_cache(
    cache_npz="data/external/pads_3axis_50hz.npz",
    max_workers=20,
):
    if os.path.isfile(cache_npz):
        return cache_npz
    fl = download_file_list()
    jobs = []
    for _, row in fl.iterrows():
        sid = f"{int(row['id']):03d}"
        cond = str(row["condition"])
        comm = str(row["disease_comment"])
        if cond == "Healthy":
            grp, tasks = "PADS_HC", PADS_HC_TASKS
        elif "tremordominant" in comm.lower():
            grp, tasks = "PADS_TD", PADS_CLIN_TASKS
        elif cond == "Essential Tremor":
            grp, tasks = "PADS_ET", PADS_CLIN_TASKS
        else:
            continue
        for task in tasks:
            for wrist in ["LeftWrist", "RightWrist"]:
                jobs.append((sid, grp, task, wrist))

    print(f"[*] Caching {len(jobs)} PADS 3-axis recordings to {cache_npz}...")

    def fetch_job(j):
        sid, grp, task, wrist = j
        raw = download_timeseries(sid, task, wrist)
        acc50 = resample_3axis_timeseries(raw, target_fs=50.0)
        if acc50 is None:
            return None
        return (sid, grp, task, wrist, acc50)

    results = []
    with ThreadPoolExecutor(max_workers=max_workers) as ex:
        for res in ex.map(fetch_job, jobs):
            if res is not None:
                results.append(res)

    sids = np.array([r[0] for r in results])
    grps = np.array([r[1] for r in results])
    tasks_a = np.array([r[2] for r in results])
    wrists_a = np.array([r[3] for r in results])
    lengths = np.array([len(r[4]) for r in results], dtype=np.int32)
    packed = np.vstack([r[4] for r in results]).astype(np.float32)
    os.makedirs(os.path.dirname(os.path.abspath(cache_npz)), exist_ok=True)
    np.savez_compressed(cache_npz, sids=sids, grps=grps, tasks=tasks_a, wrists=wrists_a, lengths=lengths, accel=packed)
    return cache_npz


def extract_pads_from_cache(cache_npz="data/external/pads_3axis_50hz.npz"):
    ensure_pads_cache(cache_npz)
    pz = np.load(cache_npz)
    sids_p, grps_p, tasks_p, wrists_p, lengths_p, accel_p = (
        pz["sids"], pz["grps"], pz["tasks"], pz["wrists"], pz["lengths"], pz["accel"]
    )
    hc_rows = []
    clin_rows = []
    offset = 0
    for i in range(len(lengths_p)):
        L = int(lengths_p[i])
        seg = accel_p[offset : offset + L]
        offset += L
        if L < 250:
            continue
        sid = f"{grps_p[i]}_{sids_p[i]}"
        grp = str(grps_p[i])
        task = str(tasks_p[i])
        wrist = str(wrists_p[i])
        dx, dy, dz, fx, fy, fz = process_3axis_stream(
            seg[:, 0].astype(np.float64),
            seg[:, 1].astype(np.float64),
            seg[:, 2].astype(np.float64),
            fs=50.0,
        )
        s = 0
        w_idx = 0
        while s + 250 <= L:
            feats = extract_3axis_window_features(
                dx[s : s + 250], dy[s : s + 250], dz[s : s + 250],
                fx[s : s + 250], fy[s : s + 250], fz[s : s + 250],
                fs=50.0,
            )
            if grp == "PADS_HC":
                feats.update({
                    "subject_id": sid,
                    "source": "PADS_HC",
                    "task": task,
                    "wrist": wrist,
                    "window_idx": w_idx,
                    "severity": 0,
                    "label": 0,
                })
                hc_rows.append(feats)
            else:
                feats.update({
                    "subject_id": sid,
                    "group": grp,
                    "task": task,
                    "wrist": wrist,
                    "window_idx": w_idx,
                })
                clin_rows.append(feats)
            w_idx += 1
            s += 125
    return pd.DataFrame(hc_rows), pd.DataFrame(clin_rows)


def ingest_pads_cohort(n_subjects_per_class=None, output_csv="data/pads_features.csv", max_workers=16):
    os.makedirs(os.path.dirname(os.path.abspath(output_csv)), exist_ok=True)
    hc_df, clin_df = extract_pads_from_cache()
    clin_df["source"] = clin_df["group"]
    clin_df["severity"] = 1
    clin_df["label"] = 1
    combined = pd.concat([hc_df, clin_df], ignore_index=True)
    combined.to_csv(output_csv, index=False)
    return combined


def ensure_pads_clinical_pool_cache(
    base_cache_npz="data/external/pads_3axis_50hz.npz",
    pool_cache_npz="data/external/pads_clinical_pool_50hz.npz",
    max_workers=28,
):
    """
    Caches the remaining uncached PhysioNet PADS clinical patients (Parkinson's mixed/akinetic-rigid,
    Other Movement Disorders, Atypical Parkinsonism, Multiple Sclerosis) across all 11 tasks
    into a separate Teacher-distillation pool, strictly excluding all subjects already in base_cache_npz
    (Healthy Controls + external PADS_TD / PADS_ET test cohort) to guarantee zero evaluation leakage.
    """
    if os.path.isfile(pool_cache_npz):
        return pool_cache_npz

    fl = download_file_list()
    excluded_sids = set()
    if os.path.isfile(base_cache_npz):
        base_pz = np.load(base_cache_npz, allow_pickle=True)
        excluded_sids = {int(x) for x in base_pz["sids"]}

    jobs = []
    for _, row in fl.iterrows():
        raw_id = int(row["id"])
        if raw_id in excluded_sids:
            continue
        sid = f"{raw_id:03d}"
        cond = str(row["condition"])
        comm = str(row.get("disease_comment", ""))
        for task in PADS_HC_TASKS:
            for wrist in ["LeftWrist", "RightWrist"]:
                jobs.append((sid, cond, comm, task, wrist))

    print(f"[*] Downloading & resampling {len(jobs)} recordings across uncached PADS clinical cohorts...", flush=True)

    def fetch_job(j):
        sid, cond, comm, task, wrist = j
        raw = download_timeseries(sid, task, wrist)
        acc50 = resample_3axis_timeseries(raw, target_fs=50.0)
        if acc50 is None:
            return None
        return (sid, cond, comm, task, wrist, acc50)

    results = []
    with ThreadPoolExecutor(max_workers=max_workers) as ex:
        for idx, res in enumerate(ex.map(fetch_job, jobs), start=1):
            if res is not None:
                results.append(res)
            if idx % 1000 == 0 or idx == len(jobs):
                print(f"    ... processed {idx}/{len(jobs)} S3 jobs ({len(results)} valid recordings)", flush=True)

    sids = np.array([r[0] for r in results])
    conds = np.array([r[1] for r in results])
    comms = np.array([r[2] for r in results])
    tasks_a = np.array([r[3] for r in results])
    wrists_a = np.array([r[4] for r in results])
    lengths = np.array([len(r[5]) for r in results], dtype=np.int32)
    packed = np.vstack([r[5] for r in results]).astype(np.float32)
    os.makedirs(os.path.dirname(os.path.abspath(pool_cache_npz)), exist_ok=True)
    np.savez_compressed(
        pool_cache_npz,
        sids=sids,
        conditions=conds,
        comments=comms,
        tasks=tasks_a,
        wrists=wrists_a,
        lengths=lengths,
        accel=packed,
    )
    print(f"[SUCCESS] Cached {len(results)} PADS recordings across {len(set(sids))} subjects -> {pool_cache_npz}", flush=True)
    return pool_cache_npz


def extract_pads_clinical_pool_features(
    pool_cache_npz="data/external/pads_clinical_pool_50hz.npz",
    out_csv="data/external/pads_clinical_pool_3axis_features.csv",
):
    ensure_pads_clinical_pool_cache(pool_cache_npz=pool_cache_npz)
    if os.path.isfile(out_csv):
        return pd.read_csv(out_csv)

    pz = np.load(pool_cache_npz, allow_pickle=True)
    sids_p = pz["sids"]
    conds_p = pz["conditions"]
    comms_p = pz["comments"]
    tasks_p = pz["tasks"]
    wrists_p = pz["wrists"]
    lengths_p = pz["lengths"]
    accel_p = pz["accel"]

    rows = []
    offset = 0
    for i in range(len(lengths_p)):
        L = int(lengths_p[i])
        seg = accel_p[offset : offset + L]
        offset += L
        if L < 250:
            continue
        sid = f"PADS_POOL_{sids_p[i]}"
        cond = str(conds_p[i])
        comm = str(comms_p[i])
        task = str(tasks_p[i])
        wrist = str(wrists_p[i])
        dx, dy, dz, fx, fy, fz = process_3axis_stream(
            seg[:, 0].astype(np.float64),
            seg[:, 1].astype(np.float64),
            seg[:, 2].astype(np.float64),
            fs=50.0,
        )
        s = 0
        w_idx = 0
        while s + 250 <= L:
            feats = extract_3axis_window_features(
                dx[s : s + 250], dy[s : s + 250], dz[s : s + 250],
                fx[s : s + 250], fy[s : s + 250], fz[s : s + 250],
                fs=50.0,
            )
            feats.update({
                "subject_id": sid,
                "condition": cond,
                "disease_comment": comm,
                "task": task,
                "wrist": wrist,
                "window_idx": w_idx,
            })
            rows.append(feats)
            w_idx += 1
            s += 125

    df = pd.DataFrame(rows)
    os.makedirs(os.path.dirname(os.path.abspath(out_csv)), exist_ok=True)
    df.to_csv(out_csv, index=False)
    return df


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Ingest PhysioNet PADS 3-axis cohort features.")
    parser.add_argument("--output", default="data/pads_features.csv", help="Output CSV path")
    parser.add_argument("--workers", type=int, default=16, help="Download worker threads")
    parser.add_argument("--cache-clinical-pool", action="store_true", help="Cache remaining 308 PADS clinical subjects for Teacher distillation")
    args = parser.parse_args()
    if args.cache_clinical_pool:
        pool_df = extract_pads_clinical_pool_features()
        print(f"[SUCCESS] Extracted {len(pool_df)} clinical pool windows across {pool_df['subject_id'].nunique()} subjects.")
    else:
        ingest_pads_cohort(output_csv=args.output, max_workers=args.workers)
