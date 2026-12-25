CREATE INDEX idx_rule_hit_score_id ON score_rule_hit (score_id);
CREATE INDEX idx_txn_status_created ON txn (status, created_at);
CREATE INDEX idx_txn_score_txn_id ON txn_score (txn_id, id);
CREATE INDEX idx_alert_status_created ON alert (status, created_at);
CREATE INDEX idx_review_alert_id ON alert_review (alert_id, reviewed_at);
