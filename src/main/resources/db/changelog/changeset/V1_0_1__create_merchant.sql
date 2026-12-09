CREATE TABLE merchant
(
    id          UUID PRIMARY KEY,
    owner_id    UUID         NOT NULL,
    name        VARCHAR(100) NOT NULL,
    description TEXT,
    phone       VARCHAR(100) NOT NULL,
    email       VARCHAR(100) NOT NULL,
    status      VARCHAR(50)  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_merchant_owner_id ON merchant (owner_id);