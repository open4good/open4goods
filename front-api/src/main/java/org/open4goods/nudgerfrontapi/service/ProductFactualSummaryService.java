package org.open4goods.nudgerfrontapi.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeComparisonRule;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.FactualSummaryAdvice;
import org.open4goods.model.vertical.FactualSummaryConfig;
import org.open4goods.model.vertical.FactualSummaryTemplates;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.RankingSituation;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.FactualSummaryProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductFactualSummaryDto;
import org.open4goods.nudgerfrontapi.utils.ImpactScorePosition;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Builds the factual summary of a product page (SEO lot I.8, GOU-2802, GOU-5104): a short text in two or three
 * paragraphs, built by rules from the product data, without AI, rendered in the server HTML under the hero.
 * <p>
 * One sentence per fact, each dropped when its fact is missing:
 * </p>
 * <ol>
 * <li><b>Ranking.</b> The position in the vertical ImpactScore ranking (current methodology only, as the score
 * block), with one template per {@link RankingSituation}: a percentage is only given in between, never "100 %" nor
 * "0 %". Then up to two strong and one weak ImpactScore criteria with their value, unit and vertical average, picked
 * like the "why this score" block (distance of the relative score to the scale midpoint, then weight, then key),
 * among the criteria with a numeric value and a unit whose value is also better (or worse) than the vertical average
 * shown, given {@code impactBetterIs}. The criteria that follow the size of the product
 * ({@code factualSummary.sizeDependentCriteria}) are never cited. A badly ranked product gives its weak point first
 * (a weak criterion, the energy sentence when its energy criteria are weak), then at most one strong point, and no
 * strong point at all when no weak one is known.</li>
 * <li><b>Consumption and lifespan.</b> No consumption when switched off ({@code POWER_CONSUMPTION_OFF} at 0); yearly
 * energy use (kWh) and cost (euros), when the vertical sets {@code usagePowerAttribute}, {@code averageHoursPerDay}
 * and {@code averageKwhCost} (same formula as {@code UsageCostAggregationService}), otherwise the energy label: class
 * of {@code CLASSE_ENERGY} and, when the vertical sets {@code factualSummary.energyConsumptionAttribute}, the
 * declared consumption (GOU-4669); official durability index when the vertical has a durability template, else
 * repairability index, out of 10; spare parts and software updates availability; warranty.</li>
 * <li><b>Price and advice.</b> The best fresh price, rounded to the euro, with its condition when it is not new and
 * the number of merchants. It is not compared with the vertical, whose median mixes all sizes, and it is left out
 * below {@value #MIN_SHARE_OF_MEDIAN} of that median: such an offer is another product. Then a usage advice that suits
 * the product (not counted as a fact).</li>
 * </ol>
 * <p>
 * Templates come from {@code i18n.<lang>.factualSummary} of the vertical ({@link FactualSummaryTemplates}). Their
 * inline alternatives ({@code ||a | b||}, the syntax of the vertical URL prefix) are picked by a stable hash of
 * the GTIN and of the sentence, so a product always gets the same text and two products of a vertical get
 * different wordings. Placeholders are {@code {name}}; a sentence with a placeholder that has no value is dropped,
 * never filled, except inside an optional segment {@code [[...]]}, dropped alone. With fewer than
 * {@value #MIN_FACTS} facts, or a text outside {@value #MIN_WORDS} to {@value #MAX_WORDS} words once trimmed, no
 * summary is returned. The vertical flag
 * {@code factualSummary.enabled} must be {@code true}, or the vertical listed in
 * {@code front.factual-summary.enabled-verticals} (one environment only, for the beta check).
 * </p>
 */
@Service
public class ProductFactualSummaryService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductFactualSummaryService.class);

    /** Minimum number of product facts for a summary. */
    public static final int MIN_FACTS = 3;

    /** Minimum number of words of a summary. */
    public static final int MIN_WORDS = 40;

    /** Maximum number of words of a summary. */
    public static final int MAX_WORDS = 130;

    /**
     * Below this share of the vertical median, a best price is not believable. Measured on 324 pages on 24/12/2026: the
     * 7 prices below 5 % were all accessories or other products, none was between 5 % and 10 %, and the first true
     * prices start at 10.4 % (GOU-5104).
     */
    static final double MIN_SHARE_OF_MEDIAN = 0.10;

    /** From this share of worse rated products, in percent, a product is well ranked. */
    static final int HIGH_PERCENT = 67;

    /** Below this share of worse rated products, in percent, a product is badly ranked. */
    static final int LOW_PERCENT = 33;

    /** Below this share of worse rated products, in percent, a product is among the worst rated. */
    static final int BOTTOM_PERCENT = 5;

    /** Minimum gap between a cited criterion and the vertical average, as a share of the average. */
    static final double MIN_GAP_TO_AVERAGE = 0.05;

    /** Midpoint of the 0-5 relative scale of the ImpactScore criteria. */
    static final double RELATIVE_SCALE_MIDPOINT = 2.5;

    static final String USAGE_COST_ATTRIBUTE = "USAGE_COST_YEAR";
    static final String POWER_OFF_ATTRIBUTE = "POWER_CONSUMPTION_OFF";
    static final String WARRANTY_ATTRIBUTE = "WARRANTY";
    static final String SPARE_PARTS_ATTRIBUTE = "MINAVAILABILITYSPAREPARTSYEARS";
    static final String SOFTWARE_UPDATES_ATTRIBUTE = "MINAVAILABILITYSOFTWAREUPDATESYEARS";
    static final String ENERGY_CLASS_ATTRIBUTE = "CLASSE_ENERGY";
    static final String DURABILITY_INDEX_ATTRIBUTE = "DURABILITY_INDEX";
    static final String REPAIRABILITY_INDEX_ATTRIBUTE = "REPAIRABILITY_INDEX";

    /** Criteria that have their own sentence, never cited as strong or weak points (no repetition). */
    private static final Set<String> DEDICATED_CRITERIA = Set.of(WARRANTY_ATTRIBUTE, SPARE_PARTS_ATTRIBUTE,
            SOFTWARE_UPDATES_ATTRIBUTE,
            DURABILITY_INDEX_ATTRIBUTE, REPAIRABILITY_INDEX_ATTRIBUTE, "REPAIRABILITY_OR_DURABILITY_INDEX");

    private static final int MAX_STRENGTHS = 2;
    private static final int MAX_WEAKNESSES = 1;
    /** Sizes of the group of the worst rated products named in the text. */
    private static final long[] BOTTOM_GROUPS = { 10, 20, 30, 50, 100, 150, 200, 300, 500, 1_000, 2_000, 5_000 };
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z]+)}");
    private static final Pattern OPTIONAL_SEGMENT = Pattern.compile("\\[\\[(.*?)]]");
    private static final Pattern ENERGY_CLASS = Pattern.compile("[A-G]");
    /** Classes of the energy label sentence: also A+ to A+++, the scale of ovens and air conditioners (GOU-4669). */
    private static final Pattern ENERGY_LABEL_CLASS = Pattern.compile("A\\+{1,3}|[A-G]");
    private static final Pattern WORD_SEPARATOR = Pattern.compile("\\s+");
    private static final String FAST_OR_TOKEN = "||";

    /** No-break space between a number and its unit ("60 cm"). */
    private static final String NBSP = "\u00A0";

    private final OfferFreshnessService offerFreshnessService;
    private final ProductRepository productRepository;
    private final FactualSummaryProperties properties;

    /**
     * @param offerFreshnessService filter keeping only the offers that can be served
     * @param productRepository     source of the median best price of a vertical
     * @param properties            verticals turned on in this environment only
     */
    public ProductFactualSummaryService(OfferFreshnessService offerFreshnessService,
            ProductRepository productRepository, FactualSummaryProperties properties) {
        this.offerFreshnessService = offerFreshnessService;
        this.productRepository = productRepository;
        this.properties = properties;
    }

    /**
     * Whether the summary is built for a vertical: its YAML flag, or the environment list
     * {@code front.factual-summary.enabled-verticals}.
     *
     * @param vConfig vertical configuration
     * @return {@code true} when the summary is on for the vertical
     */
    boolean isEnabled(VerticalConfig vConfig) {
        FactualSummaryConfig config = vConfig.getFactualSummary();
        if (config != null && config.isEnabled()) {
            return true;
        }
        return vConfig.getId() != null && properties != null
                && properties.getEnabledVerticals().contains(vConfig.getId());
    }

    /**
     * Build the factual summary of a product.
     *
     * @param product        product being mapped
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested domain language
     * @return the summary, or {@code null} when the summary is off for the vertical, the language has no templates, fewer
     *         than {@value #MIN_FACTS} facts are known or the text falls outside {@value #MIN_WORDS} to
     *         {@value #MAX_WORDS} words
     */
    public ProductFactualSummaryDto build(Product product, VerticalConfig vConfig, DomainLanguage domainLanguage) {
        if (product == null || vConfig == null) {
            return null;
        }
        if (!isEnabled(vConfig)) {
            return null;
        }
        String lang = languageTag(domainLanguage);
        FactualSummaryTemplates templates = templates(vConfig, lang);
        if (templates == null) {
            return null;
        }
        try {
            return assemble(product, vConfig, templates, lang);
        } catch (RuntimeException e) {
            // A summary is optional: a bad template or datum never breaks the product page.
            LOGGER.warn("Cannot build the factual summary of product {}", product.getId(), e);
            return null;
        }
    }

    private ProductFactualSummaryDto assemble(Product product, VerticalConfig vConfig,
            FactualSummaryTemplates templates, String lang) {
        Formats formats = new Formats(lang);
        long gtin = product.getId() == null ? 0L : product.getId();

        List<Sentence> sentences = new ArrayList<>();
        Ranking ranking = ranking(product, vConfig, formats);
        RankingSituation situation = ranking == null ? null : ranking.situation();
        if (ranking != null) {
            add(sentences, 1, "position", templates.getPosition().get(situation), ranking.variables(), gtin);
        }
        boolean silentWhenOff = isZero(numericAttribute(product, POWER_OFF_ATTRIBUTE))
                && StringUtils.hasText(templates.getNoOffPower());
        Map<String, String> energy = energyVariables(product, vConfig, formats);
        Map<String, String> noOffPower = new HashMap<>();
        if (silentWhenOff && energy != null) {
            // The watts in use are given once, next to the zero.
            noOffPower.put("watts", energy.remove("watts"));
        }
        List<Criterion> criteria = criteria(product, vConfig, lang, formats).stream()
                .filter(criterion -> !silentWhenOff || !POWER_OFF_ATTRIBUTE.equals(criterion.key())).toList();
        List<Criterion> strengths = pick(criteria, true, MAX_STRENGTHS);
        List<Criterion> weaknesses = pick(criteria, false, MAX_WEAKNESSES);
        int energyParagraph = 2;
        if (situation != null && situation.isBad()) {
            boolean weakPoint = !weaknesses.isEmpty() && add(sentences, 1, "mainWeakness",
                    templates.getMainWeakness(), weaknesses.get(0).variables(), gtin);
            if (isEnergyWeak(product, vConfig) && addEnergy(sentences, 1, product, vConfig, templates, lang, formats,
                    energy, gtin)) {
                energyParagraph = 1;
                weakPoint = true;
            }
            if (weakPoint && !strengths.isEmpty()) {
                add(sentences, 1, "asset", templates.getAsset(), strengths.get(0).variables(), gtin);
            }
        } else {
            add(sentences, 1, "strengths", templates.getStrengths(),
                    criteriaVariables(strengths, templates, formats, gtin), gtin);
            add(sentences, 1, "weakness", templates.getWeakness(),
                    criteriaVariables(weaknesses, templates, formats, gtin), gtin);
        }
        if (silentWhenOff) {
            add(sentences, 2, "noOffPower", templates.getNoOffPower(), noOffPower, gtin);
        }
        if (energyParagraph == 2) {
            addEnergy(sentences, 2, product, vConfig, templates, lang, formats, energy, gtin);
        }
        // A vertical without durability template (its legal index is the repairability one) cites the
        // repairability index even when a merchant gives a DURABILITY_INDEX (GOU-4572).
        Double durability = StringUtils.hasText(templates.getDurability())
                ? indexValue(product, DURABILITY_INDEX_ATTRIBUTE)
                : null;
        if (durability != null) {
            add(sentences, 2, "durability", templates.getDurability(),
                    Map.of("index", formats.number(durability, 1)), gtin);
        } else {
            Double repairability = indexValue(product, REPAIRABILITY_INDEX_ATTRIBUTE);
            add(sentences, 2, "repairability", templates.getRepairability(),
                    repairability == null ? null : Map.of("index", formats.number(repairability, 1)), gtin);
        }
        add(sentences, 2, "spareParts", templates.getSpareParts(),
                yearsVariables(product, vConfig, SPARE_PARTS_ATTRIBUTE, lang, formats), gtin);
        add(sentences, 2, "softwareUpdates", templates.getSoftwareUpdates(),
                yearsVariables(product, vConfig, SOFTWARE_UPDATES_ATTRIBUTE, lang, formats), gtin);
        add(sentences, 2, "warranty", templates.getWarranty(),
                yearsVariables(product, vConfig, WARRANTY_ATTRIBUTE, lang, formats), gtin);
        addPrice(sentences, product, templates, formats, gtin);
        addAdvice(sentences, product, templates, gtin);

        if (countFacts(sentences) < MIN_FACTS) {
            return null;
        }
        // Too long: the advice goes first, then the last facts, never below the fact threshold.
        if (countWords(sentences) > MAX_WORDS) {
            sentences.removeIf(sentence -> !sentence.fact());
        }
        while (countWords(sentences) > MAX_WORDS && countFacts(sentences) > MIN_FACTS) {
            sentences.remove(sentences.size() - 1);
        }
        int words = countWords(sentences);
        if (words < MIN_WORDS || words > MAX_WORDS) {
            LOGGER.debug("No factual summary for product {}: {} words", gtin, words);
            return null;
        }
        List<String> paragraphs = sentences.stream()
                .collect(Collectors.groupingBy(Sentence::paragraph, TreeMap::new,
                        Collectors.mapping(Sentence::text, Collectors.joining(" "))))
                .values().stream().toList();
        return new ProductFactualSummaryDto(paragraphs, countFacts(sentences), templateVersion(templates, lang));
    }

    /**
     * Render the sentence of a fact and append it when all its placeholders have a value.
     *
     * @return {@code true} when the sentence was appended
     */
    private static boolean add(List<Sentence> sentences, int paragraph, String key, String template,
            Map<String, String> variables, long gtin) {
        if (variables == null || !StringUtils.hasText(template)) {
            return false;
        }
        String text = render(template, variables, random(gtin, key));
        if (text == null) {
            return false;
        }
        sentences.add(new Sentence(paragraph, key, text, true));
        return true;
    }

    /**
     * Add the yearly energy use, else the energy label.
     *
     * @param energy variables of the yearly energy use, {@code null} when unknown
     */
    private boolean addEnergy(List<Sentence> sentences, int paragraph, Product product, VerticalConfig vConfig,
            FactualSummaryTemplates templates, String lang, Formats formats, Map<String, String> energy, long gtin) {
        return add(sentences, paragraph, "energy", templates.getEnergy(), energy, gtin)
                || add(sentences, paragraph, "energyLabel", templates.getEnergyLabel(),
                        energyLabelVariables(product, vConfig, lang, formats), gtin);
    }

    /**
     * Add one of the advices that suit the product: those valid for the whole vertical and those whose attribute has
     * one of the expected values.
     */
    private static void addAdvice(List<Sentence> sentences, Product product, FactualSummaryTemplates templates,
            long gtin) {
        List<FactualSummaryAdvice> suitable = templates.getAdvice().stream()
                .filter(advice -> suits(advice, product)).toList();
        if (suitable.isEmpty()) {
            return;
        }
        SplittableRandom random = random(gtin, "advice");
        String text = render(suitable.get(random.nextInt(suitable.size())).text(), Map.of(), random);
        if (text != null) {
            sentences.add(new Sentence(3, "advice", text, false));
        }
    }

    private static boolean suits(FactualSummaryAdvice advice, Product product) {
        if (advice.attribute() == null) {
            return true;
        }
        String value = textAttribute(product, advice.attribute());
        return value != null && advice.values().contains(value);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Facts
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Situation in the ImpactScore ranking, with the placeholders of its template: {@code score}, {@code count} and,
     * given the situation, {@code percent}, {@code last}, {@code same}, {@code rank} and {@code tied}.
     *
     * @return the ranking, {@code null} when it is unknown or its figures contradict each other
     */
    Ranking ranking(Product product, VerticalConfig vConfig, Formats formats) {
        if (!ImpactScoreConfig.isCurrentMethodology(vConfig.getImpactScoreConfig(), product)) {
            return null;
        }
        Score ecoscore = product.ecoscore();
        EcoScoreRanking globalRanking = product.getRanking();
        if (ecoscore == null || !isFinite(ecoscore.getValue()) || ecoscore.getRanking() == null
                || globalRanking == null || globalRanking.getGlobalCount() <= 1) {
            return null;
        }
        long count = globalRanking.getGlobalCount();
        long position = globalRanking.getGlobalPosition();
        long worse = ecoscore.getRanking();
        if (position < 1 || worse < 0 || position + worse > count) {
            return null;
        }
        // Tied products share a rank: the others of the group are neither better nor worse
        boolean tied = position + worse < count;
        int worsePercent = ImpactScorePosition.betterThanPercent(worse, count);
        Map<String, String> variables = new HashMap<>();
        variables.put("score", formats.number(ecoscore.getValue(), 1));
        variables.put("count", formats.integer(count));
        if (tied) {
            variables.put("tied", formats.tied());
        }
        RankingSituation situation;
        if (position == 1) {
            if (worse == 0) {
                return null; // every product has the same score
            }
            situation = tied ? RankingSituation.TIED_FIRST : RankingSituation.FIRST;
        } else if (worse == 0) {
            situation = RankingSituation.LAST;
        } else if (3 * (count - position - worse) > count) {
            // Neither "low" nor "high" is true of a score that a large part of the vertical shares
            situation = RankingSituation.SHARED;
            variables.put("same", formats.integer(count - position - worse));
        } else if (worsePercent < BOTTOM_PERCENT) {
            situation = RankingSituation.BOTTOM;
            variables.put("last", formats.integer(bottomGroup(count - position + 1)));
        } else if (worsePercent < LOW_PERCENT) {
            situation = RankingSituation.LOW;
            variables.put("percent", formats.percent(ImpactScorePosition.betterThanPercent(position - 1, count)));
        } else if (position <= 3) {
            situation = RankingSituation.PODIUM;
            variables.put("rank", formats.podium(position));
        } else {
            situation = worsePercent < HIGH_PERCENT ? RankingSituation.MIDDLE : RankingSituation.HIGH;
            variables.put("percent", formats.percent(worsePercent));
        }
        return new Ranking(situation, variables);
    }

    /**
     * Round number of the worst rated products the product belongs to ("among the 50 worst rated").
     *
     * @param rankFromEnd rank of the product counted from the last one, 1 for the last
     */
    static long bottomGroup(long rankFromEnd) {
        for (long group : BOTTOM_GROUPS) {
            if (rankFromEnd <= group) {
                return group;
            }
        }
        return rankFromEnd;
    }

    /**
     * Whether the energy of the product is one of the reasons of a bad ranking: a criterion of the active matrix that
     * the energy sentence is about (energy class, watts in use, declared consumption) is below the scale midpoint.
     */
    private static boolean isEnergyWeak(Product product, VerticalConfig vConfig) {
        if (product.getScores() == null || vConfig.getImpactScoreConfig() == null) {
            return false;
        }
        String consumption = energyConsumptionAttribute(vConfig);
        return vConfig.getImpactScoreConfig().activeCriteriasPonderation().keySet().stream()
                .filter(key -> key != null && (key.startsWith(ENERGY_CLASS_ATTRIBUTE) || key.equals(consumption)
                        || key.equals(vConfig.getUsagePowerAttribute())))
                .map(product.getScores()::get)
                .anyMatch(score -> score != null && !Boolean.TRUE.equals(score.getVirtual())
                        && score.getRelativ() != null && isFinite(score.getRelativ().getValue())
                        && score.getRelativ().getValue() < RELATIVE_SCALE_MIDPOINT);
    }

    /**
     * The ImpactScore criteria of the active matrix that can be cited: a relative score, a numeric value with a
     * unit and a label in the requested language. Value and average take two decimals when one of them is below 1,
     * one otherwise; a value that is not 0 but would read 0 is not cited (GOU-4572).
     */
    List<Criterion> criteria(Product product, VerticalConfig vConfig, String lang, Formats formats) {
        Map<String, Double> matrix = vConfig.getImpactScoreConfig() == null ? Map.of()
                : vConfig.getImpactScoreConfig().activeCriteriasPonderation();
        if (product.getScores() == null || matrix.isEmpty()) {
            return List.of();
        }
        Set<String> sizeDependent = vConfig.getFactualSummary() == null ? Set.of()
                : vConfig.getFactualSummary().getSizeDependentCriteria();
        List<Criterion> criteria = new ArrayList<>();
        for (Map.Entry<String, Double> entry : matrix.entrySet()) {
            String key = entry.getKey();
            if (key == null || DEDICATED_CRITERIA.contains(key) || sizeDependent.contains(key)
                    || key.equals(vConfig.getUsagePowerAttribute()) || key.equals(energyConsumptionAttribute(vConfig))
                    || Product.ECOSCORE_NAME.equals(key)) {
                continue;
            }
            Score score = product.getScores().get(key);
            if (score == null || Boolean.TRUE.equals(score.getVirtual()) || score.getRelativ() == null
                    || !isFinite(score.getRelativ().getValue())) {
                continue;
            }
            Double value = numericAttribute(product, key);
            AttributeConfig attributeConfig = attributeConfig(vConfig, key);
            String unit = attributeConfig == null ? null : unit(attributeConfig, lang);
            String label = attributeConfig == null ? null : label(attributeConfig, lang);
            if (value == null || unit == null || label == null) {
                continue;
            }
            double deviation = score.getRelativ().getValue() - RELATIVE_SCALE_MIDPOINT;
            Double average = score.getAbsolute() == null ? null : score.getAbsolute().getAvg();
            int decimals = Math.abs(value) < 1 || (isFinite(average) && Math.abs(average) < 1) ? 2 : 1;
            if (value != 0 && BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).signum() == 0) {
                continue; // a value that is not 0 would read 0
            }
            String shownValue = formats.withUnit(formats.number(value, decimals), unit, value);
            String shownAverage = isFinite(average) ? formats.withUnit(formats.number(average, decimals), unit,
                    average) : null;
            if (shownAverage != null && !agreesWithAverage(deviation, value, average, shownValue, shownAverage,
                    attributeConfig.getImpactBetterIs())) {
                // On a min-max scale the midpoint is not the average: never call "strong" a value worse than
                // the average shown next to it, nor a value within 5 % of it.
                continue;
            }
            criteria.add(new Criterion(key, label, shownValue, shownAverage, deviation,
                    entry.getValue() == null ? 0.0 : entry.getValue()));
        }
        return criteria;
    }

    /**
     * Whether a strong (positive deviation) or weak (negative deviation) criterion is also better, or worse, than
     * the vertical average it is compared with, given the direction of the attribute.
     *
     * @param deviation    relative score minus the scale midpoint
     * @param value        product value
     * @param average      vertical average
     * @param shownValue   value as written in the text
     * @param shownAverage average as written in the text
     * @param betterIs     direction of the attribute, {@code null} when unknown
     * @return {@code false} when the comparison would contradict the claim, cannot be checked or the gap is below
     *         {@value #MIN_GAP_TO_AVERAGE} of the average
     */
    static boolean agreesWithAverage(double deviation, double value, double average, String shownValue,
            String shownAverage, AttributeComparisonRule betterIs) {
        if (betterIs == null || deviation == 0 || shownValue.equals(shownAverage)
                || Math.abs(value - average) < MIN_GAP_TO_AVERAGE * Math.abs(average)) {
            return false;
        }
        boolean better = betterIs == AttributeComparisonRule.GREATER ? value > average : value < average;
        return deviation > 0 ? better : !better;
    }

    /**
     * The strongest (or weakest) criteria, ordered by distance to the midpoint, then weight, then key.
     */
    static List<Criterion> pick(List<Criterion> criteria, boolean strong, int limit) {
        Comparator<Criterion> byDeviation = Comparator.comparingDouble(Criterion::deviation);
        return criteria.stream()
                .filter(criterion -> strong ? criterion.deviation() > 0 : criterion.deviation() < 0)
                .sorted((strong ? byDeviation.reversed() : byDeviation)
                        .thenComparing(Comparator.comparingDouble(Criterion::weight).reversed())
                        .thenComparing(Criterion::key))
                .limit(limit)
                .toList();
    }

    /**
     * {@code criteria}: the picked criteria, each rendered with the {@code criterion} template (or
     * {@code criterionWithoutAverage}), joined by the language conjunction; {@code null} when none.
     */
    private static Map<String, String> criteriaVariables(List<Criterion> picked, FactualSummaryTemplates templates,
            Formats formats, long gtin) {
        if (picked.isEmpty()) {
            return null;
        }
        List<String> items = new ArrayList<>();
        for (Criterion criterion : picked) {
            String item = null;
            if (criterion.average() != null && StringUtils.hasText(templates.getCriterion())) {
                item = renderFragment(templates.getCriterion(), Map.of("label", criterion.label(), "value",
                        criterion.value(), "average", criterion.average()), random(gtin, criterion.key()));
            }
            if (item == null && StringUtils.hasText(templates.getCriterionWithoutAverage())) {
                item = renderFragment(templates.getCriterionWithoutAverage(),
                        Map.of("label", criterion.label(), "value", criterion.value()), random(gtin, criterion.key()));
            }
            if (item == null) {
                return null;
            }
            items.add(item);
        }
        return Map.of("criteria", formats.list(items));
    }

    /**
     * Yearly energy use: {@code kwh}, {@code cost}, {@code watts}, {@code hours}, {@code kwhPrice} and, when
     * indexed as a letter, {@code energyClass}, from the usage and standby power of the vertical. The cost is the
     * indexed {@code USAGE_COST_YEAR} when present (the value shown and filtered on), else the same formula, rounded
     * to the euro.
     */
    Map<String, String> energyVariables(Product product, VerticalConfig vConfig, Formats formats) {
        Double hours = vConfig.getAverageHoursPerDay();
        Double kwhCost = vConfig.getAverageKwhCost();
        if (!StringUtils.hasText(vConfig.getUsagePowerAttribute()) || !isFinite(hours) || hours <= 0 || hours > 24
                || !isFinite(kwhCost) || kwhCost <= 0) {
            return null;
        }
        Double usageWatts = powerAttribute(product, vConfig.getUsagePowerAttribute());
        if (usageWatts == null || usageWatts <= 0) {
            return null;
        }
        Double standbyWatts = powerAttribute(product, vConfig.getStandbyPowerAttribute());
        BigDecimal days = BigDecimal.valueOf(365);
        BigDecimal kwh = BigDecimal.valueOf(usageWatts).divide(BigDecimal.valueOf(1000), 5, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(hours)).multiply(days);
        if (standbyWatts != null && standbyWatts > 0) {
            kwh = kwh.add(BigDecimal.valueOf(standbyWatts).divide(BigDecimal.valueOf(1000), 5, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(24).subtract(BigDecimal.valueOf(hours))).multiply(days));
        }
        Double indexedCost = numericAttribute(product, USAGE_COST_ATTRIBUTE);
        BigDecimal cost = indexedCost != null && indexedCost > 0 ? BigDecimal.valueOf(indexedCost)
                : kwh.multiply(BigDecimal.valueOf(kwhCost));
        Map<String, String> variables = new HashMap<>();
        variables.put("kwh", formats.number(kwh.doubleValue(), 0) + NBSP + "kWh");
        if (cost.compareTo(BigDecimal.ONE) >= 0) {
            variables.put("cost", formats.euros(cost));
        }
        variables.put("hours", formats.number(hours, 2) + NBSP + "h");
        variables.put("watts", formats.withUnit(formats.number(usageWatts, 1), "W", usageWatts));
        String energyClass = textAttribute(product, ENERGY_CLASS_ATTRIBUTE);
        if (energyClass != null && ENERGY_CLASS.matcher(energyClass).matches()) {
            variables.put("energyClass", energyClass);
        }
        String kwhPrice = formats.number(kwhCost, 3);
        variables.put("kwhPrice", (formats.fr ? kwhPrice + NBSP + "€" : "€" + kwhPrice) + "/kWh");
        return variables;
    }

    /**
     * Energy label of a vertical without usage power: {@code energyClass}, the class A to G, or A+ to A+++, of
     * {@code CLASSE_ENERGY}, and {@code consumption}, the value of {@code factualSummary.energyConsumptionAttribute}
     * with the unit of its attribute, left out when missing or not positive.
     *
     * @return the variables, {@code null} without an energy class
     */
    Map<String, String> energyLabelVariables(Product product, VerticalConfig vConfig, String lang, Formats formats) {
        String energyClass = textAttribute(product, ENERGY_CLASS_ATTRIBUTE);
        if (energyClass == null || !ENERGY_LABEL_CLASS.matcher(energyClass).matches()) {
            return null;
        }
        Map<String, String> variables = new HashMap<>();
        variables.put("energyClass", energyClass);
        String key = energyConsumptionAttribute(vConfig);
        if (!StringUtils.hasText(key)) {
            return variables;
        }
        Double value = numericAttribute(product, key);
        AttributeConfig attributeConfig = attributeConfig(vConfig, key);
        String unit = attributeConfig == null ? null : unit(attributeConfig, lang);
        if (value != null && value > 0 && unit != null) {
            int decimals = value < 1 ? 2 : 1;
            if (BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).signum() > 0) {
                variables.put("consumption", formats.withUnit(formats.number(value, decimals), unit, value));
            }
        }
        return variables;
    }

    /**
     * {@code years}: a duration attribute with its unit ("7 ans"), {@code null} when missing or not positive.
     */
    private Map<String, String> yearsVariables(Product product, VerticalConfig vConfig, String key, String lang,
            Formats formats) {
        Double value = numericAttribute(product, key);
        AttributeConfig attributeConfig = attributeConfig(vConfig, key);
        String unit = attributeConfig == null ? null : unit(attributeConfig, lang);
        if (value == null || value <= 0 || unit == null) {
            return null;
        }
        return Map.of("years", formats.withUnit(formats.number(value, 1), unit, value));
    }

    /**
     * Best fresh price, rounded to the euro: {@code price} and {@code merchants} for a new product, {@code price} and,
     * when there is one, {@code newPrice} for a used or refurbished one. No sentence when the price cannot be checked
     * against the median best price of the vertical, or is below {@value #MIN_SHARE_OF_MEDIAN} of it.
     */
    private void addPrice(List<Sentence> sentences, Product product, FactualSummaryTemplates templates,
            Formats formats, long gtin) {
        AggregatedPrice best = offerFreshnessService.bestPrice(product);
        if (!isPriceInEuros(best)) {
            return;
        }
        Double median = productRepository.verticalMedianBestPrice(product.getVertical());
        if (!isFinite(median) || median <= 0 || best.getPrice() < MIN_SHARE_OF_MEDIAN * median) {
            return;
        }
        List<AggregatedPrice> newOffers = offerFreshnessService.freshPrices(product).getOffers().stream()
                .filter(offer -> isPriceInEuros(offer) && !isUsed(offer)).toList();
        Map<String, String> variables = new HashMap<>();
        variables.put("price", formats.euros(BigDecimal.valueOf(best.getPrice())));
        if (isUsed(best)) {
            newOffers.stream().min(Comparator.comparingDouble(AggregatedPrice::getPrice)).ifPresent(
                    offer -> variables.put("newPrice", formats.euros(BigDecimal.valueOf(offer.getPrice()))));
            add(sentences, 3, "priceUsed", templates.getPriceUsed(), variables, gtin);
            return;
        }
        long merchants = newOffers.stream().map(AggregatedPrice::getDatasourceName).filter(StringUtils::hasText)
                .distinct().count();
        if (merchants >= 2) {
            variables.put("merchants", formats.integer(merchants));
            add(sentences, 3, "price", templates.getPrice(), variables, gtin);
        } else {
            add(sentences, 3, "priceSingle", templates.getPriceSingle(), variables, gtin);
        }
    }

    private static boolean isPriceInEuros(AggregatedPrice offer) {
        return offer != null && isFinite(offer.getPrice()) && offer.getPrice() > 0
                && (offer.getCurrency() == null || offer.getCurrency() == Currency.EUR);
    }

    /** An offer without condition is new, as in the offers block. */
    private static boolean isUsed(AggregatedPrice offer) {
        return offer.getProductState() != null && offer.getProductState().isUsed();
    }

    // ---------------------------------------------------------------------------------------------------------
    // Templates
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Render a sentence: alternatives, placeholders, spaces, capital letter and final full stop.
     *
     * @param template  sentence template
     * @param variables placeholder values
     * @param random    deterministic choice of the alternatives
     * @return the sentence, or {@code null} when a placeholder has no value
     */
    static String render(String template, Map<String, String> variables, SplittableRandom random) {
        String text = renderFragment(template, variables, random);
        if (text == null || text.isEmpty()) {
            return null;
        }
        text = text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
        char last = text.charAt(text.length() - 1);
        return last == '.' || last == '!' || last == '?' ? text : text + ".";
    }

    /**
     * Render a template fragment without sentence punctuation.
     *
     * @return the fragment, or {@code null} when a placeholder has no value
     */
    static String renderFragment(String template, Map<String, String> variables, SplittableRandom random) {
        String chosen = optionalSegments(fastOr(template, random), variables);
        Matcher matcher = PLACEHOLDER.matcher(chosen);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String value = variables.get(matcher.group(1));
            if (!StringUtils.hasText(value)) {
                return null;
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(sb);
        String text = sb.toString().trim().replaceAll("[ \\t\\r\\n]+", " ")
                // A space left before a punctuation by a dropped optional segment
                .replaceAll(" ([,.])", "$1");
        return text.isEmpty() ? null : text;
    }

    /**
     * Keep an optional segment {@code [[...]]} when all its placeholders have a value, drop it otherwise.
     *
     * @param text      template without alternatives
     * @param variables placeholder values
     * @return the template without optional segment markers
     */
    static String optionalSegments(String text, Map<String, String> variables) {
        Matcher segment = OPTIONAL_SEGMENT.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (segment.find()) {
            Matcher placeholder = PLACEHOLDER.matcher(segment.group(1));
            boolean complete = true;
            while (placeholder.find()) {
                complete &= StringUtils.hasText(variables.get(placeholder.group(1)));
            }
            segment.appendReplacement(sb, complete ? Matcher.quoteReplacement(segment.group(1)) : "");
        }
        segment.appendTail(sb);
        return sb.toString();
    }

    /**
     * Resolve the inline alternatives of a template, with the semantics of the vertical templates
     * ({@code BlablaService.fastOr}): {@code ||a | b | c||} keeps one alternative, {@code ||a||} keeps or drops
     * the segment.
     *
     * @param text   template
     * @param random deterministic generator
     * @return the template without alternatives
     */
    static String fastOr(String text, SplittableRandom random) {
        StringBuilder result = new StringBuilder(text.length());
        int cursor = 0;
        while (cursor < text.length()) {
            int start = text.indexOf(FAST_OR_TOKEN, cursor);
            if (start < 0) {
                result.append(text, cursor, text.length());
                break;
            }
            result.append(text, cursor, start);
            int end = text.indexOf(FAST_OR_TOKEN, start + FAST_OR_TOKEN.length());
            if (end < 0) {
                LOGGER.error("Was expecting an ending {} in factual summary template {}", FAST_OR_TOKEN, text);
                result.append(text.substring(start));
                break;
            }
            String[] choices = text.substring(start + FAST_OR_TOKEN.length(), end).split("\\|", -1);
            if (choices.length == 1) {
                if (random.nextInt(2) == 1) {
                    result.append(choices[0]);
                }
            } else {
                result.append(choices[random.nextInt(choices.length)].trim());
            }
            cursor = end + FAST_OR_TOKEN.length();
        }
        return result.toString();
    }

    /**
     * Deterministic generator of a sentence: the same GTIN and sentence always pick the same alternatives.
     */
    static SplittableRandom random(long gtin, String key) {
        return new SplittableRandom(gtin * 1_000_003L + key.hashCode());
    }

    /**
     * Templates of a language: {@code fr} strictly, {@code en} then {@code default} for English.
     */
    private static FactualSummaryTemplates templates(VerticalConfig vConfig, String lang) {
        Map<String, ProductI18nElements> i18n = vConfig.getI18n();
        if (i18n == null) {
            return null;
        }
        ProductI18nElements elements = i18n.get(lang);
        if (elements == null && !"fr".equals(lang)) {
            elements = i18n.get("default");
        }
        return elements == null ? null : elements.getFactualSummary();
    }

    /**
     * Fingerprint of the templates of a language, so measures can tell text versions apart.
     */
    static String templateVersion(FactualSummaryTemplates templates, String lang) {
        StringBuilder sb = new StringBuilder(lang);
        templates.asMap().forEach((name, template) -> sb.append('\n').append(name).append('=').append(template));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return "fs-" + HexFormat.of().formatHex(digest).substring(0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    static int countWords(List<Sentence> sentences) {
        return sentences.stream().mapToInt(sentence -> countWords(sentence.text())).sum();
    }

    /**
     * Words separated by spaces; a number and its unit joined by a no-break space count as one word.
     */
    static int countWords(String text) {
        String trimmed = text == null ? "" : text.trim();
        return trimmed.isEmpty() ? 0 : WORD_SEPARATOR.split(trimmed).length;
    }

    private static int countFacts(List<Sentence> sentences) {
        return (int) sentences.stream().filter(Sentence::fact).count();
    }

    // ---------------------------------------------------------------------------------------------------------
    // Product data
    // ---------------------------------------------------------------------------------------------------------

    private static Double numericAttribute(Product product, String key) {
        if (key == null || product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
            return null;
        }
        IndexedAttribute attribute = product.getAttributes().getIndexed().get(key);
        Double value = attribute == null ? null : attribute.getNumericValue();
        return isFinite(value) ? value : null;
    }

    private static String textAttribute(Product product, String key) {
        if (product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
            return null;
        }
        IndexedAttribute attribute = product.getAttributes().getIndexed().get(key);
        return attribute == null || !StringUtils.hasText(attribute.getValue()) ? null : attribute.getValue().trim();
    }

    /**
     * A power attribute, read like {@code UsageCostAggregationService}: indexed first, then all attributes.
     */
    private static Double powerAttribute(Product product, String key) {
        Double indexed = numericAttribute(product, key);
        if (indexed != null || key == null || product.getAttributes() == null
                || product.getAttributes().getAll() == null) {
            return indexed;
        }
        ProductAttribute attribute = product.getAttributes().getAll().get(key);
        Double value = attribute == null ? null : attribute.getNumericValue();
        return isFinite(value) ? value : null;
    }

    private static Double indexValue(Product product, String key) {
        Double value = numericAttribute(product, key);
        return value != null && value >= 0 && value <= 10 ? value : null;
    }

    private static AttributeConfig attributeConfig(VerticalConfig vConfig, String key) {
        return vConfig.getAttributesConfig() == null ? null : vConfig.getAttributesConfig().getAttributeConfigByKey(key);
    }

    /**
     * Label of a criterion in the requested language (score title, else name), never an English fallback in
     * French; the first letter is lower-cased unless it starts an acronym.
     */
    static String label(AttributeConfig config, String lang) {
        String label = strict(config.getScoreTitle(), lang);
        if (label == null) {
            label = strict(config.getName(), lang);
        }
        if (label == null) {
            return null;
        }
        boolean acronym = label.length() > 1 && Character.isUpperCase(label.charAt(1));
        return acronym ? label : label.substring(0, 1).toLowerCase(Locale.ROOT) + label.substring(1);
    }

    /**
     * Unit of an attribute (unit, else suffix) in the requested language.
     */
    private static String unit(AttributeConfig config, String lang) {
        String unit = strict(config.getUnit(), lang);
        return unit != null ? unit : strict(config.getSuffix(), lang);
    }

    private static String strict(Localisable<String, String> value, String lang) {
        if (value == null) {
            return null;
        }
        String text = value.get(lang);
        if (!StringUtils.hasText(text) && !"fr".equals(lang)) {
            text = value.get("default");
        }
        return StringUtils.hasText(text) ? text.trim() : null;
    }

    private static String energyConsumptionAttribute(VerticalConfig vConfig) {
        return vConfig.getFactualSummary() == null ? null
                : vConfig.getFactualSummary().getEnergyConsumptionAttribute();
    }

    private static boolean isZero(Double value) {
        return value != null && value == 0;
    }

    private static boolean isFinite(Double value) {
        return value != null && Double.isFinite(value);
    }

    private static String languageTag(DomainLanguage domainLanguage) {
        return domainLanguage == null ? DomainLanguage.fr.languageTag() : domainLanguage.languageTag();
    }

    /**
     * Position of the product in the ranking of its vertical.
     *
     * @param situation template to use
     * @param variables placeholders of the template
     */
    record Ranking(RankingSituation situation, Map<String, String> variables) {
    }

    /**
     * A rendered sentence.
     *
     * @param paragraph paragraph it belongs to, from 1
     * @param key       template name
     * @param text      sentence
     * @param fact      whether it states a product fact (the advice does not)
     */
    record Sentence(int paragraph, String key, String text, boolean fact) {
    }

    /**
     * A citable ImpactScore criterion.
     *
     * @param key       attribute key
     * @param label     localised label
     * @param value     product value with its unit
     * @param average   vertical average with its unit, {@code null} when unknown
     * @param deviation relative score minus the scale midpoint (positive is better than average)
     * @param weight    weight in the active matrix
     */
    record Criterion(String key, String label, String value, String average, double deviation, double weight) {

        /** {@code label}, {@code value} and, when known, {@code average}. */
        Map<String, String> variables() {
            return average == null ? Map.of("label", label, "value", value)
                    : Map.of("label", label, "value", value, "average", average);
        }
    }

    /**
     * Number, money and list formats of a language: decimal comma and no-break spaces in French.
     */
    static final class Formats {

        private final boolean fr;
        private final Locale locale;

        Formats(String lang) {
            this.fr = !"en".equals(lang);
            this.locale = fr ? Locale.FRANCE : Locale.UK;
        }

        /** At most {@code decimals} decimals, thousands grouped like {@link #integer} ("0,6", "1 058,3"; "1,058.3"). */
        String number(double value, int decimals) {
            DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(locale);
            // Explicit separator: the JDK locale data may group French with U+00A0 instead of U+202F
            symbols.setGroupingSeparator(fr ? '\u202F' : ',');
            DecimalFormat format = new DecimalFormat(decimals == 0 ? "#,##0" : "#,##0." + "#".repeat(decimals),
                    symbols);
            format.setRoundingMode(RoundingMode.HALF_UP);
            return format.format(BigDecimal.valueOf(value));
        }

        /** Integer with thousands grouping ("2 133", "2,133"). */
        String integer(long value) {
            String plain = String.format(Locale.ROOT, "%,d", value);
            return plain.replace(",", fr ? "\u202F" : ",");
        }

        /** Percentage ("67 %", "67%"). */
        String percent(long value) {
            return value + (fr ? NBSP + "%" : "%");
        }

        /** Rank 2 or 3 in full letters ("deuxième", "second"). */
        String podium(long rank) {
            if (fr) {
                return rank == 2 ? "deuxième" : "troisième";
            }
            return rank == 2 ? "second" : "third";
        }

        /** Said of a rank shared with other products. */
        String tied() {
            return fr ? "ex æquo" : "tied";
        }

        /** Amount rounded to the euro, with grouping ("769 €", "1 300 €"; "€1,300"). */
        String euros(BigDecimal amount) {
            String value = integer(amount.setScale(0, RoundingMode.HALF_UP).longValue());
            return fr ? value + NBSP + "€" : "€" + value;
        }

        /**
         * Number and unit joined by a no-break space ("60 cm"); a symbol such as the inch mark sticks to the
         * number. A unit written with an optional plural ("an(s)", "Year(s)") is singular below 2 in French, for
         * 1 in English.
         */
        String withUnit(String number, String unit, double value) {
            String resolved = unit;
            if (unit.contains("(s)")) {
                boolean plural = fr ? Math.abs(value) >= 2 : value != 1;
                resolved = unit.replace("(s)", plural ? "s" : "");
            }
            if (!fr && resolved.length() > 1 && Character.isUpperCase(resolved.charAt(0))
                    && Character.isLowerCase(resolved.charAt(1))) {
                // "Years" in a sentence reads "years"
                resolved = resolved.toLowerCase(Locale.ROOT);
            }
            boolean symbol = !Character.isLetterOrDigit(resolved.codePointAt(0));
            return number + (symbol ? "" : NBSP) + resolved;
        }

        /** List joined with the conjunction of the language ("a et b", "a, b et c"). */
        String list(List<String> items) {
            if (items.size() == 1) {
                return items.get(0);
            }
            String conjunction = fr ? " et " : " and ";
            return String.join(", ", items.subList(0, items.size() - 1)) + conjunction + items.get(items.size() - 1);
        }
    }
}
