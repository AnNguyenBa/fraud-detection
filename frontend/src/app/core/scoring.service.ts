import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, switchMap } from 'rxjs';
import { environment } from '../../environments/environment';
import { ScoreRequest, ScoreResponse } from './api.models';
import { CsrfService } from './csrf.service';

@Injectable({ providedIn: 'root' })
export class ScoringService {
  private readonly http = inject(HttpClient);
  private readonly csrf = inject(CsrfService);

  score(request: ScoreRequest): Observable<ScoreResponse> {
    return this.csrf.headers().pipe(
      switchMap((headers) =>
        this.http.post<ScoreResponse>(
          `${environment.apiBaseUrl}/api/scoring/score`,
          request,
          { headers }
        )
      )
    );
  }
}
