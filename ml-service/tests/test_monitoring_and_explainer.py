from pathlib import Path

import numpy as np

from monitoring import InferenceMonitor, calculate_psi, classify_psi_status
from scoring import load_model, score_transaction


def test_calculate_psi_distinguishes_no_drift_and_significant_drift():
    rng = np.random.default_rng(123)
    train_vals = rng.normal(0.0, 1.0, size=2000)
    quantiles = np.quantile(train_vals, np.linspace(0.0, 1.0, 11))
    interior = quantiles[1:-1].tolist()
    counts, _ = np.histogram(train_vals, bins=quantiles)
    expected = (counts / counts.sum()).tolist()

    # Phân phối tương tự -> NO_DRIFT.
    in_dist = rng.normal(0.0, 1.0, size=500)
    psi_ok = calculate_psi(expected, interior, in_dist)
    assert psi_ok < 0.1
    assert classify_psi_status(psi_ok) == "NO_DRIFT"

    # Phân phối dịch chuyển mạnh -> SIGNIFICANT_DRIFT.
    shifted = rng.normal(3.0, 1.5, size=500)
    psi_drift = calculate_psi(expected, interior, shifted)
    assert psi_drift >= 0.25
    assert classify_psi_status(psi_drift) == "SIGNIFICANT_DRIFT"


def test_shap_local_explanations_differ_across_transactions():
    pkg = load_model("models/fraud_detection_v1.joblib")
    tx_normal = {"time": 1000.0, "amount": 20.0, **{f"v{i}": 0.0 for i in range(1, 29)}}
    tx_risky = {"time": 1000.0, "amount": 2500.0, **{f"v{i}": 0.0 for i in range(1, 29)}}
    tx_risky["v14"] = -12.0
    tx_risky["v10"] = -8.0
    tx_risky["v12"] = -9.0

    res_normal = score_transaction(tx_normal, pkg)
    res_risky = score_transaction(tx_risky, pkg)

    assert res_normal["explanation_method"] == "tree_shap"
    assert len(res_normal["local_explanations"]) == 5
    assert len(res_risky["local_explanations"]) == 5
    assert res_risky["fraud_probability"] > res_normal["fraud_probability"]
    # Local explanation của giao dịch rủi ro phải phản ánh giá trị input thực tế khác biệt.
    assert res_risky["local_explanations"] != res_normal["local_explanations"]


def test_inference_monitor_tracks_telemetry_and_drift(tmp_path: Path):
    monitor = InferenceMonitor(events_log_path=tmp_path / "events.jsonl")
    monitor.ensure_baseline()

    tx = {"time": 1000.0, "amount": 50.0, **{f"v{i}": 0.1 for i in range(1, 29)}}
    res = {
        "anomaly_score": 15.0,
        "fraud_probability": 2.0,
        "is_fraud": False,
        "risk_level": "THAP",
    }

    # Dưới ngưỡng mẫu tối thiểu (30) -> INSUFFICIENT_DATA.
    monitor.record_inference([tx], [res], latency_ms=12.5, correlation_id="cid-1", model_version="v1", threshold_used=0.5)
    summary_small = monitor.get_summary("v1")
    assert summary_small["total_transactions_analyzed"] == 1
    assert summary_small["drift"]["status"] == "INSUFFICIENT_DATA"

    # Đủ 35 mẫu -> tính PSI.
    for idx in range(34):
        monitor.record_inference(
            [tx], [res], latency_ms=10.0 + idx * 0.1, correlation_id=f"cid-{idx+2}", model_version="v1", threshold_used=0.5
        )
    summary_full = monitor.get_summary("v1")
    assert summary_full["total_transactions_analyzed"] == 35
    assert summary_full["latency"]["p95_ms"] > 0
    assert summary_full["drift"]["status"] in {"NO_DRIFT", "MODERATE_DRIFT", "SIGNIFICANT_DRIFT"}
    assert len(summary_full["drift"]["features"]) > 0
