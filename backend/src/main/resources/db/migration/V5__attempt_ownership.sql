ALTER TABLE attempts
    ADD COLUMN user_id UUID REFERENCES users(id);

CREATE INDEX attempts_user_started_idx ON attempts(user_id, started_at DESC)
    WHERE user_id IS NOT NULL;
