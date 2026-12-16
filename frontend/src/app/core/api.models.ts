export type UserRole = 'QUAN_LY' | 'NHAN_VIEN';
export type RiskLevel = 'THAP' | 'TRUNG_BINH' | 'CAO';
export type TransactionStatus = 'CHO_CHAM' | 'DA_CHAM' | 'LOI_CHAM';
export type AlertStatus = 'MOI' | 'DANG_XEM' | 'DA_DONG';
export type ReviewVerdict = 'GIAN_LAN' | 'BINH_THUONG' | 'CAN_XEM_THEM';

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
  is_fraud?: boolean;
  is_anomaly?: boolean;
  risk_level?: RiskLevel | string;
  prediction?: string;
  top_features: ScoreFeature[];
  model_version: string;
  txn_id?: number | null;
  score_id?: number | null;
  alert_id?: number | null;
  rule_score?: number | null;
  final_score?: number | null;
  scored_at?: string | null;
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

export interface TimeSeriesPoint {
  bucket: number;
  label: string;
  totalTransactions: number;
  fraudTransactions: number;
  normalTransactions: number;
}

export interface DashboardSummary {
  totalTransactions: number;
  normalTransactions: number;
  suspiciousTransactions: number;
  fraudTransactions: number;
  pendingTransactions: number;
  errorTransactions: number;
  fraudRate: number;
  totalAlerts: number;
  openAlerts: number;
  alertsByStatus: Record<string, number>;
  alertsByRiskLevel: Record<string, number>;
  transactionsByRiskLevel: Record<string, number>;
  transactionsByStatus: Record<string, number>;
  timeSeries: TimeSeriesPoint[];
}

export interface ModelMetricEntry {
  model: string;
  precision: number;
  recall: number;
  f1_score: number;
  pr_auc: number;
  roc_auc?: number;
  threshold?: number;
  alert_rate?: number;
  raw_score_threshold?: number;
  true_positive: number;
  false_positive: number;
  true_negative: number;
  false_negative: number;
  n_estimators?: number;
  max_depth?: number;
  preprocessing_version?: string;
}

export interface DatasetSplitSummary {
  total_transactions: number;
  cutoff_time: number;
  train_transactions: number;
  test_transactions: number;
  train_fraud: number;
  test_fraud: number;
  train_normal: number;
  test_normal: number;
}

export interface ModelMetricsResponse {
  status: string;
  model_loaded: boolean;
  model_version: string | null;
  random_forest_threshold?: number | null;
  isolation_threshold?: number | null;
  random_forest: ModelMetricEntry | null;
  isolation_forest: ModelMetricEntry | null;
  dataset_summary: DatasetSplitSummary | null;
  feature_importances: ScoreFeature[];
}

export interface PagedResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface RuleHit {
  id: number;
  ruleCode: string;
  points: number;
  detail: string;
}

export interface TransactionScoreSummary {
  id: number;
  modelVersion: string;
  anomalyScore: number;
  fraudProbability: number;
  ruleScore: number;
  finalScore: number;
  riskLevel: RiskLevel | string;
  isFraud: boolean;
  isAnomaly: boolean;
  prediction: string;
  topFeatures: ScoreFeature[];
  ruleHits: RuleHit[];
  scoredAt: string;
}

export interface TransactionSummary {
  id: number;
  source: string;
  sourceSystem: string | null;
  sourceTransactionId: string | null;
  timeSec: number;
  amount: number;
  status: TransactionStatus | string;
  createdAt: string;
  latestScore: TransactionScoreSummary | null;
  alertId: number | null;
  alertStatus: AlertStatus | string | null;
}

export interface AlertReview {
  id: number;
  alertId: number;
  reviewerId: number | null;
  reviewerUsername: string | null;
  verdict: ReviewVerdict | string;
  note: string | null;
  reviewedAt: string;
}

export interface AlertSummary {
  id: number;
  scoreId: number;
  txnId: number;
  txnAmount: number;
  txnTimeSec: number;
  txnStatus: string;
  status: AlertStatus | string;
  riskLevel: RiskLevel | string;
  fraudProbability: number;
  anomalyScore: number;
  finalScore: number;
  prediction: string;
  modelVersion: string | null;
  createdAt: string;
  latestReview: AlertReview | null;
}

export interface TransactionDetail {
  id: number;
  source: string;
  sourceSystem: string | null;
  sourceTransactionId: string | null;
  timeSec: number;
  amount: number;
  status: TransactionStatus | string;
  classLabel: number | null;
  createdAt: string;
  features: Record<string, number>;
  latestScore: TransactionScoreSummary | null;
  scoreHistory: TransactionScoreSummary[];
  alert: AlertSummary | null;
}

export interface AlertDetail {
  alert: AlertSummary;
  transaction: TransactionDetail;
  score: TransactionScoreSummary;
  reviews: AlertReview[];
}

export interface TransactionQuery {
  page: number;
  size: number;
  sortBy?: string;
  sortDir?: 'asc' | 'desc';
  status?: string;
  source?: string;
  riskLevel?: string;
  search?: string;
  minAmount?: number | null;
  maxAmount?: number | null;
}

export interface AlertQuery {
  page: number;
  size: number;
  status?: string;
  riskLevel?: string;
  search?: string;
}

export interface AlertReviewCreateRequest {
  verdict: ReviewVerdict;
  note: string;
  nextAlertStatus?: AlertStatus;
}
