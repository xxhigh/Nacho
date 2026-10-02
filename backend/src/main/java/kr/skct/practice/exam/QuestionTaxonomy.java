package kr.skct.practice.exam;

import java.util.List;
import java.util.Map;

public final class QuestionTaxonomy {
    public static final String UNCLASSIFIED_TYPE_KEY = "unclassified";

    public record Type(String key, String name) {}
    public record Subject(String key, String name, int firstQuestion, int lastQuestion, List<Type> types) {}

    public static final List<Subject> SUBJECTS = List.of(
            new Subject("verbal-comprehension", "언어이해", 1, 20, List.of(
                    new Type("topic", "주제 파악"), new Type("consistency", "일치‧불일치"),
                    new Type("inference", "추론"), new Type("blank-filling", "빈칸 채우기"),
                    new Type("paragraph-order", "문단 배열"), new Type("critique", "비판 및 평가"),
                    new Type("example-selection", "사례 판단"), new Type("discourse-structure", "서술 방식"))),
            new Subject("data-interpretation", "자료해석", 21, 40, List.of(
                    new Type("statement-judgment", "자료이해"), new Type("direct-calculation", "자료계산"))),
            new Subject("creative-math", "창의수리", 41, 60, List.of(
                    new Type("arithmetic", "사칙연산"), new Type("distance-speed-time", "거리‧속력‧시간"),
                    new Type("concentration-ratio", "농도와 비율"), new Type("counting-probability", "경우의 수와 확률"),
                    new Type("work-rate", "작업량"), new Type("cost-profit", "비용"))),
            new Subject("verbal-reasoning", "언어추리", 61, 80, List.of(
                    new Type("proposition", "명제추리"), new Type("ordering", "줄 세우기"),
                    new Type("table", "테이블"), new Type("ox-filling", "O, X 채우기"),
                    new Type("seating", "자리배치"), new Type("information-organization", "정보정리"),
                    new Type("truth-game", "진실게임"))),
            new Subject("sequence-reasoning", "수열추리", 81, 100, List.of(
                    new Type("arithmetic-geometric", "등차‧등비 수열"),
                    new Type("various-sequences", "여러 가지 수열"),
                    new Type("special-sequence", "특수한 규칙 수열"))));

    private static final Map<String, Subject> BY_KEY = SUBJECTS.stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(Subject::key, value -> value));

    private QuestionTaxonomy() {}

    public static Subject subject(String key) { return BY_KEY.get(key); }
    public static Subject subject(int questionNumber) {
        return SUBJECTS.stream().filter(value -> questionNumber >= value.firstQuestion() && questionNumber <= value.lastQuestion())
                .findFirst().orElseThrow(() -> new IllegalArgumentException("지원하지 않는 문항 번호입니다."));
    }
    public static Type type(Subject subject, String key) {
        if (subject == null) return null;
        String resolvedKey = subject.key().equals("creative-math") && ("counting".equals(key) || "probability".equals(key))
                ? "counting-probability" : key;
        if (subject.key().equals("verbal-reasoning") && key != null) {
            resolvedKey = switch (key) {
                case "bundling" -> "ox-filling";
                case "grouping", "matching" -> "information-organization";
                case "connecting" -> "information-organization";
                default -> key;
            };
        }
        if (subject.key().equals("verbal-comprehension") && key != null) {
            resolvedKey = switch (key) {
                case "title" -> "topic";
                case "sentence-insertion" -> "paragraph-order";
                default -> key;
            };
        }
        String canonicalKey = resolvedKey;
        return subject.types().stream().filter(value -> value.key().equals(canonicalKey)).findFirst().orElse(null);
    }
}
