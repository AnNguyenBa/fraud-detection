import json
from pathlib import Path

import joblib
import numpy as np
import pytest

from data_pipeline import PipelineConfig, run_pipeline
from tests.test_data_pipeline import _make_synthetic_dataset
from train_pipeline import TrainConfig, optimize_probability_threshold, run_training_pipeline


def test_optimize_probability_threshold_uses_validation_only():
    y_val = np.array([0, 0, 0, 0, 1, 1, 1, 0, 0, 1])
    scores = np.array([0.05, 0.1, 0.2, 0.25, 0.6, 0.8, 0.9, 0.3, 0.15, 0.75])

    threshold, diag = optimize_probability_threshold(y_val, scores)
    assert 0.01 <= threshold <= 0.9999
    assert diag["val_best_f1"] == 1.0


def test_run_training_pipeline_trains_all_5_models_and_saves_reports(tmp_path: Path):
    raw_df = _make_synthetic_dataset(200)
    # Tăng nhẹ số mẫu fraud để HistGradientBoosting & LogisticRegression học rõ trên dữ liệu tổng hợp.
    rng = np.random.default_rng(7)
    fraud_mask = raw_df["Class"] == 1
    raw_df.loc[fraud_mask, "V14"] = rng.normal(-4.5, 0.5, size=int(fraud_mask.sum()))
    raw_df.loc[fraud_mask, "V10"] = rng.normal(-3.5, 0.5, size=int(fraud_mask.sum()))

    raw_csv = tmp_path / "creditcard.csv"
    raw_df.to_csv(raw_csv, index=False)

    pipe_cfg = PipelineConfig(
        raw_data_path=raw_csv,
        processed_dir=tmp_path / "processed",
        output_dir=tmp_path / "pipe_out",
        train_ratio=0.60,
        val_ratio=0.20,
        save_split_csvs=False,
    )
    run_pipeline(pipe_cfg)

    train_cfg = TrainConfig(
        prepared_bundle_path=pipe_cfg.output_dir / "prepared_v2.joblib",
        output_dir=tmp_path / "exp_out",
        rf_n_estimators=20,
        rf_max_depth=6,
        hgb_max_iter=20,
        if_n_estimators=20,
    )
    report = run_training_pipeline(train_cfg)

    expected_models = {
        "dummy_most_frequent",
        "logistic_regression",
        "random_forest",
        "hist_gradient_boosting",
        "isolation_forest",
    }
    assert set(report["models"].keys()) == expected_models
    assert report["selected_model"] in {"logistic_regression", "random_forest", "hist_gradient_boosting"}
    assert 0.01 <= report["selected_threshold"] <= 0.9999
    assert report["selection_rationale"]

    for name, entry in report["models"].items():
        assert "validation_metrics" in entry
        assert "test_metrics" in entry
        test_m = entry["test_metrics"]
        assert 0.0 <= test_m["pr_auc"] <= 1.0
        assert 0.0 <= test_m["roc_auc"] <= 1.0
        assert set(test_m["confusion_matrix"].keys()) == {
            "true_negative",
            "false_positive",
            "false_negative",
            "true_positive",
        }
        assert "FRAUD" in test_m["classification_report"]

    json_path = train_cfg.output_dir / "model_comparison.json"
    csv_path = train_cfg.output_dir / "model_comparison.csv"
    bundle_path = train_cfg.output_dir / "fraud_detection_v2_candidate.joblib"
    assert json_path.is_file()
    assert csv_path.is_file()
    assert bundle_path.is_file()

    saved = json.loads(json_path.read_text(encoding="utf-8"))
    assert saved["selected_model"] == report["selected_model"]

    bundle = joblib.load(bundle_path)
    assert bundle["model_version"] == "v2-candidate"
    assert bundle["supervised_threshold"] == report["selected_threshold"]
