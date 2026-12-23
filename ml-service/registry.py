"""
MLflow Tracking & Model Registry cho hệ thống Fraud Detection.

Chức năng:
- Theo dõi các lần huấn luyện (parameters, metrics Validation/Test, artifacts) vào MLflow local.
- Quản lý phiên bản mô hình (`v1`, `v2`, ...) trong `models/registry_state.json` và MLflow Model Registry.
- Hỗ trợ kích hoạt phiên bản mới (promote) và quay lại phiên bản trước (rollback).
- Bảo toàn tuyệt đối `models/fraud_detection_v1.joblib`.
"""

from __future__ import annotations

import json
import logging
import os
import shutil
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import mlflow
from mlflow.tracking import MlflowClient


os.environ.setdefault("MLFLOW_DISABLE_AGENT_HINT", "1")

BASE_DIR = Path(__file__).resolve().parent
MODELS_DIR = BASE_DIR / "models"
OUTPUTS_DIR = BASE_DIR / "outputs"
EXPERIMENTS_DIR = OUTPUTS_DIR / "experiments"

DEFAULT_V1_PATH = MODELS_DIR / "fraud_detection_v1.joblib"
DEFAULT_CANDIDATE_V2_PATH = EXPERIMENTS_DIR / "fraud_detection_v2_candidate.joblib"
DEFAULT_COMPARISON_JSON = EXPERIMENTS_DIR / "model_comparison.json"
DEFAULT_COMPARISON_CSV = EXPERIMENTS_DIR / "model_comparison.csv"
DEFAULT_REGISTRY_STATE_PATH = MODELS_DIR / "registry_state.json"

REGISTERED_MODEL_NAME = "fraud_detection_ensemble"
EXPERIMENT_NAME = "fraud-detection-pipeline"

logger = logging.getLogger("fraud_registry")


def default_tracking_uri(base_dir: Path = BASE_DIR) -> str:
    db_path = (base_dir / "mlflow.db").resolve()
    return f"sqlite:///{db_path.as_posix()}"


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


def _read_json(path: Path) -> dict[str, Any] | None:
    if not path.is_file():
        return None
    with open(path, "r", encoding="utf-8") as file:
        return json.load(file)


class ModelRegistryManager:
    """Quản lý registry cục bộ kết hợp MLflow Tracking & Model Registry."""

    def __init__(
        self,
        models_dir: Path = MODELS_DIR,
        registry_state_path: Path = DEFAULT_REGISTRY_STATE_PATH,
        tracking_uri: str | None = None,
        artifact_root: Path | None = None,
    ) -> None:
        self.models_dir = Path(models_dir)
        self.registry_state_path = Path(registry_state_path)
        self.tracking_uri = tracking_uri or os.getenv("MLFLOW_TRACKING_URI") or default_tracking_uri(
            self.models_dir.parent
        )
        self.artifact_root = Path(artifact_root) if artifact_root else (self.models_dir.parent / "mlartifacts")

    def _configure_mlflow(self) -> MlflowClient:
        self.artifact_root.mkdir(parents=True, exist_ok=True)
        mlflow.set_tracking_uri(self.tracking_uri)
        return MlflowClient(tracking_uri=self.tracking_uri)

    def ensure_initialized(
        self,
        v1_path: Path = DEFAULT_V1_PATH,
        v1_eval_path: Path = OUTPUTS_DIR / "full_test_evaluation.json",
    ) -> dict[str, Any]:
        self.models_dir.mkdir(parents=True, exist_ok=True)
        if self.registry_state_path.is_file():
            state = _read_json(self.registry_state_path)
            if state:
                return state

        v1_metrics: dict[str, Any] = {}
        eval_json = _read_json(v1_eval_path)
        if eval_json and "random_forest" in eval_json:
            rf = eval_json["random_forest"]
            v1_metrics = {
                "pr_auc": rf.get("pr_auc"),
                "roc_auc": rf.get("roc_auc"),
                "precision": rf.get("precision"),
                "recall": rf.get("recall"),
                "f1_score": rf.get("f1"),
                "threshold": 0.5,
            }

        versions: dict[str, Any] = {}
        active_version: str | None = None
        if v1_path.is_file():
            versions["v1"] = {
                "version": "v1",
                "model_name": "random_forest_29_features",
                "artifact_path": str(v1_path.resolve()),
                "dataset_version": "v1",
                "feature_count": 29,
                "threshold": 0.5,
                "status": "ACTIVE",
                "metrics": v1_metrics,
                "mlflow_run_id": None,
                "mlflow_model_version": None,
                "registered_at_utc": _utc_now(),
                "notes": "Baseline production bundle (29 features, Random Forest + Isolation Forest)",
            }
            active_version = "v1"

        state = {
            "active_version": active_version,
            "previous_version": None,
            "tracking_uri": self.tracking_uri,
            "registered_model_name": REGISTERED_MODEL_NAME,
            "versions": versions,
            "history": [],
        }
        self._save_state(state)
        return state

    def _save_state(self, state: dict[str, Any]) -> None:
        self.registry_state_path.parent.mkdir(parents=True, exist_ok=True)
        with open(self.registry_state_path, "w", encoding="utf-8") as file:
            json.dump(state, file, indent=2, ensure_ascii=False)

    def get_state(self) -> dict[str, Any]:
        return self.ensure_initialized()

    def get_active_model_path(self) -> Path | None:
        state = self.ensure_initialized()
        active = state.get("active_version")
        if not active or active not in state["versions"]:
            return None
        path = Path(state["versions"][active]["artifact_path"])
        return path if path.is_file() else None

    def register_model_artifact(
        self,
        version: str,
        source_bundle_path: Path,
        model_name: str,
        dataset_version: str,
        feature_count: int,
        threshold: float,
        metrics: dict[str, Any],
        notes: str = "",
        mlflow_run_id: str | None = None,
        mlflow_model_version: str | None = None,
        promote: bool = False,
    ) -> dict[str, Any]:
        source_bundle_path = Path(source_bundle_path)
        if not source_bundle_path.is_file():
            raise FileNotFoundError(f"Không tìm thấy bundle để đăng ký: {source_bundle_path}")

        self.models_dir.mkdir(parents=True, exist_ok=True)
        target_path = (self.models_dir / f"fraud_detection_{version}.joblib").resolve()
        if source_bundle_path.resolve() != target_path:
            shutil.copy2(source_bundle_path, target_path)

        state = self.ensure_initialized()
        previous_status = "ACTIVE" if promote else "CANDIDATE"
        if promote and state.get("active_version") and state["active_version"] != version:
            old_active = state["active_version"]
            state["previous_version"] = old_active
            if old_active in state["versions"]:
                state["versions"][old_active]["status"] = "ARCHIVED"
            state["active_version"] = version
        elif state.get("active_version") is None:
            state["active_version"] = version
            previous_status = "ACTIVE"

        state["versions"][version] = {
            "version": version,
            "model_name": model_name,
            "artifact_path": str(target_path),
            "dataset_version": dataset_version,
            "feature_count": int(feature_count),
            "threshold": float(threshold),
            "status": previous_status,
            "metrics": metrics,
            "mlflow_run_id": mlflow_run_id,
            "mlflow_model_version": mlflow_model_version,
            "registered_at_utc": _utc_now(),
            "notes": notes,
        }
        state["history"].append(
            {
                "action": "REGISTER_AND_PROMOTE" if promote else "REGISTER",
                "version": version,
                "timestamp_utc": _utc_now(),
                "notes": notes,
            }
        )
        self._save_state(state)
        return state

    def promote_version(self, target_version: str, reason: str = "") -> dict[str, Any]:
        state = self.ensure_initialized()
        versions = state.get("versions", {})
        if target_version not in versions:
            raise ValueError(f"Không tìm thấy model version '{target_version}' trong registry.")

        artifact_path = Path(versions[target_version]["artifact_path"])
        if not artifact_path.is_file():
            raise FileNotFoundError(f"Artifact của version '{target_version}' không tồn tại: {artifact_path}")

        current_active = state.get("active_version")
        if current_active == target_version:
            return state

        if current_active and current_active in versions:
            versions[current_active]["status"] = "ARCHIVED"
            state["previous_version"] = current_active

        versions[target_version]["status"] = "ACTIVE"
        state["active_version"] = target_version
        state["history"].append(
            {
                "action": "PROMOTE",
                "from_version": current_active,
                "to_version": target_version,
                "reason": reason or "Promoted via Model Registry",
                "timestamp_utc": _utc_now(),
            }
        )
        self._save_state(state)
        self._sync_mlflow_alias(versions[target_version].get("mlflow_model_version"), "champion")
        return state

    def rollback_version(self, target_version: str | None = None, reason: str = "") -> dict[str, Any]:
        state = self.ensure_initialized()
        versions = state.get("versions", {})
        current_active = state.get("active_version")
        resolved_target = target_version or state.get("previous_version")

        if not resolved_target or resolved_target not in versions:
            raise ValueError("Không có phiên bản trước hợp lệ để rollback.")
        if resolved_target == current_active:
            raise ValueError(f"Hệ thống đang sử dụng sẵn phiên bản '{resolved_target}'.")

        artifact_path = Path(versions[resolved_target]["artifact_path"])
        if not artifact_path.is_file():
            raise FileNotFoundError(f"Artifact rollback không tồn tại: {artifact_path}")

        if current_active and current_active in versions:
            versions[current_active]["status"] = "ARCHIVED"

        versions[resolved_target]["status"] = "ACTIVE"
        state["previous_version"] = current_active
        state["active_version"] = resolved_target
        state["history"].append(
            {
                "action": "ROLLBACK",
                "from_version": current_active,
                "to_version": resolved_target,
                "reason": reason or "Rolled back via Model Registry",
                "timestamp_utc": _utc_now(),
            }
        )
        self._save_state(state)
        self._sync_mlflow_alias(versions[resolved_target].get("mlflow_model_version"), "champion")
        return state

    def _sync_mlflow_alias(self, mlflow_model_version: str | None, alias: str) -> None:
        if not mlflow_model_version:
            return
        try:
            client = self._configure_mlflow()
            client.set_registered_model_alias(REGISTERED_MODEL_NAME, alias, str(mlflow_model_version))
        except Exception as exc:
            logger.warning("Không thể đồng bộ alias MLflow: %s", exc)

    def log_training_experiment(
        self,
        comparison_report: dict[str, Any],
        candidate_bundle_path: Path = DEFAULT_CANDIDATE_V2_PATH,
        comparison_json_path: Path = DEFAULT_COMPARISON_JSON,
        comparison_csv_path: Path = DEFAULT_COMPARISON_CSV,
        register_version: str = "v2",
        promote: bool = False,
    ) -> dict[str, Any]:
        client = self._configure_mlflow()
        experiment = client.get_experiment_by_name(EXPERIMENT_NAME)
        if experiment is None:
            experiment_id = client.create_experiment(
                EXPERIMENT_NAME,
                artifact_location=self.artifact_root.resolve().as_uri(),
            )
        else:
            experiment_id = experiment.experiment_id

        winner_name = comparison_report["selected_model"]
        winner_run_id: str | None = None
        mlflow_mv_number: str | None = None

        with mlflow.start_run(
            experiment_id=experiment_id,
            run_name=f"pipeline-{register_version}",
        ) as parent_run:
            mlflow.log_params(
                {
                    "pipeline_version": comparison_report.get("pipeline_version", "v2"),
                    "dataset_version": comparison_report.get("dataset_version", "unknown"),
                    "feature_count": comparison_report.get("feature_count", 31),
                    "selected_model": winner_name,
                    "selected_threshold": comparison_report.get("selected_threshold", 0.5),
                    "train_rows": comparison_report["split_sizes"]["train"],
                    "val_rows": comparison_report["split_sizes"]["validation"],
                    "test_rows": comparison_report["split_sizes"]["test"],
                }
            )
            if comparison_json_path.is_file():
                mlflow.log_artifact(str(comparison_json_path), artifact_path="reports")
            if comparison_csv_path.is_file():
                mlflow.log_artifact(str(comparison_csv_path), artifact_path="reports")

            for model_name, entry in comparison_report.get("models", {}).items():
                val_m = entry["validation_metrics"]
                test_m = entry["test_metrics"]
                cm = test_m["confusion_matrix"]
                with mlflow.start_run(
                    experiment_id=experiment_id,
                    run_name=model_name,
                    nested=True,
                ) as child_run:
                    mlflow.log_params(
                        {
                            "model_name": model_name,
                            "paradigm": entry.get("paradigm", "supervised"),
                            "uses_scaled_features": entry.get("uses_scaled_features", False),
                            "selected": model_name == winner_name,
                            **{f"hp_{k}": v for k, v in entry.get("hyperparameters", {}).items()},
                        }
                    )
                    mlflow.log_metrics(
                        {
                            "val_pr_auc": float(val_m["pr_auc"]),
                            "val_roc_auc": float(val_m["roc_auc"]),
                            "val_f1": float(val_m["f1_score"]),
                            "val_precision": float(val_m["precision"]),
                            "val_recall": float(val_m["recall"]),
                            "threshold": float(val_m["threshold"]),
                            "test_pr_auc": float(test_m["pr_auc"]),
                            "test_roc_auc": float(test_m["roc_auc"]),
                            "test_f1": float(test_m["f1_score"]),
                            "test_precision": float(test_m["precision"]),
                            "test_recall": float(test_m["recall"]),
                            "test_accuracy": float(test_m["accuracy"]),
                            "test_tp": float(cm["true_positive"]),
                            "test_fp": float(cm["false_positive"]),
                            "test_fn": float(cm["false_negative"]),
                            "test_tn": float(cm["true_negative"]),
                            "training_time_sec": float(entry.get("training_time_sec", 0.0)),
                        }
                    )
                    if model_name == winner_name:
                        winner_run_id = child_run.info.run_id
                        if candidate_bundle_path.is_file():
                            mlflow.log_artifact(str(candidate_bundle_path), artifact_path="model_bundle")

            if winner_run_id and candidate_bundle_path.is_file():
                try:
                    try:
                        client.create_registered_model(REGISTERED_MODEL_NAME)
                    except Exception:
                        pass
                    mv = client.create_model_version(
                        name=REGISTERED_MODEL_NAME,
                        source=f"runs:/{winner_run_id}/model_bundle",
                        run_id=winner_run_id,
                        description=comparison_report.get("selection_rationale", ""),
                    )
                    mlflow_mv_number = str(mv.version)
                    client.set_registered_model_alias(
                        REGISTERED_MODEL_NAME,
                        "champion" if promote else "candidate",
                        mlflow_mv_number,
                    )
                except Exception as exc:
                    logger.warning("Không thể đăng ký version vào MLflow Model Registry: %s", exc)

        winner_test = comparison_report["models"][winner_name]["test_metrics"]
        winner_val = comparison_report["models"][winner_name]["validation_metrics"]
        return self.register_model_artifact(
            version=register_version,
            source_bundle_path=candidate_bundle_path,
            model_name=winner_name,
            dataset_version=comparison_report.get("dataset_version", "unknown"),
            feature_count=int(comparison_report.get("feature_count", 31)),
            threshold=float(comparison_report.get("selected_threshold", 0.5)),
            metrics={
                "val_pr_auc": winner_val["pr_auc"],
                "val_f1_score": winner_val["f1_score"],
                "pr_auc": winner_test["pr_auc"],
                "roc_auc": winner_test["roc_auc"],
                "precision": winner_test["precision"],
                "recall": winner_test["recall"],
                "f1_score": winner_test["f1_score"],
                "confusion_matrix": winner_test["confusion_matrix"],
            },
            notes=comparison_report.get("selection_rationale", ""),
            mlflow_run_id=winner_run_id or parent_run.info.run_id,
            mlflow_model_version=mlflow_mv_number,
            promote=promote,
        )

    def list_mlflow_runs(self, max_results: int = 20) -> list[dict[str, Any]]:
        try:
            client = self._configure_mlflow()
            experiment = client.get_experiment_by_name(EXPERIMENT_NAME)
            if experiment is None:
                return []
            runs = client.search_runs(
                experiment_ids=[experiment.experiment_id],
                order_by=["attributes.start_time DESC"],
                max_results=max_results,
            )
            return [
                {
                    "run_id": run.info.run_id,
                    "run_name": run.info.run_name,
                    "status": run.info.status,
                    "start_time": run.info.start_time,
                    "params": dict(run.data.params),
                    "metrics": dict(run.data.metrics),
                }
                for run in runs
            ]
        except Exception as exc:
            logger.warning("Không thể đọc danh sách runs từ MLflow: %s", exc)
            return []


def bootstrap_registry_from_existing_outputs() -> dict[str, Any]:
    manager = ModelRegistryManager()
    state = manager.ensure_initialized()

    comparison = _read_json(DEFAULT_COMPARISON_JSON)
    if comparison and DEFAULT_CANDIDATE_V2_PATH.is_file() and "v2" not in state.get("versions", {}):
        state = manager.log_training_experiment(
            comparison_report=comparison,
            candidate_bundle_path=DEFAULT_CANDIDATE_V2_PATH,
            comparison_json_path=DEFAULT_COMPARISON_JSON,
            comparison_csv_path=DEFAULT_COMPARISON_CSV,
            register_version="v2",
            promote=False,
        )
    return state


if __name__ == "__main__":
    result = bootstrap_registry_from_existing_outputs()
    print(json.dumps(result, indent=2, ensure_ascii=False))
