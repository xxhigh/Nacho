package kr.skct.practice.exam;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExamSectionsTest {
    @Test
    void mapsEveryTwentyQuestionsToOneTimedSection() {
        assertThat(ExamSections.ALL).extracting(ExamSections.Definition::name)
                .containsExactly("언어이해", "자료해석", "창의수리", "언어추리", "수열추리");
        assertThat(ExamSections.byNumber(1).contains(1)).isTrue();
        assertThat(ExamSections.byNumber(1).contains(20)).isTrue();
        assertThat(ExamSections.byNumber(1).contains(21)).isFalse();
        assertThat(ExamSections.byNumber(5).contains(81)).isTrue();
        assertThat(ExamSections.byNumber(5).contains(100)).isTrue();
        assertThat(ExamSections.DURATION_MINUTES).isEqualTo(15);
        assertThat(ExamSections.TOTAL_DURATION_MINUTES).isEqualTo(75);
    }
}
