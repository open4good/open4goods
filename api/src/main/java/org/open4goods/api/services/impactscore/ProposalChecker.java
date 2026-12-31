package org.open4goods.api.services.impactscore;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks a weights answer before it becomes a proposal (GOU-5819). Every failed rule gives a reasoned
 * rejection; none is repaired. A page or an EU text that cannot be read makes the check unavailable, so the
 * vote retries the run rather than accepting it unchecked.
 */
public class ProposalChecker {

    /** Above this weight, a criterion needs two distinct sources. */
    static final double HEAVY_WEIGHT = 0.45;

    /** Largest gap allowed between the sum of the weights and 1. */
    static final double SUM_TOLERANCE = 0.001;

    private static final Pattern CELEX_IN_URL = Pattern.compile("CELEX(?::|%3A|=)(\\d[0-9]{4}[A-Z]{1,2}[0-9]{4})",
            Pattern.CASE_INSENSITIVE);

    /** What a rule found wrong. */
    public enum Check {
        TRUNCATED, INVALID_JSON, MISSING_CRITERION, UNKNOWN_CRITERION, INVALID_WEIGHT, WEIGHT_SUM,
        HEAVY_WEIGHT_SOURCES, REPEALED_EU_TEXT, DEAD_LINK, QUOTE_NOT_FOUND, CHECK_UNAVAILABLE
    }

    /**
     * A reasoned rejection.
     *
     * @param check     the failed rule
     * @param criterion the criterion concerned, or null for the whole answer
     * @param reason    why, in French, with the value found
     */
    public record Rejection(Check check, String criterion, String reason) {
    }

    /**
     * A fetched page.
     *
     * @param status the HTTP status, 0 when the host did not answer
     * @param text   the readable text of the page (HTML without tags, PDF text), empty when unreadable
     */
    public record Page(int status, String text) {
    }

    /** Reads pages and the legal status of EU texts. */
    public interface Evidence {

        /**
         * @param url the page
         * @return the page, never null
         */
        Page fetch(String url);

        /**
         * @param celex a CELEX number
         * @return true when in force, false when repealed or expired, empty when the number is unknown
         * @throws IllegalStateException when the register cannot be read
         */
        Optional<Boolean> inForce(String celex);
    }

    /**
     * The outcome of the checks.
     *
     * @param answer     the parsed answer, null when the JSON is invalid or cut
     * @param rejections the reasoned rejections, empty when accepted
     * @param pages      the HTTP status of every checked page
     */
    public record Result(WeightsAnswer answer, List<Rejection> rejections, Map<String, Integer> pages) {

        public boolean accepted() {
            return rejections.isEmpty();
        }

        public boolean checkUnavailable() {
            return rejections.stream().anyMatch(r -> r.check() == Check.CHECK_UNAVAILABLE);
        }
    }

    private final JsonMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();
    private final Evidence evidence;
    private final Map<String, Page> pageCache = new HashMap<>();
    private final Map<String, Optional<Boolean>> celexCache = new HashMap<>();

    public ProposalChecker(Evidence evidence) {
        this.evidence = evidence;
    }

    /**
     * Runs every check on a raw answer.
     *
     * @param content   the raw answer text
     * @param truncated whether the provider says the answer was cut by the token limit
     * @param expected  the criteria the answer must weight: the active ones and the candidates
     * @return the outcome
     */
    public Result check(String content, boolean truncated, Set<String> expected) {
        List<Rejection> rejections = new ArrayList<>();
        Map<String, Integer> pages = new java.util.LinkedHashMap<>();
        if (truncated) {
            rejections.add(new Rejection(Check.TRUNCATED, null,
                    "Réponse coupée par la limite de tokens : rejetée, pas réparée."));
            return new Result(null, rejections, pages);
        }
        WeightsAnswer answer;
        try {
            answer = mapper.readValue(stripFence(content), WeightsAnswer.class);
        } catch (RuntimeException e) {
            rejections.add(new Rejection(Check.INVALID_JSON, null, "JSON invalide : " + e.getMessage()));
            return new Result(null, rejections, pages);
        }
        if (answer == null || answer.criteria == null || answer.criteria.isEmpty()) {
            rejections.add(new Rejection(Check.INVALID_JSON, null, "JSON sans critère."));
            return new Result(answer, rejections, pages);
        }
        checkCriteria(answer, expected, rejections);
        for (WeightsAnswer.Criterion criterion : answer.criteria) {
            checkSources(criterion, rejections, pages);
        }
        return new Result(answer, rejections, pages);
    }

    private void checkCriteria(WeightsAnswer answer, Set<String> expected, List<Rejection> rejections) {
        Set<String> seen = new LinkedHashSet<>();
        double sum = 0.0;
        for (WeightsAnswer.Criterion criterion : answer.criteria) {
            String key = criterion.criterion;
            if (!expected.contains(key) || !seen.add(key)) {
                rejections.add(new Rejection(Check.UNKNOWN_CRITERION, key,
                        "Critère inconnu ou en double : " + key + "."));
            }
            if (Double.isNaN(criterion.weight) || criterion.weight < 0.0 || criterion.weight > 1.0) {
                rejections.add(new Rejection(Check.INVALID_WEIGHT, key,
                        "Poids hors de [0, 1] : " + criterion.weight + "."));
            }
            sum += criterion.weight;
            if (criterion.weight > HEAVY_WEIGHT && distinctUrls(criterion).size() < 2) {
                rejections.add(new Rejection(Check.HEAVY_WEIGHT_SOURCES, key, "Poids " + criterion.weight
                        + " au-dessus de " + HEAVY_WEIGHT + " avec moins de deux sources distinctes."));
            }
        }
        for (String key : expected) {
            if (!seen.contains(key)) {
                rejections.add(new Rejection(Check.MISSING_CRITERION, key, "Critère absent de la réponse : "
                        + key + "."));
            }
        }
        if (Math.abs(sum - 1.0) > SUM_TOLERANCE) {
            rejections.add(new Rejection(Check.WEIGHT_SUM, null, String.format(Locale.ROOT,
                    "La somme des poids vaut %.4f, pas 1.", sum)));
        }
    }

    private void checkSources(WeightsAnswer.Criterion criterion, List<Rejection> rejections,
            Map<String, Integer> pages) {
        if (criterion.sources == null) {
            return;
        }
        for (WeightsAnswer.Source source : criterion.sources) {
            String celex = celexOf(source);
            if (celex != null) {
                checkCelex(criterion.criterion, celex, rejections);
            }
            if (StringUtils.isBlank(source.url)) {
                rejections.add(new Rejection(Check.DEAD_LINK, criterion.criterion, "Source sans adresse."));
                continue;
            }
            Page page = pageCache.computeIfAbsent(source.url, evidence::fetch);
            pages.put(source.url, page.status());
            if (page.status() == 0 || page.status() == 404 || page.status() == 410) {
                rejections.add(new Rejection(Check.DEAD_LINK, criterion.criterion, "Lien mort (HTTP "
                        + page.status() + ") : " + source.url));
            } else if (page.status() >= 400 || StringUtils.isBlank(page.text())) {
                rejections.add(new Rejection(Check.QUOTE_NOT_FOUND, criterion.criterion, "Page illisible (HTTP "
                        + page.status() + "), citation non vérifiable : " + source.url));
            } else if (StringUtils.isBlank(source.quote)
                    || !normalize(page.text()).contains(normalize(source.quote))) {
                rejections.add(new Rejection(Check.QUOTE_NOT_FOUND, criterion.criterion,
                        "Citation absente de la page " + source.url + " : « " + StringUtils.abbreviate(
                                StringUtils.defaultString(source.quote), 160) + " »"));
            }
        }
    }

    private void checkCelex(String criterion, String celex, List<Rejection> rejections) {
        Optional<Boolean> inForce;
        try {
            inForce = celexCache.computeIfAbsent(celex, evidence::inForce);
        } catch (RuntimeException e) {
            rejections.add(new Rejection(Check.CHECK_UNAVAILABLE, criterion,
                    "Statut du texte " + celex + " illisible : " + e.getMessage()));
            return;
        }
        if (inForce.isEmpty()) {
            rejections.add(new Rejection(Check.REPEALED_EU_TEXT, criterion, "Texte de l'UE introuvable : CELEX "
                    + celex + "."));
        } else if (!inForce.get()) {
            rejections.add(new Rejection(Check.REPEALED_EU_TEXT, criterion, "Texte de l'UE abrogé ou expiré : CELEX "
                    + celex + "."));
        }
    }

    private static Set<String> distinctUrls(WeightsAnswer.Criterion criterion) {
        Set<String> urls = new LinkedHashSet<>();
        if (criterion.sources != null) {
            criterion.sources.stream().map(s -> s.url).filter(StringUtils::isNotBlank)
                    .map(u -> StringUtils.removeEnd(u.trim(), "/")).forEach(urls::add);
        }
        return urls;
    }

    /**
     * @param source a source
     * @return the CELEX number it declares or that its EUR-Lex address carries, upper case, or null
     */
    static String celexOf(WeightsAnswer.Source source) {
        if (StringUtils.isNotBlank(source.celex)) {
            return source.celex.trim().toUpperCase(Locale.ROOT);
        }
        if (source.url != null) {
            Matcher matcher = CELEX_IN_URL.matcher(source.url);
            if (matcher.find()) {
                return matcher.group(1).toUpperCase(Locale.ROOT);
            }
        }
        return null;
    }

    /** Removes a Markdown code fence around the JSON, the only change made to an answer. */
    static String stripFence(String content) {
        String text = StringUtils.trimToEmpty(content);
        if (text.startsWith("```")) {
            text = StringUtils.substringAfter(text, "\n");
            text = StringUtils.removeEnd(text.trim(), "```");
        }
        return text;
    }

    /**
     * Folds case, accents of compatibility forms, typographic quotes, dashes and spaces, so a quote matches the
     * page whatever its typography.
     */
    static String normalize(String text) {
        String folded = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[\u2018\u2019\u02bc`\u00b4]", "'")
                .replaceAll("[\u201c\u201d\u00ab\u00bb\u201e]", "\"")
                .replaceAll("[\u2010-\u2015\u2212]", "-")
                .replaceAll("[\\s\u00a0\u202f]+", " ");
        return folded.replace("\" ", "\"").replace(" \"", "\"").trim();
    }
}
