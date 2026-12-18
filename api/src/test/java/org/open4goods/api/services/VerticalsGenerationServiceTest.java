package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.open4goods.api.config.yml.VerticalsGenerationConfig;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.NudgeToolConfig;
import org.open4goods.model.vertical.NudgeToolScore;
import org.open4goods.model.vertical.ScoreRange;
import org.open4goods.model.vertical.SubsetCriteria;
import org.open4goods.model.vertical.SubsetCriteriaOperator;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.services.evaluation.config.EvaluationConfig;
import org.open4goods.services.evaluation.service.EvaluationService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.prompt.config.PromptConfig;
import org.open4goods.services.prompt.service.PromptService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.ResourcePatternResolver;

class VerticalsGenerationServiceTest {

    @Test
    void generateAvailableImpactScoreCriteriasFragmentIncludesCoverageComments() {
        VerticalConfig target = verticalConfig("tv");
        target.setAvailableImpactScoreCriterias(List.of("TARGET_SCORE"));

        VerticalConfig other = verticalConfig("other");
        AttributeConfig scoreAttribute = new AttributeConfig();
        scoreAttribute.setKey("SCORE_ATTR");
        scoreAttribute.setAsScore(true);
        other.setAttributesConfig(new AttributesConfig(List.of(scoreAttribute)));
        other.setAvailableImpactScoreCriterias(List.of("SCORE_AVAILABLE"));
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(Map.of("SCORE_PONDER", 0.5));
        other.setImpactScoreConfig(impactScoreConfig);

        VerticalConfig defaultConfig = verticalConfig("_default");
        defaultConfig.setAvailableImpactScoreCriterias(List.of("DEFAULT_SCORE"));

        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(target, other));
        when(verticalsConfigService.getDefaultConfig()).thenReturn(defaultConfig);

        ProductRepository repository = mock(ProductRepository.class);
        when(repository.countMainIndexHavingVertical("tv")).thenReturn(100L);
        when(repository.countMainIndexHavingScore("SCORE_ATTR", "tv")).thenReturn(15L);
        when(repository.countMainIndexHavingScore("SCORE_AVAILABLE", "tv")).thenReturn(10L);
        when(repository.countMainIndexHavingScore("SCORE_PONDER", "tv")).thenReturn(9L);
        when(repository.countMainIndexHavingScore("DEFAULT_SCORE", "tv")).thenReturn(50L);
        when(repository.countMainIndexHavingScore("TARGET_SCORE", "tv")).thenReturn(40L);

        VerticalsGenerationService service = new VerticalsGenerationService(
                new VerticalsGenerationConfig(),
                repository,
                mock(SerialisationService.class),
                mock(GoogleTaxonomyService.class),
                verticalsConfigService,
                mock(ResourcePatternResolver.class),
                mock(EvaluationService.class),
                mock(IcecatFeatureResolver.class),
                mock(PromptService.class));

        String fragment = service.generateAvailableImpactScoreCriteriasFragment(target, 10);

        assertThat(fragment).contains("availableImpactScoreCriterias:");
        assertThat(fragment).contains("# coverage: 15% (15/100)");
        assertThat(fragment).contains("- SCORE_ATTR");
        assertThat(fragment).contains("# coverage: 10% (10/100)");
        assertThat(fragment).contains("- SCORE_AVAILABLE");
        assertThat(fragment).contains("# coverage: 50% (50/100)");
        assertThat(fragment).contains("- DEFAULT_SCORE");
        assertThat(fragment).doesNotContain("SCORE_PONDER");
        assertThat(fragment).doesNotContain("TARGET_SCORE");
    }

    @Test
    void generateEcoscoreYamlConfigWithAiResultTest() throws Exception {
        // Setup
        VerticalConfig vConf = verticalConfig("tv");
        vConf.setAvailableImpactScoreCriterias(List.of("SCORE_1", "SCORE_2", "MISSING_SCORE"));
        org.open4goods.model.vertical.ProductI18nElements frI18n = new org.open4goods.model.vertical.ProductI18nElements();
        frI18n.setVerticalHomeTitle("TV");
        vConf.setI18n(Map.of("fr", frI18n));

        PromptService promptService = mock(PromptService.class);
        SerialisationService serialisationService = mock(SerialisationService.class);
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.scoresCoverage(vConf)).thenReturn(Map.of("SCORE_1", 80L));
        when(repository.countMainIndexHavingScore("SCORE_2", "tv")).thenReturn(20L);
        when(repository.countMainIndexHavingScore("MISSING_SCORE", "tv")).thenReturn(0L);
        when(repository.countMainIndexTotal("tv")).thenReturn(100L);
        
        org.open4goods.services.prompt.config.PromptConfig promptConfig = new org.open4goods.services.prompt.config.PromptConfig();
        
        org.open4goods.model.ai.ImpactScoreAiResult aiResult = new org.open4goods.model.ai.ImpactScoreAiResult();
        org.open4goods.model.ai.ImpactScoreAiResult.CriteriaWeight cw1 = new org.open4goods.model.ai.ImpactScoreAiResult.CriteriaWeight();
        cw1.criterion = "SCORE_1";
        cw1.weight = 0.3;
        org.open4goods.model.ai.ImpactScoreAiResult.CriteriaWeight cw2 = new org.open4goods.model.ai.ImpactScoreAiResult.CriteriaWeight();
        cw2.criterion = "SCORE_2";
        cw2.weight = 0.7;
        aiResult.setCriteriaWeights(List.of(cw1, cw2));
        
        org.open4goods.services.prompt.dto.PromptResponse<org.open4goods.model.ai.ImpactScoreAiResult> response = new org.open4goods.services.prompt.dto.PromptResponse<>();
        response.setBody(aiResult);
        response.setPrompt(promptConfig);

        when(promptService.objectPrompt(
                org.mockito.ArgumentMatchers.eq("impactscore-generation"), 
                org.mockito.ArgumentMatchers.anyMap(), 
                org.mockito.ArgumentMatchers.eq(org.open4goods.model.ai.ImpactScoreAiResult.class)))
            .thenReturn(response);

        when(serialisationService.toYaml(org.mockito.ArgumentMatchers.any(ImpactScoreConfig.class))).thenAnswer(invocation -> {
            ImpactScoreConfig config = invocation.getArgument(0);
            return "criteriasPonderation: " + config.getCriteriasPonderation();
        });
        
        when(serialisationService.toJson(org.mockito.ArgumentMatchers.any()))
                .thenReturn("[\"SCORE_1\",\"SCORE_2\",\"MISSING_SCORE\"]");
        when(serialisationService.toYaml(org.mockito.ArgumentMatchers.any(org.open4goods.services.prompt.config.PromptConfig.class))).thenReturn("PROMPT");
        when(serialisationService.toJson(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn("JSON");

        VerticalsGenerationService service = new VerticalsGenerationService(
                new VerticalsGenerationConfig(),
                repository,
                serialisationService,
                mock(GoogleTaxonomyService.class),
                mock(VerticalsConfigService.class),
                mock(ResourcePatternResolver.class),
                mock(EvaluationService.class),
                mock(IcecatFeatureResolver.class),
                promptService);

        // Execute
        String result = service.generateEcoscoreYamlConfig(vConf);

        // Verify
        assertThat(result).contains("SCORE_1=0.3");
        assertThat(result).contains("SCORE_2=0.7");
        assertThat(result).contains("MISSING_SCORE=0.0");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> contextCaptor = ArgumentCaptor.forClass(Map.class);
        verify(promptService).objectPrompt(
                org.mockito.ArgumentMatchers.eq("impactscore-generation"),
                contextCaptor.capture(),
                org.mockito.ArgumentMatchers.eq(org.open4goods.model.ai.ImpactScoreAiResult.class));
        assertThat(contextCaptor.getValue().get("AVAILABLE_CRITERIAS_JSON"))
                .isEqualTo("[\"SCORE_1\",\"SCORE_2\",\"MISSING_SCORE\"]");
        assertThat(contextCaptor.getValue().get("AVAILABLE_CRITERIAS").toString())
                .contains("MISSING_SCORE : MISSING_SCORE - coverage 0 / 100 (0.0%)");
        assertThat(contextCaptor.getValue().get("CRITERIAS_STATS").toString())
                .contains("| MISSING_SCORE | 0 | 0 / 100 (0.0%) |");
    }

    @Test
    void generateMappingReturnsMatchingCategoriesFragment() throws Exception {
        String verticalId = "test-vertical";
        VerticalConfig vConf = verticalConfig(verticalId);

        ProductRepository repository = mock(ProductRepository.class);
        when(repository.exportVerticalWithOffersCountGreater(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt()))
            .thenReturn(Stream.empty());

        SerialisationService serialisationService = mock(SerialisationService.class);
        when(serialisationService.toYaml(org.mockito.ArgumentMatchers.anyMap())).thenReturn("matchingCategories:\n  all: [\"NEW_CAT\"]\n");

        VerticalsGenerationService service = new VerticalsGenerationService(
                new VerticalsGenerationConfig(),
                repository,
                serialisationService,
                mock(GoogleTaxonomyService.class),
                mock(VerticalsConfigService.class),
                mock(ResourcePatternResolver.class),
                mock(EvaluationService.class),
                mock(IcecatFeatureResolver.class),
                mock(PromptService.class));

        String result = service.generateMapping(vConf, 1);

        assertThat(result).isEqualTo("matchingCategories:\n  all: [\"NEW_CAT\"]\n");
    }

    @Test
    void computeNudgeToolThresholdsUpdatesThresholds() throws Exception {
        String verticalId = "tv";
        VerticalConfig vConf = verticalConfig(verticalId);
        NudgeToolScore score = new NudgeToolScore();
        score.setScoreName("ENERGY_CONSUMPTION");
        NudgeToolConfig nudgeToolConfig = new NudgeToolConfig();
        nudgeToolConfig.setScores(List.of(score));
        vConf.setNudgeToolConfig(nudgeToolConfig);

        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        when(verticalsConfigService.getConfigById(verticalId)).thenReturn(vConf);

        ProductRepository repository = mock(ProductRepository.class);
        when(repository.countMainIndexHavingScoreWithFilters(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(verticalId)))
                .thenReturn(50L);
        when(repository.getScoreRange(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(verticalId), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(new ScoreRange(0.0, 5.0));
        when(repository.countMainIndexHavingScoreThreshold(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(verticalId),
                org.mockito.ArgumentMatchers.any(SubsetCriteriaOperator.class), org.mockito.ArgumentMatchers.anyDouble()))
                .thenAnswer(invocation -> {
                    SubsetCriteriaOperator operator = invocation.getArgument(2);
                    double threshold = invocation.getArgument(3);
                    if (operator == SubsetCriteriaOperator.GREATER_THAN || operator == SubsetCriteriaOperator.GREATER_THAN_OR_EQUAL) {
                        return Math.round((5.0 - threshold) * 10);
                    }
                    if (operator == SubsetCriteriaOperator.LOWER_THAN || operator == SubsetCriteriaOperator.LOWER_THAN_OR_EQUAL) {
                        return Math.round(threshold * 10);
                    }
                    return 0L;
                });

        VerticalsGenerationService service = new VerticalsGenerationService(
                new VerticalsGenerationConfig(),
                repository,
                mock(SerialisationService.class),
                mock(GoogleTaxonomyService.class),
                verticalsConfigService,
                mock(ResourcePatternResolver.class),
                mock(EvaluationService.class),
                mock(IcecatFeatureResolver.class),
                mock(PromptService.class));

        VerticalConfig result = service.computeNudgeToolThresholds(verticalId);

        assertThat(result.getNudgeToolConfig().getScores().get(0).getScoreMinValue()).isEqualTo(3.13);
        assertThat(result.getNudgeToolConfig().getSubsets())
                .flatExtracting(VerticalSubset::getCriterias)
                .extracting(SubsetCriteria::getValue)
                .contains("1.88", "3.13");
    }

    @Test
    void computeNudgeToolThresholdsReturnsMinimalConfig() {
        String verticalId = "tv";
        VerticalConfig vConf = verticalConfig(verticalId);
        NudgeToolScore score = new NudgeToolScore();
        score.setScoreName("ENERGY_CONSUMPTION");
        NudgeToolConfig nudgeToolConfig = new NudgeToolConfig();
        nudgeToolConfig.setScores(List.of(score));
        vConf.setNudgeToolConfig(nudgeToolConfig);

        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        when(verticalsConfigService.getConfigById(verticalId)).thenReturn(vConf);

        ProductRepository repository = mock(ProductRepository.class);
        when(repository.getScoreRange(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(verticalId), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(new ScoreRange(0.0, 5.0));
        when(repository.countMainIndexHavingScoreWithFilters(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(verticalId)))
                .thenReturn(50L);
        when(repository.countMainIndexHavingScoreThreshold(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(verticalId),
                org.mockito.ArgumentMatchers.any(SubsetCriteriaOperator.class), org.mockito.ArgumentMatchers.anyDouble()))
                .thenReturn(17L);

        VerticalsGenerationService service = new VerticalsGenerationService(
                new VerticalsGenerationConfig(),
                repository,
                mock(SerialisationService.class),
                mock(GoogleTaxonomyService.class),
                verticalsConfigService,
                mock(ResourcePatternResolver.class),
                mock(EvaluationService.class),
                mock(IcecatFeatureResolver.class),
                mock(PromptService.class));

        VerticalConfig result = service.computeNudgeToolThresholds(verticalId);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(verticalId);
        assertThat(result.getNudgeToolConfig().getScores()).hasSize(1);
        assertThat(result.getNudgeToolConfig().getScores().get(0).getScoreMinValue()).isNotNull();
        assertThat(result.getNudgeToolConfig().getSubsets()).isNotEmpty();
    }

    /**
     * Language lines of the review-generation prompt (open4goods-config), as parameterised by GOU-4397. The
     * {@code ?:} default sits inside the expression: the strict dialect fails on a null variable, and a prompt
     * rendered by a build without these variables must still read FRENCH.
     */
    private static final String LANGUAGE_TEMPLATE = """
            - All generated text content MUST be written in [[${LANGUAGE ?: 'FRENCH'}]].
            Synthesize a structured, evidence-based product review (in [[${LANGUAGE ?: 'FRENCH'}]]) for:
            - baseLine: ONE ultra-synthetic [[${#strings.capitalize(#strings.toLowerCase(LANGUAGE ?: 'FRENCH'))}]] sentence
            """;

    /** The same lines as written before GOU-4397. */
    private static final String FRENCH_PROMPT = """
            - All generated text content MUST be written in FRENCH.
            Synthesize a structured, evidence-based product review (in FRENCH) for:
            - baseLine: ONE ultra-synthetic French sentence
            """;

    @Test
    void frenchPromptRendersAsBefore() {
        EvaluationService evaluation = new EvaluationService(new EvaluationConfig());

        assertThat(evaluation.thymeleafEval(VerticalsGenerationService.languageVariables("fr", "FR"), LANGUAGE_TEMPLATE))
                .isEqualTo(FRENCH_PROMPT);
        // A build that does not send the variables yet still renders the French prompt
        assertThat(evaluation.thymeleafEval(new HashMap<>(), LANGUAGE_TEMPLATE)).isEqualTo(FRENCH_PROMPT);
    }

    @Test
    void germanPromptIsParameterised() {
        EvaluationService evaluation = new EvaluationService(new EvaluationConfig());

        assertThat(evaluation.thymeleafEval(VerticalsGenerationService.languageVariables("de", "AT"), LANGUAGE_TEMPLATE))
                .isEqualTo("""
                        - All generated text content MUST be written in GERMAN.
                        Synthesize a structured, evidence-based product review (in GERMAN) for:
                        - baseLine: ONE ultra-synthetic German sentence
                        """);
    }

    @Test
    void languageVariablesRejectMalformedCodes() {
        assertThat(VerticalsGenerationService.languageVariables("DE", "at"))
                .containsEntry("LANGUAGE", "GERMAN")
                .containsEntry("LANGUAGE_CODE", "de")
                .containsEntry("MARKET", "AT");
        assertThatThrownBy(() -> VerticalsGenerationService.languageVariables(null, "FR"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> VerticalsGenerationService.languageVariables("de-AT", "AT"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> VerticalsGenerationService.languageVariables("zz", "AT"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> VerticalsGenerationService.languageVariables("de", "AUT"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ecoscoreContextCarriesLanguageAndMarket() throws Exception {
        VerticalConfig vConf = verticalConfig("tv");
        ProductI18nElements fr = new ProductI18nElements();
        fr.setVerticalHomeTitle("Téléviseurs");
        ProductI18nElements de = new ProductI18nElements();
        de.setVerticalHomeTitle("Fernseher");
        vConf.setI18n(Map.of("fr", fr, "de", de));

        assertThat(ecoscoreContext(new VerticalsGenerationConfig(), vConf))
                .containsEntry("LANGUAGE", "FRENCH")
                .containsEntry("LANGUAGE_CODE", "fr")
                .containsEntry("MARKET", "FR")
                .containsEntry("VERTICAL_NAME", "Téléviseurs");

        VerticalsGenerationConfig austria = new VerticalsGenerationConfig();
        austria.setLanguage("de");
        austria.setMarket("AT");
        assertThat(ecoscoreContext(austria, vConf))
                .containsEntry("LANGUAGE", "GERMAN")
                .containsEntry("LANGUAGE_CODE", "de")
                .containsEntry("MARKET", "AT")
                .containsEntry("VERTICAL_NAME", "Fernseher");

        // No French name in place of a missing German one
        vConf.setI18n(Map.of("fr", fr));
        assertThat(ecoscoreContext(austria, vConf).get("VERTICAL_NAME")).isNull();
    }

    private Map<String, Object> ecoscoreContext(VerticalsGenerationConfig config, VerticalConfig vConf) throws Exception {
        PromptService promptService = mock(PromptService.class);
        ProductRepository repository = mock(ProductRepository.class);
        SerialisationService serialisationService = mock(SerialisationService.class);
        when(serialisationService.toJson(org.mockito.ArgumentMatchers.any())).thenReturn("[]");
        VerticalsGenerationService service = new VerticalsGenerationService(config, repository, serialisationService,
                mock(GoogleTaxonomyService.class), mock(VerticalsConfigService.class), mock(ResourcePatternResolver.class),
                mock(EvaluationService.class), mock(IcecatFeatureResolver.class), promptService);
        when(promptService.resolvePrompt(org.mockito.ArgumentMatchers.eq("impactscore-generation"),
                org.mockito.ArgumentMatchers.anyMap(), org.mockito.ArgumentMatchers.any())).thenReturn(new PromptConfig());

        service.generateEcoscoreDryRun(vConf);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> contextCaptor = ArgumentCaptor.forClass(Map.class);
        verify(promptService).resolvePrompt(org.mockito.ArgumentMatchers.eq("impactscore-generation"),
                contextCaptor.capture(), org.mockito.ArgumentMatchers.any());
        return contextCaptor.getValue();
    }

    private VerticalConfig verticalConfig(String id) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        return config;
    }
}
