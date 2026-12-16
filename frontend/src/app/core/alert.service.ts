import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, switchMap } from 'rxjs';
import { environment } from '../../environments/environment';
import { AlertApi } from './api-contracts';
import {
  AlertDetail,
  AlertQuery,
  AlertReview,
  AlertReviewCreateRequest,
  AlertStatus,
  AlertSummary,
  PagedResponse
} from './api.models';
import { CsrfService } from './csrf.service';

@Injectable({ providedIn: 'root' })
export class AlertService implements AlertApi {
  private readonly http = inject(HttpClient);
  private readonly csrf = inject(CsrfService);

  list(query: AlertQuery): Observable<PagedResponse<AlertSummary>> {
    let params = new HttpParams()
      .set('page', String(query.page))
      .set('size', String(query.size));

    if (query.status) {
      params = params.set('status', query.status);
    }
    if (query.riskLevel) {
      params = params.set('riskLevel', query.riskLevel);
    }
    if (query.search?.trim()) {
      params = params.set('search', query.search.trim());
    }

    return this.http.get<PagedResponse<AlertSummary>>(
      `${environment.apiBaseUrl}/api/alerts`,
      { params }
    );
  }

  getById(id: number): Observable<AlertDetail> {
    return this.http.get<AlertDetail>(`${environment.apiBaseUrl}/api/alerts/${id}`);
  }

  updateStatus(id: number, status: AlertStatus): Observable<AlertSummary> {
    return this.csrf.headers().pipe(
      switchMap((headers) =>
        this.http.patch<AlertSummary>(
          `${environment.apiBaseUrl}/api/alerts/${id}/status`,
          { status },
          { headers }
        )
      )
    );
  }

  addReview(id: number, payload: AlertReviewCreateRequest): Observable<AlertReview> {
    return this.csrf.headers().pipe(
      switchMap((headers) =>
        this.http.post<AlertReview>(
          `${environment.apiBaseUrl}/api/alerts/${id}/reviews`,
          payload,
          { headers }
        )
      )
    );
  }
}
