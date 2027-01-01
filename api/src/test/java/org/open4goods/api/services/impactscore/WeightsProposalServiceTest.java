package org.open4goods.api.services.impactscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.open4goods.api.config.yml.VerticalsGenerationConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.evaluation.config.EvaluationConfig;
import org.open4goods.services.evaluation.service.EvaluationService;
import org.open4goods.services.prompt.config.GenAiServiceType;
import org.open4goods.services.prompt.config.PromptConfig;
import org.open4goods.services.prompt.config.PromptServiceConfig;
import org.open4goods.services.prompt.service.PromptService;
import org.open4goods.services.prompt.service.provider.ProviderRegistry;
import org.open4goods.services.prompt.service.provider.ProviderResult;
import org.open4goods.services.prompt.service.provider.ProviderUsage;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The weights vote on the real refrigerator matrix (GOU-5819): proposals written beside the method, resume after a
 * failure, and the files of the method in force left byte for byte.
 */
class WeightsProposalServiceTest {

    private static final String CANDIDATE = "ENERGY_CONSUMPTION_ANNUAL";
    private static final String PAGE = "https://example.org/froid";
    private static final String QUOTE = "Le froid pèse lourd dans la facture.";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static VerticalsConfigService verticals;
    private static VerticalConfig refrigerator;

    @TempDir
    Path proposals;

    @BeforeAll
    static void loadVerticals() {
        verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
        refrigerator = verticals.getConfigById("refrigerator");
    }

    /** Every page holds the quote; every EU text is in force. */
    private static ProposalChecker checker() {
        return checker(new java.util.concurrent.atomic.AtomicBoolean(true));
    }

    private static ProposalChecker checker(java.util.concurrent.atomic.AtomicBoolean online) {
        return new ProposalChecker(new ProposalChecker.Evidence() {
            @Override
            public ProposalChecker.Page fetch(String url) {
                if (!online.get()) {
                    throw new IllegalStateException("timeout");
                }
                return new ProposalChecker.Page(200, "<p>" + QUOTE + "</p>");
            }

            @Override
            public Optional<Boolean> inForce(String celex) {
                return Optional.of(true);
            }
        });
    }

    /** An answer giving each criterion its weight, with two sources each so that heavy weights pass. */
    private static String answer(Map<String, Double> weights) {
        WeightsAnswer answer = new WeightsAnswer();
        weights.forEach((key, weight) -> {
            WeightsAnswer.Criterion criterion = new WeightsAnswer.Criterion();
            criterion.criterion = key;
            criterion.weight = weight;
            criterion.impact = "Impact";
            criterion.realGap = "Écart";
            criterion.figure = "Chiffre";
            criterion.publicSentenceFr = "Phrase publiable.";
            for (String url : List.of(PAGE + "/" + key, PAGE + "/" + key + "-2")) {
                WeightsAnswer.Source source = new WeightsAnswer.Source();
                source.url = url;
                source.title = "Titre";
                source.quote = QUOTE;
                source.celex = "";
                criterion.sources.add(source);
            }
            answer.criteria.add(criterion);
        });
        answer.searches = List.of("consommation réfrigérateur");
        return MAPPER.writeValueAsString(answer);
    }

    private static final Map<String, Double> WEIGHTS = Map.of("CLASSE_ENERGY", 0.4, "NOISE_LEVEL", 0.1,
            "WARRANTY", 0.2, "WEIGHT", 0.1, CANDIDATE, 0.2);

    private static ProviderResult result(GenAiServiceType provider, String model, Map<String, Double> weights,
            boolean truncated) {
        return new ProviderResult(provider, model, "{}", answer(weights), Map.of(
                ProviderResult.META_RESPONSE_MODEL, model + "-0925",
                ProviderResult.META_TRUNCATED, truncated,
                ProviderResult.META_COST_USD, 0.12,
                ProviderResult.META_SEARCH_QUERIES, List.of("étiquette énergie réfrigérateur"),
                "groundingMetadata", Map.of("groundingChunks", List.of(Map.of("web",
                        Map.of("uri", "https://vertexaisearch.example/redirect", "title", "x"))))));
    }

    private PromptService promptService() throws Exception {
        PromptService promptService = mock(PromptService.class);
        PromptConfig resolved = new PromptConfig();
        resolved.setSystemPrompt("system");
        resolved.setUserPrompt("user");
        when(promptService.resolvePrompt(eq(WeightsProposalService.PROMPT_KEY), anyMap(), eq(WeightsAnswer.class)))
                .thenReturn(resolved);
        return promptService;
    }

    private WeightsProposalService service(PromptService promptService) {
        VerticalsGenerationConfig config = new VerticalsGenerationConfig();
        config.setProposalsFolder(proposals.toString());
        return new WeightsProposalService(config, promptService, WeightsProposalServiceTest::checker, verticals);
    }

    /** SHA-256 of every impactscores/*.yml, in the sources and on the classpath the vertical was loaded from. */
    private static Map<String, String> impactScoreFiles() throws IOException {
        Map<String, String> hashes = new TreeMap<>();
        Path sources = Path.of("..", "verticals", "src", "main", "resources", "verticals", "impactscores");
        try (Stream<Path> files = Files.list(sources)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".yml")).toList()) {
                hashes.put("src:" + file.getFileName(), sha256(Files.readAllBytes(file)));
            }
        }
        for (Resource resource : new PathMatchingResourcePatternResolver()
                .getResources("classpath*:/verticals/impactscores/*.yml")) {
            try (InputStream in = resource.getInputStream()) {
                hashes.put("classpath:" + resource.getFilename(), sha256(in.readAllBytes()));
            }
        }
        return hashes;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void activeProductCriteriaOfTheRefrigeratorSumToOne() {
        Map<String, Double> active = WeightsProposalService.activeProductWeights(refrigerator);

        assertThat(active).containsOnlyKeys("CLASSE_ENERGY", "NOISE_LEVEL", "WARRANTY", "WEIGHT");
        assertThat(active.values().stream().mapToDouble(Double::doubleValue).sum()).isCloseTo(1.0,
                org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void voteWritesProposalsBesideTheMethodAndLeavesImpactScoresByteForByte() throws Exception {
        Map<String, String> before = impactScoreFiles();
        assertThat(before).containsKey("src:refrigerator.yml").containsKey("classpath:refrigerator.yml");
        PromptService promptService = promptService();
        when(promptService.executeResolved(any(), eq(GenAiServiceType.GEMINI), eq("gemini-3.1-pro-preview")))
                .thenReturn(result(GenAiServiceType.GEMINI, "gemini-3.1-pro-preview", WEIGHTS, false));
        when(promptService.executeResolved(any(), eq(GenAiServiceType.OPEN_AI), eq("gpt-5.2")))
                .thenReturn(result(GenAiServiceType.OPEN_AI, "gpt-5.2", WEIGHTS, false));

        WeightsProposalService.VoteResult vote = service(promptService).vote(refrigerator, List.of(CANDIDATE),
                List.of(), List.of("GEMINI:gemini-3.1-pro-preview", "OPEN_AI:gpt-5.2"), 2,
                LocalDate.parse("2026-12-31"));

        assertThat(impactScoreFiles()).isEqualTo(before);
        Path folder = proposals.resolve("refrigerator");
        try (Stream<Path> files = Files.list(folder)) {
            assertThat(files.map(f -> f.getFileName().toString()).sorted().toList()).containsExactly(
                    "2026-12-31-gemini-3.1-pro-preview-1.json", "2026-12-31-gemini-3.1-pro-preview-2.json",
                    "2026-12-31-gpt-5.2-1.json", "2026-12-31-gpt-5.2-2.json", "2026-12-31-vote.json");
        }
        JsonNode file = MAPPER.readTree(folder.resolve("2026-12-31-gemini-3.1-pro-preview-1.json").toFile());
        assertThat(file.path("status").asString()).isEqualTo("ACCEPTED");
        assertThat(file.path("responseModel").asString()).isEqualTo("gemini-3.1-pro-preview-0925");
        assertThat(file.path("promptFingerprint").asString()).hasSize(16);
        assertThat(file.path("costUsd").asDouble()).isEqualTo(0.12);
        assertThat(file.path("weights").path(CANDIDATE).asDouble()).isEqualTo(0.2);
        assertThat(file.path("answer").path("criteria").get(0).path("public_sentence_fr").asString())
                .isEqualTo("Phrase publiable.");
        assertThat(file.path("evidence").path("searchQueries").toString()).contains("étiquette énergie réfrigérateur");
        assertThat(file.path("evidence").path("pagesConsulted").toString())
                .contains("https://vertexaisearch.example/redirect").contains(PAGE + "/WARRANTY");
        assertThat(vote.statistics().counts().get("OPEN_AI:gpt-5.2"))
                .containsEntry(WeightsProposal.Status.ACCEPTED, 2);
        assertThat(vote.statistics().betweenModels()).isZero();
        assertThat(vote.statistics().medianWeights().get(CANDIDATE)).isCloseTo(0.2,
                org.assertj.core.data.Offset.offset(1e-9));
        assertThat(MAPPER.readTree(folder.resolve("2026-12-31-vote.json").toFile()).path("movedVsActive").asDouble())
                .isPositive();
    }

    @Test
    void voteResumesOnlyTheIncompleteRuns() throws Exception {
        PromptService promptService = promptService();
        when(promptService.executeResolved(any(), eq(GenAiServiceType.CLAUDE_CLI), eq("claude-opus-5-6")))
                .thenReturn(result(GenAiServiceType.CLAUDE_CLI, "claude-opus-5-6", WEIGHTS, false))
                .thenThrow(new IllegalStateException("Claude CLI not logged in"))
                .thenReturn(result(GenAiServiceType.CLAUDE_CLI, "claude-opus-5-6", WEIGHTS, true))
                .thenReturn(result(GenAiServiceType.CLAUDE_CLI, "claude-opus-5-6", WEIGHTS, false));
        WeightsProposalService service = service(promptService);
        LocalDate date = LocalDate.parse("2026-12-31");
        List<String> models = List.of("CLAUDE_CLI:claude-opus-5-6");

        WeightsProposalService.VoteResult first = service.vote(refrigerator, List.of(CANDIDATE), null, models, 3,
                date);

        assertThat(first.proposals()).extracting(WeightsProposal::status).containsExactly(
                WeightsProposal.Status.ACCEPTED, WeightsProposal.Status.INCOMPLETE, WeightsProposal.Status.REJECTED);
        assertThat(first.proposals().get(1).error()).contains("not logged in");
        assertThat(first.proposals().get(2).rejections()).extracting(ProposalChecker.Rejection::check)
                .containsExactly(ProposalChecker.Check.TRUNCATED);

        WeightsProposalService.VoteResult second = service.vote(refrigerator, List.of(CANDIDATE), null, models, 3,
                date);

        // The accepted and the rejected runs are read back; only the incomplete one runs again
        verify(promptService, times(4)).executeResolved(any(), eq(GenAiServiceType.CLAUDE_CLI), eq("claude-opus-5-6"));
        assertThat(second.proposals()).extracting(WeightsProposal::status).containsExactly(
                WeightsProposal.Status.ACCEPTED, WeightsProposal.Status.ACCEPTED, WeightsProposal.Status.REJECTED);
        assertThat(second.statistics().withinModel().get("CLAUDE_CLI:claude-opus-5-6")).isZero();
    }

    @Test
    void runWhosePagesDidNotAnswerIsCheckedAgainWithoutCallingTheModel() throws Exception {
        PromptService promptService = promptService();
        when(promptService.executeResolved(any(), eq(GenAiServiceType.GEMINI), eq("g")))
                .thenReturn(result(GenAiServiceType.GEMINI, "g", WEIGHTS, false));
        java.util.concurrent.atomic.AtomicBoolean online = new java.util.concurrent.atomic.AtomicBoolean(false);
        VerticalsGenerationConfig config = new VerticalsGenerationConfig();
        config.setProposalsFolder(proposals.toString());
        WeightsProposalService service = new WeightsProposalService(config, promptService, () -> checker(online),
                verticals);
        LocalDate date = LocalDate.parse("2026-12-31");

        WeightsProposal first = service.vote(refrigerator, List.of(CANDIDATE), List.of(), List.of("GEMINI:g"), 1, date)
                .proposals().get(0);
        online.set(true);
        WeightsProposal second = service.vote(refrigerator, List.of(CANDIDATE), List.of(), List.of("GEMINI:g"), 1, date)
                .proposals().get(0);

        assertThat(first.status()).isEqualTo(WeightsProposal.Status.INCOMPLETE);
        assertThat(second.status()).isEqualTo(WeightsProposal.Status.ACCEPTED);
        assertThat(second.costUsd()).isEqualTo(0.12);
        assertThat(second.evidence().searchQueries()).containsExactly("étiquette énergie réfrigérateur");
        verify(promptService, times(1)).executeResolved(any(), any(), any());
    }

    @Test
    void voteRefusesToMixTwoPrompts() throws Exception {
        PromptService promptService = promptService();
        when(promptService.executeResolved(any(), eq(GenAiServiceType.GEMINI), eq("g")))
                .thenReturn(result(GenAiServiceType.GEMINI, "g", WEIGHTS, false));
        WeightsProposalService service = service(promptService);
        LocalDate date = LocalDate.parse("2026-12-31");
        service.vote(refrigerator, List.of(CANDIDATE), List.of(), List.of("GEMINI:g"), 1, date);
        PromptConfig changed = new PromptConfig();
        changed.setUserPrompt("another prompt");
        when(promptService.resolvePrompt(any(), anyMap(), any())).thenReturn(changed);

        assertThatThrownBy(
                () -> service.vote(refrigerator, List.of(CANDIDATE), List.of(), List.of("GEMINI:g"), 1, date))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("use another date");
    }

    @Test
    void promptListsActiveCriteriaCandidatesDirectionAndBounds() throws Exception {
        PromptService promptService = promptService();

        service(promptService).resolvePrompt(refrigerator, List.of(CANDIDATE, "CLASSE_ENERGY"), null);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> context = ArgumentCaptor.forClass(Map.class);
        verify(promptService).resolvePrompt(eq(WeightsProposalService.PROMPT_KEY), context.capture(),
                eq(WeightsAnswer.class));
        assertThat(context.getValue()).containsEntry("LANGUAGE", "FRENCH").containsEntry("MARKET", "FR")
                .containsEntry("METHODOLOGY_VERSION", 2).containsKey("VERTICAL_NAME");
        String criteria = (String) context.getValue().get("CRITERIA");
        assertThat(criteria).contains("- CLASSE_ENERGY (actif) : ").contains("- " + CANDIDATE + " (candidat) : ")
                .contains("Bornes : normalisation").contains("du produit. Meilleur quand")
                // Neither the brand criteria, nor what would suggest the answer or weigh the availability of data
                .doesNotContain("BRAND_").doesNotContain("poids actuel").doesNotContain("absente");
        // A candidate already active is listed once
        assertThat(criteria.lines().filter(l -> l.startsWith("- CLASSE_ENERGY ")).count()).isEqualTo(1);
        List<String> keys = new ArrayList<>(new LinkedHashSet<>(
                MAPPER.readValue((String) context.getValue().get("CRITERIA_JSON"), List.class)));
        assertThat(keys).containsExactlyInAnyOrder("CLASSE_ENERGY", "NOISE_LEVEL", "WARRANTY", "WEIGHT", CANDIDATE);
        assertThat(Set.copyOf(keys)).hasSize(5);
    }

    /** The real prompt service on a template that holds the criteria only. No provider: a call would fail. */
    private PromptService realPrompts() throws Exception {
        Files.writeString(proposals.resolve(WeightsProposalService.PROMPT_KEY + ".yml"), """
                key: "impactscore-generation"
                aiService: "GEMINI"
                systemPrompt: "Pondère."
                userPrompt: |
                  [(${CRITERIA})]
                  [(${CRITERIA_JSON})]
                """);
        PromptServiceConfig prompts = new PromptServiceConfig();
        prompts.setEnabled(true);
        prompts.setPromptsTemplatesFolder(proposals.toString());
        return new PromptService(prompts, new SerialisationService(), new EvaluationService(new EvaluationConfig()),
                new SimpleMeterRegistry(), new ProviderRegistry(List.of()));
    }

    /** The criteria the CTO fixed for the vote of GOU-5823, on the shipped verticals. */
    @Test
    void promptOfTheVoteListsTheCriteriaFixedForEachVertical() throws Exception {
        WeightsProposalService service = service(realPrompts());

        String tv = service.resolvePrompt(verticals.getConfigById("tv"), List.of("DISPLAY_PANEL_FAMILY"),
                List.of("CLASSE_ENERGY_HDR", "POWER_CONSUMPTION_STANDBY_NETWORKD")).getUserPrompt();
        assertThat(tv).contains("- CLASSE_ENERGY_SDR (actif) : ")
                .doesNotContain("CLASSE_ENERGY_HDR", "POWER_CONSUMPTION_STANDBY_NETWORKD")
                .containsPattern("- DISPLAY_PANEL_FAMILY \\(candidat\\) : Dalle LCD .*OLED.* Meilleur quand la valeur est "
                        + "plus haute\\. Bornes : .*min fixe 0\\.0, max fixe 1\\.0\\. Valeurs : LCD = 1, OLED = 0\\.\n");

        String dishwasher = service.resolvePrompt(verticals.getConfigById("dishwasher"), null,
                List.of("CLASSE_ENERGY")).getUserPrompt();
        assertThat(dishwasher).contains("- ENERGY_EFFICIENCY_INDEX (actif) : ").doesNotContain("CLASSE_ENERGY");

        String smartphones = service.resolvePrompt(verticals.getConfigById("smartphones"),
                List.of("BATTERY_ENDURANCE_CYCLES", "FREE_FALL_RELIABILITY_CLASS"), null).getUserPrompt();
        assertThat(smartphones).contains("- BATTERY_ENDURANCE_CYCLES (candidat) : Nombre de cycles de charge")
                .contains("- FREE_FALL_RELIABILITY_CLASS (candidat) : Résistance aux chutes répétées");
    }

    /** The votes already run keep their fingerprint: the catalogue is read only for a criterion out of the matrix. */
    @Test
    void promptWithoutExclusionNorCriterionOutOfTheMatrixDoesNotReadTheCatalogue() throws Exception {
        PromptService prompts = realPrompts();
        VerticalsGenerationConfig config = new VerticalsGenerationConfig();
        WeightsProposalService matrixOnly = new WeightsProposalService(config, prompts,
                WeightsProposalServiceTest::checker, mock(VerticalsConfigService.class));
        List<VerticalConfig> voted = verticals.getConfigsWithoutDefault().stream()
                .filter(vertical -> !WeightsProposalService.activeProductWeights(vertical).isEmpty()).toList();

        assertThat(voted).extracting(VerticalConfig::getId).contains("refrigerator", "tv", "smartphones");
        for (VerticalConfig vertical : voted) {
            assertThat(WeightsProposalService.fingerprint(service(prompts).resolvePrompt(vertical, null, List.of())))
                    .as(vertical.getId())
                    .isEqualTo(WeightsProposalService.fingerprint(matrixOnly.resolvePrompt(vertical, null, null)));
        }
        assertThat(service(prompts).resolvePrompt(refrigerator, List.of(CANDIDATE), null).getUserPrompt())
                .isEqualTo(matrixOnly.resolvePrompt(refrigerator, List.of(CANDIDATE), null).getUserPrompt())
                .doesNotContain("Valeurs :");
    }

    @Test
    void mistypedCriteriaAreRefusedBeforeAnyCall() throws Exception {
        PromptService promptService = promptService();
        WeightsProposalService service = service(promptService);
        VerticalConfig tv = verticals.getConfigById("tv");
        LocalDate date = LocalDate.parse("2026-12-31");
        List<String> models = List.of("GEMINI:g");

        assertThatThrownBy(() -> service.vote(tv, null, List.of("CLASSE_ENERGY_HRD"), models, 1, date))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[CLASSE_ENERGY_HRD]")
                .hasMessageContaining("CLASSE_ENERGY_HDR");
        assertThatThrownBy(() -> service.vote(tv, List.of("DISPLAY_PANEL_FAMILLY"), null, models, 1, date))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[DISPLAY_PANEL_FAMILLY]");
        assertThatThrownBy(() -> service.vote(tv, List.of("WARRANTY"), List.of("WARRANTY"), models, 1, date))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Both candidate and excluded");

        verify(promptService, never()).executeResolved(any(), any(), any());
    }

    /** Models that keep the relative weights of the criteria left agree with the method: an exclusion is no gap. */
    @Test
    void excludedCriterionIsKeptInTheFileAndIsNoGapWithTheMethod() throws Exception {
        VerticalConfig dishwasher = verticals.getConfigById("dishwasher");
        Map<String, Double> left = WeightsProposalService.activeProductWeights(dishwasher);
        double share = 1 - left.remove("CLASSE_ENERGY");
        left.replaceAll((key, weight) -> weight / share);
        PromptService promptService = promptService();
        when(promptService.executeResolved(any(), eq(GenAiServiceType.GEMINI), eq("g")))
                .thenReturn(result(GenAiServiceType.GEMINI, "g", left, false));
        WeightsProposalService service = service(promptService);
        LocalDate date = LocalDate.parse("2026-12-31");

        WeightsProposalService.VoteResult vote = service.vote(dishwasher, null, List.of("CLASSE_ENERGY"),
                List.of("GEMINI:g"), 1, date);

        assertThat(vote.proposals()).extracting(WeightsProposal::status)
                .containsExactly(WeightsProposal.Status.ACCEPTED);
        assertThat(vote.statistics().movedVsActive()).isCloseTo(0.0, org.assertj.core.data.Offset.offset(1e-9));
        Path file = proposals.resolve("dishwasher").resolve("2026-12-31-g-1.json");
        ObjectNode written = (ObjectNode) MAPPER.readTree(file.toFile());
        assertThat(written.path("excluded").toString()).isEqualTo("[\"CLASSE_ENERGY\"]");
        assertThat(written.path("activeWeights").has("CLASSE_ENERGY")).isFalse();
        assertThat(written.path("activeWeights").path("WARRANTY").asDouble())
                .isCloseTo(left.get("WARRANTY"), org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void fileWrittenBeforeTheExclusionsIsReadBack() throws Exception {
        PromptService promptService = promptService();
        when(promptService.executeResolved(any(), eq(GenAiServiceType.GEMINI), eq("g")))
                .thenReturn(result(GenAiServiceType.GEMINI, "g", WEIGHTS, false));
        WeightsProposalService service = service(promptService);
        LocalDate date = LocalDate.parse("2026-12-31");
        service.vote(refrigerator, List.of(CANDIDATE), null, List.of("GEMINI:g"), 1, date);
        Path file = proposals.resolve("refrigerator").resolve("2026-12-31-g-1.json");
        ObjectNode old = (ObjectNode) MAPPER.readTree(file.toFile());
        assertThat(old.remove("excluded")).isNotNull();
        Files.writeString(file, MAPPER.writeValueAsString(old));

        WeightsProposal read = service.vote(refrigerator, List.of(CANDIDATE), null, List.of("GEMINI:g"), 1, date)
                .proposals().get(0);

        assertThat(read.status()).isEqualTo(WeightsProposal.Status.ACCEPTED);
        assertThat(read.excluded()).isEmpty();
        verify(promptService, times(1)).executeResolved(any(), any(), any());
    }

    @Test
    void fileNameKeepsTheModelAndTheRun() {
        assertThat(WeightsProposalService.fileName(LocalDate.parse("2026-12-31"), "OPEN_AI:gpt-5.2", 3))
                .isEqualTo("2026-12-31-gpt-5.2-3.json");
        assertThat(WeightsProposalService.fileName(LocalDate.parse("2026-12-31"), "GEMINI:models/gemini 3", 1))
                .isEqualTo("2026-12-31-models-gemini-3-1.json");
        assertThat(WeightsProposalService.fileName(LocalDate.parse("2026-12-31"), "CLAUDE_CLI", 1))
                .isEqualTo("2026-12-31-claude_cli-1.json");
    }

    @Test
    void consumptionIsKeptPerRunAndTotalledPerModel() throws Exception {
        PromptService promptService = promptService();
        ProviderResult openAi = new ProviderResult(GenAiServiceType.OPEN_AI, "o", "{}", answer(WEIGHTS), Map.of(
                ProviderResult.META_USAGE, new ProviderUsage(9000, 2500, 1800L, 4)));
        ProviderResult cut = new ProviderResult(GenAiServiceType.OPEN_AI, "o", "{}", "", Map.of(
                ProviderResult.META_TRUNCATED, true,
                ProviderResult.META_USAGE, new ProviderUsage(1000, 32000, 32000L, 1)));
        when(promptService.executeResolved(any(), eq(GenAiServiceType.OPEN_AI), eq("o"))).thenReturn(openAi, cut)
                .thenThrow(new IllegalStateException("HTTP 500"));
        when(promptService.executeResolved(any(), eq(GenAiServiceType.CLAUDE_CLI), eq("c")))
                .thenReturn(new ProviderResult(GenAiServiceType.CLAUDE_CLI, "c", "{}", answer(WEIGHTS), Map.of(
                        ProviderResult.META_COST_USD, 0.5,
                        ProviderResult.META_USAGE, new ProviderUsage(100, 200, null, 2))));

        WeightsProposalService.VoteResult vote = service(promptService).vote(refrigerator, List.of(CANDIDATE),
                List.of(), List.of("OPEN_AI:o", "CLAUDE_CLI:c"), 3, LocalDate.parse("2026-12-31"));

        // A rejected answer is paid too; a failed call has an unknown consumption
        assertThat(vote.statistics().usage())
                .containsEntry("OPEN_AI:o", new VoteStatistics.ModelUsage(10000, 34500, 33800L, 5, null, 1))
                .containsEntry("CLAUDE_CLI:c", new VoteStatistics.ModelUsage(300, 600, null, 6, 1.5, 0));
        Path folder = proposals.resolve("refrigerator");
        JsonNode run = MAPPER.readTree(folder.resolve("2026-12-31-o-1.json").toFile());
        assertThat(run.path("usage").path("reasoningTokens").asLong()).isEqualTo(1800);
        assertThat(run.path("usage").path("searches").asInt()).isEqualTo(4);
        assertThat(MAPPER.readTree(folder.resolve("2026-12-31-vote.json").toFile()).path("usage").path("OPEN_AI:o")
                .path("outputTokens").asLong()).isEqualTo(34500);
    }

    @Test
    void secondVoteIsRefusedWhileTheFirstRuns() throws Exception {
        PromptService promptService = promptService();
        CountDownLatch calling = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(promptService.executeResolved(any(), eq(GenAiServiceType.GEMINI), eq("g"))).thenAnswer(call -> {
            calling.countDown();
            assertThat(release.await(30, TimeUnit.SECONDS)).isTrue();
            return result(GenAiServiceType.GEMINI, "g", WEIGHTS, false);
        });
        LocalDate date = LocalDate.parse("2026-12-31");
        WeightsProposalService service = service(promptService);
        Callable<WeightsProposalService.VoteResult> vote = () -> service.vote(refrigerator, List.of(CANDIDATE),
                List.of(), List.of("GEMINI:g"), 1, date);
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<WeightsProposalService.VoteResult> first = executor.submit(vote);
            try {
                assertThat(calling.await(30, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(vote::call)
                        .isInstanceOf(WeightsProposalService.VoteAlreadyRunningException.class);
            } finally {
                release.countDown();
            }
            assertThat(first.get(30, TimeUnit.SECONDS).proposals()).hasSize(1);
        }

        // Once it ends, the same request reads its result without another call
        assertThat(vote.call().proposals()).extracting(WeightsProposal::status)
                .containsExactly(WeightsProposal.Status.ACCEPTED);
        verify(promptService, times(1)).executeResolved(any(), any(), any());
    }
}
