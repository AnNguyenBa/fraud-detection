import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { AuthService, parseSessionResponse } from './auth.service';

describe('parseSessionResponse', () => {
  it('treats a fenced Spring login page as an unauthenticated session', () => {
    const loginPage = '```html\n<!DOCTYPE html><html><body>Đăng nhập</body></html>\n```';

    expect(parseSessionResponse(loginPage)).toBeNull();
  });

  it('parses the backend session response', () => {
    expect(
      parseSessionResponse('{"username":"analyst","roles":["ROLE_NHAN_VIEN"]}')
    ).toEqual({ username: 'analyst', roles: ['ROLE_NHAN_VIEN'] });
  });

  it('rejects malformed JSON rather than masking an invalid API response', () => {
    expect(() => parseSessionResponse('{"username":')).toThrowError(
      'Máy chủ trả về thông tin phiên không hợp lệ.'
    );
  });
});

describe('AuthService', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('treats an API 401 as an unauthenticated session', async () => {
    const auth = TestBed.inject(AuthService);
    const sessionPromise = firstValueFrom(auth.loadSession());

    http.expectOne('/login').flush(
      '<form><input name="_csrf" value="csrf-token"></form>'
    );
    http.expectOne('/api/auth/me').flush('Unauthorized', {
      status: 401,
      statusText: 'Unauthorized'
    });

    await expectAsync(sessionPromise).toBeResolvedTo(null);
  });
});
