package kr.skct.practice.exam;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;

/** Per-question review against docs/problems-classification.md; blank type is a reviewed unknown. */
public final class ReviewedQuestionClassifications {
    private record Key(String source, int number) {}
    public record Review(String subjectKey, String typeKey, String reason) {
        public QuestionClassifier.Classification classification() {
            return new QuestionClassifier.Classification(subjectKey, typeKey);
        }
    }
    private static final Map<Key, Review> REVIEWS = load();
    private ReviewedQuestionClassifications() {}

    public static Review find(String source, int number) { return REVIEWS.get(new Key(source, number)); }
    public static int size() { return REVIEWS.size(); }

    private static Map<Key, Review> load() {
        var reviews = new HashMap<Key, Review>();
        try (var reader = new BufferedReader(new InputStreamReader(new ClassPathResource(
                "classification/reviewed-questions.csv").getInputStream(), StandardCharsets.UTF_8))) {
            if (!"source_key,question_number,subject_key,type_key,reason".equals(reader.readLine())) {
                throw new IllegalStateException("Invalid classification review header");
            }
            for (String line; (line = reader.readLine()) != null;) {
                var columns = line.split(",", 5);
                if (columns.length != 5 || columns[4].isBlank()) throw new IllegalStateException("Invalid classification review row");
                int number = Integer.parseInt(columns[1]);
                var subject = QuestionTaxonomy.subject(number);
                String type = columns[3].isEmpty() ? null : columns[3];
                if (!subject.key().equals(columns[2]) || type != null && subject.types().stream().noneMatch(t -> t.key().equals(type))) {
                    throw new IllegalStateException("Classification review disagrees with taxonomy");
                }
                if (reviews.put(new Key(columns[0], number), new Review(columns[2], type, columns[4])) != null) {
                    throw new IllegalStateException("Duplicate classification review");
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot load reviewed classifications", exception);
        }
        return Map.copyOf(reviews);
    }
}
