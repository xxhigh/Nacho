ALTER TABLE attempts ADD COLUMN current_section SMALLINT NOT NULL DEFAULT 1;
ALTER TABLE attempts ADD COLUMN section_started_at TIMESTAMPTZ;

UPDATE attempts SET section_started_at = started_at WHERE section_started_at IS NULL;

ALTER TABLE attempts ALTER COLUMN section_started_at SET NOT NULL;
ALTER TABLE attempts ADD CONSTRAINT attempts_current_section_check CHECK (current_section BETWEEN 1 AND 5);
ALTER TABLE attempts ADD CONSTRAINT attempts_section_started_check CHECK (section_started_at >= started_at);
