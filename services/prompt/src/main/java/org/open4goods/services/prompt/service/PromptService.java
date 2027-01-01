package org.open4goods.services.prompt.service;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.TreeMap;
import java.util.UUID;

import org.apache.commons.io.FileUtils;
import org.open4goods.model.ai.AiFieldScanner;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.services.evaluation.exception.TemplateEvaluationException;
import org.open4goods.services.evaluation.service.EvaluationService;
import org.open4goods.services.prompt.config.GenAiServiceType;
import org.open4goods.services.prompt.config.PromptConfig;
import org.open4goods.services.prompt.config.PromptOptions;
import org.open4goods.services.prompt.config.PromptReviewerConfig;
import org.open4goods.services.prompt.config.PromptServiceConfig;
import org.open4goods.services.prompt.config.RetrievalMode;
import org.open4goods.services.prompt.dto.PromptResponse;
import org.open4goods.services.prompt.dto.PromptReviewVerdict;
import org.open4goods.services.prompt.exceptions.PromptReviewRejectedException;
import org.open4goods.services.serialisation.exception.SerialisationException;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.services.prompt.service.provider.GenAiProvider;
import org.open4goods.services.prompt.service.provider.GenAiProviderDisabledException;
import org.open4goods.services.prompt.service.provider.ProviderRegistry;
import org.open4goods.services.prompt.service.provider.ProviderRequest;
import org.open4goods.services.prompt.service.provider.ProviderResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import tools.jackson.core.type.TypeReference;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Service handling interactions with generative AI services.
 * <p>
 * It loads prompt templates from YAML files, instantiates chat models based on configuration, and
 * processes prompt evaluations with provided variables. It also implements HealthIndicator,
 * checking that required external AI API keys are provided and that the latest external API call succeeded.
 * </p>
 * <p>
 * This implementation uses Spring AI chat models to communicate with the appropriate AI
 * backend (OpenAI or Gemini).
 * </p>
 */
@Service
public class PromptService implements HealthIndicator {

    private static final Logger logger = LoggerFactory.getLogger(PromptService.class);

    private static final String INSTRUCTION_HEADER_FR = "\n. En complément du schéma JSON, voici les instructions concernant chaque champs que tu dois fournir.\n";

    /**
     * JSON schema of the reviewer verdict {@code {ok, issues, corrected}} (GOU-4398).
     */
    private static final String REVIEW_JSON_SCHEMA = new BeanOutputConverter<>(PromptReviewVerdict.class).getJsonSchema();

    /**
     * Cache for prompt configurations (loaded from YAML files).
     */
    private final Map<String, PromptConfig> prompts = new HashMap<>();

    private final SerialisationService serialisationService;
    private final EvaluationService evaluationService;
    private final PromptServiceConfig genAiConfig;
    private final MeterRegistry meterRegistry;
    private final ProviderRegistry providerRegistry;

    /**
     * Flag indicating the health status of the external API calls.
     * True means the last external API call succeeded, false if an exception was encountered.
     */
    private volatile boolean externalApiHealthy = true;

    /**
     * Constructs a new PromptService with the given dependencies including a MeterRegistry for metrics.
     *
     * @param genAiConfig          The configuration for the GenAI service.
     * @param serialisationService Service to handle serialization/deserialization.
     * @param evaluationService    Service to evaluate prompt templates.
     * @param meterRegistry        The MeterRegistry for actuator metrics.
     */
    public PromptService(PromptServiceConfig genAiConfig, SerialisationService serialisationService,
                         EvaluationService evaluationService, MeterRegistry meterRegistry,
                         ProviderRegistry providerRegistry) {
        this.evaluationService = evaluationService;
        this.serialisationService = serialisationService;
        this.genAiConfig = genAiConfig;
        this.meterRegistry = meterRegistry;
        this.providerRegistry = providerRegistry;

        // Load prompt templates and initialize chat models
        loadPrompts(genAiConfig.getPromptsTemplatesFolder());
    }

    /**
     * Executes a prompt against an AI service based on a prompt key and provided variables.
     * <p>
     * The evaluated prompt request is recorded to a YAML file before invoking the external API.
     * Additionally, if recording is enabled, a human-readable text file containing both the system
     * and user prompts (with header metadata) is generated.
     * This ensures that the request is captured even if the API call fails.
     * </p>
     *
     * @param promptKey The key identifying the prompt configuration.
     * @param variables The variables to resolve within the prompt templates.
     * @param jsonSchema Optional jsonschema we must conform on
     * @param instructions
     * @return A {@link PromptResponse} containing the AI call response and additional metadata.
     * @throws ResourceNotFoundException if the prompt configuration is not found.
     * @throws SerialisationException    if a serialization error occurs.
     */
    private PromptResponse<ProviderResult> promptNativ(String promptKey, Map<String, Object> variables, String jsonSchema,
                                                       Map<String, String> instructions)
            throws ResourceNotFoundException, SerialisationException {

        PromptConfig pConf = getPromptConfig(promptKey);
        if (pConf == null) {
            logger.error("PromptConfig {} does not exist", promptKey);
            throw new ResourceNotFoundException("Prompt not found");
        }

        // Increment request metric
        meterRegistry.counter("prompt.requests",
                "prompt", promptKey,
                "provider", pConf.getAiService() != null ? pConf.getAiService().name() : "UNKNOWN",
                "retrievalMode", pConf.getRetrievalMode().name()).increment();

        PromptResponse<ProviderResult> ret = new PromptResponse<>();
        ret.setStart(System.currentTimeMillis());

        // Evaluate system and user prompts using Thymeleaf with TemplateEvaluationException handling
        String systemPromptEvaluated = "";
        if (pConf.getSystemPrompt() != null) {
            try {
                systemPromptEvaluated = evaluationService.thymeleafEval(variables, pConf.getSystemPrompt());
            } catch (TemplateEvaluationException e) {
                meterRegistry.counter("prompt.errors",
                        "prompt", promptKey,
                        "provider", pConf.getAiService() != null ? pConf.getAiService().name() : "UNKNOWN",
                        "retrievalMode", pConf.getRetrievalMode().name()).increment();
                logger.error("Template evaluation error for system prompt in {}: {}", promptKey, e.getMessage());
                throw e;
            }
        }
        String userPromptEvaluated;
        try {
            userPromptEvaluated = evaluationService.thymeleafEval(variables, pConf.getUserPrompt());
        } catch (TemplateEvaluationException e) {
            meterRegistry.counter("prompt.errors",
                    "prompt", promptKey,
                    "provider", pConf.getAiService() != null ? pConf.getAiService().name() : "UNKNOWN",
                    "retrievalMode", pConf.getRetrievalMode().name()).increment();
            logger.error("Template evaluation error for user prompt in {}: {}", promptKey, e.getMessage());
            throw e;
        }

        // Adding the instructions at the end of system prompt if presents

        if (null != instructions && instructions.size() > 0) {
        	systemPromptEvaluated += INSTRUCTION_HEADER_FR;
        	for (Entry<String, String> entry : instructions.entrySet()) {
        		systemPromptEvaluated+=entry.getKey() + " : " + entry.getValue()+"\n";
        	}
        }


        // Clone prompt configuration and update with evaluated prompts
        String yamlPromptConfig = serialisationService.toYamLiteral(pConf);
        PromptConfig updatedConfig = serialisationService.fromYaml(yamlPromptConfig, PromptConfig.class);
        updatedConfig.setSystemPrompt(systemPromptEvaluated);
        updatedConfig.setUserPrompt(userPromptEvaluated);

        ret.setPrompt(updatedConfig);
        logger.info("Resolved prompt config for {} is : {} \n", promptKey, serialisationService.toYamLiteral(updatedConfig));

        // --- Recording Request (YAML) BEFORE API call ---
        if (genAiConfig.isRecordEnabled() && genAiConfig.getRecordFolder() != null) {
            try {
                File recordDir = new File(genAiConfig.getRecordFolder());
                if (!recordDir.exists()) {
                    recordDir.mkdirs();
                }
                String requestYaml = serialisationService.toYamLiteral(updatedConfig);
                File requestFile = new File(recordDir, promptKey + "-request.yaml");
                FileUtils.writeStringToFile(requestFile, requestYaml, Charset.defaultCharset());
                logger.info("Recorded prompt request to file: {}", requestFile.getAbsolutePath());
            } catch (Exception e) {
                logger.error("Error recording prompt request for key {}: {}", promptKey, e.getMessage(), e);
            }
        }
        // ------------------------------------------------

        // --- Recording Prompt Texts (Readable) BEFORE API call ---
        if (genAiConfig.isRecordEnabled() && genAiConfig.getRecordFolder() != null) {
            try {
                File recordDir = new File(genAiConfig.getRecordFolder());
                if (!recordDir.exists()) {
                    recordDir.mkdirs();
                }
                int systemTokens = estimateTokens(systemPromptEvaluated);
                int userTokens = estimateTokens(userPromptEvaluated);
                String headerSystem = "####################################################################\n" +
                        "Generation Date: " + new Date() + "\n" +
                        "Prompt Type: SYSTEM\n" +
                        "Estimated Tokens: " + systemTokens + "\n" +
                        "####################################################################\n";
                String headerUser = "####################################################################\n" +
                        "Generation Date: " + new Date() + "\n" +
                        "Prompt Type: USER\n" +
                        "Estimated Tokens: " + userTokens + "\n" +
                        "####################################################################\n";
                String promptRecordContent = headerSystem + systemPromptEvaluated + "\n\n" + headerUser + userPromptEvaluated;
                File promptRecordFile = new File(recordDir, promptKey + "-request-prompts.txt");
                FileUtils.writeStringToFile(promptRecordFile, promptRecordContent, Charset.defaultCharset());
                logger.info("Recorded prompt texts to file: {}", promptRecordFile.getAbsolutePath());
            } catch (Exception e) {
                logger.error("Error recording prompt texts for key {}: {}", promptKey, e.getMessage(), e);
            }
        }
        // ------------------------------------------------

        ProviderResult providerResult;
        String responseContent = null;
        try {
            GenAiProvider provider = providerRegistry.getProvider(pConf.getAiService());
            ProviderRequest providerRequest = new ProviderRequest(
                    promptKey,
                    systemPromptEvaluated,
                    userPromptEvaluated,
                    pConf.getOptions(),
                    pConf.getRetrievalMode(),
                    jsonSchema,
                    pConf.getRetrievalMode() == RetrievalMode.MODEL_WEB_SEARCH,
                    pConf.getProviderOptions()
            );
            providerResult = provider.generateText(providerRequest);
            responseContent = postProcess(providerResult.getContent());
            providerResult = new ProviderResult(
                providerResult.getProvider(),
                providerResult.getModel(),
                providerResult.getRawResponse(),
                responseContent,
                providerResult.getMetadata()
            );
            externalApiHealthy = true; // API call succeeded, mark healthy.
            // --- Recording Response AFTER API call ---
            if (genAiConfig.isRecordEnabled() && genAiConfig.getRecordFolder() != null) {
                try {
                    File recordDir = new File(genAiConfig.getRecordFolder());
                    if (!recordDir.exists()) {
                        recordDir.mkdirs();
                    }
                    // Instead of serializing the whole CallResponseSpec (which cannot be done),
                    // record only its raw string content.
                    if (responseContent != null) {
                        File responseFile = new File(recordDir, promptKey + "-response.txt");
                        FileUtils.writeStringToFile(responseFile, responseContent, Charset.defaultCharset());
                        logger.info("Recorded prompt response content to file: {}", responseFile.getAbsolutePath());
                    } else {
                        logger.warn("Prompt response for key {} was null; skipping response recording.", promptKey);
                    }
                } catch (Exception e) {
                    logger.error("Error recording prompt response for key {}: {}", promptKey, e.getMessage(), e);
                }
            }
        } catch (Exception e) {
            // A provider disabled by configuration is not an external API failure (GOU-4154).
            if (!(e instanceof GenAiProviderDisabledException)) {
                externalApiHealthy = false; // Mark as unhealthy due to API call exception.
            }
            meterRegistry.counter("prompt.errors",
                    "prompt", promptKey,
                    "provider", pConf.getAiService() != null ? pConf.getAiService().name() : "UNKNOWN",
                    "retrievalMode", pConf.getRetrievalMode().name()).increment();
            logger.error("Error during API call for promptKey {}: {}", promptKey, e.getMessage(), e);
            throw e;
        }

        // Second call to the reviewer, if any: the output is published only when accepted (GOU-4398)
        Map<String, Object> metadata = new HashMap<>();
        if (providerResult.getMetadata() != null) {
            metadata.putAll(providerResult.getMetadata());
        }
        String reviewedContent = review(promptKey, pConf, variables, userPromptEvaluated, responseContent, metadata);
        if (!java.util.Objects.equals(reviewedContent, responseContent)) {
            responseContent = reviewedContent;
            providerResult = new ProviderResult(
                providerResult.getProvider(),
                providerResult.getModel(),
                providerResult.getRawResponse(),
                responseContent,
                metadata
            );
        }

        // Populate the response object
        ret.setBody(providerResult);
        ret.setRaw(responseContent);
        ret.setMetadata(metadata);
        ret.setDuration(System.currentTimeMillis() - ret.getStart());

        return ret;
    }

    /**
     * Resolves the prompt configuration with the provided variables without executing the API call.
     * <p>
     * This method loads the prompt configuration, evaluates the system and user prompts using the provided variables,
     * injects any necessary instructions (e.g., based on the return type), and returns the fully resolved configuration.
     * </p>
     *
     * @param promptKey The key identifying the prompt configuration.
     * @param variables The variables to resolve within the prompt templates.
     * @param type      The expected return type (used to inject format instructions), or null if not applicable.
     * @return The resolved {@link PromptConfig} containing the evaluated system and user prompts.
     * @throws ResourceNotFoundException if the prompt configuration is not found.
     */
    public PromptConfig resolvePrompt(String promptKey, Map<String, Object> variables, Class<?> type)
            throws ResourceNotFoundException, SerialisationException {
        PromptConfig pConf = getPromptConfig(promptKey);
        if (pConf == null) {
            logger.error("PromptConfig {} does not exist", promptKey);
            throw new ResourceNotFoundException("Prompt not found : " + promptKey);
        }

        // Determine instructions if type is provided
        Map<String, String> instructions = new HashMap<>();
        if (type != null) {
            instructions = AiFieldScanner.getGenAiInstruction(type);
        }

        String systemPromptEvaluated = "";
        if (pConf.getSystemPrompt() != null) {
            try {
                systemPromptEvaluated = evaluationService.thymeleafEval(variables, pConf.getSystemPrompt());
            } catch (TemplateEvaluationException e) {
                logger.error("Template evaluation error for system prompt in {}: {}", promptKey, e.getMessage());
                throw e; // Or handle gracefully
            }
        }
        String userPromptEvaluated;
        try {
            userPromptEvaluated = evaluationService.thymeleafEval(variables, pConf.getUserPrompt());
        } catch (TemplateEvaluationException e) {
            logger.error("Template evaluation error for user prompt in {}: {}", promptKey, e.getMessage());
            throw e;
        }

        if (null != instructions && !instructions.isEmpty()) {
            systemPromptEvaluated += INSTRUCTION_HEADER_FR;
            for (Entry<String, String> entry : instructions.entrySet()) {
                systemPromptEvaluated += entry.getKey() + " : " + entry.getValue() + "\n";
            }
        }

        // Clone/create a new config object with evaluated prompts
        String yamlPromptConfig = serialisationService.toYamLiteral(pConf);
        PromptConfig resolvedConfig = serialisationService.fromYaml(yamlPromptConfig, PromptConfig.class);
        resolvedConfig.setSystemPrompt(systemPromptEvaluated);
        resolvedConfig.setUserPrompt(userPromptEvaluated);

        if (type != null) {
            BeanOutputConverter<?> converter = new BeanOutputConverter<>(type);
            resolvedConfig.setJsonSchema(converter.getJsonSchema());
        }

        return resolvedConfig;
    }

    /**
     * Sends a prompt already resolved by {@link #resolvePrompt} to a provider, as it is: no JSON repair, no
     * reviewer, no post-processing. A generator that must reject a cut or malformed answer, rather than
     * publish a repaired one, reads the raw content and the provider metadata itself (GOU-5819).
     *
     * @param resolved the resolved prompt (evaluated system and user prompts, JSON schema)
     * @param service  the provider to call, or null for the prompt's own
     * @param model    the model to request, or null for the prompt's own
     * @return the raw provider result, with the model that answered and the truncation flag in its metadata
     */
    public ProviderResult executeResolved(PromptConfig resolved, GenAiServiceType service, String model) {
        GenAiServiceType target = service != null ? service : resolved.getAiService();
        PromptOptions options = new PromptOptions();
        if (resolved.getOptions() != null) {
            org.springframework.beans.BeanUtils.copyProperties(resolved.getOptions(), options);
        }
        if (model != null && !model.isBlank()) {
            options.setModel(model);
        }
        String providerName = target != null ? target.name() : "UNKNOWN";
        meterRegistry.counter("prompt.requests", "prompt", resolved.getKey(), "provider", providerName,
                "retrievalMode", resolved.getRetrievalMode().name()).increment();
        ProviderRequest request = new ProviderRequest(resolved.getKey(), resolved.getSystemPrompt(),
                resolved.getUserPrompt(), options, resolved.getRetrievalMode(), resolved.getJsonSchema(),
                resolved.getRetrievalMode() == RetrievalMode.MODEL_WEB_SEARCH, resolved.getProviderOptions());
        try {
            return providerRegistry.getProvider(target).generateText(request);
        } catch (RuntimeException e) {
            meterRegistry.counter("prompt.errors", "prompt", resolved.getKey(), "provider", providerName,
                    "retrievalMode", resolved.getRetrievalMode().name()).increment();
            throw e;
        }
    }

    public PromptResponse<String> prompt(String promptKey, Map<String, Object> variables)
            throws ResourceNotFoundException, SerialisationException {

        PromptResponse<String> ret = new PromptResponse<String>();

        PromptResponse<ProviderResult> nativ = promptNativ(promptKey, variables, null, null);
        ret.setBody(nativ.getBody().getContent());
        ret.setRaw(nativ.getBody().getContent());
        ret.setMetadata(nativ.getMetadata());
        ret.setDuration(nativ.getDuration());
        ret.setPrompt(nativ.getPrompt());
        ret.setStart(nativ.getStart());

        return ret;
    }


    public <T> PromptResponse<T> objectPrompt(String promptKey, Map<String, Object> variables, Class<T> type)
            throws ResourceNotFoundException, SerialisationException {

        PromptResponse<T> ret = new PromptResponse<T>();

        var outputConverter = new BeanOutputConverter<>(type);
        var jsonSchema = outputConverter.getJsonSchema();
        logger.info("Deducted json schema for prompt {} with type {} is {}", promptKey, type, jsonSchema);

       Map<String, String> instructions = AiFieldScanner.getGenAiInstruction(type);

       if (null == instructions || instructions.isEmpty()) {
    	   logger.debug("No @AiGeneratedField annotations found on type {} for prompt {} (this is normal for unannotated types)", type, promptKey);
       }

        PromptConfig pConf = getPromptConfig(promptKey);
        pConf.setJsonSchema(jsonSchema); // Set schema on original config (or consider cloning if shared)
        // Ideally we should enable "jsonSchema" pass-through in promptNativ so it ends up in the record.
        // However, promptNativ calls getPromptConfig(promptKey) internally again.

        PromptResponse<ProviderResult> nativ = promptNativ(promptKey, variables, jsonSchema, instructions);
        // We might want to ensure the returned prompt config in nativ has the schema too
        if (nativ.getPrompt() != null) {
            nativ.getPrompt().setJsonSchema(jsonSchema);
        }
        String raw = cleanJsonMarkdown(nativ.getBody().getContent());
        try {
            ret.setBody(outputConverter.convert(raw));
            ret.setRaw(raw);
        } catch (Exception e) {
            meterRegistry.counter("prompt.json.repair",
                    "prompt", promptKey,
                    "provider", nativ.getPrompt().getAiService() != null
                            ? nativ.getPrompt().getAiService().name()
                            : "UNKNOWN",
                    "retrievalMode", nativ.getPrompt().getRetrievalMode().name()).increment();

            if (!genAiConfig.isRepairEnabled()) {
                logger.error("JSON parsing failed for prompt {} and repair is disabled.", promptKey, e);
                throw new RuntimeException("JSON parsing failed for prompt " + promptKey + ": " + e.getMessage(), e);
            }

            logger.warn("JSON parsing failed for prompt {} ({}). Attempting repair.", promptKey, e.getMessage());
            String repaired = repairJson(promptKey, raw, jsonSchema, nativ.getPrompt());
            ret.setBody(outputConverter.convert(repaired));
            ret.setRaw(repaired);
        }
        ret.setMetadata(nativ.getMetadata());
        ret.setDuration(nativ.getDuration());
        ret.setPrompt(nativ.getPrompt());
        ret.setStart(nativ.getStart());

        return ret;
    }

    /**
     * Executes a prompt and converts the response into a JSON map.
     *
     * @param promptKey The key identifying the prompt configuration.
     * @param variables The variables to resolve within the prompt templates.
     * @return A {@link PromptResponse} containing the response as a JSON map.
     * @throws ResourceNotFoundException if the prompt configuration is not found.
     * @throws SerialisationException    if a serialization error occurs.
     */
    public PromptResponse<Map<String, Object>> jsonPrompt(String promptKey, Map<String, Object> variables)
            throws ResourceNotFoundException, SerialisationException {

        PromptResponse<Map<String, Object>> ret = new PromptResponse<>();
        PromptResponse<ProviderResult> internal = promptNativ(promptKey, variables, null, null);

        ret.setDuration(internal.getDuration());
        ret.setStart(internal.getStart());
        ret.setPrompt(internal.getPrompt());
        ret.setMetadata(internal.getMetadata());

        // Clean up markdown formatting from the response
        // Clean up markdown formatting from the response
        String response = cleanJsonMarkdown(internal.getBody().getContent());
        ret.setRaw(response);
        try {
            ret.setBody(serialisationService.fromJsonTypeRef(response, new TypeReference<Map<String, Object>>() {}));
        } catch (Exception e) {
            logger.error("Unable to map to JSON structure: {} \nResponse: {}", e.getMessage(), response);
            throw new IllegalStateException("Response mapping to JSON failed", e);
        }
        return ret;
    }

    /**
     * Retrieves the prompt configuration for the given key.
     * <p>
     * If caching is enabled, the configuration is retrieved from memory; otherwise, it is loaded from the file.
     * </p>
     *
     * @param promptKey The unique key identifying the prompt configuration.
     * @return The {@link PromptConfig} or {@code null} if not found.
     */
    public PromptConfig getPromptConfig(String promptKey) {
        if (genAiConfig.isCacheTemplates()) {
            return prompts.get(promptKey);
        } else {
            String path = genAiConfig.getPromptsTemplatesFolder() + "/" + promptKey + ".yml";
            return loadPrompt(new File(path));
        }
    }

    /**
     * Loads all prompt configuration files from the specified folder.
     *
     * @param folderPath The folder containing YAML prompt templates.
     */
    public void loadPrompts(String folderPath) {
        try {
            File folder = new File(folderPath);
            if (folder.exists() && folder.isDirectory()) {
                // Filter YAML files and load each prompt configuration
                List<File> promptsFile = Arrays.stream(folder.listFiles())
                        .filter(e -> e.getName().endsWith(".yml"))
                        .toList();

                promptsFile.forEach(f -> {
                    PromptConfig pc = loadPrompt(f);
                    if (pc != null) {
                        this.prompts.put(pc.getKey(), pc);
                    } else {
                        logger.error("Failed to load prompt configuration from file: {}", f.getAbsolutePath());
                    }
                });
            } else {
                logger.error("Cannot load prompts: folder {} is invalid", folderPath);
            }
        } catch (Exception e) {
            logger.error("Error loading prompts from {}", folderPath, e);
        }
    }

    /**
     * Loads a single {@link PromptConfig} from a YAML file.
     *
     * @param file The YAML file containing the prompt configuration.
     * @return The loaded {@link PromptConfig} or {@code null} if an error occurs.
     */
    private PromptConfig loadPrompt(File file) {
        try {
            String content = FileUtils.readFileToString(file, Charset.defaultCharset());
            PromptConfig promptConfig = serialisationService.fromYaml(content, PromptConfig.class);
            if (promptConfig != null && promptConfig.getReviewer() != null) {
                String error = promptConfig.getReviewer().validate(promptConfig.getAiService());
                if (error != null) {
                    logger.error("Invalid reviewer in prompt config file {}: {}", file.getAbsolutePath(), error);
                    return null;
                }
            }
            return promptConfig;
        } catch (Exception e) {
            logger.error("Error while reading prompt config file: {}", file.getAbsolutePath(), e);
            return null;
        }
    }

    /**
     * Protected getter for the GenAi configuration.
     *
     * @return the PromptServiceConfig
     */
    protected PromptServiceConfig getGenAiConfig() {
        return genAiConfig;
    }

    /**
     * Protected getter for the SerialisationService.
     *
     * @return the SerialisationService
     */
    protected SerialisationService getSerialisationService() {
        return serialisationService;
    }

    /**
     * Estimate the number of tokens for a given text.
     *
     * @param text the text to estimate tokens for
     * @return the estimated token count
     */
    public int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        // Approximate: 1.3 tokens per word
        int words = text.split("\\s+").length;
        return (int) Math.ceil(words * 1.3);
    }

    /**
     * Estimate the number of tokens for a given prompt config.
     *
     * @param text the text to estimate tokens for
     * @return the estimated token count
     */
    public int estimateTokens(PromptConfig promptConfig) {
    	return estimateTokens(promptConfig.getSystemPrompt()) + estimateTokens(promptConfig.getUserPrompt());

    }


    /**
     * Health check for the Prompt Service.
     * <p>
     * Returns DOWN if a required provider is missing, or if the last external API call resulted
     * in an exception. A provider disabled on purpose by the configuration (Gemini without a
     * Vertex project, GOU-4154) is not missing: the health stays UP and lists the prompts it
     * leaves unavailable.
     * </p>
     *
     * @return the Health status.
     */
    @Override
    public Health health() {
        if (!hasRequiredProviders()) {
            return Health.down().withDetail("Error", "Missing GenAI provider configuration").build();
        }
        if (!externalApiHealthy) {
            return Health.down().withDetail("Error", "Exception encountered during external API call").build();
        }
        Map<String, String> disabledPrompts = promptsWithDisabledProvider();
        if (!disabledPrompts.isEmpty()) {
            return Health.up().withDetail("disabledPrompts", disabledPrompts).build();
        }
        return Health.up().build();
    }

    private boolean hasRequiredProviders() {
        for (PromptConfig promptConfig : prompts.values()) {
            if (promptConfig.getAiService() == null) {
                continue;
            }
            if (!providerRegistry.hasProvider(promptConfig.getAiService())
                    && !providerRegistry.isDisabled(promptConfig.getAiService())) {
                return false;
            }
            PromptReviewerConfig reviewer = promptConfig.getReviewer();
            if (reviewer != null && !providerRegistry.hasProvider(reviewer.getAiService())
                    && !providerRegistry.isDisabled(reviewer.getAiService())) {
                return false;
            }
        }
        return true;
    }

    private Map<String, String> promptsWithDisabledProvider() {
        Map<String, String> disabledPrompts = new TreeMap<>();
        for (PromptConfig promptConfig : prompts.values()) {
            if (promptConfig.getAiService() != null && providerRegistry.isDisabled(promptConfig.getAiService())) {
                disabledPrompts.put(promptConfig.getKey(), promptConfig.getAiService().name());
            }
        }
        return disabledPrompts;
    }

    /**
     * Has the output reviewed by the reviewer of the prompt, if any and if the output is sampled.
     * <p>
     * The reviewer templates get the prompt variables plus {@code SOURCE} (evaluated user prompt)
     * and {@code OUTPUT} (generated output). The verdict is added to the metadata under
     * {@code review}.
     * </p>
     *
     * @return the output to publish: the corrected output if the reviewer gave one, else the output
     * @throws PromptReviewRejectedException if the verdict is not {@code ok} or cannot be read
     */
    String review(String promptKey, PromptConfig pConf, Map<String, Object> variables, String source, String output,
                  Map<String, Object> metadata) throws SerialisationException {
        PromptReviewerConfig reviewer = pConf.getReviewer();
        if (reviewer == null) {
            return output;
        }
        if (!isSampled(reviewer.getSampleRate(), promptKey, source)) {
            reviewCounter(promptKey, reviewer, "skipped");
            return output;
        }

        Map<String, Object> reviewVariables = new HashMap<>();
        if (variables != null) {
            reviewVariables.putAll(variables);
        }
        reviewVariables.put("SOURCE", source);
        reviewVariables.put("OUTPUT", output);
        String systemPrompt = reviewer.getSystemPrompt() == null ? ""
                : evaluationService.thymeleafEval(reviewVariables, reviewer.getSystemPrompt());
        String userPrompt = evaluationService.thymeleafEval(reviewVariables, reviewer.getUserPrompt());

        ProviderRequest reviewRequest = new ProviderRequest(
                promptKey + "-review",
                systemPrompt,
                userPrompt,
                reviewer.getOptions(),
                RetrievalMode.EXTERNAL_SOURCES,
                REVIEW_JSON_SCHEMA,
                false,
                reviewer.getProviderOptions()
        );
        String rawVerdict;
        try {
            rawVerdict = providerRegistry.getProvider(reviewer.getAiService()).generateText(reviewRequest).getContent();
        } catch (RuntimeException e) {
            reviewCounter(promptKey, reviewer, "error");
            logger.error("Reviewer call failed for promptKey {}: {}", promptKey, e.getMessage(), e);
            throw e;
        }
        if (genAiConfig.isRecordEnabled() && genAiConfig.getRecordFolder() != null && rawVerdict != null) {
            try {
                File responseFile = new File(genAiConfig.getRecordFolder(), promptKey + "-review.txt");
                FileUtils.writeStringToFile(responseFile, rawVerdict, Charset.defaultCharset());
            } catch (Exception e) {
                logger.error("Error recording review for key {}: {}", promptKey, e.getMessage(), e);
            }
        }

        Map<String, Object> verdict;
        try {
            verdict = serialisationService.fromJsonTypeRef(cleanJsonMarkdown(rawVerdict),
                    new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            verdict = null;
        }
        if (verdict == null) {
            reviewCounter(promptKey, reviewer, "rejected");
            throw new PromptReviewRejectedException(promptKey, List.of("unreadable reviewer verdict"));
        }

        List<String> issues = new ArrayList<>();
        if (verdict.get("issues") instanceof Collection<?> list) {
            list.forEach(issue -> issues.add(String.valueOf(issue)));
        }
        Map<String, Object> reviewMetadata = new HashMap<>();
        reviewMetadata.put("provider", reviewer.getAiService().name());
        reviewMetadata.put("ok", verdict.get("ok"));
        reviewMetadata.put("issues", issues);
        metadata.put("review", reviewMetadata);

        if (!Boolean.TRUE.equals(verdict.get("ok"))) {
            reviewCounter(promptKey, reviewer, "rejected");
            logger.warn("Reviewer refused the output of prompt {}: {}", promptKey, issues);
            throw new PromptReviewRejectedException(promptKey, issues);
        }

        Object corrected = verdict.get("corrected");
        String published = output;
        if (corrected instanceof String text && !text.isBlank()) {
            published = text;
        } else if (corrected instanceof Map<?, ?> || corrected instanceof Collection<?>) {
            published = serialisationService.toJson(corrected);
        }
        boolean wasCorrected = !java.util.Objects.equals(published, output);
        reviewMetadata.put("corrected", wasCorrected);
        reviewCounter(promptKey, reviewer, wasCorrected ? "corrected" : "accepted");
        return published;
    }

    /**
     * Sampling of the reviewed outputs: a stable draw on the prompt key and the source, so that
     * the same input always gets the same decision.
     */
    static boolean isSampled(double sampleRate, String promptKey, String source) {
        if (sampleRate >= 1) {
            return true;
        }
        if (sampleRate <= 0) {
            return false;
        }
        byte[] seed = (promptKey + "\n" + (source == null ? "" : source)).getBytes(StandardCharsets.UTF_8);
        long draw = Math.floorMod(UUID.nameUUIDFromBytes(seed).getLeastSignificantBits(), 1_000_000L);
        return draw < sampleRate * 1_000_000;
    }

    private void reviewCounter(String promptKey, PromptReviewerConfig reviewer, String outcome) {
        meterRegistry.counter("prompt.review",
                "prompt", promptKey,
                "provider", reviewer.getAiService() != null ? reviewer.getAiService().name() : "UNKNOWN",
                "outcome", outcome).increment();
    }

    private String cleanJsonMarkdown(String text) {
        if (text == null) {
            return null;
        }
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)\\s*```");
        java.util.regex.Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        return text.trim();
    }

    private String repairJson(String promptKey, String raw, String jsonSchema, PromptConfig promptConfig)
            throws SerialisationException {
        String systemPrompt = "You are a JSON repair assistant. Return only valid JSON.";
        if (StringUtils.hasText(jsonSchema)) {
            systemPrompt += "\n\nEnsure the output matches this schema:\n" + jsonSchema;
        }
        String userPrompt = "Repair the following JSON response to be valid and match the schema.\n\n" + raw;
        ProviderRequest repairRequest = new ProviderRequest(
                promptKey + "-repair",
                systemPrompt,
                userPrompt,
                promptConfig.getOptions(),
                RetrievalMode.EXTERNAL_SOURCES,
                jsonSchema,
                false,
                promptConfig.getProviderOptions()
        );
        ProviderResult repairResult = providerRegistry.getProvider(promptConfig.getAiService()).generateText(repairRequest);
        if (genAiConfig.isRecordEnabled() && genAiConfig.getRecordFolder() != null) {
            try {
                File recordDir = new File(genAiConfig.getRecordFolder());
                if (!recordDir.exists()) {
                    recordDir.mkdirs();
                }
                File responseFile = new File(recordDir, promptKey + "-response-repaired.txt");
                FileUtils.writeStringToFile(responseFile, repairResult.getContent(), Charset.defaultCharset());
                logger.info("Recorded repaired prompt response content to file: {}", responseFile.getAbsolutePath());
            } catch (Exception e) {
                logger.error("Error recording repaired prompt response for key {}: {}", promptKey, e.getMessage(), e);
            }
        }
        return cleanJsonMarkdown(repairResult.getContent());
    }

    private void recordPromptRequest(String promptKey, PromptConfig updatedConfig, String systemPromptEvaluated,
                                     String userPromptEvaluated) {
        try {
            File recordDir = new File(genAiConfig.getRecordFolder());
            if (!recordDir.exists()) {
                recordDir.mkdirs();
            }
            String requestYaml = serialisationService.toYamLiteral(updatedConfig);
            File requestFile = new File(recordDir, promptKey + "-request.yaml");
            FileUtils.writeStringToFile(requestFile, requestYaml, Charset.defaultCharset());
            logger.info("Recorded prompt request to file: {}", requestFile.getAbsolutePath());

            int systemTokens = estimateTokens(systemPromptEvaluated);
            int userTokens = estimateTokens(userPromptEvaluated);
            String headerSystem = "####################################################################\n" +
                    "Generation Date: " + new Date() + "\n" +
                    "Prompt Type: SYSTEM\n" +
                    "Estimated Tokens: " + systemTokens + "\n" +
                    "####################################################################\n";
            String headerUser = "####################################################################\n" +
                    "Generation Date: " + new Date() + "\n" +
                    "Prompt Type: USER\n" +
                    "Estimated Tokens: " + userTokens + "\n" +
                    "####################################################################\n";
            String promptRecordContent = headerSystem + systemPromptEvaluated + "\n\n" + headerUser + userPromptEvaluated;
            File promptRecordFile = new File(recordDir, promptKey + "-request-prompts.txt");
            FileUtils.writeStringToFile(promptRecordFile, promptRecordContent, Charset.defaultCharset());
            logger.info("Recorded prompt texts to file: {}", promptRecordFile.getAbsolutePath());
        } catch (Exception e) {
            logger.error("Error recording prompt request for key {}: {}", promptKey, e.getMessage(), e);
        }
    }

    private void recordPromptResponse(String promptKey, String rawResponse) {
        try {
            File recordDir = new File(genAiConfig.getRecordFolder());
            if (!recordDir.exists()) {
                recordDir.mkdirs();
            }
            File responseFile = new File(recordDir, promptKey + "-response.txt");
            FileUtils.writeStringToFile(responseFile, rawResponse, Charset.defaultCharset());
            logger.info("Recorded prompt response content to file: {}", responseFile.getAbsolutePath());
        } catch (Exception e) {
            logger.error("Error recording prompt response for key {}: {}", promptKey, e.getMessage(), e);
        }
    }

    /**
     * Post-processes the generated content by applying configured replacements.
     *
     * @param content The content to process.
     * @return The processed content with replacements applied.
     */
    private String postProcess(String content) {
        if (content == null || genAiConfig.getReplacements() == null) {
            return content;
        }
        String processed = content;
        for (Entry<String, String> entry : genAiConfig.getReplacements().entrySet()) {
            processed = processed.replace(entry.getKey(), entry.getValue());
        }
        return processed;
    }
}
