CREATE TABLE branch
(
    id            UUID PRIMARY KEY,
    merchant_id   UUID             NOT NULL REFERENCES merchant (id) ON DELETE CASCADE,
    address       VARCHAR(255)     NOT NULL,
    latitude      DOUBLE PRECISION NOT NULL,
    longitude     DOUBLE PRECISION NOT NULL,
    timezone      VARCHAR(50)      NOT NULL DEFAULT 'Asia/Tashkent',
    open24x7      BOOLEAN          NOT NULL DEFAULT FALSE,
    opening_hours JSONB,
    status        VARCHAR(50)      NOT NULL,
    version       BIGINT           NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMPTZ      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_branch_merchant_id ON branch (merchant_id);
CREATE INDEX idx_branch_latitude_longitude ON branch (latitude, longitude);