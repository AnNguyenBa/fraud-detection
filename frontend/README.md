# Giao diện Sentinel · Giám sát gian lận

Ứng dụng Angular 20 kết nối với backend Spring Boot hiện có. Khởi chạy backend
tại `http://localhost:8080`, sau đó khởi chạy ứng dụng tại
`http://localhost:4200`:

```powershell
cd frontend
npm install
npm start
```

Proxy của Angular dev server chuyển tiếp request đến Spring Boot nhưng giữ
nguyên origin `localhost:4200` trên trình duyệt. Xác thực sử dụng cookie phiên
`JSESSIONID`. Khi triển khai, hãy phục vụ Angular và proxy backend qua cùng
origin; proxy phát triển không thay thế reverse proxy production.

## Cấu hình backend

Trước khi khởi chạy Spring Boot, hãy đặt `ORACLE_USERNAME`, `ORACLE_PASSWORD`
và `ML_API_KEY` trong môi trường. `ORACLE_URL` mặc định trỏ đến Oracle XE cục
bộ; có thể dùng `ML_SERVICE_URL`, `ML_CONNECT_TIMEOUT` và `ML_READ_TIMEOUT` để
thay đổi địa chỉ ML và thời gian chờ (mili giây). Cấu hình cùng một ML API key
cho Spring Boot và FastAPI. Thông tin xác thực không được lưu trong cấu hình
backend.

## Tích hợp backend hiện có

| Phương thức | Đường dẫn | Hợp đồng / hành vi |
| --- | --- | --- |
| GET | `/login` | Trang đăng nhập Spring; frontend đọc trường ẩn `_csrf`. |
| POST | `/login` | Gửi `username`, `password`, `_csrf` dạng URL-encoded; tạo session Spring Security. |
| GET | `/api/auth/me` | JSON `{ "username": "...", "roles": ["ROLE_..."] }`. |
| POST | `/api/scoring/score` | Request JSON dạng batch; yêu cầu session và CSRF. |
| POST | `/logout` | Đăng xuất Spring Security; yêu cầu CSRF và hủy session. |

Request thay đổi dữ liệu gửi CSRF header mặc định `X-CSRF-TOKEN`. Các request
dùng `withCredentials`; ứng dụng không lưu token hoặc session identifier trong
browser storage. Frontend chỉ gọi API Spring Boot; dịch vụ Python ML chỉ được
backend truy cập.

Request đến `/api/**` khi chưa xác thực nhận HTTP 401 thay vì bị chuyển hướng
sang trang đăng nhập. Lỗi scoring trả JSON gồm `timestamp`, `status`, `error`,
`message` và `path`. Thời gian chờ kết nối và đọc ML được cấu hình bởi
`ml-service.connect-timeout` và `ml-service.read-timeout` (mili giây).

Mỗi request scoring nhận từ 1 đến 1.000 giao dịch. Mỗi giao dịch phải có
`time`, `amount` và `v1` đến `v28`; mọi giá trị phải là số JSON hữu hạn,
`time`/`amount` không âm, không thiếu hoặc có field ngoài. Backend chuyển tiếp
batch đã kiểm tra đến Python và trả kết quả, không lưu dữ liệu. Điểm bất thường
và xác suất gian lận theo thang 0–100. Giao diện không tự gán mức rủi ro. Mức
độ quan trọng của đặc trưng là thông tin toàn cục của mô hình, không phải lời
giải thích riêng cho một giao dịch.

Dữ liệu không hợp lệ trả HTTP 400. Request API chưa xác thực trả 401; session
hoặc CSRF không hợp lệ có thể trả 403. Lỗi ML upstream được chuyển thành 502,
503 hoặc 504; response không chứa nội dung lỗi upstream hay API key.

## Backend còn cần bổ sung

Đây chưa phải các REST API hoạt động trong backend đã kiểm tra. Giao diện không
gọi đường dẫn tự suy đoán và không hiển thị dữ liệu production giả.

| Chức năng | Công việc backend cần bổ sung |
| --- | --- |
| Bảng điều khiển | API thống kê có phân quyền: tổng giao dịch, số lượng theo kết quả nghiệp vụ, tỷ lệ phát hiện, chuỗi thời gian, phân bố xác suất và hoạt động đáng ngờ gần đây. |
| Quản lý giao dịch | API danh sách có phân trang/tìm kiếm/lọc và API chi tiết, kèm điểm số và phiên bản mô hình. Controller hiện chưa có mapping. |
| Lưu kết quả scoring | Lưu đầu vào cùng kết quả ML và cung cấp API lịch sử. Scoring hiện chỉ chuyển tiếp inference, chưa lưu. |
| Quản lý tài khoản | Triển khai API danh sách/profile thực và các thao tác cần thiết. Handler `/api/users` và `/api/users/profile` hiện trả body rỗng; danh sách giới hạn cho `QUAN_LY`. Frontend chưa hiển thị trang quản lý tài khoản. |

Các TypeScript interface cho dashboard và giao dịch chỉ là hợp đồng kiểu dữ liệu
phục vụ tích hợp sau này, không đại diện cho API đã có.

## Kiểm thử backend và frontend

Từ thư mục `backend`, chạy `mvn test` sau khi đặt `ORACLE_USERNAME`,
`ORACLE_PASSWORD` và `ML_API_KEY`; kiểm thử context kết nối đến Oracle và kiểm
tra schema đã cấu hình. Unit test scoring dùng mock cho HTTP ML. Từ thư mục
`frontend`, chạy:

```powershell
npm test -- --watch=false
npm run build
```
