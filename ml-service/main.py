"""
FastAPI service cho hệ thống Fraud Detection.

Chức năng:
- GET /live: liveness check.
- GET /ready: readiness check (bảo vệ bằng X-API-Key).
- GET /health: kiểm tra trạng thái & model version (X-API-Key).
- GET /metrics: chỉ số đánh giá mô hình & so sánh đa mô hình (X-API-Key).
- POST /score: chấm điểm giao dịch kèm SHAP local explanation, latency & correlation ID.
- GET /registry, POST /registry/promote, POST /registry/rollback: quản lý phiên bản model.
- GET /monitoring/summary: theo dõi telemetry, phân phối điểm và Data Drift (PSI).
"""

from __future__ import annotations

import logging
import math
import os
import secrets
import threading
import time
import uuid
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request
from pydantic import BaseModel, ConfigDict, Field, field_validator

from monitoring import InferenceMonitor
from registry import ModelRegistryManager
from scoring import load_model, load_model_metrics, score_transactions


logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s - %(message)s",
)
logger = logging.getLogger("fraud-detection")


# =========================================================
# 1. SCHEMA REQUEST / RESPONSE
# =========================================================

class Transaction(BaseModel):
    model_config = ConfigDict(extra="forbid")

    time: float = Field(ge=0)
    amount: float = Field(ge=0)

    v1: float
    v2: float
    v3: float
    v4: float
    v5: float
    v6: float
    v7: float
    v8: float
    v9: float
    v10: float
    v11: float
    v12: float
    v13: float
    v14: float
    v15: float
    v16: float
    v17: float
    v18: float
    v19: float
    v20: float
    v21: float
    v22: float
    v23: float
    v24: float
    v25: float
    v26: float
    v27: float
    v28: float

    @field_validator("*", mode="before")
    @classmethod
    def validate_numeric_type(cls, value):
        if isinstance(value, bool) or not isinstance(value, (int, float)):
            raise ValueError("Giá trị phải là số.")
        return value

    @field_validator("*")
    @classmethod
    def validate_finite(cls, value):
        if not math.isfinite(value):
            raise ValueError("Giá trị phải là số hữu hạn.")
        return value


class ScoreRequest(BaseModel):
    transactions: list[Transaction] = Field(min_length=1, max_length=1000)


class FeatureImportance(BaseModel):
    feature: str
    importance: float


class LocalFeatureExplanation(BaseModel):
    feature: str
    value: float
    shap_value: float
    impact: str


class ScoreResult(BaseModel):
    anomaly_score: float
    fraud_probability: float
    is_fraud: bool
    is_anomaly: bool
    risk_level: str
    prediction: str
    threshold_used: float
    top_features: list[FeatureImportance]
    local_explanations: list[LocalFeatureExplanation] = Field(default_factory=list)
    explanation_method: str = "unavailable"
    model_version: str


class ScoreResponse(BaseModel):
    status: str
    total: int
    model_version: str
    threshold_used: float
    correlation_id: str
    latency_ms: float
    results: list[ScoreResult]


class RegistryActionRequest(BaseModel):
    version: str | None = None
    reason: str = ""


# =========================================================
# 2. LIFESPAN & MODEL CACHE
# =========================================================

@asynccontextmanager
async def lifespan(app: FastAPI):
    logger.info("Đang khởi động Fraud Detection ML Service...")
    app.state.registry = ModelRegistryManager()
    app.state.monitor = InferenceMonitor()
    app.state.model_lock = threading.Lock()
    app.state.model_cache = {}
    app.state.model_package = None
    app.state.model_error = None

    try:
        app.state.monitor.ensure_baseline()
    except Exception as exc:
        logger.warning("Không thể tạo baseline monitoring: %s", exc)

    try:
        package = load_model()
        app.state.model_package = package
        app.state.model_cache[package["model_version"]] = package
        logger.info(
            "Load model thành công: version=%s, features=%d, threshold=%.4f",
            package["model_version"],
            len(package["feature_columns"]),
            package["supervised_threshold"],
        )
    except Exception as error:
        app.state.model_error = str(error)
        logger.error("Không thể load model khi khởi động: %s", error)

    yield
    logger.info("Fraud Detection service stopped.")


app = FastAPI(
    title="Fraud Detection ML Service",
    description="API chấm điểm gian lận, giải thích SHAP, quản lý phiên bản MLflow và giám sát Data Drift.",
    version="2.0.0",
    lifespan=lifespan,
)


@app.middleware("http")
async def correlation_and_timing_middleware(request: Request, call_next):
    correlation_id = request.headers.get("X-Correlation-ID") or str(uuid.uuid4())
    request.state.correlation_id = correlation_id
    started = time.perf_counter()
    response = await call_next(request)
    elapsed_ms = round((time.perf_counter() - started) * 1000.0, 3)
    response.headers["X-Correlation-ID"] = correlation_id
    response.headers["X-Process-Time-Ms"] = str(elapsed_ms)
    return response


# =========================================================
# 3. API KEY AUTHENTICATION
# =========================================================

def verify_api_key(
    api_key: str | None = Header(default=None, alias="X-API-Key"),
):
    expected_api_key = os.getenv("ML_API_KEY")
    if not expected_api_key:
        raise HTTPException(
            status_code=503,
            detail="ML Service chưa được cấu hình API Key.",
        )

    if not api_key or not secrets.compare_digest(api_key, expected_api_key):
        raise HTTPException(
            status_code=401,
            detail="API Key không hợp lệ hoặc bị thiếu.",
        )


def _require_loaded_model(request: Request, requested_version: str | None = None) -> dict:
    default_package = getattr(request.app.state, "model_package", None)
    if default_package is None:
        model_error = getattr(
            request.app.state,
            "model_error",
            "Model chưa được load hoặc chưa tồn tại.",
        )
        raise HTTPException(status_code=503, detail=f"Model chưa sẵn sàng: {model_error}")

    if not requested_version or requested_version == default_package["model_version"]:
        return default_package

    cache = getattr(request.app.state, "model_cache", {})
    if requested_version in cache:
        return cache[requested_version]

    model_lock = getattr(request.app.state, "model_lock", None)
    if model_lock is None:
        model_lock = threading.Lock()
        request.app.state.model_lock = model_lock

    with model_lock:
        if requested_version in cache:
            return cache[requested_version]

        registry: ModelRegistryManager = request.app.state.registry
        state = registry.get_state()
        versions = state.get("versions", {})
        if requested_version not in versions:
            raise HTTPException(
                status_code=404,
                detail=f"Không tìm thấy model version '{requested_version}'.",
            )

        artifact_path = _validate_artifact_path(versions[requested_version]["artifact_path"])
        try:
            loaded = load_model(artifact_path, version_override=requested_version)
            cache[requested_version] = loaded
            return loaded
        except Exception as exc:
            logger.exception("Không thể nạp model version '%s'", requested_version)
            raise HTTPException(
                status_code=503,
                detail=f"Không thể nạp model version '{requested_version}'.",
            ) from exc


def _validate_artifact_path(raw_path: str) -> Path:
    resolved = Path(raw_path).resolve()
    base_dir = Path(__file__).resolve().parent
    allowed_roots = (
        (base_dir / "models").resolve(),
        (base_dir / "outputs" / "experiments").resolve(),
    )
    if not any(resolved == root or root in resolved.parents for root in allowed_roots):
        raise HTTPException(
            status_code=400,
            detail="Đường dẫn artifact của mô hình không nằm trong thư mục hợp lệ.",
        )
    return resolved


# =========================================================
# 4. HEALTH, READINESS & METRICS
# =========================================================

@app.get("/live")
def liveness_check():
    return {"status": "ALIVE"}


@app.get("/ready", dependencies=[Depends(verify_api_key)])
def readiness_check(request: Request):
    package = _require_loaded_model(request)
    return {
        "status": "READY",
        "model_version": package["model_version"],
        "threshold_used": package["supervised_threshold"],
    }


@app.get("/health", dependencies=[Depends(verify_api_key)])
def health_check(request: Request):
    package = _require_loaded_model(request)
    return {
        "status": "UP",
        "model_version": package["model_version"],
        "model_loaded": True,
        "threshold_used": package["supervised_threshold"],
    }


@app.get("/metrics", dependencies=[Depends(verify_api_key)])
def model_metrics(request: Request):
    package = getattr(request.app.state, "model_package", None)
    metrics = load_model_metrics()
    return {
        "status": "SUCCESS",
        "model_loaded": package is not None,
        "model_version": package["model_version"] if package else None,
        "threshold_used": package.get("supervised_threshold") if package else None,
        "random_forest_threshold": package.get("random_forest_threshold") if package else None,
        "isolation_threshold": package.get("isolation_threshold") if package else None,
        **metrics,
    }


# =========================================================
# 5. SCORING API
# =========================================================

@app.post(
    "/score",
    response_model=ScoreResponse,
    dependencies=[Depends(verify_api_key)],
)
def score(
    request: Request,
    body: ScoreRequest,
    model_version: str | None = Query(default=None),
    x_model_version: str | None = Header(default=None, alias="X-Model-Version"),
):
    requested_version = model_version or x_model_version
    package = _require_loaded_model(request, requested_version=requested_version)
    correlation_id = getattr(request.state, "correlation_id", str(uuid.uuid4()))

    started = time.perf_counter()
    try:
        transactions = [transaction.model_dump() for transaction in body.transactions]
        results = score_transactions(transactions, package)
        latency_ms = round((time.perf_counter() - started) * 1000.0, 3)

        monitor: InferenceMonitor = request.app.state.monitor
        monitor.record_inference(
            transactions=transactions,
            results=results,
            latency_ms=latency_ms,
            correlation_id=correlation_id,
            model_version=package["model_version"],
            threshold_used=float(package["supervised_threshold"]),
        )

        logger.info(
            "Scored batch correlation_id=%s model=%s total=%d latency_ms=%.2f",
            correlation_id,
            package["model_version"],
            len(results),
            latency_ms,
        )

        return {
            "status": "SUCCESS",
            "total": len(results),
            "model_version": package["model_version"],
            "threshold_used": float(package["supervised_threshold"]),
            "correlation_id": correlation_id,
            "latency_ms": latency_ms,
            "results": results,
        }
    except ValueError as error:
        raise HTTPException(status_code=422, detail=str(error)) from error
    except HTTPException:
        raise
    except Exception:
        logger.exception("Lỗi khi chấm điểm giao dịch correlation_id=%s", correlation_id)
        raise HTTPException(status_code=500, detail="ML Service gặp lỗi khi chấm điểm.")


# =========================================================
# 6. MODEL REGISTRY & MONITORING ENDPOINTS
# =========================================================

@app.get("/registry", dependencies=[Depends(verify_api_key)])
def get_registry(request: Request):
    registry: ModelRegistryManager = request.app.state.registry
    state = registry.get_state()
    return {
        **state,
        "mlflow_runs": registry.list_mlflow_runs(max_results=20),
    }


@app.post("/registry/promote", dependencies=[Depends(verify_api_key)])
def promote_model(request: Request, body: RegistryActionRequest):
    if not body.version or not body.version.strip():
        raise HTTPException(status_code=422, detail="Thiếu tên version cần kích hoạt.")

    registry: ModelRegistryManager = request.app.state.registry
    target = body.version.strip()
    model_lock = getattr(request.app.state, "model_lock", None) or threading.Lock()
    try:
        with model_lock:
            state = registry.promote_version(target, reason=body.reason)
            artifact_path = _validate_artifact_path(state["versions"][target]["artifact_path"])
            loaded = request.app.state.model_cache.get(target)
            if loaded is None:
                loaded = load_model(artifact_path, version_override=target)
                request.app.state.model_cache[target] = loaded
            request.app.state.model_package = loaded
            request.app.state.model_error = None
            return state
    except FileNotFoundError as exc:
        logger.warning("Promote model failed - artifact missing for %s: %s", target, exc)
        raise HTTPException(status_code=404, detail=f"Không tìm thấy tệp mô hình cho phiên bản '{target}'.") from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@app.post("/registry/rollback", dependencies=[Depends(verify_api_key)])
def rollback_model(request: Request, body: RegistryActionRequest | None = None):
    registry: ModelRegistryManager = request.app.state.registry
    target = body.version.strip() if (body and body.version) else None
    reason = body.reason if body else ""
    model_lock = getattr(request.app.state, "model_lock", None) or threading.Lock()
    active = target or "previous"
    try:
        with model_lock:
            state = registry.rollback_version(target_version=target, reason=reason)
            active = state["active_version"]
            artifact_path = _validate_artifact_path(state["versions"][active]["artifact_path"])
            loaded = request.app.state.model_cache.get(active)
            if loaded is None:
                loaded = load_model(artifact_path, version_override=active)
                request.app.state.model_cache[active] = loaded
            request.app.state.model_package = loaded
            request.app.state.model_error = None
            return state
    except FileNotFoundError as exc:
        logger.warning("Rollback model failed - artifact missing for %s: %s", active, exc)
        raise HTTPException(status_code=404, detail="Không tìm thấy tệp mô hình để khôi phục.") from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@app.get("/monitoring/summary", dependencies=[Depends(verify_api_key)])
def monitoring_summary(request: Request):
    monitor: InferenceMonitor = request.app.state.monitor
    package = getattr(request.app.state, "model_package", None)
    active_version = package["model_version"] if package else None
    return monitor.get_summary(active_version)
