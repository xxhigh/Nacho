-- Unify both automatic and manually assigned counting/probability categories.
UPDATE questions SET question_type_key = 'counting-probability'
WHERE subject_key = 'creative-math' AND question_type_key IN ('counting', 'probability');
UPDATE attempts SET practice_type_key = 'counting-probability'
WHERE practice_subject_key = 'creative-math' AND practice_type_key IN ('counting', 'probability');

-- 38 previously unclassified questions reviewed from their statements and solutions.
-- Arithmetic includes basic quantities, ages, scores, divisibility and simple equations.
-- Only unclassified rows are changed; assignments made in the meantime are preserved.
WITH reviewed(source_key, question_number) AS (VALUES
    ('2026_상_2', 42),
    ('2026_상_2', 49),
    ('2026_상_1', 51),
    ('2026_상_1', 52),
    ('2026_상_1', 55),
    ('2025_하_3', 45),
    ('2025_하_3', 57),
    ('2025_하_3', 58),
    ('2025_하_3', 59),
    ('2025_상_3', 44),
    ('2025_상_3', 45),
    ('2025_상_3', 57),
    ('2025_상_3', 58),
    ('2025_상_3', 60),
    ('2025_하_2', 42),
    ('2025_하_2', 55),
    ('2025_하_2', 58),
    ('2025_상_2', 43),
    ('2025_상_2', 44),
    ('2025_상_2', 45),
    ('2025_상_2', 51),
    ('2025_상_2', 59),
    ('2025_상_2', 60),
    ('2025_하_1', 52),
    ('2025_하_1', 55),
    ('2025_하_1', 56),
    ('2025_하_1', 60),
    ('2025_상_1', 41),
    ('2025_상_1', 47),
    ('2025_상_1', 53),
    ('2025_상_1', 55),
    ('2024_하_3', 43),
    ('2024_하_3', 59),
    ('2024_하_3', 60),
    ('2024_하_2', 49),
    ('2024_하_1', 44),
    ('2024_하_1', 50),
    ('2024_하_1', 58)
)
UPDATE questions q SET question_type_key = 'arithmetic', classification_source = 'MANUAL'
FROM exams e, reviewed r
WHERE q.exam_id = e.id AND e.source_key = r.source_key
  AND q.question_number = r.question_number AND q.subject_key = 'creative-math'
  AND q.ready AND q.question_type_key IS NULL;
