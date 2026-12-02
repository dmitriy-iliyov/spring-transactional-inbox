--liquibase formatted sql

--changeset order-service-debezium:003-outbox
CREATE TABLE outbox (
    id             UUID         PRIMARY KEY,
    aggregatetype  VARCHAR(255) NOT NULL,
    aggregateid    VARCHAR(255) NOT NULL,
    type           VARCHAR(255) NOT NULL,
    payload        JSONB        NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL
);
