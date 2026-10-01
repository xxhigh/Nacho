UPDATE questions q
SET public_content = jsonb_set(
        jsonb_set(q.public_content, '{question,text}', to_jsonb($question_text$
1~9까지의 숫자 중 중복되지 않는 4개의 숫자를 사용하여 네 자리 비밀번호를 만들었다. 비밀번호에 대한 정보가 다음 <조건>과 같을 때, 비밀번호는?

<조건>
㉠ 일의 자리 숫자는 1 또는 5이다.
㉡ 십의 자리 숫자와 천의 자리 숫자의 곱은 16이다.
㉢ 백의 자리 숫자와 천의 자리 숫자의 합은 11이다.
㉣ 백의 자리 숫자는 비밀번호 4개의 숫자 중 두 번째로 작은 숫자이다.
$question_text$::text)),
        '{question,html}', to_jsonb($question_html$<p>1~9까지의 숫자 중 중복되지 않는 4개의 숫자를 사용하여 네 자리 비밀번호를 만들었다. 비밀번호에 대한 정보가 다음 &lt;조건&gt;과 같을 때, 비밀번호는?</p><p>&lt;조건&gt;</p><div>㉠ 일의 자리 숫자는 1 또는 5이다.<br>㉡ 십의 자리 숫자와 천의 자리 숫자의 곱은 16이다.<br>㉢ 백의 자리 숫자와 천의 자리 숫자의 합은 11이다.<br>㉣ 백의 자리 숫자는 비밀번호 4개의 숫자 중 두 번째로 작은 숫자이다.</div>$question_html$::text)),
    source_record = jsonb_set(
        jsonb_set(q.source_record, '{question,text}', to_jsonb($question_text$
1~9까지의 숫자 중 중복되지 않는 4개의 숫자를 사용하여 네 자리 비밀번호를 만들었다. 비밀번호에 대한 정보가 다음 <조건>과 같을 때, 비밀번호는?

<조건>
㉠ 일의 자리 숫자는 1 또는 5이다.
㉡ 십의 자리 숫자와 천의 자리 숫자의 곱은 16이다.
㉢ 백의 자리 숫자와 천의 자리 숫자의 합은 11이다.
㉣ 백의 자리 숫자는 비밀번호 4개의 숫자 중 두 번째로 작은 숫자이다.
$question_text$::text)),
        '{question,html}', to_jsonb($question_html$<p>1~9까지의 숫자 중 중복되지 않는 4개의 숫자를 사용하여 네 자리 비밀번호를 만들었다. 비밀번호에 대한 정보가 다음 &lt;조건&gt;과 같을 때, 비밀번호는?</p><p>&lt;조건&gt;</p><div>㉠ 일의 자리 숫자는 1 또는 5이다.<br>㉡ 십의 자리 숫자와 천의 자리 숫자의 곱은 16이다.<br>㉢ 백의 자리 숫자와 천의 자리 숫자의 합은 11이다.<br>㉣ 백의 자리 숫자는 비밀번호 4개의 숫자 중 두 번째로 작은 숫자이다.</div>$question_html$::text))
FROM exams e
WHERE q.exam_id = e.id
  AND e.source_key = '2024_하_2'
  AND q.question_number = 75;
