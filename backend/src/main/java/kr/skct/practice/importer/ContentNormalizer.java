package kr.skct.practice.importer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.skct.practice.storage.MediaService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
public class ContentNormalizer {
    private final MediaService media;

    public record Block(String html, String text, List<String> formulas) {}
    public record Choice(int number, Block content) {}
    public record QuestionContent(Block question, Block passage, List<Choice> choices) {}
    public record ReviewContent(Block explanation, Block tips) {}
    public record Normalized(QuestionContent content, ReviewContent review, List<Integer> answers, List<String> issues) {}

    public ContentNormalizer(MediaService media) { this.media = media; }

    public Normalized normalize(JsonNode source, Path folder, int number) throws IOException {
        List<String> issues = new ArrayList<>();
        if (!source.path("complete").asBoolean() || !source.path("metadata_complete").asBoolean()) issues.add("수집 미완료");
        if (source.path("schema_version").asInt() != 2) issues.add("지원하지 않는 문항 형식");
        if (source.path("question_number").asInt() != number) issues.add("폴더와 문항 번호 불일치");
        var question = block(source.path("question"), folder, "질문", true, issues);
        var passage = block(source.path("content"), folder, "지문", true, issues);
        List<Choice> choices = new ArrayList<>();
        Set<Integer> numbers = new HashSet<>();
        for (var choice : source.path("choices")) {
            int n = choice.path("number").asInt();
            if (n < 1 || !numbers.add(n)) issues.add("보기 번호 오류");
            var content = block(choice, folder, "보기 " + n, true, issues);
            if (content.html().isBlank()) issues.add("빈 보기 " + n);
            choices.add(new Choice(n, content));
        }
        if (choices.size() < 2 || question.html().isBlank()) issues.add("질문 또는 보기 부족");
        List<Integer> answers = new ArrayList<>();
        var answer = source.path("answer");
        if (answer.isIntegralNumber()) answers.add(answer.asInt());
        else if (answer.isArray()) for (var value : answer) {
            if (value.isIntegralNumber()) answers.add(value.asInt());
            else issues.add("정답 형식 오류");
        }
        if (answers.isEmpty() || !numbers.containsAll(answers)) issues.add("유효한 정답 없음");
        // Explanations exported by the source editor can contain stale Windows
        // temporary GIF references even though the same formula is present as text/TeX.
        // Review media is optional and must not make an otherwise complete question unpublishable.
        var explanation = block(source.path("explanation"), folder, "해설", false, issues);
        var tips = block(source.path("tips"), folder, "팁", false, issues);
        return new Normalized(new QuestionContent(question, passage, choices), new ReviewContent(explanation, tips),
                answers.stream().distinct().sorted().toList(), issues.stream().distinct().toList());
    }

    private Block block(JsonNode node, Path folder, String label, boolean mediaRequired, List<String> issues) throws IOException {
        Map<String, String> urls = new HashMap<>();
        List<String> localUrls = new ArrayList<>();
        for (var image : node.path("images")) {
            String filename = image.path("file").asText("");
            if (filename.isBlank() || filename.contains("/") || filename.contains("\\") || filename.equals("..")) {
                if (mediaRequired) issues.add(label + ": 로컬 이미지 누락");
                continue;
            }
            Path file = folder.resolve(filename);
            if (!Files.isRegularFile(file) || !file.toRealPath().startsWith(folder.toRealPath())
                    || Files.size(file) > MediaService.MAX_BYTES) {
                if (mediaRequired) issues.add(label + ": 이미지 파일 누락 또는 크기 초과");
                continue;
            }
            String url = media.store(Files.readAllBytes(file)).url();
            urls.put(image.path("url").asText(""), url);
            localUrls.add(url);
        }
        String raw = node.path("html").asText("");
        Document document = Jsoup.parseBodyFragment(raw);
        if (raw.isBlank()) document.body().text(node.path("text").asText(""));
        Set<String> used = new HashSet<>();
        for (var image : document.select("img")) {
            String local = urls.get(image.attr("src"));
            if (local == null) {
                image.remove();
                if (mediaRequired) issues.add(label + ": HTML 이미지 매핑 누락");
            } else {
                image.clearAttributes().attr("src", local).attr("alt", label + " 이미지");
                used.add(local);
            }
        }
        for (String url : localUrls) if (used.add(url)) {
            document.body().appendElement("img").attr("src", url).attr("alt", label + " 이미지");
        }
        for (var span : document.select("span[class]")) {
            if (span.hasClass("math-display")) span.attr("class", "math-display");
            else if (span.hasClass("math-inline")) span.attr("class", "math-inline");
            else span.removeAttr("class");
        }
        // Only generated local image URLs survive. No scripts, links, styles or arbitrary remote resources.
        Safelist safe = new Safelist().addTags("p", "br", "div", "span", "strong", "b", "em", "i", "u", "s", "sub", "sup",
                "ul", "ol", "li", "table", "thead", "tbody", "tr", "th", "td", "img", "hr", "blockquote",
                "math", "mrow", "mi", "mn", "mo", "msup", "msub", "mfrac", "msqrt", "mroot", "mtext", "mtable", "mtr", "mtd",
                "semantics", "annotation", "munder", "mover", "munderover", "msubsup", "mfenced", "mspace")
                .addAttributes("img", "src", "alt")
                .addAttributes("span", "class")
                .addAttributes("td", "colspan", "rowspan").addAttributes("th", "colspan", "rowspan")
                .addAttributes("math", "display", "xmlns").addAttributes("annotation", "encoding");
        String html = Jsoup.clean(document.body().html(), "", safe, new Document.OutputSettings().prettyPrint(false));
        List<String> formulas = new ArrayList<>();
        for (var formula : node.path("formulas")) formulas.add(formula.asText());
        return new Block(html, node.path("text").asText(""), formulas);
    }
}
