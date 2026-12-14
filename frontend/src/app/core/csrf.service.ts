import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map, of, tap } from 'rxjs';
import { environment } from '../../environments/environment';

@Injectable({ providedIn: 'root' })
export class CsrfService {
  private readonly http = inject(HttpClient);
  private token: string | null = null;

  loadToken(forceRefresh = false): Observable<string> {
    if (this.token && !forceRefresh) {
      return of(this.token);
    }

    return this.http
      .get(`${environment.apiBaseUrl}/login`, { responseType: 'text' })
      .pipe(
        map((html) => {
          const document = new DOMParser().parseFromString(html, 'text/html');
          const input = document.querySelector<HTMLInputElement>(
            'input[name="_csrf"]'
          );
          const token = input?.value;

          if (!token) {
            throw new Error(
              'Không tìm thấy CSRF token trên trang đăng nhập. Vui lòng tải lại trang hoặc liên hệ quản trị viên.'
            );
          }

          return token;
        }),
        tap((token) => {
          this.token = token;
        })
      );
  }

  headers(): Observable<HttpHeaders> {
    return this.loadToken(true).pipe(
      map((token) => new HttpHeaders({ 'X-CSRF-TOKEN': token }))
    );
  }
}
