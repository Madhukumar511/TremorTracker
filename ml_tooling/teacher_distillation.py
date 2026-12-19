#!/usr/bin/env python3
"""
Privileged Clinical Teacher & Soft-Target Knowledge Distillation Module.

Architecture:
1. HeavyTeacherEnsemble: Unrestricted multi-family classifier (ExtraTrees + RandomForest +
   HistGradientBoosting + deep MLP) trained strictly on fold-isolated real labeled data +
   training-only 3D SO(3) / smartphone-physics augmentations.
2. Privileged Clinical & Temporal Labeling Oracle: Applies sequence smoothing across adjacent
   5s recording windows plus PhysioNet PADS clinical metadata rules (`condition`, `disease_comment`,
   `task`) and biophysical spectral/stationarity checks across the separate 308-patient PADS cohort
   (strictly disjoint from CV validation and external TD/ET test cohorts).
3. Soft-Target Knowledge Distillation: Converts continuous calibrated Teacher probability
   targets into exact soft-target cross-entropy training pairs `(y=1, w*p)` & `(y=0, w*(1-p))`,
   plus an optional lightweight NumPy-trained KL-distilled Neural Student for ONNX comparison.
"""

import os
import numpy as np
import pandas as pd
from sklearn.ensemble import (
    ExtraTreesClassifier,
    HistGradientBoostingClassifier,
    RandomForestClassifier,
    StackingClassifier,
)
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import StratifiedGroupKFold
from sklearn.neural_network import MLPClassifier
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import RobustScaler


class HeavyTeacherEnsemble:
    """Unrestricted high-capacity multi-family Teacher (never deployed to mobile)."""

    def __init__(self, random_state: int = 42):
        self.random_state = random_state
        self.et = ExtraTreesClassifier(
            n_estimators=240,
            max_depth=16,
            min_samples_leaf=3,
            class_weight={0: 1.0, 1: 2.2},
            random_state=random_state,
            n_jobs=4,
        )
        self.rf = RandomForestClassifier(
            n_estimators=240,
            max_depth=15,
            min_samples_leaf=3,
            class_weight={0: 1.0, 1: 2.2},
            random_state=random_state,
            n_jobs=4,
        )
        self.hgb = HistGradientBoostingClassifier(
            max_iter=300,
            max_depth=7,
            learning_rate=0.04,
            min_samples_leaf=20,
            l2_regularization=1.5,
            class_weight={0: 1.0, 1: 2.0},
            random_state=random_state,
        )
        self.mlp = Pipeline([
            ("sc", RobustScaler()),
            (
                "mlp",
                MLPClassifier(
                    hidden_layer_sizes=(256, 128, 64),
                    max_iter=45,
                    batch_size=1024,
                    n_iter_no_change=5,
                    tol=1e-3,
                    early_stopping=True,
                    alpha=3e-3,
                    random_state=random_state,
                ),
            ),
        ])

    def fit(self, X: np.ndarray, y: np.ndarray):
        self.et.fit(X, y)
        self.rf.fit(X, y)
        self.hgb.fit(X, y)
        self.mlp.fit(X, y)
        return self

    def predict_proba(self, X: np.ndarray) -> np.ndarray:
        p1 = (
            0.34 * self.hgb.predict_proba(X)[:, 1]
            + 0.24 * self.et.predict_proba(X)[:, 1]
            + 0.24 * self.rf.predict_proba(X)[:, 1]
            + 0.18 * self.mlp.predict_proba(X)[:, 1]
        )
        p1 = np.clip(p1, 0.0, 1.0).astype(np.float32)
        return np.column_stack([1.0 - p1, p1]).astype(np.float32)


def generate_privileged_teacher_pool(
    teacher: HeavyTeacherEnsemble,
    df_pool: pd.DataFrame,
    feature_cols: list,
    max_neg_ratio: float = 4.5,
    seed: int = 42,
):
    """
    Uses the trained HeavyTeacherEnsemble + privileged recording-level sequence context +
    clinical metadata & DSP invariants to synthesize clean, soft-labeled clinical training data
    from the 308-patient PhysioNet PADS clinical pool.
    Returns `(X_sel, p_soft_sel, w_sel, g_sel, stats)`.
    """
    if df_pool is None or df_pool.empty:
        return None, None, None, None, {"pos": 0, "neg": 0}

    X_pool = df_pool[feature_cols].to_numpy(dtype=np.float32)
    p_raw = teacher.predict_proba(X_pool)[:, 1].astype(np.float64)

    pool = df_pool[["subject_id", "condition", "disease_comment", "task", "wrist", "window_idx"]].copy()
    pool["p_raw"] = p_raw

    # Privileged Cue 1: Temporal continuity across overlapping windows in the same (subject, task, wrist) recording
    rec_mean = pool.groupby(["subject_id", "task", "wrist"])["p_raw"].transform("mean").to_numpy()
    p_seq = 0.68 * p_raw + 0.32 * rec_mean

    # Privileged Cue 2: Patient clinical phenotype & task context
    comm_lower = pool["disease_comment"].fillna("").astype(str).str.lower().to_numpy()
    cond_str = pool["condition"].fillna("").astype(str).to_numpy()
    tasks = pool["task"].fillna("").astype(str).to_numpy()

    is_tremor_diag = np.array([
        ("tremor" in c or "mixed" in c or "swedd" in c or "essential" in c or cond == "Essential Tremor")
        for c, cond in zip(comm_lower, cond_str)
    ])
    is_akinetic_diag = np.array([
        (("akinetic" in c or "rigid" in c or "hypokinetic" in c or "psp" in c or "msa" in c)
         and ("tremor" not in c) and ("mixed" not in c))
        for c in comm_lower
    ])
    resting_hold_tasks = {"Relaxed", "RelaxedTask", "StretchHold", "LiftHold", "HoldWeight", "Entrainment"}
    action_tasks = {"PointFinger", "TouchIndex", "TouchNose", "CrossArms", "DrinkGlas"}
    is_rest_hold = np.isin(tasks, list(resting_hold_tasks))
    is_action = np.isin(tasks, list(action_tasks))

    # Privileged Cue 3: Biophysical DSP tremor coherence invariants
    dom_freq = df_pool["dominant_frequency_hz"].to_numpy()
    ratio = df_pool["tremor_band_power_ratio"].to_numpy()
    low_to_tr = df_pool["log_low_to_tremor_ratio"].to_numpy()
    flatness = df_pool["spectral_flatness"].to_numpy()
    ac = df_pool["autocorr_peak_3d"].to_numpy()
    stat = df_pool["temporal_stationarity"].to_numpy()
    power = df_pool["tremor_band_power"].to_numpy()

    phys_pos_ok = (
        (power >= 0.005)
        & (ratio >= 0.55)
        & (dom_freq >= 3.4)
        & (dom_freq <= 8.8)
        & (ac >= 0.40)
        & (stat >= 0.30)
        & (flatness <= 0.35)
    )

    # Tiered clinical positive acceptance rules
    pos_mask = phys_pos_ok & (
        (is_tremor_diag & is_rest_hold & (p_seq >= 0.68))
        | ((~is_akinetic_diag) & is_rest_hold & (p_seq >= 0.80))
        | (is_action & is_tremor_diag & (p_seq >= 0.86) & (ac >= 0.52))
        | (p_seq >= 0.91)
    )

    # Clean non-tremor clinical negative acceptance rules (slow bradykinesia, reaching, quiet rest)
    neg_mask = (~pos_mask) & (
        (p_seq <= 0.14)
        | (is_action & (p_seq <= 0.24) & (low_to_tr >= 0.30) & (ac < 0.50))
        | (is_akinetic_diag & (p_seq <= 0.22) & (ac < 0.48) & (power < 0.05))
    )

    pos_idx = np.where(pos_mask)[0]
    neg_idx = np.where(neg_mask)[0]

    rng = np.random.default_rng(seed)
    max_neg = max(1, int(round(len(pos_idx) * max_neg_ratio)))
    if len(neg_idx) > max_neg:
        # Prioritize hard negative boundary windows (bradykinesia / reaching with 0.02..0.24 prob)
        hard_neg = neg_idx[p_seq[neg_idx] >= 0.025]
        easy_neg = neg_idx[p_seq[neg_idx] < 0.025]
        n_hard = min(len(hard_neg), int(0.65 * max_neg))
        n_easy = min(len(easy_neg), max_neg - n_hard)
        sel_hard = rng.choice(hard_neg, size=n_hard, replace=False) if n_hard > 0 else np.array([], dtype=int)
        sel_easy = rng.choice(easy_neg, size=n_easy, replace=False) if n_easy > 0 else np.array([], dtype=int)
        neg_idx = np.concatenate([sel_hard, sel_easy])

    sel_idx = np.concatenate([pos_idx, neg_idx])
    p_soft = np.empty(len(sel_idx), dtype=np.float32)
    weights = np.empty(len(sel_idx), dtype=np.float32)

    n_pos = len(pos_idx)
    p_soft[:n_pos] = np.clip(0.85 * p_seq[pos_idx] + 0.15 * is_tremor_diag[pos_idx].astype(np.float64), 0.78, 0.99)
    weights[:n_pos] = np.where(is_tremor_diag[pos_idx], 0.90, 0.75).astype(np.float32)

    p_soft[n_pos:] = np.clip(0.55 * p_seq[neg_idx], 0.01, 0.18).astype(np.float32)
    weights[n_pos:] = 0.70

    g_sel = df_pool["subject_id"].astype(str).to_numpy()[sel_idx]
    return X_pool[sel_idx], p_soft, weights, g_sel, {"pos": int(n_pos), "neg": int(len(neg_idx))}


def expand_soft_targets_for_distillation(
    X: np.ndarray,
    soft_probs: np.ndarray,
    base_weights: np.ndarray,
    groups: np.ndarray = None,
    pos_class_boost: float = 1.65,
    min_weight: float = 0.025,
):
    """
    Expands each sample `(X_i, p_i, w_i)` into exact binary cross-entropy pairs:
      `(X_i, 1, w_i * p_i * pos_class_boost)` and `(X_i, 0, w_i * (1 - p_i))`
    so sklearn tree ensembles and linear meta-learners minimize exact weighted KL(P_teacher || P_student).
    """
    p = np.clip(soft_probs.astype(np.float64), 0.0, 1.0)
    w = base_weights.astype(np.float64)
    w1 = w * p * pos_class_boost
    w0 = w * (1.0 - p)

    mask1 = w1 > min_weight
    mask0 = w0 > min_weight
    X_exp = np.vstack([X[mask1], X[mask0]]).astype(np.float32)
    y_exp = np.concatenate([np.ones(np.sum(mask1), dtype=np.int64), np.zeros(np.sum(mask0), dtype=np.int64)])
    w_exp = np.concatenate([w1[mask1], w0[mask0]]).astype(np.float32)
    g_exp = np.concatenate([groups[mask1], groups[mask0]]) if groups is not None else None
    return X_exp, y_exp, w_exp, g_exp


class DistilledMLPStudent:
    """
    Lightweight Float32 Neural Network Student trained via Mini-Batch Adam on exact continuous
    Teacher soft probability targets: KL(t_i || sigmoid(z_i)), packaged into <150 KB ONNX
    or combined cleanly with our distilled tree stack inside <=1 MB.
    """

    def __init__(self, hidden=(160, 80, 32), lr=4.5e-3, l2=1.2e-3, epochs=28, batch_size=1024, random_state=42):
        self.hidden = hidden
        self.lr = lr
        self.l2 = l2
        self.epochs = epochs
        self.batch_size = batch_size
        self.random_state = random_state
        self.classes_ = np.array([0, 1], dtype=np.int64)

    def _fit_scaler(self, X):
        med = np.median(X, axis=0)
        q75 = np.percentile(X, 75, axis=0)
        q25 = np.percentile(X, 25, axis=0)
        iqr = q75 - q25
        iqr = np.where(iqr > 1e-6, iqr, 1.0)
        self.center_ = med.astype(np.float32)
        self.scale_ = (1.0 / iqr).astype(np.float32)

    def _transform(self, X):
        return np.clip((X.astype(np.float32) - self.center_) * self.scale_, -10.0, 10.0)

    def fit(self, X: np.ndarray, soft_targets: np.ndarray, sample_weight: np.ndarray = None, pos_weight: float = 1.65):
        self._fit_scaler(X)
        Xn = self._transform(X).astype(np.float32)
        t = np.clip(soft_targets.astype(np.float32), 1e-4, 1.0 - 1e-4)
        w = np.ones(len(X), dtype=np.float32) if sample_weight is None else sample_weight.astype(np.float32)
        w = w * np.where(t >= 0.5, pos_weight, 1.0).astype(np.float32)

        rng = np.random.default_rng(self.random_state)
        dims = [X.shape[1], *self.hidden, 1]
        self.W = []
        self.b = []
        self.mW = []
        self.vW = []
        self.mb = []
        self.vb = []
        for i in range(len(dims) - 1):
            Wi = rng.normal(0.0, np.sqrt(2.0 / dims[i]), size=(dims[i], dims[i + 1])).astype(np.float32)
            bi = np.zeros(dims[i + 1], dtype=np.float32)
            self.W.append(Wi)
            self.b.append(bi)
            self.mW.append(np.zeros_like(Wi))
            self.vW.append(np.zeros_like(Wi))
            self.mb.append(np.zeros_like(bi))
            self.vb.append(np.zeros_like(bi))

        n = len(Xn)
        step = 0
        b1, b2, eps = np.float32(0.9), np.float32(0.999), np.float32(1e-7)
        l2_f = np.float32(self.l2)
        for ep in range(self.epochs):
            perm = rng.permutation(n)
            lr_now = np.float32(max(self.lr * (0.5 * (1.0 + np.cos(np.pi * ep / max(1, self.epochs - 1)))), 2e-4))
            for s in range(0, n, self.batch_size):
                idx = perm[s : s + self.batch_size]
                xb = Xn[idx]
                tb = t[idx, None]
                wb = w[idx, None]

                acts = [xb]
                pre = []
                h = xb
                for li in range(len(self.W) - 1):
                    z = h @ self.W[li] + self.b[li]
                    pre.append(z)
                    h = np.maximum(np.float32(0.0), z)
                    acts.append(h)
                logits = np.clip(h @ self.W[-1] + self.b[-1], -20.0, 20.0)
                prob = np.float32(1.0) / (np.float32(1.0) + np.exp(-logits))

                w_sum = np.float32(max(float(np.sum(wb)), 1e-6))
                dz = wb * (prob - tb) / w_sum

                step += 1
                bc1 = np.float32(1.0 - 0.9 ** step)
                bc2 = np.float32(1.0 - 0.999 ** step)
                for li in reversed(range(len(self.W))):
                    dW = acts[li].T @ dz + l2_f * self.W[li]
                    db = np.sum(dz, axis=0)
                    if li > 0:
                        dz = (dz @ self.W[li].T) * (pre[li - 1] > 0.0)

                    self.mW[li] = b1 * self.mW[li] + np.float32(0.1) * dW
                    self.vW[li] = b2 * self.vW[li] + np.float32(0.001) * (dW * dW)
                    m_hat = self.mW[li] / bc1
                    v_hat = self.vW[li] / bc2
                    self.W[li] -= lr_now * m_hat / (np.sqrt(v_hat) + eps)

                    self.mb[li] = b1 * self.mb[li] + np.float32(0.1) * db
                    self.vb[li] = b2 * self.vb[li] + np.float32(0.001) * (db * db)
                    mb_hat = self.mb[li] / bc1
                    vb_hat = self.vb[li] / bc2
                    self.b[li] -= lr_now * mb_hat / (np.sqrt(vb_hat) + eps)
        return self

    def predict_proba(self, X: np.ndarray) -> np.ndarray:
        h = self._transform(X).astype(np.float32)
        for li in range(len(self.W) - 1):
            h = np.maximum(np.float32(0.0), h @ self.W[li] + self.b[li])
        logits = np.clip(h @ self.W[-1] + self.b[-1], -20.0, 20.0).ravel()
        p1 = (1.0 / (1.0 + np.exp(-logits.astype(np.float64)))).astype(np.float32)
        return np.column_stack([1.0 - p1, p1]).astype(np.float32)


def export_distilled_mlp_to_onnx(student: DistilledMLPStudent, output_path: str, max_bytes: int = 1_048_576):
    """Exports DistilledMLPStudent cleanly to standard Opset 15 ONNX matching Android contract."""
    import onnx
    from onnx import TensorProto, helper, numpy_helper
    from export_onnx import validate_model_contract

    nodes = []
    inits = []
    n_feat = int(student.center_.shape[0])

    # Scaler: clip((x - center) * scale, -10, 10)
    inits.append(numpy_helper.from_array(student.center_.astype(np.float32), name="sc_center"))
    inits.append(numpy_helper.from_array(student.scale_.astype(np.float32), name="sc_scale"))
    inits.append(numpy_helper.from_array(np.array(-10.0, dtype=np.float32), name="clip_min"))
    inits.append(numpy_helper.from_array(np.array(10.0, dtype=np.float32), name="clip_max"))

    nodes.append(helper.make_node("Sub", ["float_input", "sc_center"], ["x_sub"]))
    nodes.append(helper.make_node("Mul", ["x_sub", "sc_scale"], ["x_scaled"]))
    nodes.append(helper.make_node("Clip", ["x_scaled", "clip_min", "clip_max"], ["h_0"]))

    curr = "h_0"
    for li, (Wi, bi) in enumerate(zip(student.W, student.b)):
        w_name = f"W_{li}"
        b_name = f"b_{li}"
        inits.append(numpy_helper.from_array(Wi.astype(np.float32), name=w_name))
        inits.append(numpy_helper.from_array(bi.astype(np.float32), name=b_name))
        z_name = f"z_{li}"
        nodes.append(helper.make_node("Gemm", [curr, w_name, b_name], [z_name]))
        if li < len(student.W) - 1:
            next_h = f"h_{li + 1}"
            nodes.append(helper.make_node("Relu", [z_name], [next_h]))
            curr = next_h
        else:
            curr = z_name

    # Logits [N, 1] -> [N, 2] = [0, z] -> Softmax -> probabilities; ArgMax -> label (INT64)
    inits.append(numpy_helper.from_array(np.array(0.0, dtype=np.float32), name="zero_scalar"))
    nodes.append(helper.make_node("Mul", [curr, "zero_scalar"], ["z_zero"]))
    nodes.append(helper.make_node("Concat", ["z_zero", curr], ["logits2"], axis=1))
    nodes.append(helper.make_node("Softmax", ["logits2"], ["probabilities"], axis=1))
    nodes.append(helper.make_node("ArgMax", ["probabilities"], ["label"], axis=1, keepdims=0))

    inp = helper.make_tensor_value_info("float_input", TensorProto.FLOAT, [None, n_feat])
    out_lbl = helper.make_tensor_value_info("label", TensorProto.INT64, [None])
    out_prob = helper.make_tensor_value_info("probabilities", TensorProto.FLOAT, [None, 2])

    graph = helper.make_graph(nodes, "DistilledMLPStudent", [inp], [out_lbl, out_prob], initializer=inits)
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 15)], ir_version=8)
    onnx.checker.check_model(model)
    validate_model_contract(model, onnx, expected_classes=2, expected_features=n_feat)
    raw = model.SerializeToString()
    if max_bytes is not None and len(raw) > max_bytes:
        raise ValueError(f"DistilledMLP ONNX size ({len(raw)} bytes) exceeds {max_bytes}-byte budget.")
    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)
    with open(output_path, "wb") as f:
        f.write(raw)
    return model, len(raw)


def build_distilled_compact_stack(cv_splitter=None):
    """Compact <= 1 MB Student StackingClassifier trained cleanly via weighted soft cross-entropy."""
    estimators = [
        (
            "hgb",
            HistGradientBoostingClassifier(
                max_iter=185,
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
                n_estimators=44,
                max_depth=8,
                min_samples_leaf=6,
                random_state=42,
                n_jobs=4,
            ),
        ),
    ]
    return StackingClassifier(
        estimators=estimators,
        final_estimator=LogisticRegression(alpha=1.0, random_state=42),
        stack_method="predict_proba",
        cv=cv_splitter if cv_splitter is not None else 3,
        n_jobs=1,
    )


class HybridDistilledStudent:
    """Pairs a soft-distilled compact Tree Stack with a soft-distilled KL Neural Student."""

    def __init__(self, tree_model, mlp_student: DistilledMLPStudent, w_tree: float = 0.65, w_mlp: float = 0.35):
        self.tree_model = tree_model
        self.mlp_student = mlp_student
        self.w_tree = float(w_tree)
        self.w_mlp = float(w_mlp)
        self.classes_ = np.array([0, 1], dtype=np.int64)

    def predict_proba(self, X: np.ndarray) -> np.ndarray:
        p_t = self.tree_model.predict_proba(X).astype(np.float32)
        p_m = self.mlp_student.predict_proba(X).astype(np.float32)
        return np.clip(self.w_tree * p_t + self.w_mlp * p_m, 0.0, 1.0).astype(np.float32)

    def predict(self, X: np.ndarray) -> np.ndarray:
        probs = self.predict_proba(X)
        return np.argmax(probs, axis=1).astype(np.int64)


def _prefix_onnx_subgraph(model, prefix: str, shared_input_name: str):
    """Renames all internal nodes, tensors, and initializers with `prefix` while binding `shared_input_name`."""
    rename = {}
    orig_inputs = {vi.name for vi in model.graph.input}
    for init in model.graph.initializer:
        rename[init.name] = f"{prefix}{init.name}"
    for node in model.graph.node:
        for out in node.output:
            if out:
                rename[out] = f"{prefix}{out}"

    def map_name(n):
        if not n:
            return ""
        if n in orig_inputs:
            return shared_input_name
        return rename.get(n, f"{prefix}{n}")

    new_inits = []
    for init in model.graph.initializer:
        cloned = type(init)()
        cloned.CopyFrom(init)
        cloned.name = rename[init.name]
        new_inits.append(cloned)

    new_nodes = []
    for idx, node in enumerate(model.graph.node):
        cloned = type(node)()
        cloned.CopyFrom(node)
        cloned.name = f"{prefix}{node.name or f'node_{idx}'}"
        cloned.input[:] = [map_name(x) for x in node.input]
        cloned.output[:] = [map_name(y) for y in node.output]
        new_nodes.append(cloned)

    prob_out = map_name("probabilities")
    return new_nodes, new_inits, prob_out


def export_hybrid_distilled_to_onnx(
    hybrid: HybridDistilledStudent,
    output_path: str = "app/src/main/assets/tremor_classifier.onnx",
    expected_features: int = 18,
    max_bytes: int = 1_048_576,
):
    """
    Exports a HybridDistilledStudent (`Distilled Tree Stack` + `Distilled KL MLP`) into a single
    compact <=1 MB ONNX model matching the Android schema (`float_input` -> `label`, `probabilities`).
    """
    import onnx
    from onnx import TensorProto, helper, numpy_helper
    from skl2onnx import convert_sklearn
    from skl2onnx.common.data_types import FloatTensorType, Int64TensorType
    from export_onnx import validate_model_contract

    initial_type = [("float_input", FloatTensorType([None, expected_features]))]
    tree_onnx = convert_sklearn(
        hybrid.tree_model,
        initial_types=initial_type,
        options={type(hybrid.tree_model): {"zipmap": False}},
        final_types=[("label", Int64TensorType([None])), ("probabilities", FloatTensorType([None, 2]))],
        target_opset=15,
    )
    mlp_onnx, _ = export_distilled_mlp_to_onnx(
        hybrid.mlp_student,
        output_path=os.path.join("models", "_tmp_distilled_mlp.onnx"),
    )
    if os.path.exists(os.path.join("models", "_tmp_distilled_mlp.onnx")):
        os.remove(os.path.join("models", "_tmp_distilled_mlp.onnx"))

    tr_nodes, tr_inits, tr_prob = _prefix_onnx_subgraph(tree_onnx, "tr_", "float_input")
    nn_nodes, nn_inits, nn_prob = _prefix_onnx_subgraph(mlp_onnx, "nn_", "float_input")

    w_tr_init = numpy_helper.from_array(np.array(hybrid.w_tree, dtype=np.float32), name="blend_w_tree")
    w_nn_init = numpy_helper.from_array(np.array(hybrid.w_mlp, dtype=np.float32), name="blend_w_mlp")

    blend_nodes = [
        helper.make_node("Mul", [tr_prob, "blend_w_tree"], ["tr_weighted"], name="blend_mul_tr"),
        helper.make_node("Mul", [nn_prob, "blend_w_mlp"], ["nn_weighted"], name="blend_mul_nn"),
        helper.make_node("Add", ["tr_weighted", "nn_weighted"], ["probabilities"], name="blend_add"),
        helper.make_node("ArgMax", ["probabilities"], ["label"], axis=1, keepdims=0, name="blend_argmax"),
    ]

    all_nodes = tr_nodes + nn_nodes + blend_nodes
    all_inits = tr_inits + nn_inits + [w_tr_init, w_nn_init]

    # Collect required opset imports (ai.onnx opset 15 + ai.onnx.ml opset 1 from tree_onnx)
    opsets = {op.domain: op.version for op in tree_onnx.opset_import}
    opsets[""] = max(opsets.get("", 15), 15)
    opset_imports = [helper.make_opsetid(dom, ver) for dom, ver in sorted(opsets.items())]

    inp = helper.make_tensor_value_info("float_input", TensorProto.FLOAT, [None, expected_features])
    out_lbl = helper.make_tensor_value_info("label", TensorProto.INT64, [None])
    out_prob = helper.make_tensor_value_info("probabilities", TensorProto.FLOAT, [None, 2])

    graph = helper.make_graph(all_nodes, "DistilledHybridTremorStudent", [inp], [out_lbl, out_prob], initializer=all_inits)
    merged = helper.make_model(graph, opset_imports=opset_imports, ir_version=max(tree_onnx.ir_version, 8))
    onnx.checker.check_model(merged)
    validate_model_contract(merged, onnx, expected_classes=2, expected_features=expected_features)

    raw = merged.SerializeToString()
    if max_bytes is not None and len(raw) > max_bytes:
        raise ValueError(f"Hybrid Distilled ONNX size ({len(raw)} bytes) exceeds {max_bytes}-byte budget.")

    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)
    with open(output_path, "wb") as f:
        f.write(raw)
    print(f"[SUCCESS] Hybrid Distilled ONNX exported ({len(raw) / 1024:.1f} KB) at: {output_path}")
    return merged, len(raw)

