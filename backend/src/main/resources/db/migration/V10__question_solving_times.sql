ALTER TABLE attempt_questions
    ADD COLUMN opened_at TIMESTAMPTZ,
    ADD COLUMN completed_at TIMESTAMPTZ,
    ADD COLUMN elapsed_millis BIGINT;

ALTER TABLE attempt_questions ADD CONSTRAINT attempt_questions_timing_check CHECK (
    (completed_at IS NULL AND elapsed_millis IS NULL)
    OR (opened_at IS NOT NULL AND completed_at IS NOT NULL AND elapsed_millis IS NOT NULL
        AND completed_at >= opened_at AND elapsed_millis >= 0)
);
CREATE INDEX attempt_questions_fastest_time_idx ON attempt_questions(question_id, elapsed_millis)
    WHERE completed_at IS NOT NULL AND selected <> '[]'::jsonb;
