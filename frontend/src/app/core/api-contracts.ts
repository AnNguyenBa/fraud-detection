lsnrctl statusimport { Observable } from 'rxjs';
import {
  AlertDetail,
  AlertQuery,
  AlertReview,
  AlertReviewCreateRequest,
  AlertStatus,
  AlertSummary,
  DashboardSummary,
  ModelMetricsResponse,
  PagedResponse,
  TransactionDetail,
  TransactionQuery,
  TransactionScoreSummary,
  TransactionSummary
} from './api.models';

export interface DashboardApi {
  getSummary(): Observable<DashboardSummary>;
  getModelMetrics(): Observable<ModelMetricsResponse>;
}

export interface TransactionApi {
  list(query: TransactionQuery): Observable<PagedResponse<TransactionSummary>>;
  getById(id: number): Observable<TransactionDetail>;
  getScoreHistory(id: number): Observable<TransactionScoreSummary[]>;
  scoreExisting(id: number): Observable<TransactionDetail>;
}

export interface AlertApi {
  list(query: AlertQuery): Observable<PagedResponse<AlertSummary>>;
  getById(id: number): Observable<AlertDetail>;
  updateStatus(id: number, status: AlertStatus): Observable<AlertSummary>;
  addReview(id: number, payload: AlertReviewCreateRequest): Observable<AlertReview>;
}
