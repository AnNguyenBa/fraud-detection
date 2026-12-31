# Ghi chú các tệp có sự hỗ trợ / tạo bởi AI

Tài liệu này liệt kê các tệp trong dự án **Fraud Detection AI/ML Platform** được xây dựng hoặc hỗ trợ tạo bởi AI để phục vụ quản lý mã nguồn và minh bạch trong quá trình làm Đồ án tốt nghiệp.

---

## 1. Phân hệ ML Service (`ml-service/`)

### 1.1. Dịch vụ API, Suy luận, Giải thích & MLOps
| Đường dẫn tệp | Mô tả ngắn |
| :--- | :--- |
| `ml-service/main.py` | Ứng dụng FastAPI cung cấp các endpoint `/score`, `/health`, `/live`, `/ready`, `/metrics`, `/registry/*`, `/monitoring/summary` và xác thực `X-API-Key`. |
| `ml-service/scoring.py` | Logic nạp gói mô hình, tiền xử lý đầu vào và tính `fraud_probability`, `anomaly_score`, `risk_level`. |
| `ml-service/explainer.py` | Module giải thích cục bộ bằng `SHAP TreeExplainer` (kèm cache và ngưỡng `MAX_EXPLAIN_BATCH = 50`). |
| `ml-service/monitoring.py` | Thu thập telemetry suy luận (latency p50/p95, phân bố xác suất) và tính chỉ số PSI phát hiện Data Drift. |
| `ml-service/registry.py` | Tích hợp MLflow Tracking & Model Registry, quản lý trạng thái và thao tác Promote/Rollback giữa `v1` và `v2`. |
| `ml-service/requirements.txt` | Danh sách thư viện Python phụ thuộc của ML Service. |
| `ml-service/README.md` | Tài liệu mô tả, cài đặt và vận hành ML Service. |

### 1.2. Pipeline Xử lý Dữ liệu, Huấn luyện & Đánh giá Mô hình
| Đường dẫn tệp | Mô tả ngắn |
| :--- | :--- |
| `ml-service/explore_data.py` | Khám phá dữ liệu (EDA) trên bộ dữ liệu Kaggle `creditcard.csv`. |
| `ml-service/analyze_time_split.py` | Phân tích phân bố gian lận theo thời gian để thiết kế chiến lược chia dữ liệu. |
| `ml-service/prepare_data.py` | Tiền xử lý dữ liệu và chia tập Train/Test theo thời gian (v1). |
| `ml-service/train_isolation_forest.py` | Huấn luyện và đánh giá mô hình không giám sát Isolation Forest (v1). |
| `ml-service/train_random_forest.py` | Huấn luyện và đánh giá mô hình có giám sát Random Forest (v1). |
| `ml-service/evaluate_models.py` | Đánh giá tổng hợp mô hình trên tập Test. |
| `ml-service/package_models.py` | Đóng gói mô hình v1, scaler và metadata thành tệp `.joblib`. |
| `ml-service/data_pipeline.py` | Data Pipeline v2 tái lập: kiểm định chất lượng dữ liệu, tạo `LogAmount` & `TimeHourOfDay`, chia thời gian nghiêm ngặt 60/20/20. |
| `ml-service/train_pipeline.py` | ML Training Pipeline v2: benchmark 5 thuật toán, tối ưu ngưỡng trên Validation, đánh giá 1 lần trên Test và đóng gói v2. |

### 1.3. Bộ Kiểm thử Tự động (`ml-service/tests/`)
| Đường dẫn tệp | Mô tả ngắn |
| :--- | :--- |
| `ml-service/tests/__init__.py` | Khởi tạo package kiểm thử. |
| `ml-service/tests/test_api.py` | Kiểm thử các endpoint REST API, xác thực `X-API-Key`, giới hạn batch và mã lỗi HTTP. |
| `ml-service/tests/test_scoring.py` | Kiểm thử logic chấm điểm đơn lẻ, batch và xử lý dữ liệu đầu vào bất hợp lệ. |
| `ml-service/tests/test_data_pipeline.py` | Kiểm thử Data Pipeline v2 và ràng buộc chống rò rỉ dữ liệu theo thời gian. |
| `ml-service/tests/test_train_pipeline.py` | Kiểm thử pipeline huấn luyện, tối ưu ngưỡng và xuất bảng so sánh mô hình. |
| `ml-service/tests/test_registry.py` | Kiểm thử MLflow Registry và quy trình Promote/Rollback. |
| `ml-service/tests/test_monitoring_and_explainer.py` | Kiểm thử tính toán PSI Data Drift, telemetry và giải thích cục bộ SHAP. |

### 1.4. Các tệp đầu ra sinh tự động khi chạy `ml-service`
*(Các tệp dưới đây được tạo ra tự động khi thực thi các script Python trong mục 1.1 – 1.2)*
- `ml-service/models/fraud_detection_v1.joblib`, `ml-service/models/fraud_detection_v2.joblib`, `ml-service/models/registry_state.json`
- `ml-service/mlflow.db`
- `ml-service/outputs/` (gồm `pipeline/`, `experiments/`, `monitoring/`, các tệp `.csv`, `.json`, `.png`, `.joblib`, `.log`)

---

## 2. Tài liệu & Biểu mẫu hỗ trợ ĐATN (`docs/`) *(tùy chọn giữ/xóa khi nộp)*
- `docs/Mau_DATN-01_Nhiem_vu_DATN.docx`
- `docs/Mau_DATN-02_Nhat_ky_thuc_hien_DATN.docx`
- `docs/Bao_cao_va_Cam_nang_Bao_ve_DATN.docx`
- `docs/Slide_Bao_ve_DATN_Fraud_Detection.pptx`
