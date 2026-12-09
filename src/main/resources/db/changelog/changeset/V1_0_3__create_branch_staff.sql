CREATE TABLE branch_staff
(
    id          UUID PRIMARY KEY,
    branch_id   UUID        NOT NULL REFERENCES branch (id) ON DELETE CASCADE,
    user_id     UUID        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_branch_staff_branch_user UNIQUE (branch_id, user_id)
);

CREATE INDEX idx_branch_staff_user_id ON branch_staff (user_id);
