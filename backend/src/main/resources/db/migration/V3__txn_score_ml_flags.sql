ALTER TABLE txn_score ADD (
    is_fraud   NUMBER(1),
    is_anomaly NUMBER(1),
    prediction VARCHAR2(20)
);

ALTER TABLE txn_score
    ADD CONSTRAINT ck_score_is_fraud CHECK (is_fraud IS NULL OR is_fraud IN (0, 1));

ALTER TABLE txn_score
    ADD CONSTRAINT ck_score_is_anomaly CHECK (is_anomaly IS NULL OR is_anomaly IN (0, 1));

ALTER TABLE txn_score
    ADD CONSTRAINT ck_score_prediction CHECK (prediction IS NULL OR prediction IN ('FRAUD', 'NORMAL'));
