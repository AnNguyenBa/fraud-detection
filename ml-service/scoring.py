"""
Scoring service cho hệ thống Fraud Detection.

Hỗ trợ cả bundle v1 (29 features) và v2 (31 features gồm LogAmount, TimeHourOfDay)
trên cùng schema đầu vào chuẩn (time, amount, v1..v28).

Đầu ra mỗi giao dịch:
- anomaly_score: điểm bất thường 0-100 (Isolation Forest)
- fraud_probability: xác suất dự đoán gian lận 0-100 (Supervised Model)
- is_fraud, is_anomaly, risk_level, prediction, threshold_used
- top_features: global feature importance
- local_explanations, explanation_method: giải thích cục bộ SHAP theo từng giao dịch
- model_version: phiên bản mô hình
"""

from __future__ import annotations

import csv
import json
import math
import os
from pathlib import Path
from typing import Any

import joblib
import numpy as np
import pandas as pd

from explainer import explain_batch


# =========================================================
# 1. CẤU HÌNH
# =========================================================

BASE_DIR = Path(__file__).resolve().parent

DEFAULT_MODEL_PATH = BASE_DIR / "models" / "fraud_detection_v1.joblib"
REGISTRY_STATE_PATH = BASE_DIR / "models" / "registry_state.json"
OUTPUT_DIR = BASE_DIR / "outputs"
PREPARED_DATA_PATH = OUTPUT_DIR / "prepared_data.joblib"

MAX_BATCH_SIZE = 1000
TOP_FEATURE_COUNT = 5

INPUT_COLUMNS = ["time", "amount"] + [
    f"v{i}" for i in range(1, 29)
]
INPUT_COLUMNS_SET = frozenset(INPUT_COLUMNS)
_METRICS_CACHE: dict[tuple[Any, ...], dict[str, Any]] = {}


def resolve_model_path(model_path=None) -> Path:
    """Lấy đường dẫn model từ tham số, ML_MODEL_PATH hoặc registry active."""
    if model_path is not None:
        return Path(model_path)

    env_path = os.getenv("ML_MODEL_PATH")
    if env_path and env_path.strip():
        return Path(env_path.strip())

    if REGISTRY_STATE_PATH.is_file():
        try:
            with open(REGISTRY_STATE_PATH, "r", encoding="utf-8") as file:
                state = json.load(file)
            active_ver = state.get("active_version")
            versions = state.get("versions", {})
            if active_ver and active_ver in versions:
                candidate = Path(versions[active_ver]["artifact_path"])
                if candidate.is_file():
                    return candidate
        except Exception:
            pass

    return DEFAULT_MODEL_PATH


# =========================================================
# 2. LOAD MODEL
# =========================================================

def load_model(model_path=None, version_override: str | None = None) -> dict[str, Any]:
    """
    Load model bundle (tương thích v1 29 features và v2 31 features).
    """
    resolved_path = resolve_model_path(model_path)

    if not resolved_path.is_file():
        raise FileNotFoundError(
            f"Không tìm thấy model: {resolved_path}"
        )

    package = joblib.load(resolved_path)

    required_keys = [
        "model_version",
        "feature_columns",
        "scaler",
        "feature_importances",
        "isolation_forest",
        "sorted_train_scores",
        "isolation_threshold",
        "isolation_alert_rate",
    ]
    for key in required_keys:
        if key not in package:
            raise ValueError(
                f"Model bundle thiếu thành phần: {key}"
            )

    supervised_model = package.get("supervised_model") or package.get("random_forest")
    if supervised_model is None:
        raise ValueError("Model bundle thiếu supervised_model / random_forest.")
    package["supervised_model"] = supervised_model

    threshold = package.get("supervised_threshold", package.get("random_forest_threshold", 0.5))
    package["supervised_threshold"] = float(threshold)
    package.setdefault("random_forest_threshold", float(threshold))
    package.setdefault("selected_model_uses_scaled", False)

    if version_override:
        package["model_version"] = version_override
    elif package["model_version"] == "v2-candidate" and resolved_path.name == "fraud_detection_v2.joblib":
        package["model_version"] = "v2"

    feature_count = len(package["feature_columns"])
    if feature_count not in (29, 31):
        raise ValueError(
            f"Model phải sử dụng 29 hoặc 31 features (thực tế: {feature_count})."
        )

    sorted_scores = np.asarray(
        package["sorted_train_scores"],
        dtype=np.float64,
    )

    if sorted_scores.size == 0:
        raise ValueError(
            "Dữ liệu tham chiếu anomaly score bị rỗng."
        )

    if not np.all(np.isfinite(sorted_scores)):
        raise ValueError(
            "Dữ liệu tham chiếu chứa NaN hoặc Infinity."
        )

    if not np.all(np.diff(sorted_scores) >= 0):
        raise ValueError(
            "Dữ liệu tham chiếu chưa được sắp xếp."
        )

    package["sorted_train_scores"] = sorted_scores
    package["_cached_top_features"] = get_top_features(package["feature_importances"])
    package["_feature_lookup"] = [feature.lower() for feature in package["feature_columns"]]
    return package


# =========================================================
# 3. VALIDATE GIAO DỊCH
# =========================================================

def validate_transaction(transaction) -> dict[str, float]:
    """Kiểm tra dữ liệu đầu vào của một giao dịch."""
    if not isinstance(transaction, dict):
        raise ValueError("Mỗi giao dịch phải là một object.")

    missing_columns = [
        column
        for column in INPUT_COLUMNS
        if column not in transaction
    ]
    if missing_columns:
        raise ValueError(f"Thiếu các trường: {missing_columns}")

    extra_columns = sorted(set(transaction.keys()) - INPUT_COLUMNS_SET)
    if extra_columns:
        raise ValueError(f"Trường không hợp lệ: {extra_columns}")

    values: dict[str, float] = {}
    for column in INPUT_COLUMNS:
        value = transaction[column]
        if isinstance(value, bool):
            raise ValueError(f"Trường {column} không được là boolean.")
        if not isinstance(value, (int, float, np.number)):
            raise ValueError(f"Trường {column} phải là số.")
        numeric_value = float(value)
        if not np.isfinite(numeric_value):
            raise ValueError(f"Trường {column} phải là số hữu hạn.")
        values[column] = numeric_value

    if values["time"] < 0:
        raise ValueError("Time không được âm.")
    if values["amount"] < 0:
        raise ValueError("Amount không được âm.")

    return values


# =========================================================
# 4. TẠO VECTOR FEATURES
# =========================================================

def build_feature_vector(transaction, feature_columns) -> np.ndarray:
    """
    Chuyển giao dịch thành vector features theo đúng thứ tự của model bundle.
    Tự động tính các đặc trưng biến đổi an toàn (LogAmount, TimeHourOfDay) nếu model v2 yêu cầu.
    """
    values = validate_transaction(transaction)

    enriched = dict(values)
    enriched["logamount"] = math.log1p(values["amount"])
    enriched["timehourofday"] = (values["time"] % 86400.0) / 3600.0

    feature_values = []
    for feature in feature_columns:
        input_name = feature.lower()
        if input_name not in enriched:
            raise ValueError(f"Không tìm thấy feature: {input_name}")
        feature_values.append(enriched[input_name])

    return np.asarray(feature_values, dtype=np.float64).reshape(1, -1)


# =========================================================
# 5. PREPROCESSING CHO ISOLATION FOREST / SCALED MODEL
# =========================================================

def scale_features(X_raw, scaler) -> np.ndarray:
    """Chuẩn hóa dữ liệu bằng StandardScaler với tên cột khớp lúc fit."""
    if not hasattr(scaler, "feature_names_in_"):
        raise ValueError(
            "Scaler không lưu feature_names_in_. Cần kiểm tra lại bước prepare_data."
        )

    feature_names = list(scaler.feature_names_in_)
    if len(feature_names) != X_raw.shape[1]:
        raise ValueError("Số feature đầu vào không khớp với Scaler.")

    if hasattr(scaler, "mean_") and hasattr(scaler, "scale_"):
        mean = np.asarray(scaler.mean_, dtype=np.float64)
        scale = np.asarray(scaler.scale_, dtype=np.float64)
        safe_scale = np.where(scale == 0.0, 1.0, scale)
        return (np.asarray(X_raw, dtype=np.float64) - mean) / safe_scale

    X_dataframe = pd.DataFrame(X_raw, columns=feature_names)
    return scaler.transform(X_dataframe)


# =========================================================
# 6. TÍNH ANOMALY SCORE
# =========================================================

def _calculate_batch_anomaly_scores(
    isolation_model,
    scaler,
    sorted_train_scores,
    X_raw_batch,
    X_scaled_batch=None,
):
    X_scaled = X_scaled_batch if X_scaled_batch is not None else scale_features(X_raw_batch, scaler)
    raw_scores = np.asarray(isolation_model.score_samples(X_scaled), dtype=np.float64)
    ranks = np.searchsorted(sorted_train_scores, raw_scores, side="right")
    anomaly_scores = (1.0 - ranks / len(sorted_train_scores)) * 100.0
    anomaly_scores = np.clip(anomaly_scores, 0.0, 100.0)
    return raw_scores, anomaly_scores


def calculate_anomaly_score(
    isolation_model,
    scaler,
    sorted_train_scores,
    X_raw,
) -> float:
    _, anomaly_scores = _calculate_batch_anomaly_scores(
        isolation_model,
        scaler,
        sorted_train_scores,
        X_raw,
    )
    return round(float(anomaly_scores[0]), 4)


# =========================================================
# 7. TÍNH FRAUD PROBABILITY
# =========================================================

def _calculate_batch_fraud_probabilities(model, X_model_input):
    probabilities = model.predict_proba(X_model_input)
    classes = list(getattr(model, "classes_", [0, 1]))
    fraud_class_index = classes.index(1) if 1 in classes else 1
    fraud_probs = np.clip(
        np.asarray(probabilities[:, fraud_class_index], dtype=np.float64) * 100.0,
        0.0,
        100.0,
    )
    return fraud_probs


def calculate_fraud_probability(random_forest, X_raw) -> float:
    fraud_probs = _calculate_batch_fraud_probabilities(random_forest, X_raw)
    return round(float(fraud_probs[0]), 4)


def classify_risk(
    fraud_probability,
    anomaly_score,
    raw_anomaly_score,
    rf_threshold=0.5,
    isolation_threshold=-0.65,
) -> dict[str, Any]:
    """Phân loại nhãn dự đoán, bất thường và mức độ rủi ro (THAP/TRUNG_BINH/CAO)."""
    fraud_threshold_pct = float(rf_threshold) * 100.0
    is_fraud = bool(fraud_probability >= fraud_threshold_pct)
    is_anomaly = bool(raw_anomaly_score <= float(isolation_threshold))

    if fraud_probability >= max(70.0, fraud_threshold_pct) or (is_fraud and anomaly_score >= 90.0):
        risk_level = "CAO"
    elif fraud_probability >= min(30.0, fraud_threshold_pct) or is_fraud or is_anomaly or anomaly_score >= 95.0:
        risk_level = "TRUNG_BINH"
    else:
        risk_level = "THAP"

    prediction = "FRAUD" if is_fraud else "NORMAL"
    return {
        "is_fraud": is_fraud,
        "is_anomaly": is_anomaly,
        "risk_level": risk_level,
        "prediction": prediction,
    }


# =========================================================
# 8. LẤY TOP FEATURES (GLOBAL IMPORTANCE)
# =========================================================

def get_top_features(feature_importances) -> list[dict[str, Any]]:
    sorted_features = sorted(
        feature_importances.items(),
        key=lambda item: item[1],
        reverse=True,
    )

    return [
        {
            "feature": feature,
            "importance": round(float(importance), 6),
        }
        for feature, importance in sorted_features[:TOP_FEATURE_COUNT]
    ]


# =========================================================
# 9. CHẤM ĐIỂM MỘT / NHIỀU GIAO DỊCH
# =========================================================

def _score_feature_matrix(X_raw_batch: np.ndarray, package: dict[str, Any]) -> list[dict[str, Any]]:
    X_scaled_batch = scale_features(X_raw_batch, package["scaler"])

    raw_scores, anomaly_scores = _calculate_batch_anomaly_scores(
        package["isolation_forest"],
        package["scaler"],
        package["sorted_train_scores"],
        X_raw_batch,
        X_scaled_batch=X_scaled_batch,
    )

    supervised_model = package.get("supervised_model") or package["random_forest"]
    uses_scaled = bool(package.get("selected_model_uses_scaled", False))
    X_model_input = X_scaled_batch if uses_scaled else X_raw_batch

    fraud_probs = _calculate_batch_fraud_probabilities(supervised_model, X_model_input)
    local_explanations, explanation_method, _ = explain_batch(X_model_input, package)
    top_features = package.get("_cached_top_features") or get_top_features(package["feature_importances"])

    threshold_used = float(package.get("supervised_threshold", package.get("random_forest_threshold", 0.5)))
    isolation_threshold = float(package.get("isolation_threshold", -0.65))
    model_version = str(package["model_version"])

    results = []
    for idx, (raw_score, anomaly_val, fraud_val) in enumerate(zip(raw_scores, anomaly_scores, fraud_probs)):
        anomaly_rounded = round(float(anomaly_val), 4)
        fraud_rounded = round(float(fraud_val), 4)
        classification = classify_risk(
            fraud_rounded,
            anomaly_rounded,
            float(raw_score),
            rf_threshold=threshold_used,
            isolation_threshold=isolation_threshold,
        )
        results.append(
            {
                "anomaly_score": anomaly_rounded,
                "fraud_probability": fraud_rounded,
                "is_fraud": classification["is_fraud"],
                "is_anomaly": classification["is_anomaly"],
                "risk_level": classification["risk_level"],
                "prediction": classification["prediction"],
                "threshold_used": round(threshold_used, 6),
                "top_features": top_features,
                "local_explanations": local_explanations[idx],
                "explanation_method": explanation_method,
                "model_version": model_version,
            }
        )
    return results


def score_transaction(transaction, package) -> dict[str, Any]:
    X_raw = build_feature_vector(transaction, package["feature_columns"])
    return _score_feature_matrix(X_raw, package)[0]


def score_transactions(transactions, package) -> list[dict[str, Any]]:
    if not isinstance(transactions, list):
        raise ValueError("transactions phải là một danh sách.")
    if len(transactions) == 0:
        raise ValueError("Danh sách giao dịch không được rỗng.")
    if len(transactions) > MAX_BATCH_SIZE:
        raise ValueError(f"Mỗi batch tối đa {MAX_BATCH_SIZE} giao dịch.")

    feature_columns = package["feature_columns"]
    feature_lookup = package.get("_feature_lookup") or [f.lower() for f in feature_columns]
    n_rows = len(transactions)
    n_cols = len(feature_lookup)
    X_raw_batch = np.empty((n_rows, n_cols), dtype=np.float64)

    for index, transaction in enumerate(transactions):
        try:
            values = validate_transaction(transaction)
            values["logamount"] = math.log1p(values["amount"])
            values["timehourofday"] = (values["time"] % 86400.0) / 3600.0
            for col_idx, input_name in enumerate(feature_lookup):
                if input_name not in values:
                    raise ValueError(f"Không tìm thấy feature: {input_name}")
                X_raw_batch[index, col_idx] = values[input_name]
        except (ValueError, TypeError) as error:
            raise ValueError(f"Giao dịch tại vị trí {index} không hợp lệ: {error}") from error

    return _score_feature_matrix(X_raw_batch, package)


# =========================================================
# 10. ĐỌC THÔNG TIN ĐÁNH GIÁ MÔ HÌNH
# =========================================================

def _read_json_if_exists(path: Path) -> dict[str, Any] | None:
    if not path.is_file():
        return None
    with open(path, "r", encoding="utf-8") as file:
        return json.load(file)


def _file_mtime_ns(path: Path) -> int | None:
    try:
        return path.stat().st_mtime_ns if path.is_file() else None
    except OSError:
        return None


def load_model_metrics(outputs_dir=OUTPUT_DIR) -> dict[str, Any]:
    """Đọc các chỉ số đánh giá mô hình, so sánh đa mô hình và thông tin tập dữ liệu (có cache theo mtime)."""
    outputs_dir = Path(outputs_dir)
    rf_path = outputs_dir / "random_forest_metrics.json"
    if_path = outputs_dir / "isolation_forest_metrics.json"
    comp_path = outputs_dir / "experiments" / "model_comparison.json"
    split_path = outputs_dir / "time_split_summary.csv"
    importance_path = outputs_dir / "random_forest_feature_importance.csv"

    cache_key = (
        str(outputs_dir.resolve()),
        _file_mtime_ns(rf_path),
        _file_mtime_ns(if_path),
        _file_mtime_ns(comp_path),
        _file_mtime_ns(split_path),
        _file_mtime_ns(importance_path),
    )
    cached = _METRICS_CACHE.get(cache_key)
    if cached is not None:
        return cached

    rf_metrics = _read_json_if_exists(rf_path)
    if_metrics = _read_json_if_exists(if_path)
    model_comparison = _read_json_if_exists(comp_path)

    dataset_summary = None
    if split_path.is_file():
        with open(split_path, "r", encoding="utf-8") as file:
            rows = list(csv.DictReader(file))
            if rows:
                row = rows[0]
                dataset_summary = {
                    "total_transactions": int(row["total_transactions"]),
                    "cutoff_time": float(row["cutoff_time"]),
                    "train_transactions": int(row["train_transactions"]),
                    "test_transactions": int(row["test_transactions"]),
                    "train_fraud": int(row["train_fraud"]),
                    "test_fraud": int(row["test_fraud"]),
                    "train_normal": int(row["train_normal"]),
                    "test_normal": int(row["test_normal"]),
                }

    feature_importances = []
    if importance_path.is_file():
        with open(importance_path, "r", encoding="utf-8") as file:
            for row in csv.DictReader(file):
                feature_importances.append(
                    {
                        "feature": row["feature"],
                        "importance": round(float(row["importance"]), 6),
                    }
                )

    result = {
        "random_forest": rf_metrics,
        "isolation_forest": if_metrics,
        "dataset_summary": dataset_summary,
        "feature_importances": feature_importances[:10],
        "model_comparison": model_comparison,
    }
    if len(_METRICS_CACHE) > 16:
        _METRICS_CACHE.clear()
    _METRICS_CACHE[cache_key] = result
    return result
