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
    void leavesImageOnlySequenceTypesUnclassified() {
        var classification = QuestionClassifier.classify(81, "다음 수들이 일정한 규칙을 따를 때 빈칸은?");
        assertThat(classification.subjectKey()).isEqualTo("sequence-reasoning");
        assertThat(classification.typeKey()).isNull();
        assertThat(QuestionTaxonomy.subject("sequence-reasoning").types()).isEmpty();
    }
}
