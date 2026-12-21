-- Archiving support for equipment models, units, storage locations, and events (Substage 7.3)

ALTER TABLE equipment_models
    ADD COLUMN is_archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD CONSTRAINT chk_equipment_models_archive_consistency CHECK (
        (is_archived = FALSE AND archived_at IS NULL)
        OR (is_archived = TRUE AND archived_at IS NOT NULL)
    );

CREATE INDEX idx_equipment_models_not_archived
    ON equipment_models (id)
    WHERE is_archived = FALSE;

ALTER TABLE equipment_units
    ADD COLUMN is_archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD CONSTRAINT chk_equipment_units_archive_consistency CHECK (
        (is_archived = FALSE AND archived_at IS NULL)
        OR (is_archived = TRUE AND archived_at IS NOT NULL)
    );

CREATE INDEX idx_equipment_units_not_archived
    ON equipment_units (model_id)
    WHERE is_archived = FALSE;

ALTER TABLE storage_locations
    ADD COLUMN is_archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD CONSTRAINT chk_storage_locations_archive_consistency CHECK (
        (is_archived = FALSE AND archived_at IS NULL)
        OR (is_archived = TRUE AND archived_at IS NOT NULL)
    );

CREATE INDEX idx_storage_locations_not_archived
    ON storage_locations (id)
    WHERE is_archived = FALSE;

ALTER TABLE events
    ADD COLUMN is_archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD CONSTRAINT chk_events_archive_consistency CHECK (
        (is_archived = FALSE AND archived_at IS NULL)
        OR (is_archived = TRUE AND archived_at IS NOT NULL)
    );

CREATE INDEX idx_events_not_archived
    ON events (start_date, end_date)
    WHERE is_archived = FALSE;
