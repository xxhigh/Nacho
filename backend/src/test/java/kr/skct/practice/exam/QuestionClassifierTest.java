package kr.skct.practice.exam;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class QuestionClassifierTest {
    @Test
    void classifiesSubjectsAndReliableTextTypes() {
        assertThat(QuestionClassifier.classify(1, "다음 글의 주제로 가장 적절한 것은?").typeKey()).isEqualTo("topic");
        assertThat(QuestionClassifier.classify(8, "문맥에 맞게 순서대로 배열한 것은?").typeKey()).isEqualTo("paragraph-order");
        assertThat(QuestionClassifier.classify(30, "C센터의 가장 큰 해와 작은 해의 비중 차이는?").typeKey()).isEqualTo("direct-calculation");
        assertThat(QuestionClassifier.classify(43, "열차의 속력이 25m/s일 때 걸리는 시간은?").typeKey()).isEqualTo("distance-speed-time");
        assertThat(QuestionClassifier.classify(65, "한 명만 거짓을 말하고 나머지는 참을 말한다.").typeKey()).isEqualTo("truth-game");
    }

    @Test
    void mergesCountingAndProbabilityAndClassifiesSpecificArithmeticSignals() {
        var subject = QuestionTaxonomy.subject("creative-math");
        assertThat(subject.types()).extracting(QuestionTaxonomy.Type::name)
                .contains("경우의 수와 확률", "사칙연산").doesNotContain("경우의 수", "확률");
        assertThat(QuestionClassifier.classify(41, "주사위를 던질 때 합이 7일 확률은?").typeKey()).isEqualTo("counting-probability");
        assertThat(QuestionClassifier.classify(41, "자연수를 고르는 경우의 수").typeKey()).isEqualTo("counting-probability");
        assertThat(QuestionTaxonomy.type(subject, "probability").key()).isEqualTo("counting-probability");
        assertThat(QuestionTaxonomy.type(subject, "counting").key()).isEqualTo("counting-probability");
        for (String text : new String[]{"사칙연산의 결과", "150 이하의 자연수를 4로 나누면", "10, 8, 12의 최소 공배수", "아버지와 아들의 나이", "객관식과 주관식 점수"}) {
            assertThat(QuestionClassifier.classify(41, text).typeKey()).as(text).isEqualTo("arithmetic");
        }
        assertThat(QuestionClassifier.classify(41, "소금물의 농도를 곱셈으로 계산한다").typeKey()).isEqualTo("concentration-ratio");
        assertThat(QuestionClassifier.classify(41, "A가 혼자 하면 10일, B와 함께 작업하면 며칠인지 계산한다").typeKey()).isEqualTo("work-rate");
        assertThat(QuestionClassifier.classify(41, "다음 그림의 도형 면적을 계산한다").typeKey()).isNull();
    }

    @Test
    void usesTheSevenReviewedReasoningTypesAndKeepsSolutionsOutOfClassification() {
        var subject = QuestionTaxonomy.subject("verbal-reasoning");
        assertThat(subject.types()).extracting(QuestionTaxonomy.Type::name)
                .containsExactly("명제추리", "줄 세우기", "테이블", "O, X 채우기", "자리배치", "정보정리", "진실게임");
        String[][] examples = {
                {"제시된 전제가 모두 참일 때 결론은?", "proposition"},
                {"팀이 서로 다른 순위를 받았다", "ordering"},
                {"A~F는 서로 다른 요일에 발표한다", "ordering"},
                {"5개 강의 중 일부를 수강한다", "ox-filling"},
                {"원탁의 바로 왼쪽에 앉은 사람", "table"},
                {"2행 3열 좌석에 앉은 사람", "seating"},
                {"5층 건물의 층에 배치한다", "ordering"},
                {"학교와 학년이 서로 다르다", "information-organization"},
                {"참인 진술과 거짓인 진술을 1개씩 했다", "truth-game"},
                {"불참한 사람만 거짓을 말한다", "truth-game"},
                {"좌석 번호와 VIP 여부를 함께 정한다", "information-organization"},
                {"등수와 나이를 짝지은 것은", "information-organization"},
                {"앞면 횟수의 총합은", "information-organization"},
                {"각각 세 가지 중 한 가지 역할만을 맡았다", "information-organization"}
        };
        for (var example : examples) {
            assertThat(QuestionClassifier.classify(61, example[0], "", "명제와 순서로 풀이한다").typeKey())
                    .as(example[0]).isEqualTo(example[1]);
        }
        assertThat(QuestionClassifier.classify(61, "다음 그림의 조건", "", "명제를 정리하면").typeKey()).isNull();
        assertThat(QuestionClassifier.classify(1, "다음 글", "", "글의 주제로 적절한 것").typeKey()).isNull();
        assertThat(QuestionTaxonomy.type(subject, "bundling").key()).isEqualTo("ox-filling");
        assertThat(QuestionTaxonomy.type(subject, "grouping").key()).isEqualTo("information-organization");
        assertThat(QuestionTaxonomy.type(subject, "matching").key()).isEqualTo("information-organization");
        assertThat(QuestionTaxonomy.type(subject, "connecting").key()).isEqualTo("information-organization");
    }

    @Test
    void matchesTheAuthoritativeComprehensionAndSequenceDefinitions() {
        assertThat(QuestionTaxonomy.subject("verbal-comprehension").types()).extracting(QuestionTaxonomy.Type::name)
                .containsExactly("주제 파악", "일치‧불일치", "추론", "빈칸 채우기", "문단 배열", "비판 및 평가", "사례 판단", "서술 방식");
        assertThat(QuestionClassifier.classify(1, "다음 글의 제목으로 가장 적절한 것은?").typeKey()).isEqualTo("topic");
        assertThat(QuestionClassifier.classify(1, "다음 글의 빈칸에 들어갈 문장").typeKey()).isEqualTo("blank-filling");
        assertThat(QuestionClassifier.classify(1, "다음 글의 서술 방법").typeKey()).isEqualTo("discourse-structure");
        assertThat(QuestionClassifier.classify(1, "다음 글에서 문장이 들어갈 위치").typeKey()).isEqualTo("paragraph-order");
        assertThat(QuestionClassifier.classify(1, "이론에 부합하는 사례를 골라 빈칸을 채우시오").typeKey()).isEqualTo("example-selection");
        assertThat(QuestionClassifier.classify(81, "빈칸은?", "", "공차가 3인 등차수열 규칙").typeKey()).isEqualTo("arithmetic-geometric");
        assertThat(QuestionClassifier.classify(81, "빈칸은?", "", "계차가 2씩 증가하는 규칙").typeKey()).isEqualTo("various-sequences");
        assertThat(QuestionClassifier.classify(81, "빈칸은?", "", "곱하는 분수의 분모가 1씩 커지는 규칙").typeKey()).isEqualTo("special-sequence");
        assertThat(QuestionClassifier.classify(81, "도형 내부 숫자", "", "도형 내부 곱셈 규칙").typeKey()).isNull();
    }

    @Test
    void reviewInventoryHasAllElevenExamsAndRecordsOnlyUnsupportedDiagramsAsUnknown() {
        assertThat(ReviewedQuestionClassifications.size()).isEqualTo(1100);
        int unknown = 0;
        for (String source : new String[]{"2024_하_1", "2024_하_2", "2024_하_3", "2025_상_1", "2025_상_2", "2025_상_3", "2025_하_1", "2025_하_2", "2025_하_3", "2026_상_1", "2026_상_2"}) {
            for (int number = 1; number <= 100; number++) {
                var review = ReviewedQuestionClassifications.find(source, number);
                assertThat(review).as(source + "/" + number).isNotNull();
                assertThat(review.subjectKey()).isEqualTo(QuestionTaxonomy.subject(number).key());
                assertThat(review.reason()).isNotBlank();
                if (review.typeKey() == null) {
                    unknown++;
                    assertThat(review.subjectKey()).isEqualTo("sequence-reasoning");
                    assertThat(review.reason()).contains("도형 내부");
                }
            }
        }
        assertThat(unknown).isEqualTo(11);
        assertThat(ReviewedQuestionClassifications.find("2025_하_3", 66).typeKey()).isEqualTo("table");
        assertThat(ReviewedQuestionClassifications.find("2025_상_3", 63).typeKey()).isEqualTo("seating");
        assertThat(ReviewedQuestionClassifications.find("2026_상_2", 69).typeKey()).isEqualTo("ordering");
        assertThat(ReviewedQuestionClassifications.find("2025_상_3", 43).typeKey()).isEqualTo("arithmetic");
        assertThat(ReviewedQuestionClassifications.find("2025_상_3", 55).typeKey()).isEqualTo("concentration-ratio");
        assertThat(ReviewedQuestionClassifications.find("2026_상_2", 99).typeKey()).isEqualTo("arithmetic-geometric");
        assertThat(ReviewedQuestionClassifications.find("new-exam", 81)).isNull();
    }

    @Test
    void leavesImageOnlySequenceTypesUnclassified() {
        var classification = QuestionClassifier.classify(81, "다음 수들이 일정한 규칙을 따를 때 빈칸은?");
        assertThat(classification.subjectKey()).isEqualTo("sequence-reasoning");
        assertThat(classification.typeKey()).isNull();
        assertThat(QuestionTaxonomy.subject("sequence-reasoning").types()).hasSize(3);
    }
}
