ALTER TABLE attempts DROP CONSTRAINT attempts_mode_check;
ALTER TABLE attempts DROP CONSTRAINT attempts_origin_check;
ALTER TABLE attempts ALTER COLUMN section_started_at DROP NOT NULL;

ALTER TABLE attempts ADD CONSTRAINT attempts_mode_check
    CHECK (attempt_mode IN ('EXAM', 'EXAM_PRACTICE', 'PRACTICE'));
ALTER TABLE attempts ADD CONSTRAINT attempts_origin_check CHECK (
    (attempt_mode IN ('EXAM', 'EXAM_PRACTICE') AND exam_id IS NOT NULL AND practice_title IS NULL)
    OR
    (attempt_mode = 'PRACTICE' AND exam_id IS NULL AND practice_title IS NOT NULL AND practice_subject_key IS NOT NULL)
);
ALTER TABLE attempts ADD CONSTRAINT attempts_section_start_mode_check
    CHECK (attempt_mode = 'EXAM_PRACTICE' OR section_started_at IS NOT NULL);
