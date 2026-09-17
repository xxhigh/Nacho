package kr.skct.practice.exam;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class ExamService {
    private final JdbcClient jdbc;

    public record Exam(UUID id, String title, String sourceKey, int durationMinutes, int questionCount, int reviewCount) {}

    public ExamService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public List<Exam> list() {
        return jdbc.sql("""
                SELECT e.id, e.title, e.source_key, e.duration_minutes,
                       count(q.id) FILTER (WHERE q.ready)::integer AS question_count,
                       count(q.id) FILTER (WHERE NOT q.ready)::integer AS review_count
                FROM exams e LEFT JOIN questions q ON q.exam_id = e.id
                GROUP BY e.id ORDER BY e.source_key DESC
                """).query(Exam.class).list();
    }
}

