import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, switchMap } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  AbExperimentOverview,
  ModelRegistryResponse,
  MonitoringSummaryResponse
} from './api.models';
import { CsrfService } from './csrf.service';

@Injectable({ providedIn: 'root' })
export class ModelPlatformService {
  private readonly http = inject(HttpClient);
  private readonly csrf = inject(CsrfService);

  getRegistry(): Observable<ModelRegistryResponse> {
    return this.http.get<ModelRegistryResponse>(`${environment.apiBaseUrl}/api/models/registry`);
  }

  promoteModel(version: string, reason = ''): Observable<ModelRegistryResponse> {
    return this.csrf.headers().pipe(
      switchMap((headers) =>
        this.http.post<ModelRegistryResponse>(
          `${environment.apiBaseUrl}/api/models/promote`,
          { version, reason },
          { headers }
        )
      )
    );
  }

  rollbackModel(version?: string, reason = ''): Observable<ModelRegistryResponse> {
    return this.csrf.headers().pipe(
      switchMap((headers) =>
        this.http.post<ModelRegistryResponse>(
          `${environment.apiBaseUrl}/api/models/rollback`,
          { version: version ?? null, reason },
          { headers }
        )
      )
    );
  }

  getAbExperiment(): Observable<AbExperimentOverview> {
    return this.http.get<AbExperimentOverview>(
      `${environment.apiBaseUrl}/api/models/ab-experiment`
    );
  }

  updateAbExperiment(payload: {
    controlVersion: string;
    candidateVersion: string;
    trafficPercent: number;
    minSamplesRequired: number;
    active: boolean;
    name?: string;
  }): Observable<AbExperimentOverview> {
    return this.csrf.headers().pipe(
      switchMap((headers) =>
        this.http.put<AbExperimentOverview>(
          `${environment.apiBaseUrl}/api/models/ab-experiment`,
          payload,
          { headers }
        )
      )
    );
  }

  getMonitoringSummary(): Observable<MonitoringSummaryResponse> {
    return this.http.get<MonitoringSummaryResponse>(
      `${environment.apiBaseUrl}/api/monitoring/summary`
    );
  }
}
