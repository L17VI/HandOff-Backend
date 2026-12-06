-- V4__align_schema_with_api_spec.sql
-- Синхронизация схемы БД со спецификацией docs/API_SPEC.md

-- a) Добавляем статус 'EXPIRED' для фонового джоба истечения заявок (раздел 4 API_SPEC.md)
ALTER TABLE requests
    DROP CONSTRAINT chk_requests_status,
    ADD CONSTRAINT chk_requests_status CHECK (
        status IN (
            'PENDING', 'APPROVED', 'ISSUED', 'OVERDUE',
            'RETURNED', 'DISPUTE', 'REJECTED', 'CANCELLED', 'EXPIRED'
        )
    );

-- b) Делаем events.venue опциональным (раздел 3.4 API_SPEC.md: POST /events)
ALTER TABLE events
    ALTER COLUMN venue DROP NOT NULL;
