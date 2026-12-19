#!/usr/bin/env python3
"""
Builds the 3-axis SO(3) rotation-invariant tremor vs. voluntary motion dataset from:
1. MONIPAR Database (Zenodo 8104853, 25 distinct subjects: 7 Healthy Controls + 18 PD
   subjects across 8 exercises with per-sample clinician MDS-UPDRS tremor labels).
2. PhysioNet PADS Healthy Controls (DOI: 10.13026/0w13-6t75, 79 Healthy Control subjects
   across ALL 11 tasks: Relaxed, RelaxedTask, StretchHold, LiftHold, HoldWeight,
   PointFinger, DrinkGlas, CrossArms, TouchIndex, TouchNose, Entrainment).
3. PhysioNet PADS Clinical Tremor-Dominant PD (37 subjects) & Essential Tremor (28 subjects)
   saved separately to data/external/pads_clin_3axis_features.csv for external generalization testing.
4. Training-only augmentation & smartphone-domain boundary pool saved to
   data/augmented_train_features.csv, strictly tagged with source subject_id so CV splits
   never leak augmented windows of held-out validation subjects.
"""

import os
import sys
import urllib.request
import numpy as np
import pandas as pd
import scipy.io

sys.path.insert(0, os.path.dirname(__file__))
from ingest_pads import (
    FEATURE_NAMES_3AXIS,
    extract_3axis_window_features,
    extract_pads_from_cache,
    process_3axis_stream,
)

MONIPAR_ZENODO_BASE = "https://zenodo.org/api/records/8104853/files"
MONIPAR_FILES = [
    "MONIPAR_HEALTHYCONTROL.mat",
    "MONIPAR_PD_SUPERVISED.mat",
    "MONIPAR_PD_SUPERVISED_TREMOR_LABEL.mat",
    "MONIPAR_PD_REMOTE.mat",
    "MONIPAR_PD_REMOTE_TREMOR_LABEL.mat",
]


def ensure_monipar_downloaded(monipar_dir: str = "data/external/monipar"):
    os.makedirs(monipar_dir, exist_ok=True)
    for fname in MONIPAR_FILES:
        dest = os.path.join(monipar_dir, fname)
        if not os.path.exists(dest) or os.path.getsize(dest) == 0:
            print(f"[*] Downloading {fname} from Zenodo 8104853...")
            urllib.request.urlretrieve(f"{MONIPAR_ZENODO_BASE}/{fname}/content", dest)


def extract_monipar_and_raw_windows(monipar_dir: str = "data/external/monipar", target_fs: float = 50.0):
    ensure_monipar_downloaded(monipar_dir)

    hc = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_HEALTHYCONTROL.mat"))["HEALTHYCONTROL_RAWDATA"]
    sup = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_PD_SUPERVISED.mat"))["SUPERVISED_RAWDATA"]
    sup_lbl = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_PD_SUPERVISED_TREMOR_LABEL.mat"))["SUPERVISED_TREMOR_LABEL"]
    rem = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_PD_REMOTE.mat"))["REMOTE_RAWDATA"]
    rem_lbl = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_PD_REMOTE_TREMOR_LABEL.mat"))["REMOTE_TREMOR_LABEL"]

    window_samples = int(round(5.0 * target_fs))
    step_samples = int(round(2.5 * target_fs))

    rows = []
    raw_pos_by_sid = {}
    raw_hard_neg_by_sid = {}

    sources = [
        (hc, None, "MON_HC", True),
        (sup, sup_lbl, "MON_SUP", False),
        (rem, rem_lbl, "MON_REM", False),
    ]

    for mat, lmat, prefix, is_hc in sources:
        for r in range(mat.shape[0]):
            sid = f"{prefix}_{r:02d}"
            for c in range(mat.shape[1]):
                raw = mat[r, c]
                if raw.size == 0:
                    continue
                if is_hc:
                    lbl = np.zeros(len(raw), dtype=np.int16)
                else:
                    lbl = lmat[r, c].ravel()
                    if lbl.size == 0 or len(lbl) != len(raw):
                        continue

                t_s = raw[:, 0] / 1000.0
                if np.any(np.diff(t_s) <= 0) or (t_s[-1] - t_s[0]) < 5.0:
                    continue

                n_samp = int(np.floor((t_s[-1] - t_s[0]) * target_fs))
                if n_samp < window_samples:
                    continue
                uniform_t = np.linspace(t_s[0], t_s[0] + (n_samp - 1) / target_fs, n_samp)
                ux = np.interp(uniform_t, t_s, raw[:, 1])
                uy = np.interp(uniform_t, t_s, raw[:, 2])
                uz = np.interp(uniform_t, t_s, raw[:, 3])

                idx_near = np.searchsorted(t_s, uniform_t, side="left").clip(0, len(t_s) - 1)
                uniform_lbl = lbl[idx_near]
                uniform_ex = raw[idx_near, 4]

                dx, dy, dz, fx, fy, fz = process_3axis_stream(ux, uy, uz, fs=target_fs)

                start = 0
                w_idx = 0
                while start + window_samples <= n_samp:
                    w_lbl = uniform_lbl[start : start + window_samples]
                    if not np.any(w_lbl == -1):
                        pos_frac = float(np.mean(w_lbl > 0))
                        if pos_frac >= 0.8 or pos_frac == 0.0:
                            y_lbl = 1 if pos_frac >= 0.8 else 0
                            sev = 0 if y_lbl == 0 else int(round(np.median(w_lbl[w_lbl > 0])))
                            ex_id = int(round(np.median(uniform_ex[start : start + window_samples])))
                            feat = extract_3axis_window_features(
                                dx[start : start + window_samples],
                                dy[start : start + window_samples],
                                dz[start : start + window_samples],
                                fx[start : start + window_samples],
                                fy[start : start + window_samples],
                                fz[start : start + window_samples],
                                fs=target_fs,
                            )
                            feat.update({
                                "subject_id": sid,
                                "source": "MONIPAR",
                                "task": f"ex_{ex_id}",
                                "window_idx": w_idx,
                                "severity": sev,
                                "label": y_lbl,
                            })
                            rows.append(feat)
                            win_raw = (
                                ux[start : start + window_samples],
                                uy[start : start + window_samples],
                                uz[start : start + window_samples],
                            )
                            if y_lbl == 1:
                                raw_pos_by_sid.setdefault(sid, []).append(win_raw)
                            elif ex_id in (0, 4, 5, 7) or feat["tremor_band_power"] >= 0.002:
                                raw_hard_neg_by_sid.setdefault(sid, []).append(win_raw)
                            w_idx += 1
                    start += step_samples

    return pd.DataFrame(rows), raw_pos_by_sid, raw_hard_neg_by_sid


def random_so3_rotation(rng) -> np.ndarray:
    """Samples a uniform Haar-distributed 3x3 orthogonal rotation matrix Q in SO(3)."""
    q, r = np.linalg.qr(rng.normal(size=(3, 3)))
    d = np.sign(np.diag(r))
    d[d == 0] = 1.0
    q *= d
    if np.linalg.det(q) < 0:
        q[:, 0] *= -1.0
    return q


def build_augmented_train_pool(raw_pos_by_sid, raw_hard_neg_by_sid, seed: int = 42) -> pd.DataFrame:
    """
    Generates physically grounded training-only augmentation + smartphone edge-case pool.
    - Applies full 3D SO(3) rotation matrices + slow orientation tilt drift to real windows.
    - Augmented real MONIPAR windows retain their exact `subject_id` so StratifiedGroupKFold
      only includes them when that subject is in the training fold (zero leakage).
    - Synthetic smartphone edge cases carry `SYNTH_*` IDs and are never used in validation.
    """
    rng = np.random.default_rng(seed)
    aug_rows = []
    target_fs = 50.0
    t_win = np.arange(250) / target_fs

    # 1. Subject-balanced 3D SO(3) augmentation on real clinician-labeled active tremor windows
    for sid, wins in sorted(raw_pos_by_sid.items()):
        n_rep = min(240, max(len(wins) * 2, 180))
        for _ in range(n_rep):
            ux, uy, uz = wins[int(rng.integers(0, len(wins)))]
            rot = random_so3_rotation(rng)
            pts = np.column_stack([ux, uy, uz]) @ rot.T
            scale = float(rng.uniform(0.70, 1.45))
            noise_std = float(rng.uniform(0.004, 0.016))
            rate_warp = float(rng.uniform(0.96, 1.04))
            t_orig = np.arange(len(ux)) / target_fs
            t_warp = np.clip(t_orig * rate_warp, 0.0, t_orig[-1])
            tilt_freq = float(rng.uniform(0.05, 0.35))
            tilt_amp = float(rng.uniform(0.0, 0.8))
            tilt = tilt_amp * np.sin(2.0 * np.pi * tilt_freq * t_win + float(rng.uniform(0, 2 * np.pi)))

            nx = np.interp(t_orig, t_warp, pts[:, 0]) * scale + 0.6 * tilt + rng.normal(0, noise_std, len(ux))
            ny = np.interp(t_orig, t_warp, pts[:, 1]) * scale - 0.5 * tilt + rng.normal(0, noise_std, len(uy))
            nz = np.interp(t_orig, t_warp, pts[:, 2]) * scale + 0.4 * tilt + rng.normal(0, noise_std, len(uz))
            dx, dy, dz, fx, fy, fz = process_3axis_stream(nx, ny, nz, fs=target_fs)
            feat = extract_3axis_window_features(dx, dy, dz, fx, fy, fz, fs=target_fs)
            feat.update({"subject_id": sid, "source": "AUG_MONIPAR", "label": 1})
            aug_rows.append(feat)

    # 2. 3D SO(3) augmentation on real hard-negative voluntary & non-tremor windows
    for sid, wins in sorted(raw_hard_neg_by_sid.items()):
        n_rep = min(120, max(len(wins), 60))
        for _ in range(n_rep):
            ux, uy, uz = wins[int(rng.integers(0, len(wins)))]
            rot = random_so3_rotation(rng)
            pts = np.column_stack([ux, uy, uz]) @ rot.T
            scale = float(rng.uniform(0.75, 1.30))
            noise_std = float(rng.uniform(0.005, 0.022))
            rate_warp = float(rng.uniform(0.95, 1.05))
            t_orig = np.arange(len(ux)) / target_fs
            t_warp = np.clip(t_orig * rate_warp, 0.0, t_orig[-1])
            nx = np.interp(t_orig, t_warp, pts[:, 0]) * scale + rng.normal(0, noise_std, len(ux))
            ny = np.interp(t_orig, t_warp, pts[:, 1]) * scale + rng.normal(0, noise_std, len(uy))
            nz = np.interp(t_orig, t_warp, pts[:, 2]) * scale + rng.normal(0, noise_std, len(uz))
            dx, dy, dz, fx, fy, fz = process_3axis_stream(nx, ny, nz, fs=target_fs)
            feat = extract_3axis_window_features(dx, dy, dz, fx, fy, fz, fs=target_fs)
            feat.update({"subject_id": sid, "source": "AUG_MONIPAR_NEG", "label": 0})
            aug_rows.append(feat)

    # 3. Realistic 3D smartphone edge cases (varying hand orientations, tremor asymmetry, gait, taps, sweeps)
    t = np.arange(350) / target_fs
    for i in range(800):
        f0 = float(rng.uniform(3.5, 8.5))
        amp = float(np.exp(rng.uniform(np.log(0.18), np.log(1.8))))
        rot = random_so3_rotation(rng)
        grav = rot @ np.array([0.0, 0.0, 9.81])
        # Realistic elliptical 2D+Z tremor with slight waxing/waning envelope and 2nd harmonic asymmetry
        u1 = rot[:, 0]
        u2 = rot[:, 1]
        env = 1.0 + float(rng.uniform(0.0, 0.30)) * np.sin(2.0 * np.pi * float(rng.uniform(0.15, 0.45)) * t + float(rng.uniform(0, 2 * np.pi)))
        ph = 2.0 * np.pi * f0 * t + 0.18 * np.sin(2.0 * np.pi * 0.35 * t) + float(rng.uniform(0, 2 * np.pi))
        w1 = amp * env * (np.sin(ph) + float(rng.uniform(0.0, 0.25)) * np.sin(2.0 * ph + 0.4))
        w2 = amp * float(rng.uniform(0.0, 0.45)) * env * np.cos(ph + float(rng.uniform(-0.5, 0.5)))
        noise = rng.normal(0, float(rng.uniform(0.004, 0.022)), (len(t), 3))
        sig = grav + np.outer(w1, u1) + np.outer(w2, u2) + noise
        dx, dy, dz, fx, fy, fz = process_3axis_stream(sig[:, 0], sig[:, 1], sig[:, 2], fs=target_fs)
        feat = extract_3axis_window_features(dx[-250:], dy[-250:], dz[-250:], fx[-250:], fy[-250:], fz[-250:], fs=target_fs)
        feat.update({"subject_id": f"SYNTH_POS_{i % 10}", "source": "SYNTH_SMARTPHONE", "label": 1})
        aug_rows.append(feat)

    for k in range(1400):
        rot = random_so3_rotation(rng)
        grav = rot @ np.array([0.0, 0.0, 9.81])
        kind = k % 6
        if kind == 0:
            # Quiet phone / table rest noise floor
            sig = grav + rng.normal(0, float(rng.uniform(0.004, 0.032)), (len(t), 3))
        elif kind == 1:
            # Hand-held benign physiological micro-tremor (too faint for pathological tremor)
            f0 = float(rng.uniform(3.8, 7.8))
            dir_v = rot[:, 0]
            sig = grav + np.outer(float(rng.uniform(0.012, 0.048)) * np.sin(2 * np.pi * f0 * t), dir_v) + rng.normal(0, 0.008, (len(t), 3))
        elif kind == 2:
            # Walking / stairs / pocket bouncing (1.3-2.8 Hz gait + 2nd/3rd harmonics)
            fg = float(rng.uniform(1.3, 2.7))
            amp_g = float(rng.uniform(0.8, 3.8))
            dir_v = rot[:, 2]
            dir_h = rot[:, 0]
            gait = amp_g * (np.sin(2 * np.pi * fg * t) + 0.45 * np.sin(4 * np.pi * fg * t + 0.2) + 0.2 * np.sin(6 * np.pi * fg * t))
            sig = grav + np.outer(gait, dir_v) + np.outer(0.45 * amp_g * np.cos(2 * np.pi * fg * t), dir_h) + rng.normal(0, float(rng.uniform(0.15, 0.45)), (len(t), 3))
        elif kind == 3:
            # Sharp transient taps / phone drop / pick-up impulse (non-stationary)
            sig = grav + rng.normal(0, 0.02, (len(t), 3))
            n_bumps = int(rng.integers(1, 4))
            for _ in range(n_bumps):
                idx_b = int(rng.integers(110, 320))
                w_b = int(rng.integers(4, 12))
                sig[idx_b : idx_b + w_b] += rng.normal(0, float(rng.uniform(1.8, 6.0)), (min(w_b, len(t) - idx_b), 3))
        elif kind == 4:
            # Repetitive typing / tapping / scrolling bursts (irregular broadband impulses)
            sig = grav + rng.normal(0, 0.015, (len(t), 3))
            pos = 105
            while pos < 335:
                sig[pos : min(pos + 3, len(t))] += rng.normal(0, float(rng.uniform(0.3, 1.4)), (min(3, len(t) - pos), 3))
                pos += int(rng.integers(9, 24))
        else:
            # Slow voluntary hand/phone tilt + eating/reaching sweep (0.3-1.8 Hz)
            fs_sw = float(rng.uniform(0.3, 1.8))
            ang = float(rng.uniform(0.25, 0.75)) * np.sin(2.0 * np.pi * fs_sw * t)
            sig = np.column_stack([
                9.81 * np.sin(ang),
                0.6 * np.sin(2.0 * np.pi * fs_sw * 1.3 * t),
                9.81 * np.cos(ang),
            ]) @ rot.T + rng.normal(0, float(rng.uniform(0.02, 0.08)), (len(t), 3))

        dx, dy, dz, fx, fy, fz = process_3axis_stream(sig[:, 0], sig[:, 1], sig[:, 2], fs=target_fs)
        feat = extract_3axis_window_features(dx[-250:], dy[-250:], dz[-250:], fx[-250:], fy[-250:], fz[-250:], fs=target_fs)
        feat.update({"subject_id": f"SYNTH_NEG_{k % 10}", "source": "SYNTH_SMARTPHONE", "label": 0})
        aug_rows.append(feat)

    cols = ["subject_id", "source"] + FEATURE_NAMES_3AXIS + ["label"]
    return pd.DataFrame(aug_rows)[cols]


def build_combined_dataset(
    output_csv: str = "data/tremor_vs_voluntary_features.csv",
    aug_csv: str = "data/augmented_train_features.csv",
    ext_clin_csv: str = "data/external/pads_clin_3axis_features.csv",
) -> pd.DataFrame:
    print("[*] Extracting 3-axis MONIPAR windows...")
    monipar_df, raw_pos, raw_hard_neg = extract_monipar_and_raw_windows()

    print("[*] Extracting 3-axis PADS multi-task Healthy Controls & external PD/ET cohorts...")
    pads_hc_df, pads_clin_df = extract_pads_from_cache()

    cols = ["subject_id", "source", "task", "window_idx", "severity"] + FEATURE_NAMES_3AXIS + ["label"]
    combined = pd.concat([monipar_df[cols], pads_hc_df[cols]], ignore_index=True)

    os.makedirs(os.path.dirname(os.path.abspath(output_csv)), exist_ok=True)
    combined.to_csv(output_csv, index=False)

    os.makedirs(os.path.dirname(os.path.abspath(ext_clin_csv)), exist_ok=True)
    ext_cols = ["subject_id", "group", "task", "wrist", "window_idx"] + FEATURE_NAMES_3AXIS
    pads_clin_df[ext_cols].to_csv(ext_clin_csv, index=False)

    print("[*] Generating training-only augmented & smartphone edge-case pool...")
    aug_df = build_augmented_train_pool(raw_pos, raw_hard_neg)
    aug_df.to_csv(aug_csv, index=False)

    print(f"[SUCCESS] Real dataset: {len(combined)} windows across {combined['subject_id'].nunique()} subjects -> {output_csv}")
    print(f"          Real labels: {combined['label'].value_counts().to_dict()}")
    print(f"          External PADS clinical: {len(pads_clin_df)} windows across {pads_clin_df['subject_id'].nunique()} patients -> {ext_clin_csv}")
    print(f"          Train-only augmented/synth pool: {len(aug_df)} windows -> {aug_csv}")
    return combined


if __name__ == "__main__":
    build_combined_dataset()
