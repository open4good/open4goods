package org.open4goods.services.prompt.config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.open4goods.services.prompt.service.provider.DisabledGenAiProvider;
import org.open4goods.services.prompt.service.provider.GeminiProvider;
import org.open4goods.services.prompt.service.provider.OpenAiProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.genai.Client;

import io.micrometer.observation.ObservationRegistry;

/**
 * Provider configuration using Spring AI auto-configured model beans.
 * <p>
 * Declared as an AutoConfiguration so that {@code @AutoConfigureAfter} is honoured:
 * {@link OpenAiChatAutoConfiguration} must run first, otherwise
 * {@link OpenAiChatModel} is not yet registered and the conditional bean is skipped.
 * </p>
 * <p>
 * The Spring AI single-model selector ({@code spring.ai.model.chat}) defaults to
 * {@code openai}, which disables the Google GenAI chat auto-configuration. Because the
 * application needs BOTH OpenAI (attribute extraction) and Gemini (review text) providers
 * at the same time, the Gemini {@link GoogleGenAiChatModel} is created here explicitly,
 * in Vertex AI mode, from the service-account JSON already configured under
 * {@code gen-ai-config.google-api-json}. The bean only registers when that credential and a
 * Vertex project id are both set (non-blank), and no other {@link GoogleGenAiChatModel} bean
 * exists. Otherwise Gemini is disabled: the application starts without it, a WARN line says so,
 * and prompts bound to Gemini fail when they are called (GOU-4154).
 * </p>
 */
@AutoConfiguration
@AutoConfigureAfter(OpenAiChatAutoConfiguration.class)
public class AiProvidersConfiguration {

    private static final Logger logger = LoggerFactory.getLogger(AiProvidersConfiguration.class);

    /** Start of the WARN line logged when Gemini is disabled (checked by the ops follow-up of GOU-4154). */
    static final String GEMINI_DISABLED_LOG_PREFIX = "Gemini désactivé (Gemini disabled):";

    private static final String PROJECT_ID_PROPERTIES = "spring.ai.google.genai.project-id or vertex.batch.project-id";

    @Bean
    @ConditionalOnBean(OpenAiChatModel.class)
    public OpenAiProvider openAiProvider(OpenAiChatModel chatModel, Environment environment,
            PromptServiceConfig promptServiceConfig) {
        return new OpenAiProvider(chatModel, environment, promptServiceConfig);
    }

    /**
     * Builds the Vertex AI Gemini chat model from the configured service-account JSON.
     * <p>
     * Mirrors {@code GoogleGenAiChatAutoConfiguration} (which is disabled here because
     * {@code spring.ai.model.chat=openai}). Project id and location fall back to the
     * Vertex batch configuration so a single credential set drives both realtime and
     * batch Gemini calls. Only registered when {@link OnGeminiConfigured} matches.
     * </p>
     */
    @Bean
    @ConditionalOnMissingBean(GoogleGenAiChatModel.class)
    @Conditional(OnGeminiConfigured.class)
    public GoogleGenAiChatModel googleGenAiChatModel(PromptServiceConfig promptServiceConfig, Environment environment,
            ObjectProvider<ToolCallingManager> toolCallingManager,
            ObjectProvider<RetryTemplate> retryTemplate,
            ObjectProvider<ObservationRegistry> observationRegistry) throws IOException {

        String projectId = vertexProjectId(environment);
        String location = firstNonBlank(environment.getProperty("spring.ai.google.genai.location"),
                environment.getProperty("vertex.batch.location"), "us-central1");
        String model = firstNonBlank(environment.getProperty("spring.ai.google.genai.chat.options.model"),
                "gemini-2.5-pro");

        GoogleCredentials credentials;
        try (ByteArrayInputStream is = new ByteArrayInputStream(
                promptServiceConfig.getGoogleApiJson().getBytes(StandardCharsets.UTF_8))) {
            credentials = GoogleCredentials.fromStream(is);
        }

        Client client = Client.builder()
                .project(projectId)
                .location(location)
                .vertexAI(true)
                .credentials(credentials)
                .build();

        logger.info("Registering Vertex AI Gemini chat model (project={}, location={}, defaultModel={}).",
                projectId, location, model);

        return new GoogleGenAiChatModel(client,
                GoogleGenAiChatOptions.builder().model(model).build(),
                toolCallingManager.getIfUnique(() -> ToolCallingManager.builder().build()),
                retryTemplate.getIfUnique(() -> RetryUtils.DEFAULT_RETRY_TEMPLATE),
                observationRegistry.getIfUnique(() -> ObservationRegistry.NOOP));
    }

    /**
     * Records that Gemini is disabled when {@link OnGeminiConfigured} does not match, and says
     * so once at startup with a WARN line starting with {@value #GEMINI_DISABLED_LOG_PREFIX}.
     * {@link org.open4goods.services.prompt.service.provider.ProviderRegistry} then fails a
     * Gemini prompt at call time with this reason, and the prompt health stays UP.
     */
    @Bean
    @Conditional(OnGeminiNotConfigured.class)
    public DisabledGenAiProvider geminiDisabledProvider(Environment environment) {
        String reason = geminiDisabledReason(environment);
        logger.warn("{} {} The Gemini chat model is not built from gen-ai-config; prompts bound to GEMINI fail when called.",
                GEMINI_DISABLED_LOG_PREFIX, reason);
        return new DisabledGenAiProvider(GenAiServiceType.GEMINI, reason);
    }

    /**
     * Registers the Gemini provider as an explicit bean once the {@link GoogleGenAiChatModel}
     * exists. Declaring it here (rather than via {@code @Component} + class-level
     * {@code @ConditionalOnBean}) guarantees the condition is evaluated after the chat-model
     * bean definition, so the provider is reliably picked up by the {@code ProviderRegistry}.
     */
    @Bean
    @ConditionalOnBean(GoogleGenAiChatModel.class)
    public GeminiProvider geminiProvider(GoogleGenAiChatModel googleGenAiChatModel) {
        return new GeminiProvider(googleGenAiChatModel);
    }

    /**
     * Registers Claude through the Claude Code CLI of the host, only when
     * {@code gen-ai-config.claude-cli.enabled} is true: it runs a local command, so it stays off by default
     * (GOU-5819). {@code gen-ai-config.claude-cli.command} names the executable (default {@code claude}),
     * {@code timeout-minutes} bounds a run (default 20) and {@code max-budget-usd} caps its cost.
     */
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
            name = "gen-ai-config.claude-cli.enabled", havingValue = "true")
    public org.open4goods.services.prompt.service.provider.ClaudeCliProvider claudeCliProvider(
            Environment environment) {
        String command = environment.getProperty("gen-ai-config.claude-cli.command", "claude");
        long minutes = environment.getProperty("gen-ai-config.claude-cli.timeout-minutes", Long.class, 20L);
        Double budget = environment.getProperty("gen-ai-config.claude-cli.max-budget-usd", Double.class);
        return new org.open4goods.services.prompt.service.provider.ClaudeCliProvider(command,
                java.time.Duration.ofMinutes(minutes), budget);
    }

    private static String vertexProjectId(Environment environment) {
        return firstNonBlank(environment.getProperty("spring.ai.google.genai.project-id"),
                environment.getProperty("vertex.batch.project-id"));
    }

    /**
     * @return {@code null} when Gemini can be built, otherwise why it cannot
     */
    private static String geminiDisabledReason(Environment environment) {
        if (!StringUtils.hasText(environment.getProperty("gen-ai-config.google-api-json"))) {
            return "gen-ai-config.google-api-json is not set.";
        }
        if (!StringUtils.hasText(vertexProjectId(environment))) {
            return "no Vertex project id configured (" + PROJECT_ID_PROPERTIES + " is blank).";
        }
        return null;
    }

    /**
     * Matches when the Google credential JSON and a Vertex project id are both set and non-blank.
     * A property set to an empty string (for example {@code project-id: ${VERTEX_PROJECT_ID:}})
     * counts as unset.
     */
    static final class OnGeminiConfigured extends SpringBootCondition {

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String reason = geminiDisabledReason(context.getEnvironment());
            return reason == null ? ConditionOutcome.match("Gemini credential and Vertex project id are set")
                    : ConditionOutcome.noMatch(reason);
        }
    }

    /**
     * Matches exactly when {@link OnGeminiConfigured} does not.
     */
    static final class OnGeminiNotConfigured extends SpringBootCondition {

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String reason = geminiDisabledReason(context.getEnvironment());
            return reason != null ? ConditionOutcome.match(reason)
                    : ConditionOutcome.noMatch("Gemini credential and Vertex project id are set");
        }
    }

    private static String firstNonBlank(String... values) {
        if (values != null) {
            for (String value : values) {
                if (StringUtils.hasText(value)) {
                    return value;
                }
            }
        }
        return null;
    }

}
