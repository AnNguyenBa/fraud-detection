import json
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
import pytest

from data_pipeline import (
    ALL_FEATURE_COLUMNS,
    DATASET_NAME,
    ENGINEERED_FEATURE_COLUMNS,
    PIPELINE_VERSION,
    RAW_FEATURE_COLUMNS,
    PipelineConfig,
    clean_data,
    configure_logger,
    engineer_features,
    run_pipeline,
    scale_splits,
    split_by_time,
    validate_raw_data,
)


def _make_synthetic_dataset(n_rows: int = 100) -> pd.DataFrame:
    rng = np.random.default_rng(42)
    times = np.arange(n_rows, dtype=np.float64) * 100.0
    data: dict[str, np.ndarray] = {
        "Time": times,
        "Amount": rng.uniform(1.0, 500.0, size=n_rows).round(2),
    }
    for i in range(1, 29):
        data[f"V{i}"] = rng.normal(0.0, 1.0, size=n_rows)

    labels = np.zeros(n_rows, dtype=np.int64)
    # Bảo đảm cả Train (0..60%), Validation (60..80%) và Test (80..100%) đều có Fraud.
    fraud_indices = sorted({
        max(1, int(n_rows * 0.10)),
        max(2, int(n_rows * 0.35)),
        int(n_rows * 0.65),
        int(n_rows * 0.72),
        int(n_rows * 0.85),
        min(n_rows - 1, int(n_rows * 0.95)),
    })
    labels[fraud_indices] = 1
    data["Class"] = labels
    return pd.DataFrame(data)


def test_run_pipeline_produces_leak_free_splits_and_manifest(tmp_path: Path):
    raw_df = _make_synthetic_dataset(100)
    raw_csv = tmp_path / "raw" / "creditcard.csv"
    raw_csv.parent.mkdir(parents=True, exist_ok=True)
    raw_df.to_csv(raw_csv, index=False)
    raw_bytes_before = raw_csv.read_bytes()

    config = PipelineConfig(
        raw_data_path=raw_csv,
        processed_dir=tmp_path / "processed",
        output_dir=tmp_path / "outputs",
        train_ratio=0.60,
        val_ratio=0.20,
        drop_duplicates=False,
        save_split_csvs=True,
    )

    manifest = run_pipeline(config)

    # Dữ liệu gốc không bị thay đổi.
    assert raw_csv.read_bytes() == raw_bytes_before

    # Kiểm tra file manifest, validation report và bundle đã tạo.
    manifest_path = config.output_dir / "pipeline_manifest.json"
    validation_path = config.output_dir / "validation_report.json"
    bundle_path = config.output_dir / "prepared_v2.joblib"
    assert manifest_path.is_file()
    assert validation_path.is_file()
    assert bundle_path.is_file()

    saved_manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    assert saved_manifest["dataset_name"] == DATASET_NAME
    assert saved_manifest["pipeline_version"] == PIPELINE_VERSION
    assert saved_manifest["record_counts"] == {
        "raw_total": 100,
        "cleaned_total": 100,
        "train": 60,
        "validation": 20,
        "test": 20,
    }
    assert saved_manifest["features"]["raw_features"] == RAW_FEATURE_COLUMNS
    assert saved_manifest["features"]["engineered_features"] == ENGINEERED_FEATURE_COLUMNS
    assert saved_manifest["features"]["all_features"] == ALL_FEATURE_COLUMNS
    assert saved_manifest["executed_at_utc"]

    # Kiểm tra không có rò rỉ thời gian.
    assert saved_manifest["leakage_checks"]["train_max_lt_val_min"] is True
    assert saved_manifest["leakage_checks"]["val_max_lt_test_min"] is True
    assert (
        saved_manifest["time_ranges"]["train"]["max"]
        < saved_manifest["time_ranges"]["validation"]["min"]
        < saved_manifest["time_ranges"]["test"]["min"]
    )

    # Kiểm tra bundle & scaler chỉ fit trên Train.
    bundle = joblib.load(bundle_path)
    for key in ("X_train_scaled", "X_val_scaled", "X_test_scaled", "X_train_raw", "X_val_raw", "X_test_raw"):
        assert np.isfinite(bundle[key]).all()

    for y_key in ("y_train", "y_val", "y_test"):
        unique_labels = set(bundle[y_key].tolist())
        assert unique_labels == {0, 1}

    scaler = bundle["scaler"]
    assert np.allclose(scaler.mean_, bundle["X_train_raw"].mean(axis=0))
    assert np.allclose(scaler.scale_, bundle["X_train_raw"].std(axis=0, ddof=0))
    assert manifest["dataset_version"] == bundle["dataset_version"]


def test_split_keeps_same_timestamp_rows_together():
    df = _make_synthetic_dataset(50)
    # Đặt cùng một Time tại ranh giới cắt 60% để đảm bảo không tách cùng timestamp.
    boundary_time = float(df.loc[30, "Time"])
    df.loc[29, "Time"] = boundary_time
    df.loc[31, "Time"] = boundary_time

    engineered = engineer_features(clean_data(df)[0])
    train_df, val_df, test_df, _ = split_by_time(engineered, train_ratio=0.60, val_ratio=0.20)

    assert float(train_df["Time"].max()) < float(val_df["Time"].min())
    assert float(val_df["Time"].max()) < float(test_df["Time"].min())
    assert boundary_time not in set(train_df["Time"].tolist())
    assert len(train_df) + len(val_df) + len(test_df) == len(df)


def test_validate_rejects_invalid_inputs():
    logger = configure_logger(None)
    valid_df = _make_synthetic_dataset(30)

    missing_col_df = valid_df.drop(columns=["V1"])
    with pytest.raises(ValueError, match="thiếu các cột"):
        validate_raw_data(missing_col_df, logger)

    nan_df = valid_df.copy()
    nan_df.loc[0, "V2"] = np.nan
    with pytest.raises(ValueError, match="giá trị thiếu"):
        validate_raw_data(nan_df, logger)

    inf_df = valid_df.copy()
    inf_df.loc[0, "Amount"] = np.inf
    with pytest.raises(ValueError, match="NaN hoặc Infinity"):
        validate_raw_data(inf_df, logger)

    neg_amount_df = valid_df.copy()
    neg_amount_df.loc[0, "Amount"] = -5.0
    with pytest.raises(ValueError, match="giá trị âm"):
        validate_raw_data(neg_amount_df, logger)

    bad_label_df = valid_df.copy()
    bad_label_df.loc[0, "Class"] = 2
    with pytest.raises(ValueError, match="ngoài"):
        validate_raw_data(bad_label_df, logger)


def test_clean_data_can_drop_exact_duplicates_and_scale_only_on_train():
    df = _make_synthetic_dataset(40)
    duplicated = pd.concat([df, df.iloc[[0, 1]]], ignore_index=True)

    logger = configure_logger(None)
    report = validate_raw_data(duplicated, logger)
    assert report["duplicates"]["exact_duplicate_rows"] == 2

    cleaned, summary = clean_data(duplicated, drop_duplicates=True, logger=logger)
    assert summary["duplicates_removed"] == 2
    assert len(cleaned) == 40

    engineered = engineer_features(cleaned)
    train_df, val_df, test_df, _ = split_by_time(engineered, train_ratio=0.60, val_ratio=0.20)
    prepared = scale_splits(train_df, val_df, test_df, ALL_FEATURE_COLUMNS, logger=logger)

    assert np.allclose(prepared["X_train_scaled"].mean(axis=0), 0.0, atol=1e-7)
