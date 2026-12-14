import { Observable } from 'rxjs';
import {
  DashboardStatistics,
  TransactionPage,
  TransactionQuery
} from './api.models';

export interface DashboardApi {
  getStatistics(): Observable<DashboardStatistics>;
}

export interface TransactionApi {
  list(query: TransactionQuery): Observable<TransactionPage>;
  getById(id: number): Observable<TransactionRecordDetails>;
}

export interface TransactionRecordDetails {
  transaction: import('./api.models').TransactionRecord;
  features: Record<string, number>;
}
