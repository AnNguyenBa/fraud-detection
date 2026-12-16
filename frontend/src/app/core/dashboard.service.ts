import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { DashboardApi } from './api-contracts';
import { DashboardSummary, ModelMetricsResponse } from './api.models';

@Injectable({ providedIn: 'root' })
export class DashboardService implements DashboardApi {
  private readonly http = inject(HttpClient);

  getSummary(): Observable<DashboardSummary> {
    return this.http.get<DashboardSummary>(`${environment.apiBaseUrl}/api/dashboard/summary`);
  }

  getModelMetrics(): Observable<ModelMetricsResponse> {
    return this.http.get<ModelMetricsResponse>(
      `${environment.apiBaseUrl}/api/dashboard/model-metrics`
    );
  }
}
