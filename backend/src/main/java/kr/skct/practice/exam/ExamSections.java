package kr.skct.practice.exam;

import java.util.List;

public final class ExamSections {
    public static final int DURATION_MINUTES = 15;
    public static final int TOTAL_DURATION_MINUTES = 75;

    public record Definition(int number, String key, String name, int firstQuestion, int lastQuestion) {
        public boolean contains(int questionNumber) {
            return questionNumber >= firstQuestion && questionNumber <= lastQuestion;
        }
    }

    public static final List<Definition> ALL = List.of(
            new Definition(1, "verbal-comprehension", "언어이해", 1, 20),
            new Definition(2, "data-interpretation", "자료해석", 21, 40),
            new Definition(3, "creative-math", "창의수리", 41, 60),
            new Definition(4, "verbal-reasoning", "언어추리", 61, 80),
            new Definition(5, "sequence-reasoning", "수열추리", 81, 100));

    private ExamSections() {}

    public static Definition byNumber(int number) {
        if (number < 1 || number > ALL.size()) throw new IllegalArgumentException("지원하지 않는 시험 영역입니다.");
        return ALL.get(number - 1);
    }
}
