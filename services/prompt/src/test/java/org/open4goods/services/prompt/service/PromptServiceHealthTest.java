package org.open4goods.services.prompt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.services.evaluation.service.EvaluationService;
import org.open4goods.services.prompt.config.GenAiServiceType;
import org.open4goods.services.prompt.config.PromptServiceConfig;
import org.open4goods.services.prompt.service.provider.DisabledGenAiProvider;
import org.open4goods.services.prompt.service.provider.GenAiProvider;
import org.open4goods.services.prompt.service.provider.GenAiProviderDisabledException;
import org.open4goods.services.prompt.service.provider.ProviderRegistry;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Health of the prompt service when a prompt is bound to Gemini and Gemini is not registered (GOU-4154).
 */
class PromptServiceHealthTest {

    @TempDir
    Path promptsFolder;

    private PromptServiceConfig config;

    @BeforeEach
    void writePrompts() throws IOException {
        Files.writeString(promptsFolder.resolve("gemini-prompt.yml"), """
                key: "gemini-prompt"
                aiService: "GEMINI"
                systemPrompt: "system"
                userPrompt: "user"
                """, StandardCharsets.UTF_8);
        Files.writeString(promptsFolder.resolve("openai-prompt.yml"), """
                key: "openai-prompt"
                aiService: "OPEN_AI"
                systemPrompt: "system"
                userPrompt: "user"
                """, StandardCharsets.UTF_8);
        config = mock(PromptServiceConfig.class);
        when(config.getPromptsTemplatesFolder()).thenReturn(promptsFolder.toString());
    }

    @Test
    void geminiDisabledByConfigurationKeepsHealthUp() {
        ProviderRegistry registry = new ProviderRegistry(List.of(openAiProvider()),
                List.of(new DisabledGenAiProvider(GenAiServiceType.GEMINI, "no Vertex project id configured.")));

        Health health = promptService(registry).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("disabledPrompts", Map.of("gemini-prompt", "GEMINI"));
    }

    @Test
    void callingDisabledGeminiPromptFailsAndKeepsHealthUp() {
        ProviderRegistry registry = new ProviderRegistry(List.of(openAiProvider()),
                List.of(new DisabledGenAiProvider(GenAiServiceType.GEMINI, "no Vertex project id configured.")));
        PromptService service = promptService(registry);

        assertThatThrownBy(() -> service.prompt("gemini-prompt", Map.of()))
                .isInstanceOf(GenAiProviderDisabledException.class)
                .hasMessage("Provider GEMINI is disabled by configuration: no Vertex project id configured.");

        assertThat(service.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void missingGeminiProviderTurnsHealthDown() {
        ProviderRegistry registry = new ProviderRegistry(List.of(openAiProvider()));

        Health health = promptService(registry).health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    }

    private PromptService promptService(ProviderRegistry registry) {
        return new PromptService(config, new SerialisationService(), mock(EvaluationService.class),
                new SimpleMeterRegistry(), registry);
    }

    private static GenAiProvider openAiProvider() {
        GenAiProvider provider = mock(GenAiProvider.class);
        when(provider.service()).thenReturn(GenAiServiceType.OPEN_AI);
        return provider;
    }
}
