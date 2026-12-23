"""
Multi-model Machine Learning Training & Evaluation Pipeline.

Đọc bundle từ Data Pipeline (prepared_v2.joblib) với 3 tập Train / Validation / Test
đã chia theo thời gian (không data leakage).

Thuật toán so sánh:
- DummyClassifier (baseline)
- LogisticRegression (linear baseline với class_weight="balanced")
- RandomForestClassifier (tree ensemble với class_weight="balanced_subsample")
- HistGradientBoostingClassifier (gradient boosting với class_weight="balanced")
- IsolationForest (unsupervised anomaly detection)

Quy trình:
1. Huấn luyện các mô hình chỉ trên tập Train.
2. Tối ưu ngưỡng phân loại (threshold) chỉ trên tập Validation.
3. Lựa chọn mô hình tốt nhất dựa trên Validation (PR-AUC, F1, ROC-AUC).
4. Đánh giá cuối cùng trên tập Test (giữ nguyên phân phối thực tế).
5. Lưu comparison report, confusion matrix, classification report và candidate artifact.

Không ghi đè model artifact hiện hành (models/fraud_detection_v1.joblib).
"""

from __future__ import annotations

import json
import logging
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import joblib
import numpy as np
import pandas as pd
from sklearn.dummy import DummyClassifier
from sklearn.ensemble import HistGradientBoostingClassifier, IsolationForest, RandomForestClassifier
from sklearn.inspection import permutation_importance
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import (
    accuracy_score,
    average_precision_score,
    classification_report,
    confusion_matrix,
    f1_score,
    precision_recall_curve,
    precision_score,
    recall_score,
    roc_auc_score,
)


BASE_DIR = Path(__file__).resolve().parent
DEFAULT_PREPARED_BUNDLE = BASE_DIR / "outputs" / "pipeline" / "prepared_v2.joblib"
DEFAULT_EXPERIMENTS_DIR = BASE_DIR / "outputs" / "experiments"
RANDOM_STATE = 42


@dataclass(frozen=True)
class TrainConfig:
    prepared_bundle_path: Path = DEFAULT_PREPARED_BUNDLE
    output_dir: Path = DEFAULT_EXPERIMENTS_DIR
    random_state: int = RANDOM_STATE
    rf_n_estimators: int = 300
    rf_max_depth: int = 16
    hgb_max_iter: int = 300
    if_n_estimators: int = 300


def configure_logger(log_path: Path | None = None) -> logging.Logger:
    logger = logging.getLogger("fraud_train_pipeline")
    logger.setLevel(logging.INFO)
    logger.handlers.clear()
    formatter = logging.Formatter("%(asctime)s [%(levelname)s] %(message)s")

    stream_handler = logging.StreamHandler()
    stream_handler.setFormatter(formatter)
    logger.addHandler(stream_handler)

    if log_path is not None:
        log_path.parent.mkdir(parents=True, exist_ok=True)
        file_handler = logging.FileHandler(log_path, encoding="utf-8")
        file_handler.setFormatter(formatter)
        logger.addHandler(file_handler)

    return logger


def optimize_probability_threshold(
    y_val: np.ndarray,
    val_scores: np.ndarray,
    min_threshold: float = 0.01,
    max_threshold: float = 0.9999,
) -> tuple[float, dict[str, float]]:
    """
    Tìm ngưỡng phân loại tối ưu theo F1-score trên tập Validation.
    Chỉ sử dụng nhãn của Validation, tuyệt đối không chạm Test.
    """
    if len(np.unique(val_scores)) <= 1:
        return 0.5, {"val_best_f1": 0.0, "val_precision_at_threshold": 0.0, "val_recall_at_threshold": 0.0}

    precisions, recalls, thresholds = precision_recall_curve(y_val, val_scores)
    best_threshold = 0.5
    best_f1 = -1.0
    best_precision = 0.0
    best_recall = 0.0

    for idx, threshold in enumerate(thresholds):
        t = float(threshold)
        if t < min_threshold or t > max_threshold:
            continue
        p = float(precisions[idx])
        r = float(recalls[idx])
        f1 = (2.0 * p * r / (p + r)) if (p + r) > 0.0 else 0.0
        if f1 > best_f1 or (np.isclose(f1, best_f1) and p > best_precision):
            best_f1 = f1
            best_threshold = t
            best_precision = p
            best_recall = r

    if best_f1 < 0.0:
        y_pred = (val_scores >= 0.5).astype(int)
        best_f1 = float(f1_score(y_val, y_pred, zero_division=0))
        best_precision = float(precision_score(y_val, y_pred, zero_division=0))
        best_recall = float(recall_score(y_val, y_pred, zero_division=0))

    return round(best_threshold, 6), {
        "val_best_f1": round(best_f1, 6),
        "val_precision_at_threshold": round(best_precision, 6),
        "val_recall_at_threshold": round(best_recall, 6),
    }


def compute_classification_metrics(
    y_true: np.ndarray,
    y_score: np.ndarray,
    threshold: float,
) -> dict[str, Any]:
    y_pred = (y_score >= threshold).astype(int)
    tn, fp, fn, tp = confusion_matrix(y_true, y_pred, labels=[0, 1]).ravel()

    report = classification_report(
        y_true,
        y_pred,
        target_names=["NORMAL", "FRAUD"],
        output_dict=True,
        zero_division=0,
    )

    return {
        "threshold": float(threshold),
        "accuracy": round(float(accuracy_score(y_true, y_pred)), 6),
        "precision": round(float(precision_score(y_true, y_pred, zero_division=0)), 6),
        "recall": round(float(recall_score(y_true, y_pred, zero_division=0)), 6),
        "f1_score": round(float(f1_score(y_true, y_pred, zero_division=0)), 6),
        "pr_auc": round(float(average_precision_score(y_true, y_score)), 6),
        "roc_auc": round(float(roc_auc_score(y_true, y_score)), 6),
        "confusion_matrix": {
            "true_negative": int(tn),
            "false_positive": int(fp),
            "false_negative": int(fn),
            "true_positive": int(tp),
        },
        "predicted_positive_count": int(y_pred.sum()),
        "actual_positive_count": int(y_true.sum()),
        "classification_report": report,
    }


def _positive_class_probabilities(estimator: Any, X: np.ndarray) -> np.ndarray:
    probs = estimator.predict_proba(X)
    classes = list(getattr(estimator, "classes_", [0, 1]))
    if 1 in classes:
        return np.asarray(probs[:, classes.index(1)], dtype=np.float64)
    return np.zeros(len(X), dtype=np.float64)


def _isolation_severity_scores(
    isolation_model: IsolationForest,
    sorted_train_scores: np.ndarray,
    X_scaled: np.ndarray,
) -> tuple[np.ndarray, np.ndarray]:
    raw_scores = np.asarray(isolation_model.score_samples(X_scaled), dtype=np.float64)
    ranks = np.searchsorted(sorted_train_scores, raw_scores, side="right")
    severity = np.clip(1.0 - ranks / len(sorted_train_scores), 0.0, 1.0)
    return raw_scores, severity


def _extract_feature_importances(
    estimator: Any,
    feature_columns: list[str],
    X_val: np.ndarray,
    y_val: np.ndarray,
    random_state: int,
) -> dict[str, float]:
    if hasattr(estimator, "feature_importances_"):
        importances = np.asarray(estimator.feature_importances_, dtype=np.float64)
    elif hasattr(estimator, "coef_"):
        importances = np.abs(np.asarray(estimator.coef_[0], dtype=np.float64))
    else:
        perm = permutation_importance(
            estimator,
            X_val,
            y_val,
            scoring="average_precision",
            n_repeats=3,
            random_state=random_state,
            n_jobs=-1,
        )
        importances = np.maximum(perm.importances_mean, 0.0)

    total = float(importances.sum())
    if total > 0.0:
        importances = importances / total

    return {
        col: round(float(val), 6)
        for col, val in sorted(
            zip(feature_columns, importances),
            key=lambda item: item[1],
            reverse=True,
        )
    }


def _build_selection_rationale(
    winner_name: str,
    results_by_model: dict[str, dict[str, Any]],
) -> str:
    winner = results_by_model[winner_name]
    dummy = results_by_model["dummy_most_frequent"]
    val_m = winner["validation_metrics"]
    test_m = winner["test_metrics"]

    return (
        f"Chọn mô hình '{winner_name}' làm mô hình chính thức dựa trên đánh giá Validation "
        f"(PR-AUC={val_m['pr_auc']:.4f}, F1={val_m['f1_score']:.4f} tại threshold={val_m['threshold']:.4f}, "
        f"ROC-AUC={val_m['roc_auc']:.4f}). "
        f"Không chọn dựa trên Accuracy vì dữ liệu mất cân bằng nghiêm trọng (~0.17% gian lận): "
        f"ngay cả DummyClassifier đạt Accuracy={dummy['test_metrics']['accuracy']:.4f} nhưng Recall=0.0 và F1=0.0. "
        f"Trên tập Test độc lập, '{winner_name}' đạt PR-AUC={test_m['pr_auc']:.4f}, "
        f"ROC-AUC={test_m['roc_auc']:.4f}, Precision={test_m['precision']:.4f}, "
        f"Recall={test_m['recall']:.4f}, F1={test_m['f1_score']:.4f} "
        f"(TP={test_m['confusion_matrix']['true_positive']}, "
        f"FP={test_m['confusion_matrix']['false_positive']}, "
        f"FN={test_m['confusion_matrix']['false_negative']}, "
        f"TN={test_m['confusion_matrix']['true_negative']})."
    )


def run_training_pipeline(config: TrainConfig | None = None) -> dict[str, Any]:
    cfg = config or TrainConfig()
    cfg.output_dir.mkdir(parents=True, exist_ok=True)
    logger = configure_logger(cfg.output_dir / "train_pipeline.log")

    if not cfg.prepared_bundle_path.is_file():
        raise FileNotFoundError(f"Không tìm thấy prepared bundle: {cfg.prepared_bundle_path}")

    logger.info("========== BẮT ĐẦU ML TRAINING PIPELINE ==========")
    bundle = joblib.load(cfg.prepared_bundle_path)

    X_train_raw = np.asarray(bundle["X_train_raw"], dtype=np.float64)
    X_val_raw = np.asarray(bundle["X_val_raw"], dtype=np.float64)
    X_test_raw = np.asarray(bundle["X_test_raw"], dtype=np.float64)

    X_train_scaled = np.asarray(bundle["X_train_scaled"], dtype=np.float64)
    X_val_scaled = np.asarray(bundle["X_val_scaled"], dtype=np.float64)
    X_test_scaled = np.asarray(bundle["X_test_scaled"], dtype=np.float64)

    y_train = np.asarray(bundle["y_train"], dtype=np.int64)
    y_val = np.asarray(bundle["y_val"], dtype=np.int64)
    y_test = np.asarray(bundle["y_test"], dtype=np.int64)
    feature_columns = list(bundle["feature_columns"])

    logger.info(
        "Dataset version=%s | Features=%d | Train=%s | Val=%s | Test=%s",
        bundle.get("dataset_version", "unknown"),
        len(feature_columns),
        f"{len(y_train):,}",
        f"{len(y_val):,}",
        f"{len(y_test):,}",
    )

    supervised_specs = [
        (
            "dummy_most_frequent",
            DummyClassifier(strategy="most_frequent"),
            False,
            {"strategy": "most_frequent"},
            "Baseline ngây thơ luôn dự đoán NORMAL",
        ),
        (
            "logistic_regression",
            LogisticRegression(
                class_weight="balanced",
                max_iter=1000,
                random_state=cfg.random_state,
            ),
            True,
            {"class_weight": "balanced", "max_iter": 1000, "random_state": cfg.random_state},
            "Linear model có cân bằng lớp trên dữ liệu đã chuẩn hóa",
        ),
        (
            "random_forest",
            RandomForestClassifier(
                n_estimators=cfg.rf_n_estimators,
                max_depth=cfg.rf_max_depth,
                min_samples_leaf=2,
                max_features="sqrt",
                class_weight="balanced_subsample",
                random_state=cfg.random_state,
                n_jobs=-1,
            ),
            False,
            {
                "n_estimators": cfg.rf_n_estimators,
                "max_depth": cfg.rf_max_depth,
                "min_samples_leaf": 2,
                "max_features": "sqrt",
                "class_weight": "balanced_subsample",
                "random_state": cfg.random_state,
            },
            "Bagging cây quyết định xử lý mất cân bằng bằng balanced_subsample",
        ),
        (
            "hist_gradient_boosting",
            HistGradientBoostingClassifier(
                max_iter=cfg.hgb_max_iter,
                learning_rate=0.05,
                max_depth=6,
                min_samples_leaf=20,
                class_weight="balanced",
                random_state=cfg.random_state,
            ),
            False,
            {
                "max_iter": cfg.hgb_max_iter,
                "learning_rate": 0.05,
                "max_depth": 6,
                "min_samples_leaf": 20,
                "class_weight": "balanced",
                "random_state": cfg.random_state,
            },
            "Gradient boosting tốc độ cao có cân bằng trọng số lớp",
        ),
    ]

    trained_estimators: dict[str, Any] = {}
    results_by_model: dict[str, dict[str, Any]] = {}

    # 1. Huấn luyện & tối ưu ngưỡng các mô hình có giám sát trên Train -> Validation.
    for name, estimator, use_scaled, params, description in supervised_specs:
        X_tr = X_train_scaled if use_scaled else X_train_raw
        X_va = X_val_scaled if use_scaled else X_val_raw
        X_te = X_test_scaled if use_scaled else X_test_raw

        started = time.perf_counter()
        estimator.fit(X_tr, y_train)
        train_sec = round(time.perf_counter() - started, 4)

        val_probs = _positive_class_probabilities(estimator, X_va)
        best_threshold, threshold_diag = optimize_probability_threshold(y_val, val_probs)
        val_metrics = compute_classification_metrics(y_val, val_probs, best_threshold)

        trained_estimators[name] = {
            "estimator": estimator,
            "use_scaled": use_scaled,
            "threshold": best_threshold,
            "X_val": X_va,
            "X_test": X_te,
        }

        results_by_model[name] = {
            "model_name": name,
            "paradigm": "supervised",
            "description": description,
            "uses_scaled_features": use_scaled,
            "hyperparameters": params,
            "training_time_sec": train_sec,
            "threshold_tuning": threshold_diag,
            "validation_metrics": val_metrics,
        }
        logger.info(
            "[VAL] %-24s | PR-AUC=%.4f | ROC-AUC=%.4f | F1=%.4f (thr=%.4f) | P=%.4f | R=%.4f",
            name,
            val_metrics["pr_auc"],
            val_metrics["roc_auc"],
            val_metrics["f1_score"],
            best_threshold,
            val_metrics["precision"],
            val_metrics["recall"],
        )

    # 2. Huấn luyện Isolation Forest (unsupervised, KHÔNG dùng y_train).
    started = time.perf_counter()
    iso_model = IsolationForest(
        n_estimators=cfg.if_n_estimators,
        contamination="auto",
        random_state=cfg.random_state,
        n_jobs=-1,
    )
    iso_model.fit(X_train_scaled)
    iso_train_sec = round(time.perf_counter() - started, 4)

    train_raw_scores = np.asarray(iso_model.score_samples(X_train_scaled), dtype=np.float64)
    sorted_train_scores = np.sort(train_raw_scores)

    _, val_iso_severity = _isolation_severity_scores(iso_model, sorted_train_scores, X_val_scaled)
    iso_best_thr, iso_thr_diag = optimize_probability_threshold(
        y_val,
        val_iso_severity,
        min_threshold=0.90,
        max_threshold=0.9999,
    )
    val_iso_metrics = compute_classification_metrics(y_val, val_iso_severity, iso_best_thr)

    iso_alert_rate = max(0.0001, min(0.10, round(1.0 - iso_best_thr, 6)))
    iso_raw_threshold = float(np.quantile(train_raw_scores, iso_alert_rate))

    results_by_model["isolation_forest"] = {
        "model_name": "isolation_forest",
        "paradigm": "unsupervised",
        "description": "Phát hiện bất thường không giám sát (fit chỉ trên X_train_scaled)",
        "uses_scaled_features": True,
        "hyperparameters": {
            "n_estimators": cfg.if_n_estimators,
            "contamination": "auto",
            "random_state": cfg.random_state,
        },
        "training_time_sec": iso_train_sec,
        "threshold_tuning": iso_thr_diag,
        "raw_score_threshold": iso_raw_threshold,
        "alert_rate": iso_alert_rate,
        "validation_metrics": val_iso_metrics,
    }
    logger.info(
        "[VAL] %-24s | PR-AUC=%.4f | ROC-AUC=%.4f | F1=%.4f (severity>=%.4f)",
        "isolation_forest",
        val_iso_metrics["pr_auc"],
        val_iso_metrics["roc_auc"],
        val_iso_metrics["f1_score"],
        iso_best_thr,
    )

    # 3. Lựa chọn mô hình tốt nhất CHỈ dựa trên Validation (kết hợp PR-AUC và F1-score tại ngưỡng tối ưu).
    candidate_names = ["logistic_regression", "random_forest", "hist_gradient_boosting"]
    winner_name = max(
        candidate_names,
        key=lambda n: (
            0.5 * results_by_model[n]["validation_metrics"]["pr_auc"]
            + 0.5 * results_by_model[n]["validation_metrics"]["f1_score"],
            results_by_model[n]["validation_metrics"]["pr_auc"],
            results_by_model[n]["validation_metrics"]["roc_auc"],
        ),
    )
    logger.info("Mô hình được chọn trên Validation: %s", winner_name)

    # 4. Đánh giá cuối cùng trên tập Test (sau khi đã chốt mô hình và ngưỡng).
    for name in [spec[0] for spec in supervised_specs]:
        info = trained_estimators[name]
        test_probs = _positive_class_probabilities(info["estimator"], info["X_test"])
        test_metrics = compute_classification_metrics(y_test, test_probs, info["threshold"])
        results_by_model[name]["test_metrics"] = test_metrics
        logger.info(
            "[TEST] %-23s | PR-AUC=%.4f | ROC-AUC=%.4f | F1=%.4f | P=%.4f | R=%.4f",
            name,
            test_metrics["pr_auc"],
            test_metrics["roc_auc"],
            test_metrics["f1_score"],
            test_metrics["precision"],
            test_metrics["recall"],
        )

    _, test_iso_severity = _isolation_severity_scores(iso_model, sorted_train_scores, X_test_scaled)
    test_iso_metrics = compute_classification_metrics(y_test, test_iso_severity, iso_best_thr)
    results_by_model["isolation_forest"]["test_metrics"] = test_iso_metrics
    logger.info(
        "[TEST] %-23s | PR-AUC=%.4f | ROC-AUC=%.4f | F1=%.4f | P=%.4f | R=%.4f",
        "isolation_forest",
        test_iso_metrics["pr_auc"],
        test_iso_metrics["roc_auc"],
        test_iso_metrics["f1_score"],
        test_iso_metrics["precision"],
        test_iso_metrics["recall"],
    )

    winner_info = trained_estimators[winner_name]
    feature_importances = _extract_feature_importances(
        winner_info["estimator"],
        feature_columns,
        winner_info["X_val"],
        y_val,
        cfg.random_state,
    )

    rationale = _build_selection_rationale(winner_name, results_by_model)

    comparison_report = {
        "executed_at_utc": datetime.now(timezone.utc).isoformat(),
        "pipeline_version": bundle.get("pipeline_version", "v2"),
        "dataset_version": bundle.get("dataset_version", "unknown"),
        "feature_count": len(feature_columns),
        "feature_columns": feature_columns,
        "split_sizes": {
            "train": int(len(y_train)),
            "validation": int(len(y_val)),
            "test": int(len(y_test)),
        },
        "selection_criteria": [
            "1. Primary: Điểm tổng hợp trên Validation = 0.5 * PR-AUC + 0.5 * F1-score (cân bằng giữa khả năng xếp hạng và chất lượng quyết định tại ngưỡng tối ưu).",
            "2. Secondary: PR-AUC trên Validation (phù hợp với dữ liệu mất cân bằng 0.17% fraud).",
            "3. Tertiary: ROC-AUC và sự cân bằng Precision / Recall.",
        ],
        "selected_model": winner_name,
        "selected_threshold": winner_info["threshold"],
        "selection_rationale": rationale,
        "models": results_by_model,
        "top_10_feature_importances": dict(list(feature_importances.items())[:10]),
    }

    # Lưu bảng CSV so sánh nhanh.
    summary_rows = []
    for model_name, entry in results_by_model.items():
        val_m = entry["validation_metrics"]
        test_m = entry["test_metrics"]
        cm = test_m["confusion_matrix"]
        summary_rows.append(
            {
                "model": model_name,
                "paradigm": entry["paradigm"],
                "selected": model_name == winner_name,
                "threshold": val_m["threshold"],
                "val_pr_auc": val_m["pr_auc"],
                "val_roc_auc": val_m["roc_auc"],
                "val_f1": val_m["f1_score"],
                "test_pr_auc": test_m["pr_auc"],
                "test_roc_auc": test_m["roc_auc"],
                "test_precision": test_m["precision"],
                "test_recall": test_m["recall"],
                "test_f1": test_m["f1_score"],
                "test_tp": cm["true_positive"],
                "test_fp": cm["false_positive"],
                "test_fn": cm["false_negative"],
                "test_tn": cm["true_negative"],
                "training_time_sec": entry["training_time_sec"],
            }
        )

    comparison_json_path = cfg.output_dir / "model_comparison.json"
    comparison_csv_path = cfg.output_dir / "model_comparison.csv"
    candidate_bundle_path = cfg.output_dir / "fraud_detection_v2_candidate.joblib"

    with open(comparison_json_path, "w", encoding="utf-8") as file:
        json.dump(comparison_report, file, indent=2, ensure_ascii=False)
    pd.DataFrame(summary_rows).to_csv(comparison_csv_path, index=False)

    candidate_package = {
        "model_version": "v2-candidate",
        "selected_model_name": winner_name,
        "selected_model_uses_scaled": winner_info["use_scaled"],
        "feature_columns": feature_columns,
        "raw_feature_columns": list(bundle.get("raw_feature_columns", [])),
        "engineered_feature_columns": list(bundle.get("engineered_feature_columns", [])),
        "scaler": bundle["scaler"],
        "preprocessing_version": bundle.get("preprocessing_version", "v2"),
        "dataset_version": bundle.get("dataset_version", "unknown"),
        "supervised_model": winner_info["estimator"],
        "supervised_threshold": winner_info["threshold"],
        "random_forest": trained_estimators["random_forest"]["estimator"],
        "random_forest_threshold": trained_estimators["random_forest"]["threshold"],
        "feature_importances": feature_importances,
        "isolation_forest": iso_model,
        "sorted_train_scores": sorted_train_scores,
        "isolation_threshold": iso_raw_threshold,
        "isolation_alert_rate": iso_alert_rate,
        "isolation_severity_threshold": iso_best_thr,
        "comparison_summary": summary_rows,
    }
    joblib.dump(candidate_package, candidate_bundle_path, compress=3)

    logger.info("Đã lưu báo cáo so sánh: %s", comparison_json_path)
    logger.info("Đã lưu bảng CSV so sánh: %s", comparison_csv_path)
    logger.info("Đã lưu candidate artifact: %s", candidate_bundle_path)
    logger.info("========== ML TRAINING PIPELINE HOÀN TẤT ==========")
    return comparison_report


if __name__ == "__main__":
    run_training_pipeline()
