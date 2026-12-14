import { HttpClient, HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import {
  BehaviorSubject,
  Observable,
  catchError,
  map,
  of,
  switchMap,
  tap,
  throwError
} from 'rxjs';
import { environment } from '../../environments/environment';
import { CsrfService } from './csrf.service';
import { UserSession } from './api.models';

export function parseSessionResponse(body: string): UserSession | null {
  const content = body.trim();
  if (!content) {
    return null;
  }

  const isFencedHtml = /^```html(?:\s|$)/i.test(content);
  const htmlContent = isFencedHtml
    ? content.replace(/^```html\s*/i, '').replace(/\s*```$/, '').trimStart()
    : content;

  if (isFencedHtml || htmlContent.startsWith('<')) {
    return null;
  }

  let session: unknown;
  try {
    session = JSON.parse(content);
  } catch {
    throw new Error('Máy chủ trả về thông tin phiên không hợp lệ.');
  }

  if (
    typeof session !== 'object' ||
    session === null ||
    !('username' in session) ||
    typeof session.username !== 'string' ||
    !('roles' in session) ||
    !Array.isArray(session.roles) ||
    !session.roles.every((role: unknown) => typeof role === 'string')
  ) {
    throw new Error('Máy chủ trả về thông tin phiên không hợp lệ.');
  }

  return session as UserSession;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly csrf = inject(CsrfService);
  private readonly userSubject = new BehaviorSubject<UserSession | null>(null);

  readonly currentUser$ = this.userSubject.asObservable();

  loadSession(): Observable<UserSession | null> {
    return this.csrf.loadToken(true).pipe(
      switchMap(() => this.requestSession()),
      tap((user) => this.userSubject.next(user))
    );
  }

  login(username: string, password: string): Observable<UserSession> {
    return this.csrf.loadToken(true).pipe(
      switchMap((token) => {
        const body = new URLSearchParams({
          username,
          password,
          _csrf: token
        }).toString();
        const headers = new HttpHeaders({
          'Content-Type': 'application/x-www-form-urlencoded',
          'X-CSRF-TOKEN': token
        });

        return this.http.post(`${environment.apiBaseUrl}/login`, body, {
          headers,
          responseType: 'text'
        });
      }),
      switchMap(() => this.csrf.loadToken(true)),
      switchMap(() => this.requestSession()),
      tap((user) => this.userSubject.next(user)),
      switchMap((user) =>
        user
          ? of(user)
          : throwError(() => new Error('Tên đăng nhập hoặc mật khẩu không chính xác.'))
      )
    );
  }

  logout(): Observable<void> {
    return this.csrf.headers().pipe(
      switchMap((headers) =>
        this.http.post(`${environment.apiBaseUrl}/logout`, '', {
          headers,
          responseType: 'text'
        })
      ),
      tap(() => this.userSubject.next(null)),
      map(() => undefined)
    );
  }

  private requestSession(): Observable<UserSession | null> {
    return this.http
      .get(`${environment.apiBaseUrl}/api/auth/me`, { responseType: 'text' })
      .pipe(
        map(parseSessionResponse),
        catchError((error: unknown) => {
          if (error instanceof HttpErrorResponse && error.status === 401) {
            return of(null);
          }
          return throwError(() => error);
        })
      );
  }
}
