"""
Reproducible Data Pipeline cho hệ thống Fraud Detection.

Luồng xử lý:
Raw Data -> Data Validation -> Data Cleaning -> Feature Engineering
-> Train/Validation/Test Preparation (chia theo thời gian, tránh data leakage).

Không chỉnh sửa dữ liệu gốc và không ghi đè model/evaluation v1 hiện có.
"""

from __future__ import annotations

import hashlib
import json
import logging
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import joblib
import numpy as np
import pandas as pd
from sklearn.preprocessing import StandardScaler


BASE_DIR = Path(__file__).resolve().parent
PROJECT_ROOT = BASE_DIR.parent

DEFAULT_RAW_DATA_PATH = PROJECT_ROOT / "data" / "creditcard.csv"
DEFAULT_PROCESSED_DIR = PROJECT_ROOT / "data" / "processed" / "v2"
DEFAULT_PIPELINE_OUTPUT_DIR = BASE_DIR / "outputs" / "pipeline"

DATASET_NAME = "creditcard_fraud_kaggle"
PIPELINE_VERSION = "v2"
PREPROCESSING_VERSION = "v2"

TIME_COLUMN = "Time"
LABEL_COLUMN = "Class"
RAW_FEATURE_COLUMNS = ["Amount", *[f"V{i}" for i in range(1, 29)]]
ENGINEERED_FEATURE_COLUMNS = ["LogAmount", "TimeHourOfDay"]
ALL_FEATURE_COLUMNS = [*RAW_FEATURE_COLUMNS, *ENGINEERED_FEATURE_COLUMNS]
REQUIRED_RAW_COLUMNS = [TIME_COLUMN, *RAW_FEATURE_COLUMNS, LABEL_COLUMN]

DEFAULT_TRAIN_RATIO = 0.60
DEFAULT_VAL_RATIO = 0.20


@dataclass(frozen=True)
class PipelineConfig:
    raw_data_path: Path = DEFAULT_RAW_DATA_PATH
    processed_dir: Path = DEFAULT_PROCESSED_DIR
    output_dir: Path = DEFAULT_PIPELINE_OUTPUT_DIR
    train_ratio: float = DEFAULT_TRAIN_RATIO
    val_ratio: float = DEFAULT_VAL_RATIO
    drop_duplicates: bool = False
    save_split_csvs: bool = True


def configure_logger(log_path: Path | None = None) -> logging.Logger:
    logger = logging.getLogger("fraud_data_pipeline")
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


def compute_file_sha256(file_path: Path, chunk_size: int = 1024 * 1024) -> str:
    digest = hashlib.sha256()
    with open(file_path, "rb") as file:
        while True:
            chunk = file.read(chunk_size)
            if not chunk:
                break
            digest.update(chunk)
    return digest.hexdigest()


def load_raw_data(raw_data_path: Path, logger: logging.Logger) -> tuple[pd.DataFrame, dict[str, Any]]:
    if not raw_data_path.is_file():
        raise FileNotFoundError(f"Không tìm thấy dữ liệu gốc: {raw_data_path}")

    logger.info("Đọc dữ liệu gốc (read-only): %s", raw_data_path)
    df = pd.read_csv(raw_data_path)
    file_stat = raw_data_path.stat()
    metadata = {
        "dataset_name": DATASET_NAME,
        "source_file": raw_data_path.name,
        "file_size_bytes": int(file_stat.st_size),
        "sha256": compute_file_sha256(raw_data_path),
    }
    logger.info("Đã đọc %s dòng, %s cột.", f"{len(df):,}", len(df.columns))
    return df, metadata


def validate_raw_data(df: pd.DataFrame, logger: logging.Logger) -> dict[str, Any]:
    missing_columns = [col for col in REQUIRED_RAW_COLUMNS if col not in df.columns]
    if missing_columns:
        raise ValueError(f"Dataset thiếu các cột bắt buộc: {missing_columns}")

    if df.empty:
        raise ValueError("Dataset rỗng, không thể chạy pipeline.")

    dtype_map = {col: str(df[col].dtype) for col in REQUIRED_RAW_COLUMNS}
    for col in REQUIRED_RAW_COLUMNS:
        if pd.api.types.is_bool_dtype(df[col]) or not pd.api.types.is_numeric_dtype(df[col]):
            raise ValueError(f"Cột {col} không phải kiểu số hợp lệ (dtype={df[col].dtype}).")

    missing_counts = {col: int(df[col].isnull().sum()) for col in REQUIRED_RAW_COLUMNS}
    total_missing = int(sum(missing_counts.values()))
    if total_missing > 0:
        bad_cols = {k: v for k, v in missing_counts.items() if v > 0}
        raise ValueError(f"Dataset chứa giá trị thiếu: {bad_cols}")

    numeric_matrix = df[REQUIRED_RAW_COLUMNS].to_numpy(dtype=np.float64)
    if not np.isfinite(numeric_matrix).all():
        non_finite_cols = {
            col: int((~np.isfinite(df[col].to_numpy(dtype=np.float64))).sum())
            for col in REQUIRED_RAW_COLUMNS
        }
        non_finite_cols = {k: v for k, v in non_finite_cols.items() if v > 0}
        raise ValueError(f"Dataset chứa NaN hoặc Infinity: {non_finite_cols}")

    negative_time = int((df[TIME_COLUMN] < 0).sum())
    negative_amount = int((df["Amount"] < 0).sum())
    if negative_time > 0 or negative_amount > 0:
        raise ValueError(
            f"Phát hiện giá trị âm không hợp lệ: Time<0={negative_time}, Amount<0={negative_amount}"
        )

    unique_labels = set(df[LABEL_COLUMN].unique().tolist())
    if not unique_labels.issubset({0, 1}):
        raise ValueError(f"Nhãn {LABEL_COLUMN} chứa giá trị ngoài {{0, 1}}: {sorted(unique_labels)}")

    normal_count = int((df[LABEL_COLUMN] == 0).sum())
    fraud_count = int((df[LABEL_COLUMN] == 1).sum())
    if normal_count == 0 or fraud_count == 0:
        raise ValueError("Dataset phải có cả nhãn 0 (Normal) và 1 (Fraud).")

    exact_dup_mask = df.duplicated(keep="first")
    exact_dup_by_class = df.loc[exact_dup_mask, LABEL_COLUMN].value_counts().to_dict()
    feature_dup_count = int(df.duplicated(subset=RAW_FEATURE_COLUMNS, keep="first").sum())

    all_non_label = [col for col in REQUIRED_RAW_COLUMNS if col != LABEL_COLUMN]
    label_conflicts = int((df.groupby(all_non_label, dropna=False)[LABEL_COLUMN].nunique() > 1).sum())

    originally_sorted = bool(df[TIME_COLUMN].is_monotonic_increasing)

    report = {
        "validated_at_utc": datetime.now(timezone.utc).isoformat(),
        "total_rows": int(len(df)),
        "total_columns": int(len(df.columns)),
        "required_columns_present": True,
        "dtypes": dtype_map,
        "missing_values_total": total_missing,
        "non_finite_values_total": 0,
        "negative_time_count": negative_time,
        "negative_amount_count": negative_amount,
        "originally_sorted_by_time": originally_sorted,
        "class_distribution": {
            "normal": normal_count,
            "fraud": fraud_count,
            "fraud_rate_percent": round(fraud_count / len(df) * 100.0, 6),
        },
        "duplicates": {
            "exact_duplicate_rows": int(exact_dup_mask.sum()),
            "exact_duplicates_normal": int(exact_dup_by_class.get(0, 0)),
            "exact_duplicates_fraud": int(exact_dup_by_class.get(1, 0)),
            "feature_only_duplicate_rows": feature_dup_count,
            "conflicting_label_groups": label_conflicts,
        },
        "time_summary": {
            "min": float(df[TIME_COLUMN].min()),
            "max": float(df[TIME_COLUMN].max()),
        },
        "amount_summary": {
            "min": float(df["Amount"].min()),
            "median": float(df["Amount"].median()),
            "mean": round(float(df["Amount"].mean()), 6),
            "max": float(df["Amount"].max()),
        },
    }
    logger.info(
        "Validation đạt chuẩn: %s dòng (%s Fraud, %s Normal), %s exact duplicates, %s xung đột nhãn.",
        f"{len(df):,}",
        fraud_count,
        f"{normal_count:,}",
        report["duplicates"]["exact_duplicate_rows"],
        label_conflicts,
    )
    return report


def clean_data(
    df: pd.DataFrame,
    drop_duplicates: bool = False,
    logger: logging.Logger | None = None,
) -> tuple[pd.DataFrame, dict[str, Any]]:
    cleaned = df[REQUIRED_RAW_COLUMNS].copy()
    for col in [TIME_COLUMN, *RAW_FEATURE_COLUMNS]:
        cleaned[col] = cleaned[col].astype(np.float64)
    cleaned[LABEL_COLUMN] = cleaned[LABEL_COLUMN].astype(np.int64)

    rows_before = int(len(cleaned))
    duplicates_removed = 0
    if drop_duplicates:
        cleaned = cleaned.drop_duplicates(keep="first")
        duplicates_removed = rows_before - int(len(cleaned))

    # Sắp xếp ổn định theo Time để bảo toàn thứ tự thời gian trước khi chia tập.
    cleaned = cleaned.sort_values(by=TIME_COLUMN, ascending=True, kind="mergesort").reset_index(drop=True)

    cleaning_summary = {
        "rows_before_cleaning": rows_before,
        "rows_after_cleaning": int(len(cleaned)),
        "drop_duplicates": bool(drop_duplicates),
        "duplicates_removed": int(duplicates_removed),
        "sorted_by": TIME_COLUMN,
        "sort_kind": "mergesort",
    }
    if logger is not None:
        logger.info(
            "Cleaning hoàn tất: %s -> %s dòng (drop_duplicates=%s, removed=%s).",
            f"{rows_before:,}",
            f"{len(cleaned):,}",
            drop_duplicates,
            duplicates_removed,
        )
    return cleaned, cleaning_summary


def engineer_features(df: pd.DataFrame, logger: logging.Logger | None = None) -> pd.DataFrame:
    """
    Tạo đặc trưng biến đổi an toàn theo từng dòng (stateless, không data leakage):
    - LogAmount: log1p(Amount) giúp giảm độ lệch phải của số tiền giao dịch.
    - TimeHourOfDay: (Time % 86400) / 3600.0 biểu diễn chu kỳ giờ trong ngày (0..24)
      mà không rò rỉ giá trị Time tuyệt đối của tương lai.

    Lưu ý: Không tạo đặc trưng giả lập user_id/device_id/merchant_id và không suy diễn V1-V28.
    """
    engineered = df.copy()
    engineered["LogAmount"] = np.log1p(engineered["Amount"].to_numpy(dtype=np.float64))
    engineered["TimeHourOfDay"] = (engineered[TIME_COLUMN].to_numpy(dtype=np.float64) % 86400.0) / 3600.0

    if not np.isfinite(engineered[ENGINEERED_FEATURE_COLUMNS].to_numpy(dtype=np.float64)).all():
        raise ValueError("Feature engineering sinh ra giá trị NaN hoặc Infinity.")

    if logger is not None:
        logger.info(
            "Feature engineering hoàn tất: %s raw features + %s engineered features (%s).",
            len(RAW_FEATURE_COLUMNS),
            len(ENGINEERED_FEATURE_COLUMNS),
            ENGINEERED_FEATURE_COLUMNS,
        )
    return engineered


def split_by_time(
    df: pd.DataFrame,
    train_ratio: float = DEFAULT_TRAIN_RATIO,
    val_ratio: float = DEFAULT_VAL_RATIO,
    logger: logging.Logger | None = None,
) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame, dict[str, Any]]:
    if not (0.0 < train_ratio < 1.0) or not (0.0 < val_ratio < 1.0) or (train_ratio + val_ratio >= 1.0):
        raise ValueError("train_ratio và val_ratio phải > 0 và tổng < 1.0.")

    ordered = df.sort_values(by=TIME_COLUMN, ascending=True, kind="mergesort").reset_index(drop=True)
    n_rows = len(ordered)
    val_split_idx = int(n_rows * train_ratio)
    test_split_idx = int(n_rows * (train_ratio + val_ratio))

    val_cutoff_time = float(ordered.iloc[val_split_idx][TIME_COLUMN])
    test_cutoff_time = float(ordered.iloc[test_split_idx][TIME_COLUMN])

    if not (val_cutoff_time < test_cutoff_time):
        raise ValueError(
            f"Cutoff thời gian không tách biệt: val_cutoff={val_cutoff_time}, test_cutoff={test_cutoff_time}"
        )

    # Không tách các giao dịch có cùng giá trị Time sang hai tập khác nhau.
    train_df = ordered[ordered[TIME_COLUMN] < val_cutoff_time].copy().reset_index(drop=True)
    val_df = ordered[
        (ordered[TIME_COLUMN] >= val_cutoff_time) & (ordered[TIME_COLUMN] < test_cutoff_time)
    ].copy().reset_index(drop=True)
    test_df = ordered[ordered[TIME_COLUMN] >= test_cutoff_time].copy().reset_index(drop=True)

    verify_no_temporal_leakage(train_df, val_df, test_df)

    split_summary = {
        "strategy": "strict_temporal_split",
        "target_ratios": {
            "train": train_ratio,
            "validation": val_ratio,
            "test": round(1.0 - train_ratio - val_ratio, 6),
        },
        "cutoffs": {
            "validation_start_time": val_cutoff_time,
            "test_start_time": test_cutoff_time,
        },
        "leakage_checks": {
            "train_max_lt_val_min": bool(train_df[TIME_COLUMN].max() < val_df[TIME_COLUMN].min()),
            "val_max_lt_test_min": bool(val_df[TIME_COLUMN].max() < test_df[TIME_COLUMN].min()),
            "total_rows_preserved": bool(len(train_df) + len(val_df) + len(test_df) == len(ordered)),
        },
        "splits": {
            "train": _summarize_split(train_df),
            "validation": _summarize_split(val_df),
            "test": _summarize_split(test_df),
        },
    }

    if logger is not None:
        for name in ("train", "validation", "test"):
            info = split_summary["splits"][name]
            logger.info(
                "Tập %-10s: %7s dòng | Fraud=%3d (%.4f%%) | Normal=%7s | Time=[%.1f, %.1f]",
                name.upper(),
                f"{info['rows']:,}",
                info["fraud_count"],
                info["fraud_rate_percent"],
                f"{info['normal_count']:,}",
                info["time_min"],
                info["time_max"],
            )

    return train_df, val_df, test_df, split_summary


def verify_no_temporal_leakage(
    train_df: pd.DataFrame,
    val_df: pd.DataFrame,
    test_df: pd.DataFrame,
) -> None:
    for split_name, split_df in [("Train", train_df), ("Validation", val_df), ("Test", test_df)]:
        if split_df.empty:
            raise ValueError(f"Tập {split_name} bị rỗng sau khi chia theo thời gian.")
        if (split_df[LABEL_COLUMN] == 1).sum() == 0 or (split_df[LABEL_COLUMN] == 0).sum() == 0:
            raise ValueError(f"Tập {split_name} không có đủ cả hai nhãn Normal (0) và Fraud (1).")

    train_max = float(train_df[TIME_COLUMN].max())
    val_min = float(val_df[TIME_COLUMN].min())
    val_max = float(val_df[TIME_COLUMN].max())
    test_min = float(test_df[TIME_COLUMN].min())

    if not (train_max < val_min):
        raise ValueError(
            f"Phát hiện rò rỉ thời gian giữa Train và Validation: max(Train)={train_max} >= min(Val)={val_min}"
        )
    if not (val_max < test_min):
        raise ValueError(
            f"Phát hiện rò rỉ thời gian giữa Validation và Test: max(Val)={val_max} >= min(Test)={test_min}"
        )


def _summarize_split(df: pd.DataFrame) -> dict[str, Any]:
    total = int(len(df))
    fraud = int((df[LABEL_COLUMN] == 1).sum())
    normal = int((df[LABEL_COLUMN] == 0).sum())
    return {
        "rows": total,
        "normal_count": normal,
        "fraud_count": fraud,
        "fraud_rate_percent": round(fraud / total * 100.0, 6) if total > 0 else 0.0,
        "time_min": float(df[TIME_COLUMN].min()),
        "time_max": float(df[TIME_COLUMN].max()),
        "exact_duplicates_within_split": int(df.duplicated(keep="first").sum()),
    }


def scale_splits(
    train_df: pd.DataFrame,
    val_df: pd.DataFrame,
    test_df: pd.DataFrame,
    feature_columns: list[str] = ALL_FEATURE_COLUMNS,
    logger: logging.Logger | None = None,
) -> dict[str, Any]:
    """
    Fit StandardScaler CHỈ trên tập Train, sau đó transform Train, Validation và Test.
    """
    X_train = train_df[feature_columns].astype(np.float64)
    X_val = val_df[feature_columns].astype(np.float64)
    X_test = test_df[feature_columns].astype(np.float64)

    scaler = StandardScaler()
    X_train_scaled = scaler.fit_transform(X_train)
    X_val_scaled = scaler.transform(X_val)
    X_test_scaled = scaler.transform(X_test)

    for split_name, matrix in [
        ("X_train_scaled", X_train_scaled),
        ("X_val_scaled", X_val_scaled),
        ("X_test_scaled", X_test_scaled),
    ]:
        if not np.isfinite(matrix).all():
            raise ValueError(f"{split_name} chứa giá trị NaN hoặc Infinity sau khi chuẩn hóa.")

    if logger is not None:
        logger.info(
            "StandardScaler chỉ fit trên X_train (%s dòng). Train scaled mean=%.6f, std=%.6f.",
            f"{len(X_train):,}",
            float(X_train_scaled.mean()),
            float(X_train_scaled.std()),
        )

    return {
        "scaler": scaler,
        "X_train_raw": X_train.to_numpy(dtype=np.float64),
        "X_val_raw": X_val.to_numpy(dtype=np.float64),
        "X_test_raw": X_test.to_numpy(dtype=np.float64),
        "X_train_scaled": X_train_scaled,
        "X_val_scaled": X_val_scaled,
        "X_test_scaled": X_test_scaled,
        "y_train": train_df[LABEL_COLUMN].to_numpy(dtype=np.int64),
        "y_val": val_df[LABEL_COLUMN].to_numpy(dtype=np.int64),
        "y_test": test_df[LABEL_COLUMN].to_numpy(dtype=np.int64),
        "time_train": train_df[TIME_COLUMN].to_numpy(dtype=np.float64),
        "time_val": val_df[TIME_COLUMN].to_numpy(dtype=np.float64),
        "time_test": test_df[TIME_COLUMN].to_numpy(dtype=np.float64),
    }


def run_pipeline(config: PipelineConfig | None = None) -> dict[str, Any]:
    cfg = config or PipelineConfig()
    cfg.output_dir.mkdir(parents=True, exist_ok=True)
    logger = configure_logger(cfg.output_dir / "pipeline.log")

    try:
        logger.info("========== BẮT ĐẦU DATA PIPELINE %s ==========", PIPELINE_VERSION.upper())
        raw_df, dataset_meta = load_raw_data(cfg.raw_data_path, logger)
        validation_report = validate_raw_data(raw_df, logger)

        cleaned_df, cleaning_summary = clean_data(
            raw_df,
            drop_duplicates=cfg.drop_duplicates,
            logger=logger,
        )
        engineered_df = engineer_features(cleaned_df, logger=logger)

        train_df, val_df, test_df, split_summary = split_by_time(
            engineered_df,
            train_ratio=cfg.train_ratio,
            val_ratio=cfg.val_ratio,
            logger=logger,
        )

        prepared_arrays = scale_splits(
            train_df,
            val_df,
            test_df,
            feature_columns=ALL_FEATURE_COLUMNS,
            logger=logger,
        )

        split_paths: dict[str, str] = {}
        if cfg.save_split_csvs:
            cfg.processed_dir.mkdir(parents=True, exist_ok=True)
            for name, frame in [("train", train_df), ("val", val_df), ("test", test_df)]:
                target_path = cfg.processed_dir / f"{name}_data.csv"
                frame.to_csv(target_path, index=False)
                split_paths[name] = str(target_path)
            logger.info("Đã lưu CSV đã xử lý tại: %s", cfg.processed_dir)

        dataset_version = f"{PIPELINE_VERSION}-{dataset_meta['sha256'][:12]}"
        manifest = {
            "pipeline_version": PIPELINE_VERSION,
            "preprocessing_version": PREPROCESSING_VERSION,
            "dataset_name": dataset_meta["dataset_name"],
            "dataset_version": dataset_version,
            "source_metadata": dataset_meta,
            "executed_at_utc": datetime.now(timezone.utc).isoformat(),
            "record_counts": {
                "raw_total": int(len(raw_df)),
                "cleaned_total": int(len(cleaned_df)),
                "train": int(len(train_df)),
                "validation": int(len(val_df)),
                "test": int(len(test_df)),
            },
            "features": {
                "raw_features": RAW_FEATURE_COLUMNS,
                "engineered_features": ENGINEERED_FEATURE_COLUMNS,
                "all_features": ALL_FEATURE_COLUMNS,
                "raw_feature_count": len(RAW_FEATURE_COLUMNS),
                "engineered_feature_count": len(ENGINEERED_FEATURE_COLUMNS),
                "total_feature_count": len(ALL_FEATURE_COLUMNS),
                "time_column": TIME_COLUMN,
                "label_column": LABEL_COLUMN,
            },
            "label_distribution": {
                "overall": validation_report["class_distribution"],
                "train": split_summary["splits"]["train"],
                "validation": split_summary["splits"]["validation"],
                "test": split_summary["splits"]["test"],
            },
            "time_ranges": {
                "overall": validation_report["time_summary"],
                "cutoffs": split_summary["cutoffs"],
                "train": {
                    "min": split_summary["splits"]["train"]["time_min"],
                    "max": split_summary["splits"]["train"]["time_max"],
                },
                "validation": {
                    "min": split_summary["splits"]["validation"]["time_min"],
                    "max": split_summary["splits"]["validation"]["time_max"],
                },
                "test": {
                    "min": split_summary["splits"]["test"]["time_min"],
                    "max": split_summary["splits"]["test"]["time_max"],
                },
            },
            "preprocessing_config": {
                "cleaning": cleaning_summary,
                "split": {
                    "strategy": split_summary["strategy"],
                    "train_ratio": cfg.train_ratio,
                    "val_ratio": cfg.val_ratio,
                    "test_ratio": round(1.0 - cfg.train_ratio - cfg.val_ratio, 6),
                },
                "scaler": {
                    "type": "StandardScaler",
                    "fit_scope": "train_only",
                    "n_features_in": int(prepared_arrays["scaler"].n_features_in_),
                },
                "imbalance_handling_note": (
                    "Resampling (nếu dùng) chỉ áp dụng trên tập Train trong Giai đoạn Training; "
                    "Validation và Test giữ nguyên phân phối thực tế."
                ),
            },
            "leakage_checks": split_summary["leakage_checks"],
            "artifacts": {
                "prepared_bundle": str(cfg.output_dir / "prepared_v2.joblib"),
                "validation_report": str(cfg.output_dir / "validation_report.json"),
                "manifest": str(cfg.output_dir / "pipeline_manifest.json"),
                "processed_splits": split_paths,
            },
        }

        bundle = {
            "pipeline_version": PIPELINE_VERSION,
            "preprocessing_version": PREPROCESSING_VERSION,
            "dataset_version": dataset_version,
            "raw_feature_columns": RAW_FEATURE_COLUMNS,
            "engineered_feature_columns": ENGINEERED_FEATURE_COLUMNS,
            "feature_columns": ALL_FEATURE_COLUMNS,
            **prepared_arrays,
            "manifest": manifest,
        }

        bundle_path = cfg.output_dir / "prepared_v2.joblib"
        validation_path = cfg.output_dir / "validation_report.json"
        manifest_path = cfg.output_dir / "pipeline_manifest.json"

        joblib.dump(bundle, bundle_path, compress=3)
        with open(validation_path, "w", encoding="utf-8") as file:
            json.dump(validation_report, file, indent=2, ensure_ascii=False)
        with open(manifest_path, "w", encoding="utf-8") as file:
            json.dump(manifest, file, indent=2, ensure_ascii=False)

        logger.info("Đã xuất bundle: %s", bundle_path)
        logger.info("Đã xuất validation report: %s", validation_path)
        logger.info("Đã xuất manifest: %s", manifest_path)
        logger.info("========== DATA PIPELINE HOÀN TẤT ==========")
        return manifest
    except Exception:
        logger.exception("Data pipeline thất bại.")
        raise


if __name__ == "__main__":
    run_pipeline()
