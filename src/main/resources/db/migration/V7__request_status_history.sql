-- Request status transition history table and idempotent backfill (Substage 7.4)

CREATE TABLE request_status_history (
    id BIGSERIAL PRIMARY KEY,
    request_id BIGINT NOT NULL REFERENCES requests(id) ON DELETE CASCADE,
    from_status VARCHAR(50),
    to_status VARCHAR(50) NOT NULL,
    changed_by_user_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
    comment TEXT,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_request_status_history_from_status CHECK (
        from_status IS NULL OR from_status IN (
            'PENDING', 'APPROVED', 'REJECTED', 'ISSUED', 'RETURNED',
            'OVERDUE', 'DISPUTE', 'CANCELLED', 'EXPIRED'
        )
    ),
    CONSTRAINT chk_request_status_history_to_status CHECK (
        to_status IN (
            'PENDING', 'APPROVED', 'REJECTED', 'ISSUED', 'RETURNED',
            'OVERDUE', 'DISPUTE', 'CANCELLED', 'EXPIRED'
        )
    )
);

CREATE INDEX idx_request_status_history_request_changed_at
    ON request_status_history (request_id, changed_at ASC, id ASC);

INSERT INTO request_status_history (request_id, from_status, to_status, changed_by_user_id, comment, changed_at)
SELECT r.id, NULL, r.status, r.user_id, NULL, r.created_at
FROM requests r
WHERE NOT EXISTS (
    SELECT 1 FROM request_status_history h WHERE h.request_id = r.id
);
