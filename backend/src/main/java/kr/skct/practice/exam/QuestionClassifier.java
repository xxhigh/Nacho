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
    private record Row(java.util.UUID id, int number, String question, String passage, String explanation) {}

    public QuestionClassifier(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override
    public void run(ApplicationArguments args) {
        var rows = jdbc.sql("""
                SELECT id, question_number, public_content->'question'->>'text' AS question,
                       public_content->'passage'->>'text' AS passage,
                       review_content->'explanation'->>'text' AS explanation
                FROM questions WHERE classification_source = 'AUTO'
                """).query((rs, n) -> new Row(rs.getObject("id", java.util.UUID.class),
                        rs.getInt("question_number"), rs.getString("question"),
                        rs.getString("passage"), rs.getString("explanation"))).list();
        for (var row : rows) {
            var result = classify(row.number(), row.question(), row.passage(), row.explanation());
            jdbc.sql("UPDATE questions SET subject_key = :subject, question_type_key = :type WHERE id = :id")
                    .param("subject", result.subjectKey()).param("type", result.typeKey()).param("id", row.id()).update();
        }
    }

    public static Classification classify(int number, String question, String passage, String explanation) {
        // Solution vocabulary (e.g. 명제/순서) must not redefine a reasoning problem's structure.
        String statement = java.util.Objects.toString(question, "") + " " + java.util.Objects.toString(passage, "");
        return classify(number, QuestionTaxonomy.subject(number).key().equals("verbal-reasoning")
                ? statement : statement + " " + java.util.Objects.toString(explanation, ""));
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
        if (has(text, "확률", "경우의 수", "몇 가지")) return "counting-probability";
        if (has(text, "농도", "소금물", "설탕물", "용액", "합금", "비는", "비가", "비율")) return "concentration-ratio";
        if (has(text, "원가", "이익", "정가", "할인", "판매액", "입장료", "가격")) return "cost-profit";
        if (has(text, "작업", "일률", "수도꼭지", "호스", "수조", "물통을 가득")) return "work-rate";
        if (has(text, "속력", "시속", "거리", "열차", "기차", "터널", "다리", "왕복")) return "distance-speed-time";
        // Generic words such as 계산/나머지 also occur in work-rate and cost questions.
        // Use specific arithmetic signals; reviewed word problems are assigned manually.
        if (has(text, "사칙연산", "덧셈", "뺄셈", "곱셈", "나눗셈", "공약수", "공배수", "자연수", "나누어떨어", "나이", "연차", "객관식", "주관식")) return "arithmetic";
        return null;
    }

    private static String verbalReasoning(String text) {
        if (has(text, "거짓을 말", "참을 말", "참인 진술", "거짓인 진술", "만 거짓을", "진술들은 모두 거짓")) return "truth-game";
        if (has(text, "전제가 모두 참", "제시된 전제", "<전제>", "명제")) return "proposition";
        // Multiple independently assigned attributes, or quantitative relationships.
        if (has(text, "총합", "비밀번호", "스티커의 개수", "앞면 횟수", "vip", "경로")
                || has(text, "등수") && has(text, "나이")
                || has(text, "학교") && has(text, "학년")
                || has(text, "학년") && has(text, "학점")
                || has(text, "직급", "사원이 2명") && has(text, "출장")
                || has(text, "성별", "남자", "여자") && has(text, "나이")
                || has(text, "직원은") && has(text, "도착")
                || has(text, "참석 여부") && has(text, "팀")) return "information-organization";
        if (has(text, "원탁", "좌석", "호실", "층", "바로 왼쪽", "바로 오른쪽")) return "seating";
        if (has(text, "수강", "참석 여부", "회식에 참석", "진료 여부", "영업 여부", "일부만", "일부를")) return "ox-filling";
        if (has(text, "요일", "주차", "월에", "월 중")) return "table";
        if (has(text, "순위", "등수", "도착 순서", "배송 순서", "방문 순서", "나온 순서", "면접 순서", "키가", "키는", "높은 점수", "대기 번호", "줄을", "일렬로 서", "순서대로", "차례로 방문")) return "ordering";
        if (has(text, "각각", "나누어", "팀에 배치", "팀을 나누", "조로 나누", "조에", "배치되")
                && has(text, "중 하나", "중 어느", "중 서로 다른", "한 가지", "한 종류", "중 한", "하나씩", "팀", "조로", "조에")) return "table";
        return null;
    }

    private static boolean has(String text, String... needles) {
        for (String needle : needles) if (text.contains(needle)) return true;
        return false;
    }
}
