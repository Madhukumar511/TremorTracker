#!/usr/bin/env python3
"""
Combines clinician-annotated active tremor & voluntary movement recordings from:
1. MONIPAR Database (Zenodo 8104853, 25 distinct subjects: 7 Healthy Controls + 18 PD
   subjects across 8 exercises: rest, postural hold, hand-to-chest, finger tapping,
   hand open/close, pronation/supination, chair stand, gait, with per-sample
   clinician MDS-UPDRS tremor labels).
2. PhysioNet PADS Healthy Controls (DOI: 10.13026/0w13-6t75, 79 Healthy Control subjects
   from data/pads_features.csv).

Executes the exact Android-equivalent DSP pipeline (50 Hz uniform grid, 0.5 Hz HP drift
removal, 3-12 Hz Butterworth cascade, 5.0s sliding windows with 50% overlap) and writes
data/tremor_vs_voluntary_features.csv.

Target labels (strictly non-diagnostic):
- 0: Non-Tremor / Healthy Rest / Voluntary Motion
- 1: Active Rhythmic Tremor Pattern (clinician-verified MDS-UPDRS tremor >= 1)
"""

import os
import sys
import urllib.request
import numpy as np
import pandas as pd
import scipy.io

sys.path.insert(0, os.path.dirname(__file__))
from ingest_pads import ButterworthFilter, extract_window_features, ingest_pads_cohort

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


def extract_monipar_features(monipar_dir: str = "data/external/monipar", target_fs: float = 50.0) -> pd.DataFrame:
    ensure_monipar_downloaded(monipar_dir)

    hc = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_HEALTHYCONTROL.mat"))["HEALTHYCONTROL_RAWDATA"]
    sup = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_PD_SUPERVISED.mat"))["SUPERVISED_RAWDATA"]
    sup_lbl = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_PD_SUPERVISED_TREMOR_LABEL.mat"))["SUPERVISED_TREMOR_LABEL"]
    rem = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_PD_REMOTE.mat"))["REMOTE_RAWDATA"]
    rem_lbl = scipy.io.loadmat(os.path.join(monipar_dir, "MONIPAR_PD_REMOTE_TREMOR_LABEL.mat"))["REMOTE_TREMOR_LABEL"]

    engine = ButterworthFilter(fs=target_fs, drift_cutoff=0.5, bp_low=3.0, bp_high=12.0)
    window_samples = int(round(5.0 * target_fs))
    step_samples = int(round(2.5 * target_fs))

    rows = []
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

                # MONIPAR acceleration is already in m/s^2
                mag = np.linalg.norm(raw[:, 1:4], axis=1)
                n_samp = int(np.floor((t_s[-1] - t_s[0]) * target_fs))
                if n_samp < window_samples:
                    continue
                uniform_t = np.linspace(t_s[0], t_s[0] + (n_samp - 1) / target_fs, n_samp)
                uniform_mag = np.interp(uniform_t, t_s, mag)

                idx_near = np.searchsorted(t_s, uniform_t, side="left").clip(0, len(t_s) - 1)
                uniform_lbl = lbl[idx_near]
                uniform_ex = raw[idx_near, 4]

                filtered = engine.process(uniform_mag)

                start = 0
                w_idx = 0
                while start + window_samples <= len(filtered):
                    w_lbl = uniform_lbl[start : start + window_samples]
                    if not np.any(w_lbl == -1):
                        pos_frac = float(np.mean(w_lbl > 0))
                        # Only keep unambiguous windows (>=80% clinician tremor or 0% tremor)
                        if pos_frac >= 0.8 or pos_frac == 0.0:
                            sev = 0 if pos_frac == 0.0 else int(round(np.median(w_lbl[w_lbl > 0])))
                            feat = extract_window_features(filtered[start : start + window_samples], fs=target_fs)
                            feat.update({
                                "subject_id": sid,
                                "source": "MONIPAR",
                                "task": f"ex_{int(round(np.median(uniform_ex[start : start + window_samples])))}",
                                "window_idx": w_idx,
                                "severity": sev,
                                "label": 1 if pos_frac >= 0.8 else 0,
                            })
                            rows.append(feat)
                            w_idx += 1
                    start += step_samples

    return pd.DataFrame(rows)


def build_combined_dataset(
    pads_csv: str = "data/pads_features.csv",
    output_csv: str = "data/tremor_vs_voluntary_features.csv",
) -> pd.DataFrame:
    # Note: MONIPAR_SUBJECTS_DATA.xlsx verifies 6 distinct SUPERVISED + 15 distinct REMOTE +
    # 7 distinct HEALTHY_CTRL subjects (28 unique individuals; zero overlap between SUP and REM).
    monipar_df = extract_monipar_features()

    if not os.path.exists(pads_csv):
        print("[*] PADS feature CSV not found; ingesting full PADS cohort...")
        ingest_pads_cohort(n_subjects_per_class=None, output_csv=pads_csv)

    pads_df = pd.read_csv(pads_csv)
    pads_hc = pads_df[pads_df["label"] == 0].copy()
    pads_hc["subject_id"] = "PADS_HC_" + pads_hc["subject_id"].astype(str)
    pads_hc["source"] = "PADS_HC"
    pads_hc["severity"] = 0

    cols = [
        "subject_id",
        "source",
        "task",
        "window_idx",
        "severity",
        "dominant_frequency_hz",
        "tremor_band_power",
        "tremor_band_power_ratio",
        "rms_acceleration",
        "jerk",
        "spectral_entropy",
        "label",
    ]
    combined = pd.concat([monipar_df[cols], pads_hc[cols]], ignore_index=True)
    os.makedirs(os.path.dirname(os.path.abspath(output_csv)), exist_ok=True)
    combined.to_csv(output_csv, index=False)

    print(f"[SUCCESS] Saved {len(combined)} windows across {combined['subject_id'].nunique()} subjects to {output_csv}.")
    print("Label counts:\n", combined["label"].value_counts().to_dict())
    print("Subjects per label:\n", combined.groupby("label")["subject_id"].nunique().to_dict())
    return combined


if __name__ == "__main__":
    build_combined_dataset()
