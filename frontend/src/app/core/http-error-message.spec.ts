import { HttpErrorResponse } from '@angular/common/http';
import { httpErrorMessage } from './http-error-message';

describe('httpErrorMessage', () => {
  it('shows a Vietnamese session-expired message for HTTP 401', () => {
    expect(httpErrorMessage(new HttpErrorResponse({ status: 401 }))).toBe(
      'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
    );
  });

  it('shows a Vietnamese message when the ML service is unavailable', () => {
    expect(httpErrorMessage(new HttpErrorResponse({ status: 503 }))).toBe(
      'Hiện không thể kết nối đến dịch vụ ML. Vui lòng thử lại sau.'
    );
  });
});
