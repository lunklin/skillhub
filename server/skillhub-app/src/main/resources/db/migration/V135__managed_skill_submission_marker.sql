-- Managed V132 databases already have this column and may have marked reviews.
ALTER TABLE review_task ADD COLUMN IF NOT EXISTS managed_submission BOOLEAN NOT NULL DEFAULT FALSE;
