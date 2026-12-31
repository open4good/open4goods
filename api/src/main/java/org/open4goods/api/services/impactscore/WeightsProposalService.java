package org.open4goods.api.services.impactscore;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.config.yml.VerticalsGenerationConfig;
import org.open4goods.api.services.VerticalsGenerationService;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationParams;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.open4goods.services.prompt.config.GenAiServiceType;
import org.open4goods.services.prompt.config.PromptConfig;
import org.open4goods.services.prompt.service.PromptService;
import org.open4goods.services.prompt.service.provider.ProviderResult;
import org.open4goods.services.prompt.service.provider.ProviderUsage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Generates ImpactScore weights proposals beside the method in force (GOU-5819). It reads the active matrix of
 * the vertical and a list of candidate criteria, asks M models N times each, checks every answer, and writes one
 * file per run plus the vote statistics under {@code proposals/<vertical>/}. It never writes an
 * {@code impactscores/*.yml} file: changing the method stays a reviewed change of that file.
 */
public class WeightsProposalService {

    private static final Logger LOGGER = LoggerFactory.getLogger(WeightsProposalService.class);

    public static final String PROMPT_KEY = "impactscore-generation";

    private final VerticalsGenerationConfig config;
    private final PromptService promptService;
    private final Supplier<ProposalChecker> checkers;
    private final JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    public WeightsProposalService(VerticalsGenerationConfig config, PromptService promptService,
            Supplier<ProposalChecker> checkers) {
        this.config = config;
        this.promptService = promptService;
        this.checkers = checkers;
    }

    /**
     * The outcome of a vote.
     *
     * @param folder     the folder of the proposal files
     * @param proposals  every proposal of the vote, read back for the runs already done
     * @param statistics the vote statistics, also written as {@code <date>-vote.json}
     */
    public record VoteResult(String folder, List<WeightsProposal> proposals, VoteStatistics statistics) {
    }

    /** A vote already runs for the vertical. */
    public static class VoteAlreadyRunningException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        public VoteAlreadyRunningException(String message) {
            super(message);
        }
    }

    /**
     * The product criteria of the active matrix, rescaled to a sum of 1: the brand criteria keep the share decided
     * outside the model, so the vote weights the product criteria among themselves.
     *
     * @param vConf the vertical
     * @return the active product weights, in file order
     */
    public static Map<String, Double> activeProductWeights(VerticalConfig vConf) {
        ImpactScoreConfig isc = vConf.getImpactScoreConfig();
        Map<String, Double> weights = new LinkedHashMap<>();
        if (isc != null) {
            isc.activeCriteriasPonderation().forEach((key, weight) -> {
                if (weight != null && !isc.isOutOfCoverage(key)) {
                    weights.put(key, weight);
                }
            });
        }
        double sum = weights.values().stream().mapToDouble(Double::doubleValue).sum();
        if (sum > 0) {
            weights.replaceAll((key, weight) -> weight / sum);
        }
        return weights;
    }

    /**
     * Resolves the prompt for a vertical without calling any model.
     *
     * @param vConf      the vertical
     * @param candidates candidate criteria to weight beside the active ones
     * @return the resolved prompt, with the JSON schema of {@link WeightsAnswer}
     */
    public PromptConfig resolvePrompt(VerticalConfig vConf, Collection<String> candidates) throws Exception {
        return resolvePrompt(vConf, candidates, LocalDate.now());
    }

    private PromptConfig resolvePrompt(VerticalConfig vConf, Collection<String> candidates, LocalDate date)
            throws Exception {
        return promptService.resolvePrompt(PROMPT_KEY, context(vConf, candidates, date), WeightsAnswer.class);
    }

    /**
     * Runs the vote: each model {@code runs} times. A run whose file exists, accepted or rejected, is not run
     * again; an incomplete one is, from its saved answer when only a check could not run. A provider failure is
     * written as incomplete and the vote goes on.
     *
     * @param vConf      the vertical
     * @param candidates candidate criteria
     * @param models     models as {@code PROVIDER:model}, such as {@code GEMINI:gemini-3.1-pro-preview}; the
     *                   configured list when empty
     * @param runsPerModel runs per model; the configured count when null
     * @param date       the vote date, part of the file names
     * @return the proposals and their statistics
     * @throws VoteAlreadyRunningException when a vote already runs for this vertical: two would pay each run twice
     * @throws IllegalStateException when the files of that date answer another prompt, or other criteria
     */
    public VoteResult vote(VerticalConfig vConf, Collection<String> candidates, List<String> models,
            Integer runsPerModel, LocalDate date) throws Exception {
        Path root = Path.of(config.getProposalsFolder());
        Files.createDirectories(root);
        // A file lock, not a flag: the vote can also run from the build host (WeightsVoteManualTest), and the system
        // frees it when the process dies
        try (FileChannel channel = FileChannel.open(root.resolve("." + vConf.getId() + ".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock lock = tryLock(channel)) {
            if (lock == null) {
                throw new VoteAlreadyRunningException("A vote already runs for " + vConf.getId()
                        + ": wait for its end, then send the same request to read its result");
            }
            return runVote(vConf, candidates, models, runsPerModel, date);
        }
    }

    private static FileLock tryLock(FileChannel channel) throws IOException {
        try {
            return channel.tryLock();
        } catch (OverlappingFileLockException e) {
            return null;
        }
    }

    private VoteResult runVote(VerticalConfig vConf, Collection<String> candidates, List<String> models,
            Integer runsPerModel, LocalDate date) throws Exception {
        if (models == null || models.isEmpty()) {
            models = config.getVoteModels();
        }
        int runs = runsPerModel == null ? config.getVoteRuns() : runsPerModel;
        if (models == null || models.isEmpty() || runs < 1) {
            throw new IllegalArgumentException("A vote needs at least one model and one run");
        }
        Map<String, Double> active = activeProductWeights(vConf);
        List<String> candidateList = candidates == null ? List.of()
                : candidates.stream().filter(c -> !active.containsKey(c)).distinct().toList();
        Set<String> expected = new LinkedHashSet<>(active.keySet());
        expected.addAll(candidateList);
        if (expected.isEmpty()) {
            throw new IllegalStateException("No active criterion nor candidate for vertical " + vConf.getId());
        }
        PromptConfig resolved = resolvePrompt(vConf, candidateList, date);
        String fingerprint = fingerprint(resolved);
        Path folder = Path.of(config.getProposalsFolder(), vConf.getId());
        Files.createDirectories(folder);
        ProposalChecker checker = checkers.get();
        int version = vConf.getImpactScoreConfig() == null ? 0
                : vConf.getImpactScoreConfig().effectiveMethodologyVersion();

        List<WeightsProposal> proposals = new ArrayList<>();
        for (String spec : models) {
            for (int run = 1; run <= runs; run++) {
                Path file = folder.resolve(fileName(date, spec, run));
                WeightsProposal done = read(file);
                if (done != null && !fingerprint.equals(done.promptFingerprint())) {
                    throw new IllegalStateException(file.getFileName() + " answers another prompt or other criteria ("
                            + done.promptFingerprint() + ", now " + fingerprint + "): use another date");
                }
                if (done != null && done.status() != WeightsProposal.Status.INCOMPLETE) {
                    proposals.add(done);
                    continue;
                }
                WeightsProposal proposal = done != null && done.rawContent() != null
                        ? checked(done, checker, expected)
                        : runOnce(vConf, resolved, spec, run, date, fingerprint, version, active, candidateList,
                                expected, checker);
                Files.writeString(file, mapper.writeValueAsString(proposal), StandardCharsets.UTF_8);
                LOGGER.info("Weights proposal {} for {}: {}", file.getFileName(), vConf.getId(), proposal.status());
                proposals.add(proposal);
            }
        }
        VoteStatistics statistics = VoteStatistics.of(proposals, expected, active);
        Files.writeString(folder.resolve(date + "-vote.json"), mapper.writeValueAsString(statistics),
                StandardCharsets.UTF_8);
        return new VoteResult(folder.toString(), proposals, statistics);
    }

    private WeightsProposal runOnce(VerticalConfig vConf, PromptConfig resolved, String spec, int run,
            LocalDate date, String fingerprint, int version, Map<String, Double> active, List<String> candidates,
            Set<String> expected, ProposalChecker checker) {
        long start = System.currentTimeMillis();
        ProviderResult result;
        try {
            String[] parts = spec.split(":", 2);
            result = promptService.executeResolved(resolved, GenAiServiceType.valueOf(parts[0]),
                    parts.length > 1 ? parts[1] : null);
        } catch (RuntimeException e) {
            LOGGER.warn("Weights run {} #{} failed for {}: {}", spec, run, vConf.getId(), e.getMessage());
            return new WeightsProposal(vConf.getId(), date.toString(), run, WeightsProposal.Status.INCOMPLETE, spec,
                    null, PROMPT_KEY, fingerprint, version, active, candidates, Map.of(), List.of(),
                    null, null, null, System.currentTimeMillis() - start, e.getMessage(), null, null);
        }
        long duration = System.currentTimeMillis() - start;
        Map<String, Object> metadata = result.getMetadata() == null ? Map.of() : result.getMetadata();
        Object responseModel = metadata.get(ProviderResult.META_RESPONSE_MODEL);
        Object cost = metadata.get(ProviderResult.META_COST_USD);
        Map<String, Object> evidence = new LinkedHashMap<>(metadata);
        Object usage = evidence.remove(ProviderResult.META_USAGE);
        @SuppressWarnings("unchecked")
        Map<String, Object> plain = (Map<String, Object>) plain(evidence);
        return checked(new WeightsProposal(vConf.getId(), date.toString(), run, WeightsProposal.Status.INCOMPLETE,
                spec, responseModel != null ? responseModel.toString() : null, PROMPT_KEY, fingerprint, version,
                active, candidates, Map.of(), List.of(),
                new WeightsProposal.Evidence(List.of(), List.of(), List.of(), Map.of(), plain),
                cost instanceof Number n ? n.doubleValue() : null, usage instanceof ProviderUsage u ? u : null,
                duration, null, null, result.getContent()),
                checker, expected);
    }

    /** The proposal with the outcome of the checks on its saved answer; no model is called. */
    private static WeightsProposal checked(WeightsProposal received, ProposalChecker checker, Set<String> expected) {
        Map<String, Object> metadata = received.evidence().providerMetadata();
        boolean truncated = Boolean.TRUE.equals(metadata.get(ProviderResult.META_TRUNCATED));
        ProposalChecker.Result checked = checker.check(received.rawContent(), truncated, expected);
        WeightsProposal.Status status = checked.accepted() ? WeightsProposal.Status.ACCEPTED
                : checked.checkUnavailable() ? WeightsProposal.Status.INCOMPLETE : WeightsProposal.Status.REJECTED;
        Map<String, Double> weights = new LinkedHashMap<>();
        if (checked.answer() != null && checked.answer().criteria != null) {
            checked.answer().criteria.forEach(c -> weights.put(c.criterion, c.weight));
        }
        return new WeightsProposal(received.vertical(), received.date(), received.run(), status,
                received.modelSpec(), received.responseModel(), received.promptKey(), received.promptFingerprint(),
                received.methodologyVersion(), received.activeWeights(), received.candidates(), weights,
                checked.rejections(), evidence(metadata, checked), received.costUsd(), received.usage(),
                received.durationMs(), null, checked.answer(), received.rawContent());
    }

    private WeightsProposal read(Path file) throws IOException {
        if (!Files.exists(file)) {
            return null;
        }
        return mapper.readValue(Files.readString(file, StandardCharsets.UTF_8), WeightsProposal.class);
    }

    private static WeightsProposal.Evidence evidence(Map<String, Object> metadata, ProposalChecker.Result checked) {
        Set<String> queries = new LinkedHashSet<>();
        Set<String> pages = new LinkedHashSet<>();
        collect(metadata, null, queries, pages);
        List<String> declared = new ArrayList<>();
        if (checked.answer() != null) {
            if (checked.answer().searches != null) {
                declared.addAll(checked.answer().searches);
            }
            checked.answer().criteria.stream().filter(c -> c.sources != null).flatMap(c -> c.sources.stream())
                    .map(s -> s.url).filter(StringUtils::isNotBlank).forEach(pages::add);
        }
        return new WeightsProposal.Evidence(new ArrayList<>(queries), declared, new ArrayList<>(pages),
                checked.pages(), metadata);
    }

    /** Walks the provider metadata and keeps the search queries and the page addresses, whatever the provider. */
    private static void collect(Object node, String key, Set<String> queries, Set<String> pages) {
        if (node instanceof Map<?, ?> map) {
            map.forEach((k, v) -> collect(v, String.valueOf(k), queries, pages));
        } else if (node instanceof Collection<?> list) {
            list.forEach(v -> collect(v, key, queries, pages));
        } else if (node instanceof String text && key != null) {
            String k = key.toLowerCase(Locale.ROOT);
            if (k.equals("query") || k.equals("queries") || k.equals("websearchqueries")) {
                queries.add(text);
            } else if ((k.equals("uri") || k.equals("url") || k.equals("fetchedpages")) && text.startsWith("http")) {
                pages.add(text);
            }
        }
    }

    /** The metadata as plain JSON values: provider objects become their text, so the file always serializes. */
    private static Object plain(Object node) {
        if (node instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((k, v) -> copy.put(String.valueOf(k), plain(v)));
            return copy;
        }
        if (node instanceof Collection<?> list) {
            return list.stream().map(WeightsProposalService::plain).toList();
        }
        if (node == null || node instanceof String || node instanceof Number || node instanceof Boolean) {
            return node;
        }
        return node.toString();
    }

    Map<String, Object> context(VerticalConfig vConf, Collection<String> candidates, LocalDate date) {
        Map<String, Object> context = new LinkedHashMap<>(
                VerticalsGenerationService.languageVariables(config.getLanguage(), config.getMarket()));
        String language = (String) context.get("LANGUAGE_CODE");
        String verticalName = vConf.getI18n() != null && vConf.getI18n().get(language) != null
                ? vConf.getI18n().get(language).getVerticalHomeTitle()
                : null;
        if (StringUtils.isBlank(verticalName)) {
            LOGGER.warn("VERTICAL_NAME is missing in {} for vertical {}", language, vConf.getId());
        }
        context.put("VERTICAL_NAME", verticalName);
        context.put("CURRENT_DATE", date.toString());
        Map<String, Double> active = activeProductWeights(vConf);
        List<String> keys = new ArrayList<>(active.keySet());
        if (candidates != null) {
            candidates.stream().filter(c -> !active.containsKey(c)).distinct().forEach(keys::add);
        }
        StringBuilder criteria = new StringBuilder();
        for (String key : keys) {
            criteria.append(describe(vConf, key, active.containsKey(key))).append('\n');
        }
        context.put("CRITERIA", criteria.toString());
        context.put("CRITERIA_JSON", "[" + String.join(", ", keys.stream().map(k -> "\"" + k + "\"").toList())
                + "]");
        context.put("METHODOLOGY_VERSION", vConf.getImpactScoreConfig() == null ? 0
                : vConf.getImpactScoreConfig().effectiveMethodologyVersion());
        return context;
    }

    /**
     * One line of the criteria list: key, status, description, direction and bounds. The current weight stays out
     * of it, so it does not suggest the answer.
     */
    static String describe(VerticalConfig vConf, String key, boolean active) {
        AttributeConfig attribute = vConf.getAttributesConfig() == null ? null
                : vConf.getAttributesConfig().getAttributeConfigByKey(key);
        StringBuilder line = new StringBuilder("- ").append(key);
        line.append(active ? " (actif)" : " (candidat)");
        line.append(" : ");
        String description = attribute == null || attribute.getScoreDescription() == null ? null
                : attribute.getScoreDescription().get("fr");
        line.append(StringUtils.appendIfMissing(StringUtils.isBlank(description) ? key : description.trim(), "."));
        if (attribute != null && attribute.getImpactBetterIs() != null) {
            line.append(switch (attribute.getImpactBetterIs().name()) {
                case "LOWER" -> " Meilleur quand la valeur est plus basse.";
                case "GREATER" -> " Meilleur quand la valeur est plus haute.";
                default -> " Comparaison : " + attribute.getImpactBetterIs().name() + ".";
            });
        }
        ScoreScoringConfig scoring = vConf.getImpactScoreConfig() == null ? null
                : vConf.getImpactScoreConfig().criteriaScoring(key);
        if (scoring == null && attribute != null) {
            scoring = attribute.getScoring();
        }
        String bounds = scoring == null ? "" : bounds(scoring);
        if (!bounds.isEmpty()) {
            line.append(" Bornes : ").append(bounds).append('.');
        }
        return line.toString();
    }

    private static String bounds(ScoreScoringConfig scoring) {
        List<String> parts = new ArrayList<>();
        if (scoring.getNormalization() != null && scoring.getNormalization().getMethod() != null) {
            parts.add("normalisation " + scoring.getNormalization().getMethod().name());
            ScoreNormalizationParams p = scoring.getNormalization().getParams();
            if (p != null) {
                addBound(parts, "min fixe", p.getFixedMin());
                addBound(parts, "max fixe", p.getFixedMax());
                addBound(parts, "quantile bas", p.getQuantileLow());
                addBound(parts, "quantile haut", p.getQuantileHigh());
                addBound(parts, "seuil", p.getThreshold());
                if (p.getMapping() != null && !p.getMapping().isEmpty()) {
                    parts.add("table " + p.getMapping());
                }
            }
        }
        return String.join(", ", parts);
    }

    private static void addBound(List<String> parts, String label, Double value) {
        if (value != null) {
            parts.add(label + " " + value);
        }
    }

    static String fileName(LocalDate date, String spec, int run) {
        String model = spec.contains(":") ? StringUtils.substringAfter(spec, ":") : "";
        String slug = model.replaceAll("[^A-Za-z0-9.]+", "-").replaceAll("^-|-$", "");
        return date + "-" + (slug.isEmpty() ? StringUtils.substringBefore(spec, ":").toLowerCase(Locale.ROOT) : slug)
                + "-" + run + ".json";
    }

    static String fingerprint(PromptConfig resolved) {
        String text = StringUtils.defaultString(resolved.getSystemPrompt()) + "\n"
                + StringUtils.defaultString(resolved.getUserPrompt()) + "\n"
                + StringUtils.defaultString(resolved.getJsonSchema());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
