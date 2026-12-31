"""
Model Monitoring & Data Drift (PSI) cho ML Service.

Theo dõi:
- Số lượng request / giao dịch đã phân tích.
- Tỷ lệ cảnh báo (fraud/high-risk) và phân phối Risk Level.
- Phân phối Fraud Probability theo 10 khoảng (0-10% .. 90-100%).
- Độ trễ inference (avg, p50, p95, max latency_ms).
- Data Drift / Feature Drift thông qua Population Stability Index (PSI)
  so sánh dữ liệu thực tế với baseline từ tập Train (không chạm nhãn).

Lưu ý:
- Data Drift đo sự dịch chuyển phân phối đầu vào P(X).
- Concept Drift là sự thay đổi quan hệ P(Y|X), cần nhãn thực tế để phát hiện.
- Model Performance Degradation (Precision/Recall/F1) chỉ được tính khi có nhãn thực tế.
"""

from __future__ import annotations

import json
import math
import threading
from collections import deque
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import joblib
import numpy as np


BASE_DIR = Path(__file__).resolve().parent
DEFAULT_MONITORING_DIR = BASE_DIR / "outputs" / "monitoring"
DEFAULT_BASELINE_PATH = DEFAULT_MONITORING_DIR / "baseline_profile.json"
DEFAULT_PREPARED_V2_PATH = BASE_DIR / "outputs" / "pipeline" / "prepared_v2.joblib"

PSI_EPSILON = 1e-6
MIN_SAMPLES_FOR_DRIFT = 30
MAX_STORED_SAMPLES = 5000
MAX_RECENT_EVENTS = 100


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


def build_baseline_profile(
    prepared_bundle_path: Path = DEFAULT_PREPARED_V2_PATH,
    output_path: Path = DEFAULT_BASELINE_PATH,
    n_bins: int = 10,
) -> dict[str, Any]:
    """Tạo baseline quantile profile từ tập Train của Data Pipeline v2."""
    if not Path(prepared_bundle_path).is_file():
        raise FileNotFoundError(f"Không tìm thấy prepared bundle: {prepared_bundle_path}")

    bundle = joblib.load(prepared_bundle_path)
    X_train = np.asarray(bundle["X_train_raw"], dtype=np.float64)
    feature_columns = list(bundle["feature_columns"])
    quantiles = np.linspace(0.0, 1.0, n_bins + 1)

    features_profile: dict[str, dict[str, Any]] = {}
    for idx, name in enumerate(feature_columns):
        col_values = X_train[:, idx]
        edges = np.quantile(col_values, quantiles)
        # Loại bỏ trùng cạnh bin khi dữ liệu rời rạc/tập trung tại một điểm.
        unique_edges = np.unique(edges)
        if unique_edges.size < 3:
            min_v, max_v = float(col_values.min()), float(col_values.max())
            unique_edges = np.linspace(min_v, max_v + 1e-6, 4)

        counts, _ = np.histogram(col_values, bins=unique_edges)
        # Mở rộng bin biên ra [-inf, +inf] khi đánh giá dữ liệu thực tế.
        interior_edges = unique_edges[1:-1].tolist()
        proportions = (counts / max(1, counts.sum())).tolist()
        features_profile[name] = {
            "interior_edges": [round(float(x), 6) for x in interior_edges],
            "expected_proportions": [round(float(p), 6) for p in proportions],
            "train_mean": round(float(col_values.mean()), 6),
            "train_std": round(float(col_values.std()), 6),
        }

    profile = {
        "created_at_utc": _utc_now(),
        "dataset_version": bundle.get("dataset_version", "unknown"),
        "train_row_count": int(X_train.shape[0]),
        "features": features_profile,
    }
    output_path.parent.mkdir(parents=True, exist_ok=True)
    with open(output_path, "w", encoding="utf-8") as file:
        json.dump(profile, file, indent=2, ensure_ascii=False)
    return profile


def calculate_psi(
    expected_proportions: list[float],
    interior_edges: list[float],
    actual_values: np.ndarray,
) -> float:
    """Tính Population Stability Index (PSI) giữa baseline và dữ liệu hiện tại."""
    if actual_values.size == 0:
        return 0.0

    bins = [-math.inf, *interior_edges, math.inf]
    actual_counts, _ = np.histogram(actual_values, bins=bins)
    actual_props = actual_counts / float(actual_values.size)
    expected = np.asarray(expected_proportions, dtype=np.float64)

    expected_safe = np.clip(expected, PSI_EPSILON, None)
    actual_safe = np.clip(actual_props, PSI_EPSILON, None)
    expected_safe = expected_safe / expected_safe.sum()
    actual_safe = actual_safe / actual_safe.sum()

    psi = float(np.sum((actual_safe - expected_safe) * np.log(actual_safe / expected_safe)))
    return round(max(0.0, psi), 6)


def classify_psi_status(psi: float) -> str:
    if psi >= 0.25:
        return "SIGNIFICANT_DRIFT"
    if psi >= 0.10:
        return "MODERATE_DRIFT"
    return "NO_DRIFT"


class InferenceMonitor:
    """Thu thập telemetry inference và phát hiện Data Drift (PSI)."""

    def __init__(
        self,
        baseline_path: Path = DEFAULT_BASELINE_PATH,
        events_log_path: Path | None = DEFAULT_MONITORING_DIR / "inference_events.jsonl",
    ) -> None:
        self._lock = threading.Lock()
        self._log_lock = threading.Lock()
        self.baseline_path = Path(baseline_path)
        self.events_log_path = Path(events_log_path) if events_log_path else None
        self.baseline_profile = self._load_baseline()

        self.total_requests = 0
        self.total_transactions = 0
        self.alert_count = 0
        self.fraud_prediction_count = 0
        self.risk_counts = {"THAP": 0, "TRUNG_BINH": 0, "CAO": 0}
        self.probability_bins = [0] * 10
        self.latencies_ms: deque[float] = deque(maxlen=MAX_STORED_SAMPLES)
        self.feature_buffers: dict[str, deque[float]] = {}
        self.recent_events: deque[dict[str, Any]] = deque(maxlen=MAX_RECENT_EVENTS)
        self.version_counts: dict[str, int] = {}

    def _load_baseline(self) -> dict[str, Any] | None:
        if not self.baseline_path.is_file():
            return None
        with open(self.baseline_path, "r", encoding="utf-8") as file:
            return json.load(file)

    def ensure_baseline(self) -> dict[str, Any] | None:
        if self.baseline_profile is not None:
            return self.baseline_profile
        if DEFAULT_PREPARED_V2_PATH.is_file():
            self.baseline_profile = build_baseline_profile(DEFAULT_PREPARED_V2_PATH, self.baseline_path)
        return self.baseline_profile

    def record_inference(
        self,
        transactions: list[dict[str, Any]],
        results: list[dict[str, Any]],
        latency_ms: float,
        correlation_id: str,
        model_version: str,
        threshold_used: float,
    ) -> None:
        with self._lock:
            self.total_requests += 1
            self.total_transactions += len(results)
            self.latencies_ms.append(float(latency_ms))
            self.version_counts[model_version] = self.version_counts.get(model_version, 0) + len(results)

            batch_risk = {"THAP": 0, "TRUNG_BINH": 0, "CAO": 0}
            for tx, res in zip(transactions, results):
                risk = str(res.get("risk_level", "THAP"))
                if risk in self.risk_counts:
                    self.risk_counts[risk] += 1
                    batch_risk[risk] += 1

                if res.get("is_fraud"):
                    self.fraud_prediction_count += 1
                if res.get("is_fraud") or risk == "CAO":
                    self.alert_count += 1

                prob = float(res.get("fraud_probability", 0.0))
                bin_idx = min(9, max(0, int(prob // 10.0)))
                self.probability_bins[bin_idx] += 1

                self._buffer_transaction_features(tx)

            event = {
                "timestamp_utc": _utc_now(),
                "correlation_id": correlation_id,
                "model_version": model_version,
                "threshold_used": threshold_used,
                "batch_size": len(results),
                "latency_ms": round(float(latency_ms), 3),
                "risk_counts": batch_risk,
            }
            self.recent_events.appendleft(event)
        self._append_event_log(event)

    def _buffer_transaction_features(self, tx: dict[str, Any]) -> None:
        amount = float(tx.get("amount", 0.0))
        time_val = float(tx.get("time", 0.0))
        derived = {
            "Amount": amount,
            "LogAmount": math.log1p(max(0.0, amount)),
            "TimeHourOfDay": (max(0.0, time_val) % 86400.0) / 3600.0,
            **{f"V{i}": float(tx[f"v{i}"]) for i in range(1, 29) if f"v{i}" in tx},
        }
        for name, val in derived.items():
            buf = self.feature_buffers.get(name)
            if buf is None:
                buf = deque(maxlen=MAX_STORED_SAMPLES)
                self.feature_buffers[name] = buf
            buf.append(val)

    def _append_event_log(self, event: dict[str, Any]) -> None:
        if self.events_log_path is None:
            return
        try:
            with self._log_lock:
                self.events_log_path.parent.mkdir(parents=True, exist_ok=True)
                with open(self.events_log_path, "a", encoding="utf-8") as file:
                    file.write(json.dumps(event, ensure_ascii=False) + "\n")
        except Exception:
            pass

    def get_summary(self, active_model_version: str | None) -> dict[str, Any]:
        with self._lock:
            latencies = sorted(self.latencies_ms)
            if latencies:
                latency_stats = {
                    "avg_ms": round(float(np.mean(latencies)), 3),
                    "p50_ms": round(float(np.percentile(latencies, 50)), 3),
                    "p95_ms": round(float(np.percentile(latencies, 95)), 3),
                    "max_ms": round(float(max(latencies)), 3),
                }
            else:
                latency_stats = {"avg_ms": 0.0, "p50_ms": 0.0, "p95_ms": 0.0, "max_ms": 0.0}

            alert_rate = (
                round(self.alert_count / self.total_transactions * 100.0, 4)
                if self.total_transactions > 0
                else 0.0
            )

            prob_hist = [
                {
                    "bucket": f"{i * 10}-{(i + 1) * 10}%",
                    "count": self.probability_bins[i],
                }
                for i in range(10)
            ]

            drift_report = self._compute_drift_report()

            return {
                "active_model_version": active_model_version,
                "total_requests": self.total_requests,
                "total_transactions_analyzed": self.total_transactions,
                "alert_count": self.alert_count,
                "fraud_prediction_count": self.fraud_prediction_count,
                "alert_rate_percent": alert_rate,
                "risk_level_distribution": dict(self.risk_counts),
                "probability_distribution": prob_hist,
                "version_traffic_counts": dict(self.version_counts),
                "latency": latency_stats,
                "drift": drift_report,
                "recent_inferences": list(self.recent_events)[:20],
                "drift_definitions": {
                    "data_drift": "Thay đổi phân phối đặc trưng đầu vào P(X) so với tập Train (đo bằng PSI).",
                    "concept_drift": "Thay đổi mối quan hệ P(Y|X) theo thời gian; cần nhãn thực tế để xác nhận.",
                    "performance_degradation": "Suy giảm Precision/Recall/F1 thực tế; chỉ tính khi có nhãn ground-truth (class_label hoặc alert_review).",
                },
            }

    def _compute_drift_report(self) -> dict[str, Any]:
        baseline = self.ensure_baseline()
        if baseline is None:
            return {
                "status": "BASELINE_UNAVAILABLE",
                "sample_count": self.total_transactions,
                "min_samples_required": MIN_SAMPLES_FOR_DRIFT,
                "max_psi": 0.0,
                "avg_psi": 0.0,
                "features": [],
            }

        if self.total_transactions < MIN_SAMPLES_FOR_DRIFT:
            return {
                "status": "INSUFFICIENT_DATA",
                "sample_count": self.total_transactions,
                "min_samples_required": MIN_SAMPLES_FOR_DRIFT,
                "max_psi": 0.0,
                "avg_psi": 0.0,
                "features": [],
            }

        feature_drifts = []
        for feature_name, profile in baseline.get("features", {}).items():
            samples = self.feature_buffers.get(feature_name)
            if not samples:
                continue
            arr = np.asarray(samples, dtype=np.float64)
            psi = calculate_psi(
                profile["expected_proportions"],
                profile["interior_edges"],
                arr,
            )
            feature_drifts.append(
                {
                    "feature": feature_name,
                    "psi": psi,
                    "status": classify_psi_status(psi),
                    "train_mean": profile["train_mean"],
                    "current_mean": round(float(arr.mean()), 6),
                    "train_std": profile["train_std"],
                    "current_std": round(float(arr.std()), 6),
                }
            )

        feature_drifts.sort(key=lambda item: item["psi"], reverse=True)
        max_psi = max((f["psi"] for f in feature_drifts), default=0.0)
        avg_psi = round(float(np.mean([f["psi"] for f in feature_drifts])), 6) if feature_drifts else 0.0

        return {
            "status": classify_psi_status(max_psi),
            "sample_count": self.total_transactions,
            "min_samples_required": MIN_SAMPLES_FOR_DRIFT,
            "max_psi": max_psi,
            "avg_psi": avg_psi,
            "drifted_features_count": sum(1 for f in feature_drifts if f["status"] != "NO_DRIFT"),
            "features": feature_drifts,
        }
