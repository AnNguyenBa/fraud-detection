
import pytest

from fastapi.testclient import TestClient

from main import app


API_KEY = "test-api-key"


@pytest.fixture(scope="module")
def client():
    """Khởi động FastAPI và load model cho test."""

    import os

    os.environ["ML_API_KEY"] = API_KEY

    with TestClient(app) as test_client:
        yield test_client


@pytest.fixture
def headers():
    return {
        "X-API-Key": API_KEY,
    }


@pytest.fixture
def valid_transaction():
    transaction = {
        "time": 150000.0,
        "amount": 100.0,
    }

    for i in range(1, 29):
        transaction[f"v{i}"] = 0.1

    return transaction


def test_health_success(client, headers):
    response = client.get(
        "/health",
        headers=headers,
    )

    assert response.status_code == 200

    data = response.json()

    assert data["status"] == "UP"
    assert data["model_version"] == "v1"


def test_health_missing_api_key(client):
    response = client.get("/health")

    assert response.status_code == 401


def test_health_wrong_api_key(client):
    response = client.get(
        "/health",
        headers={"X-API-Key": "wrong-key"},
    )

    assert response.status_code == 401


def test_score_success(client, headers, valid_transaction):
    response = client.post(
        "/score",
        headers=headers,
        json={
            "transactions": [valid_transaction],
        },
    )

    assert response.status_code == 200

    data = response.json()

    assert data["status"] == "SUCCESS"
    assert data["total"] == 1
    assert data["model_version"] == "v1"

    result = data["results"][0]

    assert 0 <= result["anomaly_score"] <= 100
    assert 0 <= result["fraud_probability"] <= 100
    assert isinstance(result["is_fraud"], bool)
    assert isinstance(result["is_anomaly"], bool)
    assert result["risk_level"] in {"THAP", "TRUNG_BINH", "CAO"}
    assert result["prediction"] in {"FRAUD", "NORMAL"}
    assert len(result["top_features"]) == 5


def test_score_missing_feature(client, headers, valid_transaction):
    invalid_transaction = valid_transaction.copy()
    del invalid_transaction["v1"]

    response = client.post(
        "/score",
        headers=headers,
        json={
            "transactions": [invalid_transaction],
        },
    )

    assert response.status_code == 422


def test_score_invalid_type(client, headers, valid_transaction):
    invalid_transaction = valid_transaction.copy()
    invalid_transaction["v1"] = "not-a-number"

    response = client.post(
        "/score",
        headers=headers,
        json={
            "transactions": [invalid_transaction],
        },
    )

    assert response.status_code == 422


def test_score_empty_batch(client, headers):
    response = client.post(
        "/score",
        headers=headers,
        json={
            "transactions": [],
        },
    )

    assert response.status_code == 422


def test_score_batch_over_limit(client, headers, valid_transaction):
    transactions = [
        valid_transaction.copy()
        for _ in range(1001)
    ]

    response = client.post(
        "/score",
        headers=headers,
        json={
            "transactions": transactions,
        },
    )

    assert response.status_code == 422


def test_score_missing_api_key(client, valid_transaction):
    response = client.post(
        "/score",
        json={
            "transactions": [valid_transaction],
        },
    )

    assert response.status_code == 401


def test_score_extra_field_rejected(client, headers, valid_transaction):
    invalid_transaction = valid_transaction.copy()
    invalid_transaction["unexpected"] = 1.0

    response = client.post(
        "/score",
        headers=headers,
        json={"transactions": [invalid_transaction]},
    )

    assert response.status_code == 422


def test_score_boolean_and_negative_rejected(client, headers, valid_transaction):
    bool_txn = valid_transaction.copy()
    bool_txn["v1"] = True
    neg_txn = valid_transaction.copy()
    neg_txn["amount"] = -1.0

    assert (
        client.post("/score", headers=headers, json={"transactions": [bool_txn]}).status_code
        == 422
    )
    assert (
        client.post("/score", headers=headers, json={"transactions": [neg_txn]}).status_code
        == 422
    )


def test_metrics_endpoint_returns_rf_and_if_metrics(client, headers):
    response = client.get("/metrics", headers=headers)

    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "SUCCESS"
    assert data["model_loaded"] is True
    assert data["random_forest"]["roc_auc"] > 0.9
    assert data["random_forest"]["pr_auc"] > 0.8
    assert data["isolation_forest"]["roc_auc"] > 0.9
    assert "true_positive" in data["isolation_forest"]
    assert data["dataset_summary"]["total_transactions"] == 284807


def test_missing_model_returns_503(monkeypatch, headers, valid_transaction):
    monkeypatch.setenv("ML_API_KEY", API_KEY)
    monkeypatch.setenv("ML_MODEL_PATH", "models/non_existent_model.joblib")

    with TestClient(app) as unready_client:
        health = unready_client.get("/health", headers=headers)
        score = unready_client.post(
            "/score",
            headers=headers,
            json={"transactions": [valid_transaction]},
        )

    assert health.status_code == 503
    assert score.status_code == 503


def test_missing_api_key_config_returns_503(monkeypatch, client, headers, valid_transaction):
    monkeypatch.delenv("ML_API_KEY", raising=False)
    response = client.post(
        "/score",
        headers=headers,
        json={"transactions": [valid_transaction]},
    )

    assert response.status_code == 503
