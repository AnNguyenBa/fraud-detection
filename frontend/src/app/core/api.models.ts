export type UserRole = 'QUAN_LY' | 'NHAN_VIEN';

export interface UserSession {
  username: string;
  roles: string[];
}

export interface ScoreFeature {
  feature: string;
  importance: number;
}

export interface ScoringTransaction {
  time: number;
  amount: number;
  [feature: string]: number;
}

export interface ScoreRequest {
  transactions: ScoringTransaction[];
}

export interface ScoreResult {
  anomaly_score: number;
  fraud_probability: number;
  top_features: ScoreFeature[];
  model_version: string;
}

export interface ScoreResponse {
  status: string;
  total: number;
  model_version: string;
  results: ScoreResult[];
}

export interface ScoredTransaction {
  input: ScoringTransaction;
  result: ScoreResult;
}

export interface DashboardStatistics {
  totalTransactions: number;
  fraudulentTransactions: number;
  suspiciousTransactions: number;
  safeTransactions: number;
  fraudDetectionRate: number;
  transactionVolume: Array<{ period: string; count: number }>;
  fraudVsLegitimate: Array<{ label: string; count: number }>;
  probabilityDistribution: Array<{ bucket: string; count: number }>;
}

export interface TransactionRecord {
  id: number;
  time: number;
  amount: number;
  status: string;
  fraudProbability: number | null;
  anomalyScore: number | null;
}

export interface TransactionPage {
  items: TransactionRecord[];
  page: number;
  pageSize: number;
  totalItems: number;
}

export interface TransactionQuery {
  search?: string;
  status?: string;
  page: number;
  pageSize: number;
}
