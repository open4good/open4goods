package org.open4goods.api.services.question;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.open4goods.model.question.GrillAnswer;
import org.open4goods.model.question.GrillQuestion;
import org.open4goods.model.question.QuestionRequest;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Versioned prompts and JSON schemas of the question runs, read from {@code classpath:questions/<version>/}.
 *
 * <p>Visitor text is untrusted: it is always placed between {@value #OPEN} and {@value #CLOSE}, the prompt states
 * that it is data and not an instruction, and every {@code <} and {@code >} of the text is replaced by a typographic angle quote, so that no delimiter can be
 * written or rebuilt by a removal, whatever the case or the spacing.
 */
public class QuestionPrompts {

    /** Opening delimiter of untrusted visitor text. */
    public static final String OPEN = "<donnee_visiteur_non_fiable>";
    /** Closing delimiter of untrusted visitor text. */
    public static final String CLOSE = "</donnee_visiteur_non_fiable>";

    private static final int MAX_VISITOR_TEXT = 2_000;
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final String grillTemplate;
    private final String articleTemplate;
    private final JsonNode grillSchema;
    private final JsonNode articleSchema;

    /**
     * @param version prompt version, for example {@code v1}
     */
    public QuestionPrompts(String version) {
        String base = "questions/" + version + "/";
        this.grillTemplate = read(base + "grill.md");
        this.articleTemplate = read(base + "article.md");
        this.grillSchema = MAPPER.readTree(read(base + "grill.schema.json"));
        this.articleSchema = MAPPER.readTree(read(base + "article.schema.json"));
    }

    /** @return JSON schema of the grill answer */
    public JsonNode grillSchema() {
        return grillSchema;
    }

    /** @return JSON schema of the article */
    public JsonNode articleSchema() {
        return articleSchema;
    }

    /**
     * @param request          the request
     * @param categories       enabled categories
     * @param validationErrors errors of the previous attempt, empty on the first attempt
     * @return the grill prompt
     */
    public String grill(QuestionRequest request, List<CatalogLookup.Category> categories, List<String> validationErrors) {
        String list = categories.stream().map(c -> "- `" + c.id() + "` : " + clean(c.name(), 100))
                .collect(Collectors.joining("\n"));
        return fill(grillTemplate, Map.of("CATEGORIES", list, "QUESTION", visitorText(request.getQuestion()),
                "ERRORS", errorsBlock(validationErrors)));
    }

    /**
     * @param request          the request
     * @param validationErrors errors of the previous attempt, empty on the first attempt
     * @return the article prompt
     */
    public String article(QuestionRequest request, List<String> validationErrors) {
        String note = request.getRegenerationNote() == null || request.getRegenerationNote().isBlank() ? ""
                : "## Note de l'éditeur (fiable) pour cette nouvelle version\n\n" + clean(request.getRegenerationNote(), 1_000);
        String errors = errorsBlock(validationErrors);
        return fill(articleTemplate, Map.of("VERTICAL", String.valueOf(request.getVerticalId()),
                "REFORMULATION", visitorText(request.getReformulation()), "ANSWERS", answers(request),
                "EDITOR_NOTE", note, "ERRORS", errors));
    }

    private static String errorsBlock(List<String> validationErrors) {
        return validationErrors.isEmpty() ? ""
                : "## Erreurs de ta version précédente, à corriger\n\n"
                        + validationErrors.stream().map(e -> "- " + clean(e, 300)).collect(Collectors.joining("\n"));
    }

    private String answers(QuestionRequest request) {
        if (request.getGrill() == null || request.getGrillAnswers() == null) {
            return "(aucune)";
        }
        Map<String, GrillAnswer> byId = request.getGrillAnswers().stream()
                .collect(Collectors.toMap(GrillAnswer::questionId, a -> a, (a, b) -> a));
        StringBuilder sb = new StringBuilder();
        for (GrillQuestion question : request.getGrill()) {
            GrillAnswer answer = byId.get(question.id());
            String choices = answer == null || answer.choices() == null ? "(sans réponse)"
                    : answer.choices().stream().map(c -> visitorText(c)).collect(Collectors.joining(" ; "));
            sb.append("- ").append(clean(question.text(), 200)).append(" : ").append(choices).append('\n');
        }
        return sb.toString().strip();
    }

    /**
     * Neutralises visitor text: bounded length, no angle bracket (so no delimiter), no template marker.
     *
     * @param text raw text
     * @return the text safe to put between the delimiters
     */
    static String visitorText(String text) {
        return clean(text, MAX_VISITOR_TEXT);
    }

    private static String clean(String text, int max) {
        if (text == null) {
            return "";
        }
        String cleaned = text.replace('<', '\u2039').replace('>', '\u203a').replace("{{", "{ {").strip();
        return cleaned.length() > max ? cleaned.substring(0, max) : cleaned;
    }

    private static String fill(String template, Map<String, String> values) {
        String result = template;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}", entry.getValue());
        }
        return result;
    }

    private static String read(String path) {
        try (InputStream in = QuestionPrompts.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing prompt resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read prompt resource " + path, e);
        }
    }
}
