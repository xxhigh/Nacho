CREATE TABLE exams (
    id UUID PRIMARY KEY,
    source_key TEXT NOT NULL UNIQUE,
    title TEXT NOT NULL,
    duration_minutes INTEGER NOT NULL CHECK (duration_minutes > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE media (
    id UUID PRIMARY KEY,
    storage_key TEXT NOT NULL UNIQUE,
    content_type TEXT NOT NULL,
    byte_size BIGINT NOT NULL CHECK (byte_size > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE questions (
    id UUID PRIMARY KEY,
    exam_id UUID NOT NULL REFERENCES exams(id),
    question_number INTEGER NOT NULL CHECK (question_number > 0),
    public_content JSONB NOT NULL,
    answers JSONB NOT NULL,
    review_content JSONB NOT NULL,
    source_record JSONB NOT NULL,
    ready BOOLEAN NOT NULL,
    issues JSONB NOT NULL,
    UNIQUE (exam_id, question_number)
);
CREATE INDEX questions_exam_idx ON questions(exam_id, question_number);

CREATE TABLE attempts (
    id UUID PRIMARY KEY,
    exam_id UUID NOT NULL REFERENCES exams(id),
    token_hash TEXT NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    deadline_at TIMESTAMPTZ NOT NULL,
    submitted_at TIMESTAMPTZ,
    score INTEGER,
    CHECK (deadline_at > started_at)
);

-- 응시 시점의 문항을 복사하므로 재가져오기가 진행 중인 시험/결과를 바꾸지 않습니다.
CREATE TABLE attempt_questions (
    attempt_id UUID NOT NULL REFERENCES attempts(id),
    question_id UUID NOT NULL,
    question_number INTEGER NOT NULL,
    public_content JSONB NOT NULL,
    answers JSONB NOT NULL,
    review_content JSONB NOT NULL,
    selected JSONB NOT NULL DEFAULT '[]',
    flagged BOOLEAN NOT NULL DEFAULT false,
    PRIMARY KEY (attempt_id, question_id)
);
