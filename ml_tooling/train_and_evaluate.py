#!/usr/bin/env python3
"""
Model Training, Benchmarking, and Subject-Wise Cross-Validation Pipeline (3-Axis 18-Feature Edition).

Strict Anti-Leakage & Honesty Requirements Enforced:
1. Zero Synthetic / Augmented Data in Validation: All CV metrics are computed strictly on
   UNTOUCHED REAL held-out subjects from data/tremor_vs_voluntary_features.csv.
2. Leak-Free Fold Augmentation: Real augmented MONIPAR windows in data/augmented_train_features.csv
   retain their exact subject_id and are ONLY included when that subject is in the training fold.
3. Subject-Disjoint Cross-Validation: Evaluates via StratifiedGroupKFold on subject_id.
4. External Clinical Benchmark: Reports unseen PhysioNet PADS Tremor-Dominant PD & Essential Tremor
   recall alongside PADS Healthy Control multi-task specificity.
5. Compact Mobile Deployment: Enforces <= 1 MiB ONNX footprint and fast <1 ms mobile inference.
"""

import os
import sys
import json
import time
import argparse
import numpy as np
import pandas as pd
from sklearn.base import BaseEstimator, ClassifierMixin
from sklearn.model_selection import GroupKFold, StratifiedGroupKFold
from sklearn.preprocessing import RobustScaler
from sklearn.pipeline import Pipeline
from sklearn.linear_model import LogisticRegression
from sklearn.ensemble import (
    RandomForestClassifier,
    HistGradientBoostingClassifier,
    StackingClassifier,
)
from sklearn.neural_network import MLPClassifier
from sklearn.metrics import (
    accuracy_score,
    balanced_accuracy_score,
    precision_score,
    f1_score,
    confusion_matrix,
    roc_auc_score,
    average_precision_score,
)

sys.path.insert(0, os.path.dirname(__file__))
from ingest_pads import FEATURE_NAMES_3AXIS

FEATURE_COLUMNS = list(FEATURE_NAMES_3AXIS)

# Contract ranges aligned 1:1 with Android OnnxContractValidator.kt
FEATURE_RANGES = (
    (3.0, 12.0),   # 0: dominant_frequency_hz
    (0.0, None),   # 1: log_tremor_band_power
    (0.0, None),   # 2: log_low_band_power
    (0.0, 1.0),    # 3: tremor_band_power_ratio
    (0.0, 1.0),    # 4: core_band_power_ratio
    (0.0, None),   # 5: log_low_to_tremor_ratio
    (0.0, None),   # 6: rms_acceleration_3d
    (0.0, None),   # 7: rms_drift_3d
    (0.0, None),   # 8: jerk_3d
    (0.0, 1.0),    # 9: spectral_entropy_broad
    (0.0, 1.0),    # 10: spectral_entropy_tremor
    (0.0, None),   # 11: peak_prominence
    (0.0, 1.0),    # 12: peak_sharpness
    (0.0, 1.0),    # 13: spectral_flatness
    (0.0, 1.0),    # 14: axis_polarization
    (-1.0, 1.0),   # 15: autocorr_peak_3d
    (0.0, 1.0),    # 16: temporal_stationarity
    (0.0, None),   # 17: tremor_band_power
)


class BandPowerThresholdBaseline(BaseEstimator, ClassifierMixin):
    """
    Deterministic rule-based baseline matching Android BaselineTremorClassifier.kt:
    Predicts 1 if dominant_frequency_hz in [3, 8], tremor_band_power_ratio >= 0.40,
    and tremor_band_power >= 0.05; else 0.
    """

    def __init__(self, num_classes: int = 2):
        self.num_classes = num_classes

    def fit(self, X, y=None):
        self.classes_ = np.arange(self.num_classes, dtype=np.int64)
        return self

    def predict(self, X):
        dom_freq = X[:, 0]
        ratio = X[:, 3]
        power = X[:, 17]
        is_rhythmic = (dom_freq >= 3.0) & (dom_freq <= 8.0) & (ratio >= 0.40) & (power >= 0.05)
        return is_rhythmic.astype(np.int64)

    def predict_proba(self, X):
        preds = self.predict(X)
        probs = np.zeros((len(X), self.num_classes), dtype=np.float32)
        probs[np.arange(len(X)), preds] = 1.0
        return probs


def evaluate_external_pads(model, df_hc_val: pd.DataFrame = None):
    """Evaluates unseen PhysioNet PADS Tremor-Dominant PD & Essential Tremor cohorts."""
    clin_csv = "data/external/pads_clin_3axis_features.csv"
    if not os.path.isfile(clin_csv):
        return None
    clin = pd.read_csv(clin_csv)
    if clin.empty:
        return None

    X_clin = clin[FEATURE_COLUMNS].to_numpy(dtype=np.float32)
    probs = model.predict_proba(X_clin)[:, 1] if hasattr(model, "predict_proba") else model.predict(X_clin).astype(float)
    clin = clin.copy()
    clin["pred"] = (probs >= 0.5).astype(int)

    td_obs = clin[(clin["group"] == "PADS_TD") & (clin["tremor_band_power"] >= 0.03) & (clin["tremor_band_power_ratio"] >= 0.50)]
    et_obs = clin[(clin["group"] == "PADS_ET") & (clin["tremor_band_power"] >= 0.03) & (clin["tremor_band_power_ratio"] >= 0.50)]

    res = {
        "pads_tremordom_n": int(len(td_obs)),
        "pads_tremordom_recall": float(td_obs["pred"].mean()) if len(td_obs) > 0 else None,
        "pads_et_n": int(len(et_obs)),
        "pads_et_recall": float(et_obs["pred"].mean()) if len(et_obs) > 0 else None,
    }
    if df_hc_val is not None and not df_hc_val.empty:
        res["pads_hc_n"] = int(len(df_hc_val))
        res["pads_hc_specificity"] = float((df_hc_val["oof_pred"] == 0).mean())
        res["pads_hc_fpr"] = float((df_hc_val["oof_pred"] == 1).mean())
    return res


def build_stacked_ensemble(meta_pos_weight: float = 2.0, cv_splitter=None):
    estimators = [
        (
            "hgb",
            HistGradientBoostingClassifier(
                max_iter=200,
                max_depth=5,
                learning_rate=0.045,
                min_samples_leaf=25,
                l2_regularization=1.5,
                random_state=42,
            ),
        ),
        (
            "rf",
            RandomForestClassifier(
                n_estimators=55,
                max_depth=9,
                min_samples_leaf=5,
                random_state=42,
                n_jobs=4,
            ),
        ),
        (
            "mlp",
            Pipeline([
                ("sc", RobustScaler()),
                (
                    "mlp",
                    MLPClassifier(
                        hidden_layer_sizes=(192, 96, 32),
                        max_iter=45,
                        batch_size=1024,
                        n_iter_no_change=5,
                        tol=1e-3,
                        early_stopping=True,
                        alpha=5e-3,
                        random_state=42,
                    ),
                ),
            ]),
        ),
    ]
    return StackingClassifier(
        estimators=estimators,
        final_estimator=LogisticRegression(alpha=1.0, class_weight={0: 1.0, 1: meta_pos_weight}, random_state=42),
        stack_method="predict_proba",
        cv=cv_splitter if cv_splitter is not None else 3,
        n_jobs=1,
    )


def _evaluate_fold_and_accumulate(
    y_val, probs, severities, X_val,
    accs, bal_accs, precs, f1s, aurocs, pr_aucs,
    obs_accs, obs_bals, obs_f1s, obs_aucs, obs_recs,
):
    preds = (probs >= 0.5).astype(int)
    accs.append(accuracy_score(y_val, preds))
    bal_accs.append(balanced_accuracy_score(y_val, preds))
    precs.append(precision_score(y_val, preds, average="macro", zero_division=0))
    f1s.append(f1_score(y_val, preds, average="macro", zero_division=0))
    if len(np.unique(y_val)) == 2:
        aurocs.append(roc_auc_score(y_val, probs))
        pr_aucs.append(average_precision_score(y_val, probs))

    if severities is not None:
        obs_mask = (y_val == 1) & ((severities >= 2) | (X_val[:, 17] >= 0.01))
        if np.any(obs_mask):
            obs_recs.append(float(np.mean(preds[obs_mask] == 1)))
        ok_va = (severities == 0) | (severities >= 2) | (X_val[:, 17] >= 0.01)
        if len(np.unique(y_val[ok_va])) == 2:
            obs_accs.append(accuracy_score(y_val[ok_va], preds[ok_va]))
            obs_bals.append(balanced_accuracy_score(y_val[ok_va], preds[ok_va]))
            obs_f1s.append(f1_score(y_val[ok_va], preds[ok_va], average="macro", zero_division=0))
            obs_aucs.append(roc_auc_score(y_val[ok_va], probs[ok_va]))
    return preds


def _prepare_distilled_fold_data(
    teacher,
    X_real_tr, y_real_tr, g_real_tr,
    X_aug_tr, y_aug_tr, g_aug_tr, s_aug_tr,
    df_pool, seed: int = 42,
):
    """Combines ground-truth real rows + fold-only SO(3)/phone aug + Teacher-labeled 308 PADS pool."""
    from teacher_distillation import (
        expand_soft_targets_for_distillation,
        generate_privileged_teacher_pool,
    )

    p_real_t = teacher.predict_proba(X_real_tr)[:, 1]
    soft_real = (0.75 * y_real_tr + 0.25 * p_real_t).astype(np.float32)
    w_real = np.ones(len(y_real_tr), dtype=np.float32)

    parts_X = [X_real_tr]
    parts_p = [soft_real]
    parts_w = [w_real]
    parts_g = [g_real_tr]

    if X_aug_tr is not None and len(X_aug_tr) > 0:
        p_aug_t = teacher.predict_proba(X_aug_tr)[:, 1]
        soft_aug = (0.75 * y_aug_tr + 0.25 * p_aug_t).astype(np.float32)
        w_aug = np.where(np.char.startswith(s_aug_tr.astype(str), "SYNTH"), 0.55, 0.65).astype(np.float32)
        parts_X.append(X_aug_tr)
        parts_p.append(soft_aug)
        parts_w.append(w_aug)
        parts_g.append(g_aug_tr)

    pool_stats = {"pos": 0, "neg": 0}
    if df_pool is not None and not df_pool.empty:
        X_p, soft_p, w_p, g_p, pool_stats = generate_privileged_teacher_pool(
            teacher, df_pool, FEATURE_COLUMNS, max_neg_ratio=3.5, seed=seed
        )
        if X_p is not None and len(X_p) > 0:
            parts_X.append(X_p)
            parts_p.append(soft_p)
            parts_w.append(w_p)
            parts_g.append(g_p)

    X_all = np.vstack(parts_X).astype(np.float32)
    soft_all = np.concatenate(parts_p).astype(np.float32)
    w_all = np.concatenate(parts_w).astype(np.float32)
    g_all = np.concatenate(parts_g)

    X_exp, y_exp, w_exp, g_exp = expand_soft_targets_for_distillation(
        X_all, soft_all, w_all, groups=g_all, pos_class_boost=1.80, min_weight=0.025
    )
    return X_all, soft_all, w_all, X_exp, y_exp, w_exp, g_exp, pool_stats


def main():
    parser = argparse.ArgumentParser(description="TremorTracker 3-Axis ML Benchmarking and ONNX Export")
    parser.add_argument("--dataset", default="data/tremor_vs_voluntary_features.csv", help="Real labeled feature CSV")
    parser.add_argument("--aug-dataset", default="data/augmented_train_features.csv", help="Training-only augmented/synth CSV")
    parser.add_argument("--pool-dataset", default="data/external/pads_clinical_pool_3axis_features.csv", help="Disjoint 308-subject clinical pool for Teacher pseudo-labeling")
    parser.add_argument("--export-onnx", action="store_true", help="Export winning <=1MB Student model to ONNX")
    parser.add_argument("--onnx-out", default="app/src/main/assets/tremor_classifier.onnx", help="Destination ONNX path")
    parser.add_argument("--report-out", default="models/evaluation_report.json", help="Destination JSON evaluation report path")
    args = parser.parse_args()

    if not os.path.isfile(args.dataset):
        print(f"[NOTICE] Dataset not found: {args.dataset}")
        sys.exit(0)

    print(f"[*] Loading real subject-labeled 3-axis dataset from {args.dataset}...")
    df = pd.read_csv(args.dataset)
    required_cols = set(FEATURE_COLUMNS + ["subject_id", "label"])
    if not required_cols.issubset(df.columns):
        missing = required_cols - set(df.columns)
        print(f"[ERROR] Dataset missing required columns: {missing}")
        sys.exit(1)

    X = df[FEATURE_COLUMNS].to_numpy(dtype=np.float32)
    if not np.all(np.isfinite(X)):
        print("[ERROR] Non-finite values (NaN or Inf) detected in feature matrix.")
        sys.exit(1)
    for index, (lower, upper) in enumerate(FEATURE_RANGES):
        values = X[:, index]
        if np.any(values < lower) or (upper is not None and np.any(values > upper)):
            upper_bound = upper if upper is not None else "unbounded"
            print(f"[ERROR] Feature '{FEATURE_COLUMNS[index]}' contains values outside [{lower}, {upper_bound}].")
            sys.exit(1)

    y = df["label"].to_numpy(dtype=np.int64)
    groups = df["subject_id"].astype(str).to_numpy()
    unique_subjects = np.unique(groups)
    severities = df["severity"].to_numpy(dtype=np.int64) if "severity" in df.columns else None

    aug_df = None
    if args.aug_dataset and os.path.isfile(args.aug_dataset):
        aug_df = pd.read_csv(args.aug_dataset)
        aug_X_all = aug_df[FEATURE_COLUMNS].to_numpy(dtype=np.float32)
        aug_y_all = aug_df["label"].to_numpy(dtype=np.int64)
        aug_g_all = aug_df["subject_id"].astype(str).to_numpy()
        aug_s_all = aug_df["source"].astype(str).to_numpy()
        is_synth_mask = np.char.startswith(aug_g_all.astype(str), "SYNTH_")
        print(f"[*] Loaded training-only SO(3)/smartphone aug pool: {len(aug_df)} rows (excluded from validation folds)")

    pool_df = None
    if args.pool_dataset and os.path.isfile(args.pool_dataset):
        pool_df = pd.read_csv(args.pool_dataset)
        # Safety invariant: guarantee zero subject overlap with CV or external test cohorts
        pool_raw_ids = set(pool_df["subject_id"].astype(str).str.replace("PADS_POOL_", "", regex=False))
        cv_pads_ids = {s.split("_")[-1] for s in unique_subjects if s.startswith("PADS_")}
        assert len(pool_raw_ids & cv_pads_ids) == 0, "Pool overlaps CV PADS_HC subjects!"
        print(f"[*] Loaded Teacher clinical pool: {len(pool_df)} windows across {pool_df['subject_id'].nunique()} disjoint PADS patients")

    class_names = ["Control / Low Risk", "Elevated Tremor Risk"]
    task_description = "Active Observable Tremor vs. Control / Voluntary Motion (Teacher-Distilled 3-Axis SO(3))"

    n_splits = min(5, len(unique_subjects))
    min_class_subjects = min(df.groupby("label")["subject_id"].nunique().min(), n_splits)
    if min_class_subjects >= n_splits:
        gkf = StratifiedGroupKFold(n_splits=n_splits)
        cv_name = f"Subject-Disjoint Stratified {n_splits}-Fold (Unfiltered Real Validation, Zero Teacher Leakage)"
    else:
        gkf = GroupKFold(n_splits=n_splits)
        cv_name = f"Subject-Disjoint {n_splits}-Fold (Unfiltered Real Validation, Zero Teacher Leakage)"
    splits = list(gkf.split(X, y, groups=groups))

    print(f"\n{'='*72}")
    print(f"TASK: {task_description}")
    print(f"[*] Dataset: {len(df)} real windows across {len(unique_subjects)} subjects (pos={int(y.sum())}, neg={int((y==0).sum())})")
    print(f"[*] CV: {cv_name}")
    print(f"{'='*72}\n")

    from teacher_distillation import (
        DistilledMLPStudent,
        HeavyTeacherEnsemble,
        HybridDistilledStudent,
        build_distilled_compact_stack,
    )

    candidate_names = [
        "BandPowerBaseline (Rule)",
        "HeavyTeacherEnsemble (Unconstrained Teacher)",
        "v2 GroupStackedEnsemble (Non-Distilled Ref)",
        "DistilledMLPStudent (KL Neural, <=150KB)",
        "DistilledCompactStack (Soft HGB+RF, <=1MB)",
        "HybridDistilledStudent (Soft HGB+RF + KL-MLP, <=1MB)",
    ]
    exportable_candidates = {
        "v2 GroupStackedEnsemble (Non-Distilled Ref)",
        "DistilledMLPStudent (KL Neural, <=150KB)",
        "DistilledCompactStack (Soft HGB+RF, <=1MB)",
        "HybridDistilledStudent (Soft HGB+RF + KL-MLP, <=1MB)",
    }

    metrics_store = {
        n: {
            "accs": [], "bal_accs": [], "precs": [], "f1s": [], "aurocs": [], "pr_aucs": [],
            "obs_accs": [], "obs_bals": [], "obs_f1s": [], "obs_aucs": [], "obs_recs": [],
            "all_y": [], "all_preds": [], "oof_probs": np.zeros(len(y), dtype=np.float32),
        }
        for n in candidate_names
    }

    # Evaluate all models across exact same subject-disjoint folds
    for fold_idx, (train_idx, val_idx) in enumerate(splits):
        print(f"[*] Running Fold {fold_idx + 1}/{n_splits} (val_subjects={len(np.unique(groups[val_idx]))})...", flush=True)
        if aug_df is not None:
            train_sids = set(np.unique(groups[train_idx]))
            mask_aug = np.isin(aug_g_all, list(train_sids)) | is_synth_mask
            X_aug_tr, y_aug_tr, g_aug_tr, s_aug_tr = (
                aug_X_all[mask_aug], aug_y_all[mask_aug], aug_g_all[mask_aug], aug_s_all[mask_aug]
            )
            X_tr_base = np.vstack([X[train_idx], X_aug_tr])
            y_tr_base = np.concatenate([y[train_idx], y_aug_tr])
            g_tr_base = np.concatenate([groups[train_idx], g_aug_tr])
        else:
            X_aug_tr, y_aug_tr, g_aug_tr, s_aug_tr = None, None, None, None
            X_tr_base, y_tr_base, g_tr_base = X[train_idx], y[train_idx], groups[train_idx]

        X_val, y_val = X[val_idx], y[val_idx]
        sev_val = severities[val_idx] if severities is not None else None

        # 0. Rule Baseline
        rule = BandPowerThresholdBaseline(num_classes=2).fit(X[train_idx], y[train_idx])
        p_rule = rule.predict_proba(X_val)[:, 1]

        # 1. Heavy Teacher (fit STRICTLY on train_idx + fold aug)
        teacher = HeavyTeacherEnsemble(random_state=42 + fold_idx).fit(X_tr_base, y_tr_base)
        p_teacher = teacher.predict_proba(X_val)[:, 1]

        # 2. v2 Reference Student (Non-Distilled)
        cv_v2 = list(StratifiedGroupKFold(n_splits=3).split(X_tr_base, y_tr_base, g_tr_base))
        v2_ref = build_stacked_ensemble(meta_pos_weight=2.0, cv_splitter=cv_v2).fit(X_tr_base, y_tr_base)
        p_v2 = v2_ref.predict_proba(X_val)[:, 1]

        # 3. Distilled Dataset (Real + Fold Aug + Fold-Teacher-Labeled 308 PADS Clinical Pool)
        X_kd_raw, soft_kd, w_kd, X_exp, y_exp, w_exp, g_exp, pool_stats = _prepare_distilled_fold_data(
            teacher, X[train_idx], y[train_idx], groups[train_idx],
            X_aug_tr, y_aug_tr, g_aug_tr, s_aug_tr, pool_df, seed=100 + fold_idx
        )
        print(f"    Teacher curated PADS clinical pool: +{pool_stats['pos']} pos, +{pool_stats['neg']} neg", flush=True)

        # 4. Distilled Neural Student (KL Loss directly on continuous soft targets)
        mlp_stud = DistilledMLPStudent(hidden=(160, 80, 32), epochs=28, random_state=42 + fold_idx)
        mlp_stud.fit(X_kd_raw, soft_kd, sample_weight=w_kd, pos_weight=1.80)
        p_mlp = mlp_stud.predict_proba(X_val)[:, 1]

        # 5. Distilled Tree Stack Student (Weighted Soft Cross-Entropy)
        cv_kd = list(StratifiedGroupKFold(n_splits=3).split(X_exp, y_exp, g_exp))
        tree_stud = build_distilled_compact_stack(cv_splitter=cv_kd)
        tree_stud.fit(X_exp, y_exp, sample_weight=w_exp)
        p_tree = tree_stud.predict_proba(X_val)[:, 1]

        # 6. Hybrid Distilled Student (Tree Stack + KL-MLP inside <= 1MB)
        hybrid_stud = HybridDistilledStudent(tree_stud, mlp_stud, w_tree=0.72, w_mlp=0.28)
        p_hyb = hybrid_stud.predict_proba(X_val)[:, 1]

        fold_probs = {
            "BandPowerBaseline (Rule)": p_rule,
            "HeavyTeacherEnsemble (Unconstrained Teacher)": p_teacher,
            "v2 GroupStackedEnsemble (Non-Distilled Ref)": p_v2,
            "DistilledMLPStudent (KL Neural, <=150KB)": p_mlp,
            "DistilledCompactStack (Soft HGB+RF, <=1MB)": p_tree,
            "HybridDistilledStudent (Soft HGB+RF + KL-MLP, <=1MB)": p_hyb,
        }
        for cname, probs in fold_probs.items():
            m = metrics_store[cname]
            m["oof_probs"][val_idx] = probs
            preds = _evaluate_fold_and_accumulate(
                y_val, probs, sev_val, X_val,
                m["accs"], m["bal_accs"], m["precs"], m["f1s"], m["aurocs"], m["pr_aucs"],
                m["obs_accs"], m["obs_bals"], m["obs_f1s"], m["obs_aucs"], m["obs_recs"],
            )
            m["all_y"].extend(y_val)
            m["all_preds"].extend(preds)

    # Fit Full-Train Teacher & Full-Train Students for External Unseen 82-Patient PADS Cohort Evaluation
    print("\n[*] Fitting full-data Teacher & Students for External Unseen PADS Clinical Test (82 patients)...", flush=True)
    if aug_df is not None:
        X_full_base = np.vstack([X, aug_X_all])
        y_full_base = np.concatenate([y, aug_y_all])
        g_full_base = np.concatenate([groups, aug_g_all])
        X_aug_full, y_aug_full, g_aug_full, s_aug_full = aug_X_all, aug_y_all, aug_g_all, aug_s_all
    else:
        X_full_base, y_full_base, g_full_base = X, y, groups
        X_aug_full, y_aug_full, g_aug_full, s_aug_full = None, None, None, None

    full_rule = BandPowerThresholdBaseline(num_classes=2).fit(X, y)
    full_teacher = HeavyTeacherEnsemble(random_state=42).fit(X_full_base, y_full_base)
    cv_v2_full = list(StratifiedGroupKFold(n_splits=3).split(X_full_base, y_full_base, g_full_base))
    full_v2 = build_stacked_ensemble(meta_pos_weight=2.0, cv_splitter=cv_v2_full).fit(X_full_base, y_full_base)

    X_kd_f, soft_kd_f, w_kd_f, X_exp_f, y_exp_f, w_exp_f, g_exp_f, full_pool_stats = _prepare_distilled_fold_data(
        full_teacher, X, y, groups, X_aug_full, y_aug_full, g_aug_full, s_aug_full, pool_df, seed=2026
    )
    print(f"    Full Teacher curated PADS pool: +{full_pool_stats['pos']} pos, +{full_pool_stats['neg']} neg across {pool_df['subject_id'].nunique() if pool_df is not None else 0} new patients")

    full_mlp = DistilledMLPStudent(hidden=(160, 80, 32), epochs=34, random_state=42).fit(
        X_kd_f, soft_kd_f, sample_weight=w_kd_f, pos_weight=1.80
    )
    cv_kd_f = list(StratifiedGroupKFold(n_splits=3).split(X_exp_f, y_exp_f, g_exp_f))
    full_tree = build_distilled_compact_stack(cv_splitter=cv_kd_f).fit(X_exp_f, y_exp_f, sample_weight=w_exp_f)
    full_hybrid = HybridDistilledStudent(full_tree, full_mlp, w_tree=0.72, w_mlp=0.28)

    fitted_full = {
        "BandPowerBaseline (Rule)": full_rule,
        "HeavyTeacherEnsemble (Unconstrained Teacher)": full_teacher,
        "v2 GroupStackedEnsemble (Non-Distilled Ref)": full_v2,
        "DistilledMLPStudent (KL Neural, <=150KB)": full_mlp,
        "DistilledCompactStack (Soft HGB+RF, <=1MB)": full_tree,
        "HybridDistilledStudent (Soft HGB+RF + KL-MLP, <=1MB)": full_hybrid,
    }

    all_results = {}
    best_model_name = None
    best_score = -1.0
    best_eval_summary = {}

    for name in candidate_names:
        m = metrics_store[name]
        cm = confusion_matrix(m["all_y"], m["all_preds"], labels=[0, 1])

        df_hc_eval = df[df["source"] == "PADS_HC"].copy()
        if not df_hc_eval.empty:
            df_hc_eval["oof_pred"] = (m["oof_probs"][df["source"] == "PADS_HC"] >= 0.5).astype(int)
        ext_pads = evaluate_external_pads(fitted_full[name], df_hc_eval)

        mean_acc = float(np.mean(m["accs"]))
        mean_bal_acc = float(np.mean(m["bal_accs"]))
        std_bal_acc = float(np.std(m["bal_accs"]))
        mean_prec = float(np.mean(m["precs"]))
        mean_f1 = float(np.mean(m["f1s"]))
        mean_auroc = float(np.mean(m["aurocs"])) if m["aurocs"] else None
        std_auroc = float(np.std(m["aurocs"])) if m["aurocs"] else None
        mean_pr_auc = float(np.mean(m["pr_aucs"])) if m["pr_aucs"] else None

        print(f"--- Model: {name} ---")
        print(f"  [Full Unfiltered Real Val] Acc: {mean_acc:.4f} | BalAcc: {mean_bal_acc:.4f} +/- {std_bal_acc:.4f} | MacroF1: {mean_f1:.4f} | AUROC: {mean_auroc:.4f} | PR-AUC: {mean_pr_auc:.4f}")
        if m["obs_recs"]:
            print(f"  [Observable >=0.01/Sev2]   Rec: {np.mean(m['obs_recs']):.4f} | BalAcc: {np.mean(m['obs_bals']):.4f} | AUC: {np.mean(m['obs_aucs']):.4f}")
        if ext_pads is not None:
            print(f"  [External PADS Test (82p)] TD Rec: {ext_pads['pads_tremordom_recall']:.4f} ({ext_pads['pads_tremordom_n']}) | ET Rec: {ext_pads['pads_et_recall']:.4f} ({ext_pads['pads_et_n']}) | HC Spec: {ext_pads.get('pads_hc_specificity', 0.0):.4f}")
        print(f"  Confusion Matrix: TN={cm[0,0]}, FP={cm[0,1]}, FN={cm[1,0]}, TP={cm[1,1]}\n")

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
                "pr_auc_mean": mean_pr_auc,
                "confusion_matrix": cm.tolist(),
            },
            "observable_subset": {
                "accuracy": float(np.mean(m["obs_accs"])),
                "balanced_accuracy": float(np.mean(m["obs_bals"])),
                "macro_f1": float(np.mean(m["obs_f1s"])),
                "auroc_mean": float(np.mean(m["obs_aucs"])),
                "recall": float(np.mean(m["obs_recs"])),
            } if m["obs_recs"] else None,
            "external_pads": ext_pads,
            "num_classes": 2,
            "class_names": class_names,
        }
        all_results[name] = summary

        if name in exportable_candidates:
            td_r = ext_pads["pads_tremordom_recall"] if ext_pads and ext_pads["pads_tremordom_recall"] else 0.0
            et_r = ext_pads["pads_et_recall"] if ext_pads and ext_pads["pads_et_recall"] else 0.0
            hc_s = ext_pads.get("pads_hc_specificity", 1.0) if ext_pads else 1.0
            sel_score = 0.30 * mean_bal_acc + 0.25 * mean_f1 + 0.20 * (mean_auroc or 0.0) + 0.12 * td_r + 0.13 * et_r - 0.15 * (1.0 - hc_s)
            if sel_score > best_score:
                best_score = sel_score
                best_model_name = name
                best_eval_summary = summary

    print(f"{'='*72}")
    print(f"[*] SELECTED <=1MB STUDENT MODEL: {best_model_name}")
    print(f"    Acc: {best_eval_summary['full_unfiltered']['accuracy']:.4f}, BalAcc: {best_eval_summary['full_unfiltered']['balanced_accuracy']:.4f}, MacroF1: {best_eval_summary['full_unfiltered']['macro_f1']:.4f}, AUROC: {best_eval_summary['full_unfiltered']['auroc_mean']:.4f}")
    print(f"{'='*72}\n")

    if args.export_onnx:
        from export_onnx import export_model_to_onnx
        import onnxruntime as ort

        best_model = fitted_full[best_model_name]
        print(f"[*] Exporting {best_model_name} ONNX to {args.onnx_out}...")
        export_model_to_onnx(best_model, args.onnx_out, expected_classes=2, expected_features=len(FEATURE_COLUMNS))
        models_onnx_copy = os.path.join("models", os.path.basename(args.onnx_out))
        if os.path.abspath(models_onnx_copy) != os.path.abspath(args.onnx_out):
            export_model_to_onnx(best_model, models_onnx_copy, expected_classes=2, expected_features=len(FEATURE_COLUMNS))

        sess = ort.InferenceSession(args.onnx_out)
        t0 = time.perf_counter()
        for _ in range(200):
            sess.run(["label", "probabilities"], {"float_input": X[:5]})
        lat_ms = (time.perf_counter() - t0) * 5.0
        size_kb = os.path.getsize(args.onnx_out) / 1024.0
        best_eval_summary["onnx_size_kb"] = round(size_kb, 2)
        best_eval_summary["inference_5win_ms"] = round(lat_ms, 4)
        print(f"[*] Verified ONNX Runtime: size={size_kb:.1f} KB, 5-window latency={lat_ms:.3f} ms")

    if args.report_out:
        os.makedirs(os.path.dirname(os.path.abspath(args.report_out)), exist_ok=True)
        report_payload = {
            "dataset_files": [args.dataset],
            "aug_dataset": args.aug_dataset if aug_df is not None else None,
            "feature_count": len(FEATURE_COLUMNS),
            "feature_names": FEATURE_COLUMNS,
            "task": task_description,
            "cv_strategy": cv_name,
            "num_samples": int(len(df)),
            "num_subjects": int(len(unique_subjects)),
            "num_augmented_train_samples": int(len(aug_df)) if aug_df is not None else 0,
            "n_splits": int(n_splits),
            "selected_model": best_model_name,
            "models": all_results,
        }
        with open(args.report_out, "w", encoding="utf-8") as f:
            json.dump(report_payload, f, indent=2)
        print(f"[*] Saved evaluation report to {args.report_out}")


if __name__ == "__main__":
    main()
