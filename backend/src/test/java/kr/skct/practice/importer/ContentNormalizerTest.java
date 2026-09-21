package kr.skct.practice.importer;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import kr.skct.practice.common.Json;
import kr.skct.practice.storage.MediaService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContentNormalizerTest {
    @TempDir Path directory;

    @Test
    void removesExecutableHtmlAndQuarantinesMissingQuestionImages() throws Exception {
        var normalizer = new ContentNormalizer(mock(MediaService.class));
        var source = Json.read("""
                {"schema_version":2,"question_number":1,"complete":true,"metadata_complete":true,
                 "question":{"html":"<script>alert(1)</script><p onclick='bad()'>문제</p><img src='file:///secret.png'>",
                    "images":[{"url":"file:///secret.png","file":null}]},
                 "choices":[{"number":1,"html":"정답"},{"number":2,"html":"오답"}],"answer":1}
                """);
        var result = normalizer.normalize(source, directory, 1);
        assertThat(result.content().question().html()).contains("문제").doesNotContain("script", "onclick", "file:", "img");
        assertThat(result.issues()).isNotEmpty();
        assertThat(result.answers()).containsExactly(1);
    }

    @Test
    void ignoresStaleEditorImagesWhenExplanationHasCompleteText() throws Exception {
        var normalizer = new ContentNormalizer(mock(MediaService.class));
        var source = Json.read("""
                {"schema_version":2,"question_number":1,"complete":true,"metadata_complete":true,
                 "question":{"html":"<p>텍스트형 문제</p>"},
                 "choices":[{"number":1,"html":"정답"},{"number":2,"html":"오답"}],"answer":1,
                 "explanation":{"text":"x = 3이므로 정답은 1번이다.",
                   "html":"<p><span class='math-inline'>x = 3</span>이므로 정답은 1번이다.</p><img src='file:///C:/Temp/equation.gif'>",
                   "images":[{"url":"file:///C:/Temp/equation.gif","file":null}]}}
                """);
        var result = normalizer.normalize(source, directory, 1);
        assertThat(result.issues()).isEmpty();
        assertThat(result.review().explanation().html()).contains("x = 3", "정답은 1번").doesNotContain("img", "file:");
    }

    @Test
    void detectsInvalidAnswersAndPreservesMath() throws Exception {
        var normalizer = new ContentNormalizer(mock(MediaService.class));
        var result = normalizer.normalize(Json.read("""
                {"schema_version":2,"question_number":1,"complete":true,"metadata_complete":true,
                 "question":{"html":"<p>x<sup>2</sup></p><math><mfrac><mn>1</mn><mn>2</mn></mfrac></math>"},
                 "choices":[{"number":1,"html":"하나"},{"number":2,"html":"둘"}],"answer":9}
                """), directory, 1);
        assertThat(result.issues()).contains("유효한 정답 없음");
        assertThat(result.content().question().html()).contains("<sup>2</sup>", "<mfrac>");
    }

    @Test
    void preservesOnlySupportedMathSpanClassesInChoices() throws Exception {
        var normalizer = new ContentNormalizer(mock(MediaService.class));
        var result = normalizer.normalize(Json.read("""
                {"schema_version":2,"question_number":1,"complete":true,"metadata_complete":true,
                 "question":{"html":"<p>분수를 고르세요.</p>"},
                 "choices":[
                   {"number":1,"html":"<p>2<span class='math-inline extra'>\\\\dfrac{3}{13}</span></p>"},
                   {"number":2,"html":"<span class='primary'>일반 텍스트</span>"}],"answer":1}
                """), directory, 1);

        assertThat(result.content().choices().getFirst().content().html())
                .contains("class=\"math-inline\"", "\\dfrac{3}{13}")
                .doesNotContain("extra");
        assertThat(result.content().choices().get(1).content().html()).doesNotContain("class=");
    }
}
