--liquibase formatted sql

--changeset order-service-debezium:003-outbox
CREATE TABLE outbox (
    id             UUID        PRIMARY KEY,
    aggregatetype  VARCHAR     NOT NULL,
    aggregateid    VARCHAR     NOT NULL,
    type           VARCHAR     NOT NULL,
    payload        JSONB       NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
