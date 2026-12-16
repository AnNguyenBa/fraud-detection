import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, switchMap } from 'rxjs';
import { environment } from '../../environments/environment';
import { TransactionApi } from './api-contracts';
import {
  PagedResponse,
  TransactionDetail,
  TransactionQuery,
  TransactionScoreSummary,
  TransactionSummary
} from './api.models';
import { CsrfService } from './csrf.service';

@Injectable({ providedIn: 'root' })
export class TransactionService implements TransactionApi {
  private readonly http = inject(HttpClient);
  private readonly csrf = inject(CsrfService);

  list(query: TransactionQuery): Observable<PagedResponse<TransactionSummary>> {
    let params = new HttpParams()
      .set('page', String(query.page))
      .set('size', String(query.size))
      .set('sortBy', query.sortBy || 'id')
      .set('sortDir', query.sortDir || 'desc');

    if (query.status) {
      params = params.set('status', query.status);
    }
    if (query.source) {
      params = params.set('source', query.source);
    }
    if (query.riskLevel) {
      params = params.set('riskLevel', query.riskLevel);
    }
    if (query.search?.trim()) {
      params = params.set('search', query.search.trim());
    }
    if (query.minAmount !== null && query.minAmount !== undefined) {
      params = params.set('minAmount', String(query.minAmount));
    }
    if (query.maxAmount !== null && query.maxAmount !== undefined) {
      params = params.set('maxAmount', String(query.maxAmount));
    }

    return this.http.get<PagedResponse<TransactionSummary>>(
      `${environment.apiBaseUrl}/api/transactions`,
      { params }
    );
  }

  getById(id: number): Observable<TransactionDetail> {
    return this.http.get<TransactionDetail>(
      `${environment.apiBaseUrl}/api/transactions/${id}`
    );
  }

  getScoreHistory(id: number): Observable<TransactionScoreSummary[]> {
    return this.http.get<TransactionScoreSummary[]>(
      `${environment.apiBaseUrl}/api/transactions/${id}/scores`
    );
  }

  scoreExisting(id: number): Observable<TransactionDetail> {
    return this.csrf.headers().pipe(
      switchMap((headers) =>
        this.http.post<TransactionDetail>(
          `${environment.apiBaseUrl}/api/transactions/${id}/score`,
          {},
          { headers }
        )
      )
    );
  }
}
