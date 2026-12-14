ALTER TABLE txn ADD (
    source_system          VARCHAR2(100),
    source_transaction_id  VARCHAR2(256)
);

ALTER TABLE txn DROP CONSTRAINT ck_txn_source;

ALTER TABLE txn ADD CONSTRAINT ck_txn_source
    CHECK (source IN ('CSV', 'REALTIME', 'ORACLE'));

ALTER TABLE txn ADD CONSTRAINT ck_txn_oracle_source_identity
    CHECK (
        source <> 'ORACLE'
        OR (source_system IS NOT NULL AND source_transaction_id IS NOT NULL)
    );

ALTER TABLE txn ADD CONSTRAINT uq_txn_source_identity
    UNIQUE (source_system, source_transaction_id);

CREATE TABLE source_import_state (
    source_system    VARCHAR2(100) PRIMARY KEY,
    cursor_value     CLOB,
    updated_at       TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
    last_success_at  TIMESTAMP
);

CREATE TABLE source_import_error (
    id                     NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_system          VARCHAR2(100)  NOT NULL,
    source_transaction_id VARCHAR2(256)  NOT NULL,
    message                VARCHAR2(1000) NOT NULL,
    occurred_at            TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
    CONSTRAINT uq_source_import_error UNIQUE (
        source_system,
        source_transaction_id
    )
);
