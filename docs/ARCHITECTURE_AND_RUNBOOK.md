# Kiến trúc & Hướng dẫn vận hành — Fraud Detection AI/ML Platform

## 1. Kiến trúc tổng thể

```text
Angular 20 Frontend (port 4200)
  ├── /overview     (Dashboard KPI, Tổng giá trị rủi ro, Time-series, Distribution)
  ├── /transactions (Danh sách, Lọc/Tìm kiếm, Chi tiết V1..V28, Lịch sử chấm điểm, SHAP)
  ├── /alerts       (Cảnh báo rủi ro CAO/FRAUD, Trạng thái xử lý, Review history)
  ├── /scoring      (Gửi giao dịch dự đoán qua Spring Boot)
  ├── /results      (Kết quả, Xác suất, Điểm bất thường, Global Importance & Local SHAP)
  ├── /models       (Model Registry v1/v2, Promote/Rollback, Benchmark 5 mô hình, A/B Testing)
  └── /monitoring   (Latency p50/p95, Probability Distribution, PSI Data Drift, Ground-truth Eval)
        │
        ▼ (Session Cookie + CSRF + Proxy /api)
Spring Boot 4.2.0 Backend (Java 21, port 8080)
  ├── Spring Security (Session + BCrypt + Role QUAN_LY / NHAN_VIEN)
  ├── ScoringService + ExperimentService (Validation, A/B Routing, Java Rules, Alerting)
  ├── TransactionService / AlertService / ReviewService / DashboardService / MonitoringService
  ├── Flyway (V1..V4) + JPA/Hibernate ──▶ Oracle Database XE 21c (XEPDB1 / FRAUD_DEV)
  └── MlScoringClient (X-API-Key, X-Correlation-ID, X-Model-Version, Timeout)
        │
        ▼ (HTTP/JSON nội bộ)
FastAPI ML Service (Python 3.10, port 8000)
  ├── /live, /ready, /health, /metrics
  ├── /score (Random Forest + Isolation Forest + SHAP TreeExplainer)
  ├── /registry, /registry/promote, /registry/rollback (MLflow Tracking & Registry)
  └── /monitoring/summary (Telemetry + Population Stability Index - PSI)
```

## 2. Pipeline Dữ liệu & Huấn luyện tái lập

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

## 3. Hướng dẫn chạy toàn hệ thống (Local Demo)

### Bước 1: Kiểm tra biến môi trường
- `ML_API_KEY`: khóa chia sẻ giữa Spring Boot và FastAPI (đã cấu hình ở User env).
- `ORACLE_URL`: `jdbc:oracle:thin:@localhost:1521/XEPDB1`
- `ORACLE_USERNAME`: `FRAUD_DEV`
- `ORACLE_PASSWORD`: mật khẩu của user `FRAUD_DEV` (đã cấu hình trong IntelliJ IDEA nếu chạy từ IDE).

### Bước 2: Khởi động ML Service (FastAPI)
```powershell
cd C:\Users\PC\fraud-detection\ml-service
C:\Users\PC\AppData\Local\Programs\Python\Python310\python.exe -m uvicorn main:app --host 127.0.0.1 --port 8000
```

### Bước 3: Khởi động Backend (Spring Boot)
- Chạy `BackendApplication` từ IntelliJ IDEA (đã có `ORACLE_USERNAME` / `ORACLE_PASSWORD`), hoặc trong PowerShell sau khi set các biến Oracle:
```powershell
cd C:\Users\PC\fraud-detection\backend
.\mvnw.cmd spring-boot:run
```
Flyway sẽ tự động kiểm tra/áp dụng tới `V4__monitoring_and_experiments.sql` trên `XEPDB1`.

### Bước 4: Khởi động Frontend (Angular 20)
```powershell
cd C:\Users\PC\fraud-detection\frontend
npm start
```
Truy cập ứng dụng tại `http://localhost:4200`.

## 4. Lệnh chạy lại Data / ML Pipeline & Kiểm thử
```powershell
cd C:\Users\PC\fraud-detection\ml-service
C:\Users\PC\AppData\Local\Programs\Python\Python310\python.exe data_pipeline.py
C:\Users\PC\AppData\Local\Programs\Python\Python310\python.exe train_pipeline.py
C:\Users\PC\AppData\Local\Programs\Python\Python310\python.exe registry.py
C:\Users\PC\AppData\Local\Programs\Python\Python310\python.exe -m pytest -v
```
