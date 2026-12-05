-- V4__align_schema_with_api_spec.sql
-- Синхронизация схемы БД и локальных dev-данных со спецификацией docs/API_SPEC.md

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

-- c) Заменяем dev-заглушки паролей из V3__dev_seed.sql на валидный BCrypt-хэш ($2a$10$)
UPDATE users
SET password_hash = '$2a$10$7grI4tLOECbtRAALu2vrO.5OfVy4RonPTdD1BW96wa9ePZILqtu7W'
WHERE password_hash LIKE '$2a$10$dummyhash%';
