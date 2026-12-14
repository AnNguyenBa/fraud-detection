import { HttpErrorResponse } from '@angular/common/http';

export function httpErrorMessage(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) {
    return error instanceof Error ? error.message : 'Đã xảy ra lỗi ngoài dự kiến.';
  }

  const body: unknown = error.error;
  const backendMessage =
    typeof body === 'string'
      ? body.trim()
      : typeof body === 'object' && body !== null && 'message' in body
        ? String(body.message)
        : typeof body === 'object' && body !== null && 'detail' in body
          ? String(body.detail)
          : '';

  switch (error.status) {
    case 0:
      return 'Không thể kết nối đến máy chủ. Vui lòng kiểm tra dịch vụ Spring Boot.';
    case 400:
      return backendMessage || 'Yêu cầu chưa được chấp nhận. Vui lòng kiểm tra thông tin đã nhập.';
    case 401:
      return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
    case 403:
      return 'Bạn không có quyền thực hiện thao tác hoặc phiên/CSRF token đã hết hạn.';
    case 422:
      return backendMessage || 'Máy chủ không thể xử lý dữ liệu đã gửi.';
    case 500:
      return 'Máy chủ gặp sự cố. Vui lòng thử lại sau.';
    case 502:
      return 'Dịch vụ chấm điểm trả về phản hồi không hợp lệ. Vui lòng thử lại sau.';
    case 503:
      return 'Hiện không thể kết nối đến dịch vụ ML. Vui lòng thử lại sau.';
    case 504:
      return 'Dịch vụ ML phản hồi quá thời gian cho phép. Vui lòng thử lại.';
    case 200:
      return 'Máy chủ trả về trang đăng nhập thay vì dữ liệu API. Phiên của bạn có thể đã hết hạn.';
    default:
      return backendMessage || `Yêu cầu không thành công (HTTP ${error.status}).`;
  }
}
