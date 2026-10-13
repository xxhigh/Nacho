ALTER TABLE attempt_questions ADD COLUMN paused_millis BIGINT NOT NULL DEFAULT 0 CHECK (paused_millis >= 0);

ALTER TABLE attempts
    ADD COLUMN review_question_id UUID,
    ADD COLUMN review_opened_at TIMESTAMPTZ;

ALTER TABLE attempts ADD CONSTRAINT attempts_review_pause_check CHECK (
    (review_question_id IS NULL) = (review_opened_at IS NULL)
);
