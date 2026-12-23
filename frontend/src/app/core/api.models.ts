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

export interface LocalExplanationFeature {
  feature: string;
  value: number;
  shap_value: number;
  impact: 'INCREASE_RISK' | 'DECREASE_RISK' | string;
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
  threshold_used?: number | null;
  top_features: ScoreFeature[];
  local_explanations?: LocalExplanationFeature[];
  explanation_method?: string | null;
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
  threshold_used?: number | null;
  correlation_id?: string | null;
  latency_ms?: number | null;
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
  totalRiskTransactionAmount?: number;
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
  threshold_used?: number | null;
  random_forest_threshold?: number | null;
  isolation_threshold?: number | null;
  random_forest: ModelMetricEntry | null;
  isolation_forest: ModelMetricEntry | null;
  dataset_summary: DatasetSplitSummary | null;
  feature_importances: ScoreFeature[];
  model_comparison?: ModelComparisonReport | null;
}

export interface ModelComparisonSplitMetrics {
  threshold: number;
  accuracy: number;
  precision: number;
  recall: number;
  f1_score: number;
  pr_auc: number;
  roc_auc: number;
  confusion_matrix: {
    true_negative: number;
    false_positive: number;
    false_negative: number;
    true_positive: number;
  };
}

export interface ModelComparisonEntry {
  model_name: string;
  paradigm: string;
  description: string;
  training_time_sec: number;
  validation_metrics: ModelComparisonSplitMetrics;
  test_metrics: ModelComparisonSplitMetrics;
}

export interface ModelComparisonReport {
  executed_at_utc: string;
  dataset_version: string;
  feature_count: number;
  selected_model: string;
  selected_threshold: number;
  selection_rationale: string;
  models: Record<string, ModelComparisonEntry>;
}

export interface RegistryVersionEntry {
  version: string;
  model_name: string;
  dataset_version: string;
  feature_count: number;
  threshold: number;
  status: 'ACTIVE' | 'CANDIDATE' | 'ARCHIVED' | string;
  mlflow_run_id: string | null;
  mlflow_model_version: string | null;
  registered_at_utc: string;
  notes: string;
  metrics: Record<string, unknown>;
}

export interface MlflowRunEntry {
  run_id: string;
  run_name: string;
  status: string;
  start_time: number;
  params: Record<string, string>;
  metrics: Record<string, number>;
}

export interface ModelRegistryResponse {
  active_version: string | null;
  previous_version: string | null;
  tracking_uri: string;
  registered_model_name: string;
  versions: Record<string, RegistryVersionEntry>;
  history: Array<Record<string, unknown>>;
  mlflow_runs: MlflowRunEntry[];
}

export interface AbExperimentOverview {
  experiment: {
    name: string;
    controlVersion: string;
    candidateVersion: string;
    trafficPercent: number;
    minSamplesRequired: number;
    active: boolean;
    updatedBy?: string;
    updatedAt?: string;
  };
  variants: Array<{
    modelVersion: string;
    sampleCount: number;
    fraudPredictedCount: number;
    highRiskCount: number;
    fraudRatePercent: number;
    avgFraudProbability: number;
    avgAnomalyScore: number;
    avgLatencyMs: number;
  }>;
  statisticallyReady: boolean;
  minSamplesRequired: number;
  note: string;
}

export interface MonitoringSummaryResponse {
  active_model_version: string | null;
  total_requests: number;
  total_transactions_analyzed: number;
  alert_count: number;
  fraud_prediction_count: number;
  alert_rate_percent: number;
  risk_level_distribution: Record<string, number>;
  probability_distribution: Array<{ bucket: string; count: number }>;
  version_traffic_counts: Record<string, number>;
  latency: {
    avg_ms: number;
    p50_ms: number;
    p95_ms: number;
    max_ms: number;
  };
  drift: {
    status: string;
    sample_count: number;
    min_samples_required: number;
    max_psi: number;
    avg_psi: number;
    drifted_features_count?: number;
    features: Array<{
      feature: string;
      psi: number;
      status: string;
      train_mean: number;
      current_mean: number;
      train_std: number;
      current_std: number;
    }>;
  };
  recent_inferences: Array<{
    timestamp_utc: string;
    correlation_id: string;
    model_version: string;
    threshold_used: number;
    batch_size: number;
    latency_ms: number;
  }>;
  drift_definitions?: Record<string, string>;
  hasGroundTruthLabels?: boolean;
  labeledPerformance?: Array<{
    modelVersion: string;
    labeledSamples: number;
    precision: number;
    recall: number;
    f1Score: number;
    confusionMatrix: { tp: number; fp: number; fn: number; tn: number };
  }>;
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
  thresholdUsed?: number | null;
  latencyMs?: number | null;
  correlationId?: string | null;
  explanationMethod?: string | null;
  topFeatures: ScoreFeature[];
  localExplanations?: LocalExplanationFeature[];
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
