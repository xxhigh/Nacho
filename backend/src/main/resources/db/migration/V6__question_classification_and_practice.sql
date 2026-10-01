ALTER TABLE questions
    ADD COLUMN subject_key TEXT,
    ADD COLUMN question_type_key TEXT,
    ADD COLUMN classification_source TEXT NOT NULL DEFAULT 'AUTO';

UPDATE questions SET subject_key = CASE
    WHEN question_number BETWEEN 1 AND 20 THEN 'verbal-comprehension'
    WHEN question_number BETWEEN 21 AND 40 THEN 'data-interpretation'
    WHEN question_number BETWEEN 41 AND 60 THEN 'creative-math'
    WHEN question_number BETWEEN 61 AND 80 THEN 'verbal-reasoning'
    WHEN question_number BETWEEN 81 AND 100 THEN 'sequence-reasoning'
END;

ALTER TABLE questions ALTER COLUMN subject_key SET NOT NULL;
ALTER TABLE questions ADD CONSTRAINT questions_subject_key_check CHECK (subject_key IN (
    'verbal-comprehension', 'data-interpretation', 'creative-math',
    'verbal-reasoning', 'sequence-reasoning'
));
ALTER TABLE questions ADD CONSTRAINT questions_classification_source_check
    CHECK (classification_source IN ('AUTO', 'MANUAL'));
CREATE INDEX questions_classification_idx
    ON questions(subject_key, question_type_key) WHERE ready;

ALTER TABLE attempts ALTER COLUMN exam_id DROP NOT NULL;
ALTER TABLE attempts
    ADD COLUMN attempt_mode TEXT NOT NULL DEFAULT 'EXAM',
    ADD COLUMN practice_title TEXT,
    ADD COLUMN practice_subject_key TEXT,
    ADD COLUMN practice_type_key TEXT;
ALTER TABLE attempts ADD CONSTRAINT attempts_mode_check CHECK (attempt_mode IN ('EXAM', 'PRACTICE'));
ALTER TABLE attempts ADD CONSTRAINT attempts_origin_check CHECK (
    (attempt_mode = 'EXAM' AND exam_id IS NOT NULL AND practice_title IS NULL)
    OR
    (attempt_mode = 'PRACTICE' AND exam_id IS NULL AND practice_title IS NOT NULL AND practice_subject_key IS NOT NULL)
);

ALTER TABLE attempt_questions
    ADD COLUMN source_question_number INTEGER,
    ADD COLUMN source_exam_title TEXT;

UPDATE attempt_questions aq
SET source_question_number = aq.question_number,
    source_exam_title = e.title
FROM attempts a JOIN exams e ON e.id = a.exam_id
WHERE aq.attempt_id = a.id;
