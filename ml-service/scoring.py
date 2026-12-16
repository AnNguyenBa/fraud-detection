"""
Scoring service cho hệ thống Fraud Detection.

Đầu vào mỗi giao dịch:
- time
- amount
- v1 ... v28

Đầu ra:
- anomaly_score: điểm bất thường 0-100
- fraud_probability: điểm dự đoán gian lận 0-100
- top_features: 5 features quan trọng nhất
- model_version: phiên bản mô hình

Không kết nối database.
"""

import csv
import json
import os
from pathlib import Path

import joblib
import numpy as np
import pandas as pd


# =========================================================
# 1. CẤU HÌNH
# =========================================================

BASE_DIR = Path(__file__).resolve().parent

DEFAULT_MODEL_PATH = BASE_DIR / "models" / "fraud_detection_v1.joblib"
OUTPUT_DIR = BASE_DIR / "outputs"
PREPARED_DATA_PATH = OUTPUT_DIR / "prepared_data.joblib"

MAX_BATCH_SIZE = 1000
TOP_FEATURE_COUNT = 5

INPUT_COLUMNS = ["time", "amount"] + [
    f"v{i}" for i in range(1, 29)
]


def resolve_model_path(model_path=None):
    """Lấy đường dẫn model từ tham số hoặc biến môi trường ML_MODEL_PATH."""
    if model_path is not None:
        return Path(model_path)
    env_path = os.getenv("ML_MODEL_PATH")
    if env_path and env_path.strip():
        return Path(env_path.strip())
    return DEFAULT_MODEL_PATH


# =========================================================
# 2. LOAD MODEL
# =========================================================

def load_model(model_path=None):
    """
    Load model bundle.

    Chỉ gọi một lần khi khởi động service,
    không load lại model cho từng giao dịch.
    """

    model_path = resolve_model_path(model_path)

    if not model_path.is_file():
        raise FileNotFoundError(
            f"Không tìm thấy model: {model_path}"
        )

    package = joblib.load(model_path)

    required_keys = [
        "model_version",
        "feature_columns",
        "scaler",
        "random_forest",
        "random_forest_threshold",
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

    # Kiểm tra số lượng features.
    if len(package["feature_columns"]) != 29:
        raise ValueError(
            "Model phải sử dụng đúng 29 features."
        )

    # Kiểm tra dữ liệu tham chiếu.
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

    return package


# =========================================================
# 3. VALIDATE GIAO DỊCH
# =========================================================

def validate_transaction(transaction):
    """
    Kiểm tra dữ liệu đầu vào của một giao dịch.
    """

    if not isinstance(transaction, dict):
        raise ValueError(
            "Mỗi giao dịch phải là một object."
        )

    missing_columns = [
        column
        for column in INPUT_COLUMNS
        if column not in transaction
    ]

    if missing_columns:
        raise ValueError(
            f"Thiếu các trường: {missing_columns}"
        )

    extra_columns = sorted(set(transaction.keys()) - set(INPUT_COLUMNS))
    if extra_columns:
        raise ValueError(
            f"Trường không hợp lệ: {extra_columns}"
        )

    values = {}

    for column in INPUT_COLUMNS:
        value = transaction[column]

        if isinstance(value, bool):
            raise ValueError(
                f"Trường {column} không được là boolean."
            )

        if not isinstance(value, (int, float, np.number)):
            raise ValueError(
                f"Trường {column} phải là số."
            )

        value = float(value)

        if not np.isfinite(value):
            raise ValueError(
                f"Trường {column} phải là số hữu hạn."
            )

        values[column] = value

    if values["time"] < 0:
        raise ValueError(
            "Time không được âm."
        )

    if values["amount"] < 0:
        raise ValueError(
            "Amount không được âm."
        )

    return values


# =========================================================
# 4. TẠO VECTOR FEATURES
# =========================================================

def build_feature_vector(transaction, feature_columns):
    """
    Chuyển giao dịch thành vector 29 features.

    Thứ tự features lấy trực tiếp từ model bundle.
    Time không được đưa vào mô hình.
    """

    values = validate_transaction(transaction)

    feature_values = []

    for feature in feature_columns:
        input_name = feature.lower()

        if input_name not in values:
            raise ValueError(
                f"Không tìm thấy feature: {input_name}"
            )

        feature_values.append(
            values[input_name]
        )

    return np.asarray(
        feature_values,
        dtype=np.float64,
    ).reshape(1, -1)


# =========================================================
# 5. PREPROCESSING CHO ISOLATION FOREST
# =========================================================


def scale_features(X_raw, scaler):
    """
    Chuẩn hóa dữ liệu bằng StandardScaler.

    Luôn truyền DataFrame có tên cột đúng như lúc fit.
    """

    # Lấy tên feature mà Scaler đã sử dụng khi huấn luyện.
    if not hasattr(scaler, "feature_names_in_"):
        raise ValueError(
            "Scaler không lưu feature_names_in_. "
            "Cần kiểm tra lại bước prepare_data.py."
        )

    feature_names = list(scaler.feature_names_in_)

    if len(feature_names) != X_raw.shape[1]:
        raise ValueError(
            "Số feature đầu vào không khớp với Scaler."
        )

    # Chuyển NumPy array thành DataFrame có tên cột.
    X_dataframe = pd.DataFrame(
        X_raw,
        columns=feature_names,
    )

    # Chuẩn hóa.
    return scaler.transform(X_dataframe)



# =========================================================
# 6. TÍNH ANOMALY SCORE
# =========================================================

def _calculate_batch_anomaly_scores(
    isolation_model,
    scaler,
    sorted_train_scores,
    X_raw_batch,
):
    """Tính raw score và anomaly score (0-100) cho cả batch."""
    X_scaled = scale_features(X_raw_batch, scaler)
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
):
    """
    Tính điểm bất thường từ 0 đến 100 cho một giao dịch.

    Isolation Forest:
    score_samples càng thấp -> càng bất thường.
    """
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

def _calculate_batch_fraud_probabilities(random_forest, X_raw_batch):
    """Tính xác suất Class = 1 (thang 0-100) cho cả batch."""
    probabilities = random_forest.predict_proba(X_raw_batch)
    classes = list(getattr(random_forest, "classes_", [0, 1]))
    fraud_class_index = classes.index(1) if 1 in classes else 1
    fraud_probs = np.clip(
        np.asarray(probabilities[:, fraud_class_index], dtype=np.float64) * 100.0,
        0.0,
        100.0,
    )
    return fraud_probs


def calculate_fraud_probability(
    random_forest,
    X_raw,
):
    """
    Random Forest dự đoán xác suất Class = 1 theo thang 0-100.
    """
    fraud_probs = _calculate_batch_fraud_probabilities(random_forest, X_raw)
    return round(float(fraud_probs[0]), 4)


def classify_risk(
    fraud_probability,
    anomaly_score,
    raw_anomaly_score,
    rf_threshold=0.5,
    isolation_threshold=-0.65,
):
    """Phân loại nhãn dự đoán, bất thường và mức độ rủi ro (THAP/TRUNG_BINH/CAO)."""
    fraud_threshold_pct = float(rf_threshold) * 100.0
    is_fraud = bool(fraud_probability >= fraud_threshold_pct)
    is_anomaly = bool(raw_anomaly_score <= float(isolation_threshold))

    if fraud_probability >= 70.0 or (is_fraud and anomaly_score >= 90.0):
        risk_level = "CAO"
    elif fraud_probability >= 30.0 or is_fraud or is_anomaly or anomaly_score >= 95.0:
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
# 8. LẤY TOP FEATURES
# =========================================================

def get_top_features(feature_importances):
    """
    Lấy TOP 5 feature importance của Random Forest.

    Đây là mức độ quan trọng toàn cục của mô hình,
    không phải nguyên nhân cụ thể của từng giao dịch.
    """

    sorted_features = sorted(
        feature_importances.items(),
        key=lambda item: item[1],
        reverse=True,
    )

    return [
        {
            "feature": feature,
            "importance": round(
                float(importance),
                6,
            ),
        }
        for feature, importance in sorted_features[
            :TOP_FEATURE_COUNT
        ]
    ]


# =========================================================
# 9. CHẤM ĐIỂM MỘT GIAO DỊCH
# =========================================================

def _score_feature_matrix(X_raw_batch, package):
    """Chấm điểm vectorized cho ma trận (N, 29) giao dịch."""
    raw_scores, anomaly_scores = _calculate_batch_anomaly_scores(
        package["isolation_forest"],
        package["scaler"],
        package["sorted_train_scores"],
        X_raw_batch,
    )
    fraud_probs = _calculate_batch_fraud_probabilities(
        package["random_forest"],
        X_raw_batch,
    )
    top_features = get_top_features(package["feature_importances"])
    rf_threshold = float(package.get("random_forest_threshold", 0.5))
    isolation_threshold = float(package.get("isolation_threshold", -0.65))
    model_version = package["model_version"]

    results = []
    for raw_score, anomaly_val, fraud_val in zip(raw_scores, anomaly_scores, fraud_probs):
        anomaly_rounded = round(float(anomaly_val), 4)
        fraud_rounded = round(float(fraud_val), 4)
        classification = classify_risk(
            fraud_rounded,
            anomaly_rounded,
            float(raw_score),
            rf_threshold=rf_threshold,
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
                "top_features": top_features,
                "model_version": model_version,
            }
        )
    return results


def score_transaction(transaction, package):
    """
    Chấm điểm một giao dịch bằng hai mô hình.
    """
    X_raw = build_feature_vector(
        transaction,
        package["feature_columns"],
    )
    return _score_feature_matrix(X_raw, package)[0]


# =========================================================
# 10. CHẤM ĐIỂM NHIỀU GIAO DỊCH
# =========================================================

def score_transactions(transactions, package):
    """
    Chấm điểm tối đa 1000 giao dịch mỗi lần.

    Nếu một giao dịch không hợp lệ:
    trả lỗi và không trả kết quả một phần.
    """

    if not isinstance(transactions, list):
        raise ValueError(
            "transactions phải là một danh sách."
        )

    if len(transactions) == 0:
        raise ValueError(
            "Danh sách giao dịch không được rỗng."
        )

    if len(transactions) > MAX_BATCH_SIZE:
        raise ValueError(
            f"Mỗi batch tối đa {MAX_BATCH_SIZE} giao dịch."
        )

    feature_vectors = []
    for index, transaction in enumerate(transactions):
        try:
            vector = build_feature_vector(
                transaction,
                package["feature_columns"],
            )
            feature_vectors.append(vector[0])
        except (ValueError, TypeError) as error:
            raise ValueError(
                f"Giao dịch tại vị trí {index} không hợp lệ: {error}"
            ) from error

    X_raw_batch = np.vstack(feature_vectors)
    return _score_feature_matrix(X_raw_batch, package)


# =========================================================
# 10B. ĐỌC THÔNG TIN ĐÁNH GIÁ MÔ HÌNH
# =========================================================

def _read_json_if_exists(path):
    if not path.is_file():
        return None
    with open(path, "r", encoding="utf-8") as file:
        return json.load(file)


def load_model_metrics(outputs_dir=OUTPUT_DIR):
    """Đọc các chỉ số đánh giá mô hình và thông tin tập dữ liệu từ outputs/."""
    outputs_dir = Path(outputs_dir)
    rf_metrics = _read_json_if_exists(outputs_dir / "random_forest_metrics.json")
    if_metrics = _read_json_if_exists(outputs_dir / "isolation_forest_metrics.json")

    dataset_summary = None
    split_path = outputs_dir / "time_split_summary.csv"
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
    importance_path = outputs_dir / "random_forest_feature_importance.csv"
    if importance_path.is_file():
        with open(importance_path, "r", encoding="utf-8") as file:
            for row in csv.DictReader(file):
                feature_importances.append(
                    {
                        "feature": row["feature"],
                        "importance": round(float(row["importance"]), 6),
                    }
                )

    return {
        "random_forest": rf_metrics,
        "isolation_forest": if_metrics,
        "dataset_summary": dataset_summary,
        "feature_importances": feature_importances[:10],
    }


# =========================================================
# 11. CHẠY THỬ ĐỘC LẬP
# =========================================================

if __name__ == "__main__":

    print("========== 1. LOAD MODEL ==========")

    model_package = load_model()

    print(
        "Model version:",
        model_package["model_version"],
    )

    print(
        "Số features:",
        len(model_package["feature_columns"]),
    )

    print("\n========== 2. TẠO GIAO DỊCH THỬ ==========")

    # Chỉ lấy một dòng từ tập Test đã chuẩn bị.
    # Không thay đổi dữ liệu gốc.
    prepared_data = joblib.load(
        PREPARED_DATA_PATH
    )

    X_test_raw = prepared_data["X_test_raw"]

    if len(X_test_raw) == 0:
        raise ValueError(
            "Tập Test không có dữ liệu."
        )

    sample = np.asarray(
        X_test_raw[0],
        dtype=np.float64,
    )

    transaction = {
        "time": 150000.0,
        "amount": float(sample[0]),
    }

    for index in range(1, 29):
        transaction[f"v{index}"] = float(
            sample[index]
        )

    print("\n========== 3. CHẤM ĐIỂM ==========")

    result = score_transaction(
        transaction,
        model_package,
    )

    print("Kết quả:")
    print(result)

    print("\n========== 4. KIỂM TRA BATCH ==========")

    batch_results = score_transactions(
        [transaction, transaction],
        model_package,
    )

    print(
        "Số giao dịch đã chấm điểm:",
        len(batch_results),
    )

    print("\n========== SCORING HOÀN TẤT ==========")
