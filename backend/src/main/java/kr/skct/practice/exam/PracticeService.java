package kr.skct.practice.exam;

import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class PracticeService {
    public record TypeOption(String key, String name, int count) {}
    public record SubjectOption(String key, String name, int count, int unclassifiedCount, List<TypeOption> types) {}
    private record Count(String subjectKey, String typeKey, int count) {}

    private final JdbcClient jdbc;

    public PracticeService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public List<SubjectOption> catalog() {
        var counts = jdbc.sql("""
                SELECT subject_key, question_type_key, count(*)::integer AS count
                FROM questions WHERE ready
                GROUP BY subject_key, question_type_key
                """).query((rs, n) -> new Count(rs.getString("subject_key"), rs.getString("question_type_key"),
                        rs.getInt("count"))).list();
        return QuestionTaxonomy.SUBJECTS.stream().map(subject -> {
            int total = counts.stream().filter(value -> subject.key().equals(value.subjectKey()))
                    .mapToInt(Count::count).sum();
            int unclassified = counts.stream().filter(value -> subject.key().equals(value.subjectKey()) && value.typeKey() == null)
                    .mapToInt(Count::count).sum();
            var types = new ArrayList<>(subject.types().stream().map(type -> new TypeOption(type.key(), type.name(),
                    counts.stream().filter(value -> subject.key().equals(value.subjectKey()) && type.key().equals(value.typeKey()))
                            .mapToInt(Count::count).sum())).toList());
            if (!subject.types().isEmpty() && unclassified > 0) {
                types.add(new TypeOption(QuestionTaxonomy.UNCLASSIFIED_TYPE_KEY, "미분류", unclassified));
            }
            return new SubjectOption(subject.key(), subject.name(), total, unclassified, types);
        }).toList();
    }
}
