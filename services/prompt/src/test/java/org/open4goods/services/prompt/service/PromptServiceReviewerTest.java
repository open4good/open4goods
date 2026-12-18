package org.open4goods.services.prompt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.services.evaluation.service.EvaluationService;
import org.open4goods.services.prompt.config.GenAiServiceType;
import org.open4goods.services.prompt.config.PromptServiceConfig;
import org.open4goods.services.prompt.dto.PromptResponse;
import org.open4goods.services.prompt.exceptions.PromptReviewRejectedException;
import org.open4goods.services.prompt.service.provider.GenAiProvider;
import org.open4goods.services.prompt.service.provider.ProviderRegistry;
import org.open4goods.services.prompt.service.provider.ProviderRequest;
import org.open4goods.services.prompt.service.provider.ProviderResult;
import org.open4goods.services.serialisation.service.SerialisationService;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Reviewer of a prompt: second call to another provider, verdict {ok, issues, corrected} and sampling (GOU-4398).
 */
class PromptServiceReviewerTest {

    @TempDir
    Path tempDir;

    private StubProvider writer;
    private StubProvider reviewer;
    private SimpleMeterRegistry meterRegistry;
    private PromptService promptService;

    @BeforeEach
    void setUp() throws Exception {
        writeReviewedPrompt("reviewed", "OPEN_AI", "GEMINI", 1.0);
        writeReviewedPrompt("never-reviewed", "OPEN_AI", "GEMINI", 0.0);
        writeReviewedPrompt("same-provider", "OPEN_AI", "OPEN_AI", 1.0);
        Files.writeString(tempDir.resolve("plain.yml"), """
                key: "plain"
                aiService: "OPEN_AI"
                userPrompt: "Translate"
                """);

        PromptServiceConfig config = new PromptServiceConfig();
        config.setEnabled(true);
        config.setCacheTemplates(true);
        config.setPromptsTemplatesFolder(tempDir.toString());

        // The reviewer template shows the SOURCE and OUTPUT variables it receives
        EvaluationService evaluationService = org.mockito.Mockito.mock(EvaluationService.class);
        when(evaluationService.thymeleafEval(anyMap(), anyString())).thenAnswer(invocation -> {
            Map<?, ?> variables = invocation.getArgument(0, Map.class);
            String template = invocation.getArgument(1, String.class);
            return template.equals("REVIEW") ? variables.get("SOURCE") + " => " + variables.get("OUTPUT") : template;
        });

        writer = new StubProvider(GenAiServiceType.OPEN_AI, "Hallo Welt");
        reviewer = new StubProvider(GenAiServiceType.GEMINI, "{\"ok\": true, \"issues\": [], \"corrected\": \"\"}");
        meterRegistry = new SimpleMeterRegistry();
        promptService = new PromptService(config, new SerialisationService(), evaluationService, meterRegistry,
                new ProviderRegistry(List.of(writer, reviewer)));
    }

    @Test
    void publishesTheOutputWhenTheReviewerAccepts() throws Exception {
        PromptResponse<String> response = promptService.prompt("reviewed", Map.of());

        assertThat(response.getBody()).isEqualTo("Hallo Welt");
        assertThat(reviewer.requests).hasSize(1);
        ProviderRequest request = reviewer.requests.get(0);
        assertThat(request.getUserPrompt()).isEqualTo("Translate => Hallo Welt");
        assertThat(request.getJsonSchema()).contains("ok", "issues", "corrected");
        assertThat(response.getMetadata()).containsKey("review");
        assertThat(reviewCount("accepted")).isEqualTo(1.0);
    }

    @Test
    void publishesTheCorrectedOutput() throws Exception {
        reviewer.answer = "```json\n{\"ok\": true, \"issues\": [\"Welt: typo\"], \"corrected\": \"Hallo, Welt\"}\n```";

        PromptResponse<String> response = promptService.prompt("reviewed", Map.of());

        assertThat(response.getBody()).isEqualTo("Hallo, Welt");
        assertThat(response.getRaw()).isEqualTo("Hallo, Welt");
        assertThat(reviewCount("corrected")).isEqualTo(1.0);
    }

    @Test
    void publishesAStructuredCorrectionAsJson() throws Exception {
        reviewer.answer = "{\"ok\": true, \"issues\": [], \"corrected\": {\"name\": \"fixed\"}}";

        PromptResponse<Map<String, Object>> response = promptService.jsonPrompt("reviewed", Map.of());

        assertThat(response.getBody()).containsEntry("name", "fixed");
    }

    @Test
    void refusesTheOutputWhenTheReviewerSaysNotOk() {
        reviewer.answer = "{\"ok\": false, \"issues\": [\"{score} placeholder lost\"], \"corrected\": \"\"}";

        assertThatThrownBy(() -> promptService.prompt("reviewed", Map.of()))
                .isInstanceOfSatisfying(PromptReviewRejectedException.class,
                        e -> assertThat(e.getIssues()).containsExactly("{score} placeholder lost"));
        assertThat(reviewCount("rejected")).isEqualTo(1.0);
    }

    @Test
    void refusesTheOutputWhenTheVerdictCannotBeRead() {
        reviewer.answer = "Looks fine to me";

        assertThatThrownBy(() -> promptService.prompt("reviewed", Map.of()))
                .isInstanceOf(PromptReviewRejectedException.class);
    }

    @Test
    void doesNotCallTheReviewerOutsideTheSample() throws Exception {
        PromptResponse<String> response = promptService.prompt("never-reviewed", Map.of());

        assertThat(response.getBody()).isEqualTo("Hallo Welt");
        assertThat(reviewer.requests).isEmpty();
        assertThat(reviewCount("skipped")).isEqualTo(1.0);
    }

    @Test
    void promptWithoutReviewerMakesASingleCall() throws Exception {
        promptService.prompt("plain", Map.of());

        assertThat(writer.requests).hasSize(1);
        assertThat(reviewer.requests).isEmpty();
    }

    @Test
    void reviewerOfTheSameProviderIsRejectedAtLoading() {
        assertThat(promptService.getPromptConfig("same-provider")).isNull();
        assertThat(promptService.getPromptConfig("reviewed").getReviewer().getAiService())
                .isEqualTo(GenAiServiceType.GEMINI);
    }

    @Test
    void sampleRateIsTheShareOfReviewedOutputs() {
        long sampled = IntStream.range(0, 10_000)
                .filter(i -> PromptService.isSampled(0.2, "reviewed", "source " + i))
                .count();

        assertThat(sampled).isBetween(1_800L, 2_200L);
        assertThat(PromptService.isSampled(0.2, "reviewed", "source 42"))
                .isEqualTo(PromptService.isSampled(0.2, "reviewed", "source 42"));
        assertThat(IntStream.range(0, 1_000).allMatch(i -> PromptService.isSampled(1.0, "k", "s" + i))).isTrue();
        assertThat(IntStream.range(0, 1_000).noneMatch(i -> PromptService.isSampled(0.0, "k", "s" + i))).isTrue();
    }

    private double reviewCount(String outcome) {
        var counter = meterRegistry.find("prompt.review").tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    private void writeReviewedPrompt(String key, String writerService, String reviewerService, double sampleRate)
            throws Exception {
        Files.writeString(tempDir.resolve(key + ".yml"), """
                key: "%s"
                aiService: "%s"
                userPrompt: "Translate"
                reviewer:
                  aiService: "%s"
                  systemPrompt: "You review a translation."
                  userPrompt: "REVIEW"
                  sampleRate: %s
                  options:
                    model: "gemini-2.5-pro"
                """.formatted(key, writerService, reviewerService, sampleRate));
    }

    private static final class StubProvider implements GenAiProvider {

        private final GenAiServiceType service;
        private final List<ProviderRequest> requests = new ArrayList<>();
        private String answer;

        StubProvider(GenAiServiceType service, String answer) {
            this.service = service;
            this.answer = answer;
        }

        @Override
        public GenAiServiceType service() {
            return service;
        }

        @Override
        public ProviderResult generateText(ProviderRequest request) {
            requests.add(request);
            return new ProviderResult(service, "stub", answer, answer, Map.of());
        }
    }
}
