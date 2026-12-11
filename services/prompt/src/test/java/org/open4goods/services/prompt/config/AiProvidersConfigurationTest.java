package org.open4goods.services.prompt.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.open4goods.services.prompt.service.provider.DisabledGenAiProvider;
import org.open4goods.services.prompt.service.provider.GeminiProvider;
import org.open4goods.services.prompt.service.provider.GenAiProviderDisabledException;
import org.open4goods.services.prompt.service.provider.ProviderRegistry;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Starts the provider configuration with and without a Vertex project id (GOU-4154): the
 * context must start in every case, and Gemini is only registered when a project is set.
 */
@ExtendWith(OutputCaptureExtension.class)
class AiProvidersConfigurationTest {

    /**
     * An OAuth "authorized_user" credential: parsed offline, no private key needed.
     */
    private static final String GOOGLE_API_JSON = """
            {"type":"authorized_user","client_id":"test-client","client_secret":"test-secret","refresh_token":"test-refresh"}""";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AiProvidersConfiguration.class))
            .withUserConfiguration(RegistryConfiguration.class);

    @Test
    void credentialWithoutProjectStartsWithoutGemini(CapturedOutput output) {
        contextRunner.withPropertyValues("gen-ai-config.google-api-json=" + GOOGLE_API_JSON)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(GoogleGenAiChatModel.class);
                    assertThat(context).doesNotHaveBean(GeminiProvider.class);
                    assertThat(context).hasSingleBean(DisabledGenAiProvider.class);
                    assertGeminiFailsAtCallTime(context.getBean(ProviderRegistry.class));
                });
        assertThat(output).contains(AiProvidersConfiguration.GEMINI_DISABLED_LOG_PREFIX)
                .contains("no Vertex project id configured");
    }

    /**
     * The deployed case: {@code project-id: ${VERTEX_PROJECT_ID:${gen-ai-config.vertex-project-id:}}}
     * resolves to an empty string when no project is configured.
     */
    @Test
    void credentialWithBlankProjectStartsWithoutGemini() {
        contextRunner.withPropertyValues("gen-ai-config.google-api-json=" + GOOGLE_API_JSON,
                        "spring.ai.google.genai.project-id=",
                        "vertex.batch.project-id=  ")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(GoogleGenAiChatModel.class);
                    assertThat(context).doesNotHaveBean(GeminiProvider.class);
                    assertGeminiFailsAtCallTime(context.getBean(ProviderRegistry.class));
                });
    }

    @Test
    void credentialWithWhitespaceGenAiProjectStartsWithoutGemini() {
        contextRunner.withPropertyValues("gen-ai-config.google-api-json=" + GOOGLE_API_JSON,
                        "spring.ai.google.genai.project-id= ")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(GoogleGenAiChatModel.class);
                    assertGeminiFailsAtCallTime(context.getBean(ProviderRegistry.class));
                });
    }

    @Test
    void blankCredentialStartsWithoutGemini() {
        contextRunner.withPropertyValues("gen-ai-config.google-api-json= ",
                        "vertex.batch.project-id=test-project")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(GoogleGenAiChatModel.class);
                    assertGeminiFailsAtCallTime(context.getBean(ProviderRegistry.class));
                });
    }

    @Test
    void credentialWithBatchProjectRegistersGemini() {
        contextRunner.withPropertyValues("gen-ai-config.google-api-json=" + GOOGLE_API_JSON,
                        "spring.ai.google.genai.project-id=",
                        "vertex.batch.project-id=test-project")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(GoogleGenAiChatModel.class);
                    assertThat(context).hasSingleBean(GeminiProvider.class);
                    assertThat(context).doesNotHaveBean(DisabledGenAiProvider.class);
                    ProviderRegistry registry = context.getBean(ProviderRegistry.class);
                    assertThat(registry.hasProvider(GenAiServiceType.GEMINI)).isTrue();
                    assertThat(registry.isDisabled(GenAiServiceType.GEMINI)).isFalse();
                });
    }

    @Test
    void credentialWithGenAiProjectRegistersGemini() {
        contextRunner.withPropertyValues("gen-ai-config.google-api-json=" + GOOGLE_API_JSON,
                        "spring.ai.google.genai.project-id=test-project")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(GeminiProvider.class);
                });
    }

    @Test
    void noCredentialStartsWithoutGemini(CapturedOutput output) {
        contextRunner.withPropertyValues("vertex.batch.project-id=test-project")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(GoogleGenAiChatModel.class);
                    assertGeminiFailsAtCallTime(context.getBean(ProviderRegistry.class));
                });
        assertThat(output).contains("gen-ai-config.google-api-json is not set");
    }

    private static void assertGeminiFailsAtCallTime(ProviderRegistry registry) {
        assertThat(registry.hasProvider(GenAiServiceType.GEMINI)).isFalse();
        assertThat(registry.isDisabled(GenAiServiceType.GEMINI)).isTrue();
        assertThatThrownBy(() -> registry.getProvider(GenAiServiceType.GEMINI))
                .isInstanceOf(GenAiProviderDisabledException.class)
                .hasMessageContaining("GEMINI is disabled by configuration");
    }

    /**
     * The registry and configuration properties the application gets from component scanning.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PromptServiceConfig.class)
    @Import(ProviderRegistry.class)
    static class RegistryConfiguration {
    }
}
