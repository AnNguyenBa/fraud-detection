from pathlib import Path

import joblib
import pytest

from data_pipeline import PipelineConfig, run_pipeline
from registry import ModelRegistryManager
from tests.test_data_pipeline import _make_synthetic_dataset
from train_pipeline import TrainConfig, run_training_pipeline


def test_registry_initializes_v1_logs_mlflow_and_supports_promote_rollback(tmp_path: Path):
    models_dir = tmp_path / "models"
    models_dir.mkdir(parents=True, exist_ok=True)
    v1_bundle = models_dir / "fraud_detection_v1.joblib"
    joblib.dump({"model_version": "v1"}, v1_bundle)

    # Tạo dataset & pipeline nhỏ để log vào MLflow local tạm thời.
    raw_df = _make_synthetic_dataset(150)
    raw_csv = tmp_path / "creditcard.csv"
    raw_df.to_csv(raw_csv, index=False)
    pipe_cfg = PipelineConfig(
        raw_data_path=raw_csv,
        processed_dir=tmp_path / "processed",
        output_dir=tmp_path / "pipe_out",
        save_split_csvs=False,
    )
    run_pipeline(pipe_cfg)

    train_cfg = TrainConfig(
        prepared_bundle_path=pipe_cfg.output_dir / "prepared_v2.joblib",
        output_dir=tmp_path / "exp_out",
        rf_n_estimators=10,
        rf_max_depth=4,
        hgb_max_iter=10,
        if_n_estimators=10,
    )
    comparison = run_training_pipeline(train_cfg)

    manager = ModelRegistryManager(
        models_dir=models_dir,
        registry_state_path=models_dir / "registry_state.json",
        tracking_uri=f"sqlite:///{(tmp_path / 'mlflow.db').as_posix()}",
        artifact_root=tmp_path / "mlartifacts",
    )

    state_init = manager.ensure_initialized(v1_path=v1_bundle)
    assert state_init["active_version"] == "v1"

    state_logged = manager.log_training_experiment(
        comparison_report=comparison,
        candidate_bundle_path=train_cfg.output_dir / "fraud_detection_v2_candidate.joblib",
        comparison_json_path=train_cfg.output_dir / "model_comparison.json",
        comparison_csv_path=train_cfg.output_dir / "model_comparison.csv",
        register_version="v2",
        promote=False,
    )
    assert state_logged["active_version"] == "v1"
    assert state_logged["versions"]["v2"]["status"] == "CANDIDATE"
    assert state_logged["versions"]["v2"]["mlflow_run_id"] is not None
    assert (models_dir / "fraud_detection_v2.joblib").is_file()

    # Kiểm tra danh sách runs trong MLflow.
    runs = manager.list_mlflow_runs()
    assert len(runs) >= 5

    # Promote v2 -> ACTIVE.
    state_promoted = manager.promote_version("v2", reason="Better F1 and PR-AUC")
    assert state_promoted["active_version"] == "v2"
    assert state_promoted["previous_version"] == "v1"
    assert state_promoted["versions"]["v2"]["status"] == "ACTIVE"
    assert state_promoted["versions"]["v1"]["status"] == "ARCHIVED"

    # Rollback về v1.
    state_rolled = manager.rollback_version(reason="Emergency rollback test")
    assert state_rolled["active_version"] == "v1"
    assert state_rolled["previous_version"] == "v2"
    assert state_rolled["versions"]["v1"]["status"] == "ACTIVE"
    assert manager.get_active_model_path() == v1_bundle.resolve()
