# Kiến trúc & Hướng dẫn vận hành — Fraud Detection AI/ML Platform

## 1. Kiến trúc tổng thể

```text
Angular 20 Frontend (port 4200)
  ├── /overview     (Dashboard KPI, Tổng giá trị rủi ro, Time-series, Distribution, Live Stream)
  ├── /transactions (Danh sách phân trang/lọc, Chi tiết V1..V28, Lịch sử chấm điểm, SHAP)
  ├── /alerts       (Cảnh báo rủi ro CAO/FRAUD, Quy trình duyệt 2 cấp Maker–Checker, Review history)
  ├── /scoring      (Chấm điểm đơn lẻ / Upload CSV tối đa 1.000 dòng / Live Stream)
  ├── /results      (Xác suất, Điểm bất thường, Final Score, Global Importance & Local SHAP, Xuất CSV)
  ├── /models       (Model Registry v1/v2, Promote/Rollback, Benchmark 5 mô hình, A/B Testing)
  └── /monitoring   (Latency p50/p95, Probability Distribution, PSI Data Drift, Ground-Truth Eval)
        │
        ▼ (Session Cookie + CSRF + Proxy /api)
Spring Boot 4.2.0 Backend (Java 21, port 8080)
  ├── Spring Security (Session + BCrypt + CSRF + RBAC MAKER / CHECKER)
  ├── ScoringService + Rule Engine (60/25/15%) + ExperimentService (A/B Routing)
  ├── TransactionService / AlertService / ReviewService (Ground-Truth Loop) / DashboardService / MonitoringService
  ├── Flyway (V1–V6) + JPA/Hibernate (OSIV=false, GZIP compression) ──▶ Oracle Database XE 21c (XEPDB1 / FRAUD_DEV)
  └── MlScoringClient (X-API-Key, X-Correlation-ID, X-Model-Version, Timeout)
        │
        ▼ (HTTP/JSON nội bộ 127.0.0.1)
FastAPI ML Service (Python 3.10+, port 8000 — stateless, không kết nối Oracle)
  ├── /live, /ready, /health, /metrics (cache theo mtime)
  ├── /score (Random Forest + Isolation Forest + SHAP TreeExplainer, vector hóa NumPy)
  ├── /registry, /registry/promote, /registry/rollback (MLflow Tracking & Registry, thread-safe cache)
  └── /monitoring/summary (Telemetry + Population Stability Index - PSI)
```

## 2. Cơ sở dữ liệu Oracle XE 21c (Flyway V1–V6)

- `V1__init_schema.sql`: 10 bảng cốt lõi (`app_user`, `model_version`, `upload_file`, `upload_chunk`, `upload_error`, `txn`, `txn_score`, `score_rule_hit`, `alert`, `alert_review`).
- `V2__oracle_import_foundation.sql`: Nền tảng import giao dịch nguồn từ Oracle / CSV.
- `V3__txn_score_ml_flags.sql`: Bổ sung `is_fraud`, `is_anomaly`, `prediction` cho `txn_score`.
- `V4__monitoring_and_experiments.sql`: Bổ sung `threshold_used`, `latency_ms`, `correlation_id`, `explanation_method`, `local_explanations` và bảng `ab_experiment`.
- `V5__maker_checker_roles.sql`: Chuẩn hóa phân quyền người dùng sang mô hình 2 cấp `MAKER` / `CHECKER`.
- `V6__performance_indexes.sql`: Tạo 5 chỉ mục hiệu năng cho `score_rule_hit`, `txn`, `txn_score`, `alert`, `alert_review`.

## 3. Pipeline Dữ liệu & Huấn luyện tái lập

1. **Data Pipeline** (`ml-service/data_pipeline.py`):
   - Đọc `data/creditcard.csv` (read-only), kiểm tra schema/missing/NaN/Inf/giá trị âm/duplicates/label conflicts.
   - Tạo 2 đặc trưng không rò rỉ theo từng dòng: `LogAmount = log1p(Amount)` và `TimeHourOfDay = (Time % 86400) / 3600.0`.
   - Chia theo thứ tự thời gian nghiêm ngặt 60% / 20% / 20% (`max(Time_train) < min(Time_val)` và `max(Time_val) < min(Time_test)`), không tách các dòng cùng timestamp.
   - `StandardScaler` chỉ fit trên `X_train`.
   - Xuất: `data/processed/v2/`, `ml-service/outputs/pipeline/prepared_v2.joblib`, `validation_report.json`, `pipeline_manifest.json`.
2. **ML Training & Evaluation Pipeline** (`ml-service/train_pipeline.py`):
   - Huấn luyện và so sánh 5 thuật toán trên cùng tập dữ liệu: `DummyClassifier`, `LogisticRegression`, `RandomForestClassifier`, `HistGradientBoostingClassifier`, `IsolationForest`.
   - Tối ưu ngưỡng phân loại và lựa chọn mô hình chỉ trên tập Validation; đánh giá cuối cùng 1 lần trên tập Test.
   - Xuất: `ml-service/outputs/experiments/model_comparison.json`, `model_comparison.csv`, `fraud_detection_v2_candidate.joblib`.
3. **MLflow Tracking & Registry** (`ml-service/registry.py`):
   - Lưu runs, params, metrics và artifacts vào `ml-service/mlflow.db` + `ml-service/mlartifacts/`.
   - Quản lý trạng thái active/candidate/archived tại `ml-service/models/registry_state.json`, giữ nguyên `fraud_detection_v1.joblib`.

## 4. Hướng dẫn chạy toàn hệ thống (Local Demo)

### Cách nhanh 1-click (khuyên dùng)
```powershell
cd C:\Users\PC\fraud-detection
.\scripts\start-local.ps1
```
Để dừng toàn bộ 3 dịch vụ:
```powershell
.\scripts\stop-local.ps1
```

### Khởi chạy thủ công từng bước
1. **Kiểm tra biến môi trường:**
   - `ML_API_KEY`: khóa chia sẻ giữa Spring Boot và FastAPI.
   - `ORACLE_URL`: `jdbc:oracle:thin:@localhost:1521/XEPDB1`
   - `ORACLE_USERNAME`: `FRAUD_DEV`
   - `ORACLE_PASSWORD`: mật khẩu của user `FRAUD_DEV`.
2. **Khởi động ML Service (FastAPI — port 8000):**
   ```powershell
   cd C:\Users\PC\fraud-detection\ml-service
   python -m uvicorn main:app --host 127.0.0.1 --port 8000
   ```
3. **Khởi động Backend (Spring Boot — port 8080):**
   ```powershell
   cd C:\Users\PC\fraud-detection\backend
   .\mvnw.cmd spring-boot:run
   ```
   Flyway tự động kiểm tra/áp dụng đủ 6 bản migration `V1`–`V6` trên `XEPDB1`.
4. **Khởi động Frontend (Angular 20 — port 4200):**
   ```powershell
   cd C:\Users\PC\fraud-detection\frontend
   npm start
   ```
   Truy cập ứng dụng tại `http://localhost:4200`.

## 5. Lệnh chạy lại Data / ML Pipeline & Kiểm thử
```powershell
# ML Service pipeline & Pytest
cd C:\Users\PC\fraud-detection\ml-service
python data_pipeline.py
python train_pipeline.py
python registry.py
python -m pytest -v

# Backend unit tests
cd C:\Users\PC\fraud-detection\backend
.\mvnw.cmd test "-Dtest=!BackendApplicationTests"

# Frontend tests & build
cd C:\Users\PC\fraud-detection\frontend
npm test -- --watch=false
npm run build
```
