# Giao diện Sentinel · Giám sát Gian lận Thẻ tín dụng

Ứng dụng Web **Angular 20** (Standalone Components, TypeScript 5.9, RxJS, Chart.js 4.6) tích hợp đầy đủ với Backend **Spring Boot 4.2.0** và dịch vụ **FastAPI ML Service**.

## 1. Khởi chạy phát triển

Khởi chạy ML Service (`http://127.0.0.1:8000`) và Spring Boot Backend (`http://localhost:8080`), sau đó chạy Frontend tại `http://localhost:4200`:

```powershell
cd frontend
npm install
npm start
```

Angular dev proxy (`proxy.conf.json`) chuyển tiếp mọi request `/api/**`, `/login`, `/logout` đến Spring Boot trên cùng origin `localhost:4200`. Xác thực sử dụng cookie phiên `JSESSIONID` (`HttpOnly`, `withCredentials`) kết hợp header `X-CSRF-TOKEN` — ứng dụng **không lưu token hay session ID trong `localStorage`/`sessionStorage`**.

## 2. 7 Phân hệ giao diện đã hoàn thiện

| Đường dẫn | Phân hệ | Chức năng chính |
| :--- | :--- | :--- |
| `/overview` | **Dashboard Tổng quan** | KPI tổng giao dịch, tổng giá trị rủi ro, biểu đồ chuỗi thời gian & phân bố rủi ro (Chart.js), điều khiển Live Stream. |
| `/transactions` | **Quản lý Giao dịch** | Danh sách phân trang, tìm kiếm, lọc theo trạng thái/nguồn/mức rủi ro/số tiền; xem chi tiết `V1–V28`, lịch sử chấm điểm và SHAP. |
| `/scoring` | **Chấm điểm & Live** | Nhập tay hoặc tải tệp CSV (tối đa 1.000 dòng/lô, kiểm định định dạng client), chấm điểm đơn/batch và mô phỏng luồng Live Stream. |
| `/results` | **Kết quả & Giải thích XAI** | Hiển thị `fraud_probability`, `anomaly_score`, `rule_score`, `final_score`, Global Feature Importance & biểu đồ **Local SHAP** 2 chiều, xuất báo cáo CSV. |
| `/alerts` | **Cảnh báo & Maker–Checker** | Hàng đợi cảnh báo rủi ro `CAO`, lịch sử rà soát và quy trình phê duyệt 2 cấp **MAKER** (`MOI → DANG_XEM`) / **CHECKER** (`DANG_XEM → DA_DONG`), xuất CSV. |
| `/models` | **Quản trị Mô hình (MLOps)** | Quản lý phiên bản MLflow Registry (`v1`/`v2`), Promote/Rollback nóng (quyền `CHECKER`), bảng Benchmark 5 mô hình, cấu hình A/B Testing. |
| `/monitoring` | **Giám sát Vận hành** | Theo dõi độ trễ `avg/p50/p95/max`, phân phối xác suất 10 khoảng, bảng chỉ số **PSI Data Drift** theo từng đặc trưng và đánh giá Ground-Truth thực tế. |

## 3. Tích hợp API & Phân quyền

- Mọi request `/api/**` khi chưa xác thực nhận HTTP `401`; thiếu quyền hoặc sai CSRF nhận HTTP `403`.
- Vai trò người dùng theo chuẩn kiểm soát nội bộ:
  - **`MAKER`**: xem dashboard, giao dịch, chấm điểm, xử lý cảnh báo `MOI` và đẩy duyệt sang `DANG_XEM`.
  - **`CHECKER`**: toàn quyền thẩm định & đóng cảnh báo (`DA_DONG`), đồng bộ nhãn Ground-Truth, và thao tác quản trị `/api/admin/**` (Promote/Rollback mô hình, cấu hình A/B Testing).
- Mỗi yêu cầu chấm điểm nhận từ `1` đến `1.000` giao dịch (`time`, `amount`, `v1`–`v28` là số hữu hạn, `time`/`amount >= 0`). Backend xác thực, định tuyến A/B, gọi ML Service, tính luật nghiệp vụ và lưu bền vững vào Oracle Database XE 21c.

## 4. Kiểm thử & Build Production

```powershell
cd frontend
npm test -- --watch=false
npm run build
```
