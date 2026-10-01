package kr.skct.practice.exam;

import java.util.Locale;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

@Component
@Order(100)
public class QuestionClassifier implements ApplicationRunner {
    private final JdbcClient jdbc;

    public record Classification(String subjectKey, String typeKey) {}
    private record Row(java.util.UUID id, int number, String text) {}

    public QuestionClassifier(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override
    public void run(ApplicationArguments args) {
        var rows = jdbc.sql("""
                SELECT id, question_number, concat_ws(' ', public_content->'question'->>'text',
                       public_content->'passage'->>'text', review_content->'explanation'->>'text') AS text
                FROM questions WHERE classification_source = 'AUTO'
                """).query((rs, n) -> new Row(rs.getObject("id", java.util.UUID.class),
                        rs.getInt("question_number"), rs.getString("text"))).list();
        for (var row : rows) {
            var result = classify(row.number(), row.text());
            jdbc.sql("UPDATE questions SET subject_key = :subject, question_type_key = :type WHERE id = :id")
                    .param("subject", result.subjectKey()).param("type", result.typeKey()).param("id", row.id()).update();
        }
    }

    public static Classification classify(int number, String rawText) {
        String text = rawText == null ? "" : rawText.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        var subject = QuestionTaxonomy.subject(number);
        String type = switch (subject.key()) {
            case "verbal-comprehension" -> verbalComprehension(text);
            case "data-interpretation" -> dataInterpretation(text);
            case "creative-math" -> creativeMath(text);
            case "verbal-reasoning" -> verbalReasoning(text);
            // 수열의 실제 값이 이미지에만 있어 DB 텍스트만으로는 신뢰성 있는 자동 분류가 불가능하다.
            case "sequence-reasoning" -> null;
            default -> null;
        };
        return new Classification(subject.key(), type);
    }

    private static String verbalComprehension(String text) {
        if (has(text, "제목으로")) return "title";
        if (has(text, "주제로", "중심 내용", "말하고자 하는")) return "topic";
        if (has(text, "순서대로 배열")) return "paragraph-order";
        if (has(text, "문장이 들어갈", "내용이 들어가기에", "들어갈 위치")) return "sentence-insertion";
        if (has(text, "사례")) return "example-selection";
        if (has(text, "비판", "반박", "반응")) return "critique";
        if (has(text, "추론")) return "inference";
        if (has(text, "일치", "이해한 내용", "서술 방법", "서술방법", "부합")) return "consistency";
        return null;
    }

    private static String dataInterpretation(String text) {
        if (has(text, "이에 대한 설명", "옳은 것만", "옳지 않은 것만")) return "statement-judgment";
        if (has(text, "얼마", "비중 차이", "증가율은", "감소율은", "몇 배")) return "direct-calculation";
        return null;
    }

    private static String creativeMath(String text) {
        if (has(text, "확률")) return "probability";
        if (has(text, "경우의 수", "몇 가지")) return "counting";
        if (has(text, "농도", "소금물", "설탕물", "용액", "합금", "비는", "비가", "비율")) return "concentration-ratio";
        if (has(text, "원가", "이익", "정가", "할인", "판매액", "입장료", "가격")) return "cost-profit";
        if (has(text, "작업", "일률", "수도꼭지", "호스", "수조", "물통을 가득")) return "work-rate";
        if (has(text, "속력", "시속", "거리", "열차", "기차", "터널", "다리", "왕복")) return "distance-speed-time";
        return null;
    }

    private static String verbalReasoning(String text) {
        if (has(text, "전제가 모두 참", "제시된 전제", "명제")) return "proposition";
        if (has(text, "거짓을 말", "참을 말", "참인 진술", "거짓인 진술")) return "truth-game";
        if (has(text, "그룹", "조로 나누", "조에 편성", "팀에 배치", "팀으로")) return "grouping";
        if (has(text, "짝", "묶", "일부를", "참석 여부", "수강")) return "bundling";
        if (has(text, "연결", "경로", "이어")) return "connecting";
        if (has(text, "각각") && has(text, "중 어느", "하나씩")) return "matching";
        if (has(text, "순서", "요일", "순위", "층", "좌석", "일렬", "줄을", "방문", "번째")) return "ordering";
        return null;
    }

    private static boolean has(String text, String... needles) {
        for (String needle : needles) if (text.contains(needle)) return true;
        return false;
    }
}
