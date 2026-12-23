ALTER TABLE txn_score ADD (
    threshold_used     NUMBER(7,6),
    latency_ms         NUMBER(10,3),
    correlation_id     VARCHAR2(64),
    explanation_method VARCHAR2(40),
    local_explanations CLOB
);

ALTER TABLE txn_score
    ADD CONSTRAINT ck_score_local_expl_json
        CHECK (local_explanations IS NULL OR local_explanations IS JSON);

CREATE TABLE ab_experiment (
    id                   NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name                 VARCHAR2(100) NOT NULL,
    control_version      VARCHAR2(50)  NOT NULL,
    candidate_version    VARCHAR2(50)  NOT NULL,
    traffic_percent      NUMBER(3)     DEFAULT 0 NOT NULL,
    min_samples_required NUMBER        DEFAULT 30 NOT NULL,
    active               NUMBER(1)     DEFAULT 1 NOT NULL,
    updated_by           VARCHAR2(50),
    updated_at           TIMESTAMP     DEFAULT SYSTIMESTAMP NOT NULL,
    CONSTRAINT ck_ab_traffic_pct CHECK (traffic_percent BETWEEN 0 AND 100),
    CONSTRAINT ck_ab_min_samples CHECK (min_samples_required >= 1),
    CONSTRAINT ck_ab_active CHECK (active IN (0, 1))
);
