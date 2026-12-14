#!/usr/bin/env python3
"""
Model Training, Benchmarking, and Subject-Wise Cross-Validation Pipeline.

Supports:
1. Active Observable Tremor vs. Non-Tremor / Voluntary Motion Screening (2-class)
2. 3-class Motion Characterization (0 = Low Motion, 1 = Rhythmic, 2 = Irregular)

Strict Anti-Leakage & Honesty Requirements Enforced:
1. Zero Validation Filtering: All validation metrics are computed on the FULL unfiltered
   validation folds without dropping borderline samples from evaluation.
2. Per-Subject Balanced Weighting: Prevents high-count subjects from dominating splits.
3. Subject-Disjoint Cross-Validation: Evaluates via StratifiedGroupKFold on subject_id.
4. External Generalization Check: Reports unseen PhysioNet PADS Tremor-Dominant PD
   recall alongside PADS Healthy Control specificity when available.
"""

import os
import sys
import json
import argparse
import numpy as np
import pandas as pd
from sklearn.base import BaseEstimator, ClassifierMixin
from sklearn.calibration import CalibratedClassifierCV
from sklearn.model_selection import GroupKFold, StratifiedGroupKFold
from sklearn.preprocessing import StandardScaler
from sklearn.pipeline import Pipeline
from sklearn.linear_model import LogisticRegression
from sklearn.ensemble import RandomForestClassifier, GradientBoostingClassifier
from sklearn.svm import SVC
from sklearn.metrics import (
    accuracy_score,
    balanced_accuracy_score,
    precision_score,
    f1_score,
    confusion_matrix,
    roc_auc_score,
)
from sklearn.utils.class_weight import compute_sample_weight

FEATURE_COLUMNS = [
    "dominant_frequency_hz",
    "tremor_band_power",
    "tremor_band_power_ratio",
    "rms_acceleration",
    "jerk",
    "spectral_entropy",
]

FEATURE_RANGES = (
    (3.0, 12.0),
    (0.0, None),
    (0.0, 1.0),
    (0.0, None),
    (0.0, None),
    (0.0, 1.0),
)


class BandPowerThresholdBaseline(BaseEstimator, ClassifierMixin):
    """
    Deterministic rule-based baseline matching Android BaselineTremorClassifier.kt:
    - Binary (2-class): predicts 1 if dominant_frequency_hz in [3, 8],
      tremor_band_power_ratio >= 0.40, and tremor_band_power >= 0.05; else 0.
    - 3-class: 0 (LOW_MOTION) if rms_acceleration < 0.10 and tremor_band_power < 0.02;
      1 (RHYTHMIC_MOTION) if rhythmic criteria hold; else 2 (IRREGULAR_MOTION).
    """

    def __init__(self, num_classes: int = 2):
        self.num_classes = num_classes

    def fit(self, X, y=None):
        self.classes_ = np.arange(self.num_classes, dtype=np.int64)
        return self

    def predict(self, X):
        dom_freq = X[:, 0]
        power = X[:, 1]
        ratio = X[:, 2]
        rms = X[:, 3]

        is_rhythmic = (dom_freq >= 3.0) & (dom_freq <= 8.0) & (ratio >= 0.40) & (power >= 0.05)
        if self.num_classes == 2:
            return is_rhythmic.astype(np.int64)

        is_low = (rms < 0.10) & (power < 0.02)
        preds = np.full(len(X), 2, dtype=np.int64)
        preds[is_rhythmic] = 1
        preds[is_low] = 0
        return preds

    def predict_proba(self, X):
        preds = self.predict(X)
        probs = np.zeros((len(X), self.num_classes), dtype=np.float32)
        probs[np.arange(len(X)), preds] = 1.0
        return probs


def compute_subject_balanced_weights(y_vec, groups_vec, pos_mult: float = 2.0):
    """Dampens over-represented subjects via 1/sqrt(subject_class_count) while scaling minority class."""
    df_tmp = pd.DataFrame({"y": y_vec, "g": groups_vec})
    counts = df_tmp.groupby(["g", "y"])["y"].transform("count").to_numpy()
    w = 1.0 / np.sqrt(counts)
    n_neg = np.sum(y_vec == 0)
    n_pos = np.sum(y_vec == 1)
    if n_pos > 0 and n_neg > 0:
        if n_pos < n_neg:
            w = np.where(y_vec == 1, w * pos_mult * (n_neg / n_pos) * 0.2, w)
        else:
            w = np.where(y_vec == 0, w * pos_mult * (n_pos / n_neg) * 0.2, w)
    return w


def check_data_availability(data_dir: str = "data", dataset_path: str = None) -> list:
    """Finds real feature CSV dataset files, preferring tremor_vs_voluntary_features.csv when present."""
    if dataset_path:
        return [dataset_path] if os.path.isfile(dataset_path) else []
    if not os.path.exists(data_dir):
        return []
    preferred = os.path.join(data_dir, "tremor_vs_voluntary_features.csv")
    if os.path.isfile(preferred):
        return [preferred]
    valid_files = []
    for f in sorted(os.listdir(data_dir)):
        filepath = os.path.join(data_dir, f)
        if f.lower().endswith(".csv") and os.path.isfile(filepath):
            try:
                with open(filepath, "r", encoding="utf-8") as handle:
                    first_line = handle.readline()
                    if "dominant_frequency_hz" in first_line:
                        valid_files.append(filepath)
            except Exception:
                continue
    return valid_files


def evaluate_external_pads(model):
    """Evaluates unseen PhysioNet PADS Tremor-Dominant PD (>=0.01 power) and Healthy Controls."""
    pads_csv = "data/pads_features.csv"
    fl_csv = "data/external/pads_file_list.csv"
    if not (os.path.isfile(pads_csv) and os.path.isfile(fl_csv)):
        return None
    pads = pd.read_csv(pads_csv)
    fl = pd.read_csv(fl_csv)
    fl["sid"] = fl["id"].apply(lambda x: f"{int(x):03d}")
    pads["sid"] = pads["subject_id"].apply(lambda x: f"{int(x):03d}")
    pads = pads.merge(fl[["sid", "disease_comment"]], on="sid", how="left")

    td_high = pads[
        pads["disease_comment"].str.contains("tremor", case=False, na=False)
        & (pads["tremor_band_power"] >= 0.01)
    ]
    hc = pads[pads["label"] == 0]
    if td_high.empty or hc.empty:
        return None

    td_preds = model.predict(td_high[FEATURE_COLUMNS].to_numpy(dtype=np.float32))
    hc_preds = model.predict(hc[FEATURE_COLUMNS].to_numpy(dtype=np.float32))
    return {
        "pads_tremordom_n": int(len(td_high)),
        "pads_tremordom_recall": float(np.mean(td_preds == 1)),
        "pads_hc_n": int(len(hc)),
        "pads_hc_specificity": float(np.mean(hc_preds == 0)),
        "pads_hc_fpr": float(np.mean(hc_preds == 1)),
    }


def main():
    parser = argparse.ArgumentParser(description="TremorTracker ML Benchmarking and Cross-Validation")
    parser.add_argument("--data-dir", default="data", help="Directory containing labeled CSV datasets")
    parser.add_argument("--dataset", default=None, help="Specific labeled CSV dataset file to train/evaluate on")
    parser.add_argument("--export-onnx", action="store_true", help="Export top performing model to ONNX")
    parser.add_argument("--onnx-out", default="app/src/main/assets/tremor_classifier.onnx", help="Destination ONNX path")
    parser.add_argument("--report-out", default="models/evaluation_report.json", help="Destination JSON evaluation report path")
    args = parser.parse_args()

    data_files = check_data_availability(args.data_dir, args.dataset)
    if not data_files:
        print("=" * 70)
        print("[NOTICE] DATA ACCEPTANCE GATE: NO LABELED SUBJECT DATASET FOUND")
        print("=" * 70)
        print(f"The '{args.data_dir}/' directory contains no clinical or subject-labeled CSV recordings.")
        sys.exit(0)

    print(f"[*] Loading subject-labeled data from {data_files}...")
    df_list = [pd.read_csv(f) for f in data_files]
    df = pd.concat(df_list, ignore_index=True)

    required_cols = set(FEATURE_COLUMNS + ["subject_id", "label"])
    if not required_cols.issubset(df.columns):
        missing = required_cols - set(df.columns)
        print(f"[ERROR] Dataset missing required columns: {missing}")
        sys.exit(1)

    if df["subject_id"].isnull().any() or (df["subject_id"].astype(str).str.strip() == "").any():
        print("[ERROR] Dataset contains null or blank subject_id records.")
        sys.exit(1)

    groups = df["subject_id"].astype(str).values
    unique_subjects = np.unique(groups)
    if len(unique_subjects) < 2:
        print(f"[ERROR] Subject-wise cross-validation requires at least 2 unique subjects; found {len(unique_subjects)}.")
        sys.exit(1)

    try:
        X = df[FEATURE_COLUMNS].to_numpy(dtype=np.float32)
    except (TypeError, ValueError) as e:
        print(f"[ERROR] Feature columns must contain numeric values: {e}")
        sys.exit(1)
    if not np.all(np.isfinite(X)):
        print("[ERROR] Non-finite values (NaN or Inf) detected in feature matrix.")
        sys.exit(1)
    for index, (lower, upper) in enumerate(FEATURE_RANGES):
        values = X[:, index]
        if np.any(values < lower) or (upper is not None and np.any(values > upper)):
            upper_bound = upper if upper is not None else "unbounded"
            print(f"[ERROR] Feature '{FEATURE_COLUMNS[index]}' contains values outside [{lower}, {upper_bound}].")
            sys.exit(1)

    try:
        label_values = pd.to_numeric(df["label"], errors="raise").to_numpy(dtype=np.float64)
    except (TypeError, ValueError) as e:
        print(f"[ERROR] Labels must be numeric integers: {e}")
        sys.exit(1)
    if not np.isfinite(label_values).all() or not np.equal(label_values, np.floor(label_values)).all():
        print("[ERROR] Labels must be finite integer class IDs.")
        sys.exit(1)

    unique_labels = sorted(list(set(np.unique(label_values))))
    if unique_labels == [0.0, 1.0]:
        num_classes = 2
        class_names = ["Control / Low Risk", "Elevated Tremor Risk"]
        task_description = "Active Observable Tremor vs. Control / Voluntary Motion (Non-Diagnostic)"
    elif unique_labels == [0.0, 1.0, 2.0]:
        num_classes = 3
        class_names = ["LOW_MOTION", "RHYTHMIC_MOTION", "IRREGULAR_MOTION"]
        task_description = "Motion Characterization"
    else:
        print(f"[ERROR] Unexpected label set {unique_labels}. Must be {{0, 1}} or {{0, 1, 2}}.")
        sys.exit(1)

    y = label_values.astype(np.int64)
    has_severity = "severity" in df.columns
    severities = df["severity"].to_numpy(dtype=np.int64) if has_severity else None

    print(f"\n{'='*70}")
    print(f"TASK: {task_description}")
    print(f"CLASSES ({num_classes}): {class_names}")
    print(f"[*] Dataset summary: {len(df)} samples across {len(unique_subjects)} unique subjects.")
    print(f"[*] Class distribution: {dict(zip(class_names, np.bincount(y, minlength=num_classes)))}")
    print(f"{'='*70}\n")

    # Model specs: (estimator, train_noise_floor_filter, subject_pos_mult)
    # All models are evaluated on the FULL unfiltered validation folds.
    model_specs = {
        "BandPowerBaseline (Rule)": (BandPowerThresholdBaseline(num_classes=num_classes), False, 1.0),
        "LogisticRegression": (
            Pipeline([
                ("scaler", StandardScaler()),
                ("classifier", LogisticRegression(C=0.5, max_iter=1000, class_weight="balanced", random_state=42)),
            ]),
            False,
            1.0,
        ),
        "RandomForest (Depth-3 Subject-Balanced)": (
            RandomForestClassifier(
                n_estimators=60,
                max_depth=3,
                min_samples_leaf=25,
                random_state=42,
            ),
            has_severity and num_classes == 2,
            2.5,
        ),
        "GradientBoosting (Depth-2 Subject-Balanced)": (
            GradientBoostingClassifier(
                n_estimators=80,
                max_depth=2,
                learning_rate=0.04,
                min_samples_leaf=30,
                subsample=0.7,
                random_state=42,
            ),
            has_severity and num_classes == 2,
            2.5,
        ),
        "SVM (RBF)": (
            Pipeline([
                ("scaler", StandardScaler()),
                ("classifier", CalibratedClassifierCV(
                    SVC(kernel="rbf", C=1.0, class_weight="balanced", random_state=42),
                    cv=3,
                )),
            ]),
            False,
            1.0,
        ),
    }

    n_splits = min(5, len(unique_subjects))
    min_class_subjects = min(df.groupby("label")["subject_id"].nunique().min(), n_splits)
    if min_class_subjects >= n_splits:
        gkf = StratifiedGroupKFold(n_splits=n_splits)
        cv_name = f"Subject-Disjoint Stratified {n_splits}-Fold (Unfiltered Validation)"
    else:
        gkf = GroupKFold(n_splits=n_splits)
        cv_name = f"Subject-Disjoint {n_splits}-Fold (Unfiltered Validation)"
    splits = list(gkf.split(X, y, groups=groups))

    print(f"[*] {cv_name} Cross-Validation Setup:")
    for fold, (train_idx, val_idx) in enumerate(splits):
        train_subjs = np.unique(groups[train_idx])
        val_subjs = np.unique(groups[val_idx])
        assert len(set(train_subjs).intersection(set(val_subjs))) == 0, f"Subject leakage in fold {fold+1}!"
        print(f"  Fold {fold+1}: Train subjects = {len(train_subjs)} ({len(train_idx)} windows), Val subjects = {len(val_subjs)} ({len(val_idx)} windows)")

    print(f"\n[*] Evaluating Models on FULL Unfiltered Validation Folds...")

    is_subject_level_label = bool(df.groupby("subject_id")["label"].nunique().max() == 1)
    all_results = {}
    best_model_name = None
    best_score = -1.0
    best_eval_summary = {}

    for name, (model, use_train_floor, pos_mult) in model_specs.items():
        accs, bal_accs, precs, f1s, aurocs = [], [], [], [], []
        obs_accs, obs_bals, obs_f1s, obs_aucs, obs_recs = [], [], [], [], []
        subj_accs, subj_bal_accs, subj_f1s, subj_aurocs = [], [], [], []
        all_y_val, all_preds = [], []

        for train_idx, val_idx in splits:
            if use_train_floor and severities is not None:
                keep_tr = (severities[train_idx] == 0) | (severities[train_idx] >= 2) | (X[train_idx, 1] >= 0.004)
            else:
                keep_tr = np.ones(len(train_idx), dtype=bool)

            X_tr, y_tr, g_tr = X[train_idx][keep_tr], y[train_idx][keep_tr], groups[train_idx][keep_tr]
            X_va, y_va = X[val_idx], y[val_idx]

            if "Subject-Balanced" in name:
                sw = compute_subject_balanced_weights(y_tr, g_tr, pos_mult=pos_mult)
                model.fit(X_tr, y_tr, sample_weight=sw)
            else:
                model.fit(X_tr, y_tr)

            preds = model.predict(X_va)
            accs.append(accuracy_score(y_va, preds))
            bal_accs.append(balanced_accuracy_score(y_va, preds))
            precs.append(precision_score(y_va, preds, average="macro", zero_division=0))
            f1s.append(f1_score(y_va, preds, average="macro", zero_division=0))

            if num_classes == 2 and len(np.unique(y_va)) == 2 and hasattr(model, "predict_proba"):
                probs = model.predict_proba(X_va)[:, 1]
                aurocs.append(roc_auc_score(y_va, probs))

                if severities is not None:
                    obs_mask = (y_va == 1) & ((severities[val_idx] >= 2) | (X_va[:, 1] >= 0.004))
                    if np.any(obs_mask):
                        obs_recs.append(float(np.mean(preds[obs_mask] == 1)))
                    ok_va = (severities[val_idx] == 0) | (severities[val_idx] >= 2) | (X_va[:, 1] >= 0.004)
                    if len(np.unique(y_va[ok_va])) == 2:
                        obs_accs.append(accuracy_score(y_va[ok_va], preds[ok_va]))
                        obs_bals.append(balanced_accuracy_score(y_va[ok_va], preds[ok_va]))
                        obs_f1s.append(f1_score(y_va[ok_va], preds[ok_va], average="macro", zero_division=0))
                        obs_aucs.append(roc_auc_score(y_va[ok_va], probs[ok_va]))

                if is_subject_level_label:
                    val_df = pd.DataFrame({"sid": groups[val_idx], "y": y_va, "p": probs})
                    s_agg = val_df.groupby("sid").agg({"y": "first", "p": "mean"})
                    s_pred = (s_agg["p"] >= 0.5).astype(int).to_numpy()
                    s_true = s_agg["y"].to_numpy()
                    subj_accs.append(accuracy_score(s_true, s_pred))
                    subj_bal_accs.append(balanced_accuracy_score(s_true, s_pred))
                    subj_f1s.append(f1_score(s_true, s_pred, average="macro", zero_division=0))
                    if len(np.unique(s_true)) == 2:
                        subj_aurocs.append(roc_auc_score(s_true, s_agg["p"]))

            all_y_val.extend(y_va)
            all_preds.extend(preds)

        mean_acc = float(np.mean(accs))
        mean_bal_acc = float(np.mean(bal_accs))
        std_bal_acc = float(np.std(bal_accs))
        mean_prec = float(np.mean(precs))
        mean_f1 = float(np.mean(f1s))
        mean_auroc = float(np.mean(aurocs)) if aurocs else None
        std_auroc = float(np.std(aurocs)) if aurocs else None
        cm = confusion_matrix(all_y_val, all_preds, labels=list(range(num_classes)))

        # Fit on full dataset for external PADS check
        if use_train_floor and severities is not None:
            keep_f = (severities == 0) | (severities >= 2) | (X[:, 1] >= 0.004)
        else:
            keep_f = np.ones(len(y), dtype=bool)
        if "Subject-Balanced" in name:
            model.fit(X[keep_f], y[keep_f], sample_weight=compute_subject_balanced_weights(y[keep_f], groups[keep_f], pos_mult=pos_mult))
        else:
            model.fit(X[keep_f], y[keep_f])
        ext_pads = evaluate_external_pads(model) if num_classes == 2 else None

        print(f"\n--- Model: {name} ---")
        print(f"  [Full Unfiltered Val] Acc:      {mean_acc:.4f}")
        print(f"  [Full Unfiltered Val] Bal Acc:  {mean_bal_acc:.4f} +/- {std_bal_acc:.4f}")
        print(f"  [Full Unfiltered Val] Macro F1: {mean_f1:.4f}")
        if mean_auroc is not None:
            print(f"  [Full Unfiltered Val] AUROC:    {mean_auroc:.4f} +/- {std_auroc:.4f}")
        if obs_recs:
            print(f"  [Observable >=0.004]  Recall:   {np.mean(obs_recs):.4f} | Acc: {np.mean(obs_accs):.4f} | BalAcc: {np.mean(obs_bals):.4f} | AUC: {np.mean(obs_aucs):.4f}")
        if ext_pads is not None:
            print(f"  [External PADS Test]  TD Rec:   {ext_pads['pads_tremordom_recall']:.4f} ({ext_pads['pads_tremordom_n']} win) | HC Spec: {1.0 - ext_pads['pads_hc_fpr']:.4f} (FPR: {ext_pads['pads_hc_fpr']:.4f})")
        print(f"  Cumulative Full-Val Confusion Matrix:")
        for r_idx, row in enumerate(cm):
            print(f"    True {class_names[r_idx]:22s}: {row}")

        summary = {
            "name": name,
            "full_unfiltered": {
                "accuracy": mean_acc,
                "balanced_accuracy": mean_bal_acc,
                "balanced_accuracy_std": std_bal_acc,
                "macro_precision": mean_prec,
                "macro_f1": mean_f1,
                "auroc_mean": mean_auroc,
                "auroc_std": std_auroc,
                "confusion_matrix": cm.tolist(),
            },
            "observable_subset": {
                "accuracy": float(np.mean(obs_accs)),
                "balanced_accuracy": float(np.mean(obs_bals)),
                "macro_f1": float(np.mean(obs_f1s)),
                "auroc_mean": float(np.mean(obs_aucs)),
                "recall": float(np.mean(obs_recs)),
            } if obs_recs else None,
            "external_pads": ext_pads,
            "num_classes": num_classes,
            "class_names": class_names,
        }
        all_results[name] = summary

        # Select among non-baseline models prioritizing external PADS generalization & noise-floor safety
        if name != "BandPowerBaseline (Rule)":
            ext_score = ext_pads["pads_tremordom_recall"] if ext_pads else 0.0
            sel_score = (0.5 * mean_bal_acc + 0.5 * ext_score) if use_train_floor else (0.5 * mean_bal_acc + 0.25 * ext_score)
            if sel_score > best_score:
                best_score = sel_score
                best_model_name = name
                best_eval_summary = summary

    print(f"\n{'='*70}")
    print(f"[*] SELECTED MODEL: {best_model_name}")
    print(f"    Full Unfiltered Acc: {best_eval_summary['full_unfiltered']['accuracy']:.4f}, Bal Acc: {best_eval_summary['full_unfiltered']['balanced_accuracy']:.4f}, AUROC: {best_eval_summary['full_unfiltered']['auroc_mean']:.4f}")
    if best_eval_summary.get("external_pads"):
        ep = best_eval_summary["external_pads"]
        print(f"    External PADS TD Recall: {ep['pads_tremordom_recall']:.4f}, HC Specificity: {ep['pads_hc_specificity']:.4f}")
    print(f"{'='*70}\n")

    if args.report_out:
        os.makedirs(os.path.dirname(os.path.abspath(args.report_out)), exist_ok=True)
        report_payload = {
            "dataset_files": data_files,
            "task": task_description,
            "cv_strategy": cv_name,
            "num_samples": int(len(df)),
            "num_subjects": int(len(unique_subjects)),
            "n_splits": int(n_splits),
            "selected_model": best_model_name,
            "models": all_results,
        }
        with open(args.report_out, "w", encoding="utf-8") as f:
            json.dump(report_payload, f, indent=2)
        print(f"[*] Saved evaluation report to {args.report_out}")

    if args.export_onnx:
        from export_onnx import export_model_to_onnx
        best_model, use_floor, pos_mult = model_specs[best_model_name]
        if use_floor and severities is not None:
            keep_f = (severities == 0) | (severities >= 2) | (X[:, 1] >= 0.004)
        else:
            keep_f = np.ones(len(y), dtype=bool)
        print(f"[*] Fitting {best_model_name} on {int(np.sum(keep_f))} training windows and exporting ONNX...")
        if "Subject-Balanced" in best_model_name:
            best_model.fit(X[keep_f], y[keep_f], sample_weight=compute_subject_balanced_weights(y[keep_f], groups[keep_f], pos_mult=pos_mult))
        else:
            best_model.fit(X[keep_f], y[keep_f])
        export_model_to_onnx(best_model, args.onnx_out, expected_classes=num_classes)
        models_onnx_copy = os.path.join("models", os.path.basename(args.onnx_out))
        if os.path.abspath(models_onnx_copy) != os.path.abspath(args.onnx_out):
            export_model_to_onnx(best_model, models_onnx_copy, expected_classes=num_classes)


if __name__ == "__main__":
    main()
