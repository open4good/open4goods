package org.open4goods.services.prompt.config;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonSetter;

/**
 * Optional reviewer of a prompt (GOU-4398): a second call, to another provider, that reads the
 * source and the generated output and returns a verdict {@code {ok, issues, corrected}}. The
 * output is published only when {@code ok} is true.
 * <p>
 * The templates are evaluated with the variables of the prompt, plus {@code SOURCE} (the evaluated
 * user prompt of the writer) and {@code OUTPUT} (its answer).
 * </p>
 */
public class PromptReviewerConfig {

    /**
     * The reviewer provider; it must differ from the provider of the prompt.
     */
    private GenAiServiceType aiService;

    /**
     * The reviewer system prompt template.
     */
    private String systemPrompt;

    /**
     * The reviewer user prompt template.
     */
    private String userPrompt;

    /**
     * Share of the outputs that are reviewed, from 0 (none) to 1 (all, the default).
     */
    private double sampleRate = 1.0;

    /**
     * Provider-agnostic options for the reviewer model.
     */
    private PromptOptions options = new PromptOptions();

    /**
     * Provider-specific options that are not mapped to PromptOptions.
     */
    private Map<String, Object> providerOptions = new HashMap<>();

    public GenAiServiceType getAiService() {
        return aiService;
    }

    public void setAiService(GenAiServiceType aiService) {
        this.aiService = aiService;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public String getUserPrompt() {
        return userPrompt;
    }

    public void setUserPrompt(String userPrompt) {
        this.userPrompt = userPrompt;
    }

    public double getSampleRate() {
        return sampleRate;
    }

    public void setSampleRate(double sampleRate) {
        this.sampleRate = sampleRate;
    }

    public PromptOptions getOptions() {
        return options;
    }

    public void setOptions(PromptOptions options) {
        this.options = options;
    }

    @JsonSetter("options")
    public void setOptionsFromYaml(Map<String, Object> optionsMap) {
        this.providerOptions = new HashMap<>();
        this.options = optionsMap == null ? new PromptOptions() : PromptOptions.fromMap(optionsMap, this.providerOptions);
    }

    public Map<String, Object> getProviderOptions() {
        return providerOptions;
    }

    public void setProviderOptions(Map<String, Object> providerOptions) {
        this.providerOptions = providerOptions;
    }

    /**
     * Checks the reviewer against the prompt it reviews.
     *
     * @param writer the provider of the reviewed prompt
     * @return the configuration error, or {@code null} when the reviewer is valid
     */
    public String validate(GenAiServiceType writer) {
        if (aiService == null) {
            return "reviewer.aiService is missing";
        }
        if (aiService == writer) {
            return "reviewer.aiService must differ from the prompt provider (" + writer + ")";
        }
        if (userPrompt == null || userPrompt.isBlank()) {
            return "reviewer.userPrompt is missing";
        }
        if (!(sampleRate >= 0 && sampleRate <= 1)) {
            return "reviewer.sampleRate must be between 0 and 1, got " + sampleRate;
        }
        return null;
    }

    @Override
    public String toString() {
        return "PromptReviewerConfig{" +
                "aiService=" + aiService +
                ", systemPrompt='" + systemPrompt + '\'' +
                ", userPrompt='" + userPrompt + '\'' +
                ", sampleRate=" + sampleRate +
                ", options=" + options +
                ", providerOptions=" + providerOptions +
                '}';
    }

    @Override
    public int hashCode() {
        return Objects.hash(aiService, systemPrompt, userPrompt, sampleRate, options, providerOptions);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PromptReviewerConfig)) return false;
        PromptReviewerConfig that = (PromptReviewerConfig) o;
        return aiService == that.aiService &&
               Double.compare(sampleRate, that.sampleRate) == 0 &&
               Objects.equals(systemPrompt, that.systemPrompt) &&
               Objects.equals(userPrompt, that.userPrompt) &&
               Objects.equals(options, that.options) &&
               Objects.equals(providerOptions, that.providerOptions);
    }
}
