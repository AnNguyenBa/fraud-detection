# Hệ thống Phát hiện Gian lận Giao dịch Thẻ tín dụng ứng dụng Học máy
*(Fraud Detection AI/ML Platform — Hybrid ML · Rule Engine · SHAP · MLOps · Maker–Checker)*

[![CI](https://github.com/AnNguyenBa/fraud-detection/actions/workflows/ci.yml/badge.svg)](https://github.com/AnNguyenBa/fraud-detection/actions/workflows/ci.yml)

Nền tảng phát hiện và giám sát gian lận giao dịch thẻ tín dụng hoàn chỉnh từ đầu đến cuối (**End-to-End**), kết hợp **Học máy có giám sát (Random Forest)**, **phát hiện bất thường không giám sát (Isolation Forest)** và **Rule Engine nghiệp vụ (Java)** trên kiến trúc 3 tầng tách biệt (**Angular 20** – **Spring Boot 4.2 / Oracle XE 21c** – **FastAPI Python**), tích hợp đầy đủ giải thích cục bộ **SHAP**, kiểm duyệt 2 cấp **Maker–Checker** và vòng đời **MLOps (MLflow Registry, A/B Testing, PSI Data Drift)**.

---

## 1. Tính năng nổi bật

- **Data & ML Pipeline v2 chống rò rỉ dữ liệu (`ml-service/data_pipeline.py`, `train_pipeline.py`):**
  - Kiểm định tự động bộ dữ liệu Kaggle *Credit Card Fraud Detection* (**284.807 giao dịch**, **492 gian lận ~ 0,1727%**).
  - Trích xuất 2 đặc trưng không rò rỉ theo từng dòng (`LogAmount`, `TimeHourOfDay`) nâng tổng số lên **31 đặc trưng**.
  - Phân chia nghiêm ngặt theo trục thời gian **60% Train / 20% Validation / 20% Test** (`max(Time_train) < min(Time_val) < min(Time_test)`), `StandardScaler` chỉ `fit` trên tập Train, lưu vết tái lập qua `pipeline_manifest.json` (SHA-256).
- **Chấm điểm lai (Hybrid Scoring) & Rule Engine (`ScoringService.java`):**
  - Hợp nhất điểm rủi ro thang 0–100: `Final Score = 0,60 × Fraud Prob (RF) + 0,25 × Anomaly Score (IF) + 0,15 × Rule Score (Java)`.
  - 4 luật nghiệp vụ (`HIGH_AMOUNT`, `ELEVATED_AMOUNT`, `ML_FRAUD_PREDICTION`, `ML_ANOMALY_ALERT`) lưu chuẩn 1NF tại bảng `score_rule_hit`.
  - Hỗ trợ chấm đơn lẻ thời gian thực, chấm lô CSV (tối đa **1.000 giao dịch/request**) và luồng mô phỏng **Live Stream**.
- **Giải thích mô hình (Explainable AI — `explainer.py`):**
  - Tách biệt **Global Feature Importance** và **Local SHAP TreeExplainer** (Top-5 đặc trưng tác động `INCREASE_RISK` / `DECREASE_RISK` cho từng giao dịch).
  - Tự động cache `TreeExplainer` trong RAM và áp ngưỡng `MAX_EXPLAIN_BATCH = 50` để bảo vệ độ trễ khi chấm lô lớn.
- **Kiểm soát nội bộ 2 cấp Maker–Checker & Vòng phản hồi Ground-Truth (`ReviewService.java`):**
  - **MAKER** tiếp nhận cảnh báo `MOI`, xem SHAP/luật và đẩy duyệt sang `DANG_XEM` (bị cưỡng chế chặn chốt đóng ở Backend).
  - **CHECKER** thẩm định hồ sơ `DANG_XEM`, ra phán quyết `GIAN_LAN` / `BINH_THUONG` / `CAN_XEM_THEM`, chốt `DA_DONG` và quản trị mô hình (`/api/admin/**`).
  - **Ground-Truth Feedback Loop:** Kết luận của CHECKER tự động đồng bộ nhãn thật `class_label` (`1`/`0`) về bảng `txn` trong Oracle để trang Monitoring tính Precision/Recall/F1 thực tế trong vận hành.
- **Quản trị MLOps đầy đủ (`registry.py`, `ExperimentService.java`, `monitoring.py`):**
  - **MLflow Tracking & Registry:** Quản lý phiên bản `v1`/`v2`, thao tác **Promote / Rollback nóng** không cần khởi động lại server.
  - **A/B Testing:** Chia lưu lượng `0%–100%` giữa `v1` và `v2` bằng băm nhất quán (`Math.floorMod(routingKey.hashCode(), 100)`), kiểm soát ngưỡng mẫu tối thiểu (`>= 30`).
  - **Telemetry & PSI Data Drift:** Theo dõi độ trễ `avg / p50 / p95 / max`, phân phối xác suất 10 khoảng và phát hiện dịch chuyển phân bố $P(X)$ bằng **Population Stability Index (PSI)**.
- **Bảo mật đa lớp:** Xác thực Session Cookie (`JSESSIONID` HttpOnly) + CSRF (`X-CSRF-TOKEN`) + `BCrypt`, HTTP Security Headers, xác thực nội bộ Backend ↔ ML Service qua `X-API-Key` và truy vết `X-Correlation-ID`.

---

## 2. Kiến trúc tổng thể 3 tầng

```text
Angular 20 Frontend (port 4200 — 7 phân hệ)
  ├── /overview     (Dashboard KPI, Tổng giá trị rủi ro, Time-series, Distribution, Live Stream)
  ├── /transactions (Danh sách phân trang/lọc, Chi tiết V1..V28, Lịch sử chấm điểm, SHAP)
  ├── /scoring      (Chấm điểm đơn lẻ / Upload CSV tối đa 1.000 dòng / Live Stream)
  ├── /results      (Xác suất, Anomaly, Final Score, Global Importance & Local SHAP, Xuất CSV)
  ├── /alerts       (Hàng đợi cảnh báo rủi ro CAO, Quy trình duyệt 2 cấp Maker–Checker)
  ├── /models       (MLflow Registry v1/v2, Promote/Rollback, Benchmark 5 mô hình, A/B Testing)
  └── /monitoring   (Latency p50/p95, Probability Distribution, PSI Data Drift, Ground-Truth Eval)
        │
        ▼ (Session Cookie + CSRF + Proxy /api)
Spring Boot 4.2.0 Backend (Java 21, port 8080)
  ├── Spring Security (Session + BCrypt + CSRF + RBAC MAKER / CHECKER)
  ├── ScoringService + Rule Engine + ExperimentService (A/B Routing)
  ├── TransactionService / AlertService / ReviewService / DashboardService / MonitoringService
  ├── Flyway (V1–V6) + JPA/Hibernate ──▶ Oracle Database XE 21c (11 bảng + 5 Indexes)
  └── MlScoringClient (X-API-Key, X-Correlation-ID, X-Model-Version, Timeout)
        │
        ▼ (HTTP/JSON nội bộ 127.0.0.1)
FastAPI ML Service (Python 3.10+, port 8000 — stateless, không kết nối Oracle)
  ├── /live, /ready, /health, /metrics
  ├── /score (Random Forest + Isolation Forest + SHAP TreeExplainer)
  ├── /registry, /registry/promote, /registry/rollback (MLflow Tracking & Registry)
  └── /monitoring/summary (Telemetry + Population Stability Index - PSI)
```

---

## 3. Kết quả Benchmark 5 mô hình trên tập Test độc lập

- **Dữ liệu Test độc lập:** `56.962` giao dịch (`75` gian lận, `56.887` bình thường; `Time`: `145.248s → 172.792s`).
- **Tiêu chí lựa chọn trên Validation:** `0,5 × PR-AUC + 0,5 × F1-score` (không dùng Accuracy vì ngay cả `DummyClassifier` cũng đạt Accuracy `99,87%` với `Recall = 0%`).

| Mô hình | Ngưỡng (Val) | Test PR-AUC | Test ROC-AUC | Precision | Recall | F1-Score | TP / FP / FN |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| `DummyClassifier` *(Acc: 99,87%)* | 0,5000 | 0,13% | 50,00% | 0,00% | 0,00% | 0,00% | 0 / 0 / 75 |
| `IsolationForest` *(Không giám sát)* | 0,9906 | 4,53% | 95,40% | 7,25% | 46,67% | 12,54% | 35 / 448 / 40 |
| `LogisticRegression` | 0,9999 | 75,28% | 98,37% | 72,37% | 73,33% | 72,85% | 55 / 21 / 20 |
| `HistGradientBoosting` | 0,9749 | 72,28% | 97,32% | 96,15% | 66,67% | 78,74% | 50 / 2 / 25 |
| **`RandomForest` (v2 — Chọn)** | **0,3461** | **82,05%** | **96,67%** | **86,36%** | **76,00%** | **80,85%** | **57 / 9 / 18** |

---

## 4. Cấu trúc thư mục

```text
fraud-detection/
├── backend/              # Spring Boot 4.2.0 (Java 21), Flyway V1–V6, JUnit/Mockito tests
├── frontend/             # Angular 20 (TypeScript 5.9, Chart.js 4.6), Jasmine/Karma tests
├── ml-service/           # FastAPI (Python), Data/ML Pipelines v1 & v2, SHAP, MLflow, PSI, Pytest
├── docs/                 # Tài liệu kiến trúc & hướng dẫn vận hành (ARCHITECTURE_AND_RUNBOOK.md)
├── scripts/              # Script khởi chạy & dừng nhanh 1-click (start-local.ps1, stop-local.ps1)
├── .github/workflows/    # GitHub Actions CI tự động kiểm thử 3 tầng
└── README.md
```

---

## 5. Hướng dẫn khởi chạy nhanh (Local)

### Yêu cầu môi trường
- **Java 21** (JDK 21), **Node.js 20+**, **Python 3.10+**, **Oracle Database XE 21c** (`XEPDB1`).
- Biến môi trường cần cấu hình: `ML_API_KEY`, `ORACLE_USERNAME`, `ORACLE_PASSWORD` (mặc định `ORACLE_URL=jdbc:oracle:thin:@localhost:1521/XEPDB1`).

### Cách 1: Khởi chạy 1-click bằng script PowerShell (khuyên dùng khi demo)
```powershell
# Khởi động cả 3 dịch vụ (FastAPI :8000, Spring Boot :8080, Angular :4200) và kiểm tra healthcheck
.\scripts\start-local.ps1

# Dừng sạch toàn bộ 3 dịch vụ sau khi demo
.\scripts\stop-local.ps1
```

### Cách 2: Khởi chạy thủ công từng dịch vụ
```powershell
# 1. ML Service (port 8000)
cd ml-service
python -m uvicorn main:app --host 127.0.0.1 --port 8000

# 2. Backend Spring Boot (port 8080)
cd backend
.\mvnw.cmd spring-boot:run

# 3. Frontend Angular (port 4200)
cd frontend
npm install
npm start
```
Truy cập ứng dụng tại **http://localhost:4200**.

---

## 6. Chạy kiểm thử tự động & Huấn luyện lại mô hình

```powershell
# 1. Kiểm thử ML Service (31 tests)
cd ml-service
python -m pytest -v

# 2. Kiểm thử Backend (56 unit tests)
cd backend
.\mvnw.cmd test "-Dtest=!BackendApplicationTests"

# 3. Kiểm thử & Build Frontend
cd frontend
npm test -- --watch=false
npm run build

# 4. Chạy lại toàn bộ Data & ML Pipeline v2 (khi có data/creditcard.csv)
cd ml-service
python data_pipeline.py
python train_pipeline.py
python registry.py
```

Xem chi tiết kiến trúc và hướng dẫn vận hành tại [docs/ARCHITECTURE_AND_RUNBOOK.md](docs/ARCHITECTURE_AND_RUNBOOK.md).
