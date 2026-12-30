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
import java.util.HashSet;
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
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeComparisonRule;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.FactualSummaryAdvice;
import org.open4goods.model.vertical.FactualSummaryConfig;
import org.open4goods.model.vertical.FactualSummaryCriterion;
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
 * shown, given {@code impactBetterIs}. Each criterion has its own sentences in everyday words
 * ({@link FactualSummaryCriterion}, GOU-5108); two criteria with the same figure are not both cited. The criteria that
 * follow the size of the product ({@code factualSummary.sizeDependentCriteria}) are never cited. A badly ranked
 * product gives its weak point first (a weak criterion, the energy sentence when its energy criteria are weak), then
 * at most one strong point, and no strong point at all when no weak one is known.</li>
 * <li><b>Consumption and lifespan.</b> No consumption when switched off ({@code POWER_CONSUMPTION_OFF} at 0); yearly
 * energy use (kWh) and cost (euros), when the vertical sets {@code usagePowerAttribute}, {@code averageHoursPerDay}
 * and {@code averageKwhCost} (same formula as {@code UsageCostAggregationService}), otherwise the energy label: class
 * of {@code CLASSE_ENERGY} and, when the vertical sets {@code factualSummary.energyConsumptionAttribute}, the
 * declared consumption (GOU-4669); official durability index when the vertical has a durability template, else
 * repairability index, out of 10; spare parts and software updates availability; warranty, unless it is the usual one
 * of the vertical ({@code factualSummary.usualWarrantyYears}), only given when the text would be too short without
 * it.</li>
 * <li><b>Price and advice.</b> The best fresh price, rounded to the euro, with its condition when it is not new and
 * the number of merchants. It is not compared with the vertical, whose median mixes all sizes, and it is left out
 * below {@value #MIN_SHARE_OF_MEDIAN} of that median: such an offer is another product. Then a usage advice that suits
 * the product (not counted as a fact).</li>
 * </ol>
 * <p>
 * The text opens with the most striking fact of the product, the furthest from the vertical average in standard
 * deviations: the ranking, a criterion or a fact of the second paragraph (GOU-5108). The ranking always opens the text
 * at both ends of the ranking, and a fact that goes against the ranking never does.
 * </p>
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

    /** A {@code contrast} template that puts the fact after a colon. */
    private static final Pattern AFTER_COLON = Pattern.compile(":(\\|\\|)?\\s*\\{fact}");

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

    /** Template name of the ranking sentence. */
    private static final String POSITION = "position";

    /** Score behind each sentence that is not the one of a criterion, to know how striking its fact is. */
    private static final Map<String, String> SCORE_OF_SENTENCE = Map.of(POSITION, Product.ECOSCORE_NAME,
            "energy", ENERGY_CLASS_ATTRIBUTE, "energyLabel", ENERGY_CLASS_ATTRIBUTE,
            "noOffPower", POWER_OFF_ATTRIBUTE, "durability", DURABILITY_INDEX_ATTRIBUTE,
            "repairability", REPAIRABILITY_INDEX_ATTRIBUTE, "spareParts", SPARE_PARTS_ATTRIBUTE,
            "softwareUpdates", SOFTWARE_UPDATES_ATTRIBUTE, "warranty", WARRANTY_ATTRIBUTE);

    /** Situations that are always the most striking fact of the product. */
    private static final Set<RankingSituation> ENDS_OF_THE_RANKING = Set.of(RankingSituation.FIRST,
            RankingSituation.TIED_FIRST, RankingSituation.PODIUM, RankingSituation.BOTTOM, RankingSituation.LAST);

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
     * @param edition edition of the site
     * @param joined         whether the page also shows the offers of its twins (GOU-5504)
     * @return the summary, or {@code null} when the summary is off for the vertical, the language has no templates, fewer
     *         than {@value #MIN_FACTS} facts are known or the text falls outside {@value #MIN_WORDS} to
     *         {@value #MAX_WORDS} words
     */
    public ProductFactualSummaryDto build(Product product, VerticalConfig vConfig, Edition edition,
            boolean joined) {
        if (product == null || vConfig == null) {
            return null;
        }
        if (!isEnabled(vConfig)) {
            return null;
        }
        FactualSummaryTemplates templates = templates(vConfig, edition);
        if (templates == null) {
            return null;
        }
        try {
            return assemble(product, vConfig, templates, edition, joined);
        } catch (RuntimeException e) {
            // A summary is optional: a bad template or datum never breaks the product page.
            LOGGER.warn("Cannot build the factual summary of product {}", product.getId(), e);
            return null;
        }
    }

    private ProductFactualSummaryDto assemble(Product product, VerticalConfig vConfig,
            FactualSummaryTemplates templates, Edition edition, boolean joined) {
        Formats formats = new Formats(edition);
        long gtin = product.getId() == null ? 0L : product.getId();

        List<Sentence> sentences = new ArrayList<>();
        Ranking ranking = ranking(product, vConfig, formats);
        RankingSituation situation = ranking == null ? null : ranking.situation();
        if (ranking != null) {
            add(sentences, 1, POSITION, templates.getPosition().get(situation), ranking.variables(), gtin);
        }
        boolean silentWhenOff = isZero(numericAttribute(product, POWER_OFF_ATTRIBUTE))
                && StringUtils.hasText(templates.getNoOffPower());
        Map<String, String> energy = energyVariables(product, vConfig, formats);
        Map<String, String> noOffPower = new HashMap<>();
        if (silentWhenOff && energy != null) {
            // The watts in use are given once, next to the zero.
            noOffPower.put("watts", energy.remove("watts"));
        }
        List<Criterion> criteria = criteria(product, vConfig, edition, formats).stream()
                .filter(criterion -> templates.getCriteria().containsKey(criterion.key()))
                .filter(criterion -> !silentWhenOff || !POWER_OFF_ATTRIBUTE.equals(criterion.key())).toList();
        List<Criterion> weaknesses = pick(criteria, false, MAX_WEAKNESSES, Set.of());
        // A figure is given once: "0.3 W" switched off and "0.3 W" on standby are not both cited (GOU-5108)
        List<Criterion> strengths = pick(criteria, true, MAX_STRENGTHS,
                weaknesses.stream().map(Criterion::value).collect(Collectors.toSet()));
        int energyParagraph = 2;
        if (situation != null && situation.isBad()) {
            boolean weakPoint = !weaknesses.isEmpty() && addCriterion(sentences, templates, weaknesses.get(0), gtin);
            if (isEnergyWeak(product, vConfig) && addEnergy(sentences, 1, product, vConfig, templates, edition, formats,
                    energy, gtin)) {
                energyParagraph = 1;
                weakPoint = true;
            }
            if (weakPoint && !strengths.isEmpty()) {
                addCriterion(sentences, templates, strengths.get(0), gtin);
            }
        } else {
            strengths.forEach(criterion -> addCriterion(sentences, templates, criterion, gtin));
            weaknesses.forEach(criterion -> addCriterion(sentences, templates, criterion, gtin));
        }
        if (silentWhenOff) {
            add(sentences, 2, "noOffPower", templates.getNoOffPower(), noOffPower, gtin);
        }
        if (energyParagraph == 2) {
            addEnergy(sentences, 2, product, vConfig, templates, edition, formats, energy, gtin);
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
                yearsVariables(product, vConfig, SPARE_PARTS_ATTRIBUTE, edition, formats), gtin);
        add(sentences, 2, "softwareUpdates", templates.getSoftwareUpdates(),
                yearsVariables(product, vConfig, SOFTWARE_UPDATES_ATTRIBUTE, edition, formats), gtin);
        boolean usualWarranty = hasUsualWarranty(product, vConfig);
        Map<String, String> warranty = yearsVariables(product, vConfig, WARRANTY_ATTRIBUTE, edition, formats);
        if (!usualWarranty) {
            add(sentences, 2, "warranty", templates.getWarranty(), warranty, gtin);
        }
        addPrice(sentences, product, offerFreshnessService.freshPrices(product, edition.market(), joined), edition.market(),
                templates, formats, gtin);
        addAdvice(sentences, product, templates, gtin);
        openWithTheMostStrikingFact(sentences, product, situation);
        markContrasts(sentences, product, situation, templates, gtin);
        if (usualWarranty && (countFacts(sentences) < MIN_FACTS || countWords(sentences) < MIN_WORDS)) {
            // It says little, but it is true: better than no text at all
            add(sentences, 2, "warranty", templates.getWarranty(), warranty, gtin);
        }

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
        return new ProductFactualSummaryDto(paragraphs, countFacts(sentences), templateVersion(templates, edition));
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

    /** Add the sentence of a strong or weak criterion, in the paragraph of the ranking. */
    private static boolean addCriterion(List<Sentence> sentences, FactualSummaryTemplates templates,
            Criterion criterion, long gtin) {
        FactualSummaryCriterion wordings = templates.getCriteria().get(criterion.key());
        String template = criterion.deviation() < 0 ? wordings.weak() : wordings.strong();
        if (criterion.zero() && criterion.deviation() > 0 && StringUtils.hasText(wordings.zero())) {
            template = wordings.zero();
        }
        return add(sentences, 1, criterion.key(), template,
                Map.of("value", criterion.value(), "average", criterion.average()), gtin);
    }

    /**
     * Start the text with the most striking fact of the product: the one whose score is the furthest from the average
     * of the vertical, in standard deviations (GOU-5108). The ranking keeps the first place when it is itself the most
     * striking fact, always so at both ends of the ranking. A fact that goes against the ranking never opens the text:
     * no strong point before a bad rank, no weak point before a good one. Price and advice never open it either. Same
     * data, same opening.
     */
    private static void openWithTheMostStrikingFact(List<Sentence> sentences, Product product,
            RankingSituation situation) {
        if (situation != null && ENDS_OF_THE_RANKING.contains(situation)) {
            return;
        }
        int rankingTone = tone(situation);
        Sentence opening = null;
        double furthest = 0;
        for (Sentence sentence : sentences) {
            Double distance = distanceToAverage(product, sentence.scoreKey());
            boolean agrees = POSITION.equals(sentence.key()) || rankingTone == 0
                    || tone(sentence, product, situation) == rankingTone;
            if (distance != null && agrees && distance > furthest) {
                furthest = distance;
                opening = sentence;
            }
        }
        if (opening == null) {
            return;
        }
        // Without ranking nor criterion, the text starts with its second paragraph
        int paragraph = sentences.stream().mapToInt(Sentence::paragraph).min().orElse(1);
        sentences.remove(opening);
        sentences.add(0, new Sentence(paragraph, opening.key(), opening.text(), true));
    }

    /**
     * Distance between the value of a score and the average of the vertical, in standard deviations.
     *
     * @return the distance, {@code null} without a real score or its statistics
     */
    static Double distanceToAverage(Product product, String scoreKey) {
        Score score = product.getScores() == null ? null : product.getScores().get(scoreKey);
        if (score == null || Boolean.TRUE.equals(score.getVirtual()) || score.getAbsolute() == null) {
            return null;
        }
        Double value = score.getAbsolute().getValue();
        Double average = score.getAbsolute().getAvg();
        Double deviation = score.getAbsolute().getStdDev();
        if (!isFinite(value) || !isFinite(average) || !isFinite(deviation) || deviation <= 0) {
            return null;
        }
        return Math.abs(value - average) / deviation;
    }

    /**
     * Introduce a criterion that goes against what the paragraph says before it ("on the other hand"). Only the ranking
     * and the criteria are compared: the other sentences give a figure without judging it.
     */
    private static void markContrasts(List<Sentence> sentences, Product product, RankingSituation situation,
            FactualSummaryTemplates templates, long gtin) {
        String contrast = templates.getContrast();
        // German writes a whole sentence after a colon with a capital ("Allerdings gilt: Dieser Backofen ...")
        boolean afterColon = contrast != null && AFTER_COLON.matcher(contrast).find();
        Sentence previous = null;
        for (int i = 0; i < sentences.size(); i++) {
            Sentence sentence = sentences.get(i);
            boolean criterion = templates.getCriteria().containsKey(sentence.key());
            if (!criterion && !POSITION.equals(sentence.key())) {
                continue;
            }
            if (criterion && previous != null && previous.paragraph() == sentence.paragraph()
                    && tone(sentence, product, situation) * tone(previous, product, situation) < 0) {
                String fact = afterColon ? sentence.text()
                        : sentence.text().substring(0, 1).toLowerCase(Locale.ROOT) + sentence.text().substring(1);
                String text = StringUtils.hasText(contrast)
                        ? render(contrast, Map.of("fact", fact), random(gtin, "contrast"))
                        : null;
                if (text != null) {
                    sentences.set(i, new Sentence(sentence.paragraph(), sentence.key(), text, true));
                }
            }
            previous = sentence;
        }
    }

    /** 1 for good news on the product, -1 for bad news, 0 for neither. */
    private static int tone(Sentence sentence, Product product, RankingSituation situation) {
        if (POSITION.equals(sentence.key())) {
            return tone(situation);
        }
        Score score = product.getScores() == null ? null : product.getScores().get(sentence.scoreKey());
        if (score == null || score.getRelativ() == null || !isFinite(score.getRelativ().getValue())) {
            return 0;
        }
        return (int) Math.signum(score.getRelativ().getValue() - RELATIVE_SCALE_MIDPOINT);
    }

    private static int tone(RankingSituation situation) {
        if (situation == null || situation == RankingSituation.MIDDLE || situation == RankingSituation.SHARED) {
            return 0;
        }
        return situation.isBad() ? -1 : 1;
    }

    /** Whether the warranty is the one most products of the vertical have: nothing to say about this product. */
    private static boolean hasUsualWarranty(Product product, VerticalConfig vConfig) {
        Double years = numericAttribute(product, WARRANTY_ATTRIBUTE);
        FactualSummaryConfig config = vConfig.getFactualSummary() == null ? new FactualSummaryConfig()
                : vConfig.getFactualSummary();
        return years != null && years == config.getUsualWarrantyYears();
    }

    /**
     * Add the yearly energy use, else the energy label.
     *
     * @param energy variables of the yearly energy use, {@code null} when unknown
     */
    private boolean addEnergy(List<Sentence> sentences, int paragraph, Product product, VerticalConfig vConfig,
            FactualSummaryTemplates templates, Edition edition, Formats formats, Map<String, String> energy, long gtin) {
        return add(sentences, paragraph, "energy", templates.getEnergy(), energy, gtin)
                || add(sentences, paragraph, "energyLabel", templates.getEnergyLabel(),
                        energyLabelVariables(product, vConfig, edition, formats), gtin);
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
        // With reserved places (GOU-5744), the place and the score differ: "first", "third" and "last" speak of the place,
        // the sentences on what the other products do speak of the score
        long scorePosition = globalRanking.getScorePosition() == null ? position : globalRanking.getScorePosition();
        long scoreWorse = globalRanking.getScoreWorse() == null ? worse : globalRanking.getScoreWorse();
        long same = count - scorePosition - scoreWorse;
        int worsePercent = ImpactScorePosition.betterThanPercent(globalRanking.worseProducts(worse), count);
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
        } else if (3 * same > count) {
            // Neither "low" nor "high" is true of a score that a large part of the vertical shares
            situation = RankingSituation.SHARED;
            variables.put("same", formats.integer(same));
        } else if (globalRanking.holdsReservedPlace() && position > 3) {
            // Among the first places whatever its score: neither "low" nor "middle", and "high" would contradict the score
            if (worsePercent < HIGH_PERCENT) {
                return null;
            }
            situation = RankingSituation.HIGH;
            variables.put("percent", formats.percent(worsePercent));
        } else if (worsePercent < BOTTOM_PERCENT && !globalRanking.holdsReservedPlace()) {
            situation = RankingSituation.BOTTOM;
            variables.put("last", formats.integer(bottomGroup(count - scorePosition + 1)));
        } else if (worsePercent < LOW_PERCENT && !globalRanking.holdsReservedPlace()) {
            situation = RankingSituation.LOW;
            variables.put("percent", formats.percent(ImpactScorePosition.betterThanPercent(scorePosition - 1, count)));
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
     * unit in the language of the edition, and the vertical average. Value and average take two decimals when one of them is
     * below 1, one otherwise; a value that is not 0 but would read 0 is not cited (GOU-4572).
     */
    List<Criterion> criteria(Product product, VerticalConfig vConfig, Edition edition, Formats formats) {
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
            String unit = attributeConfig == null ? null : unit(attributeConfig, edition);
            Double average = score.getAbsolute() == null ? null : score.getAbsolute().getAvg();
            if (value == null || unit == null || !isFinite(average)) {
                continue;
            }
            double deviation = score.getRelativ().getValue() - RELATIVE_SCALE_MIDPOINT;
            int decimals = Math.abs(value) < 1 || Math.abs(average) < 1 ? 2 : 1;
            if (value != 0 && BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).signum() == 0) {
                continue; // a value that is not 0 would read 0
            }
            String shownValue = formats.withUnit(formats.number(value, decimals), unit, value);
            String shownAverage = formats.withUnit(formats.number(average, decimals), unit, average);
            if (!agreesWithAverage(deviation, value, average, shownValue, shownAverage,
                    attributeConfig.getImpactBetterIs())) {
                // On a min-max scale the midpoint is not the average: never call "strong" a value worse than
                // the average shown next to it, nor a value within 5 % of it.
                continue;
            }
            criteria.add(new Criterion(key, shownValue, shownAverage, value == 0, deviation,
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
     * The strongest (or weakest) criteria, ordered by distance to the midpoint, then weight, then key, without two
     * criteria with the same figure.
     *
     * @param cited figures already given in the text
     */
    static List<Criterion> pick(List<Criterion> criteria, boolean strong, int limit, Set<String> cited) {
        Set<String> values = new HashSet<>(cited);
        Comparator<Criterion> byDeviation = Comparator.comparingDouble(Criterion::deviation);
        return criteria.stream()
                .filter(criterion -> strong ? criterion.deviation() > 0 : criterion.deviation() < 0)
                .sorted((strong ? byDeviation.reversed() : byDeviation)
                        .thenComparing(Comparator.comparingDouble(Criterion::weight).reversed())
                        .thenComparing(Criterion::key))
                .filter(criterion -> values.add(criterion.value()))
                .limit(limit)
                .toList();
    }

    /**
     * Yearly energy use: {@code kwh}, {@code cost}, {@code watts}, {@code hours}, {@code kwhPrice} and, when
     * indexed as a letter, {@code energyClass}, from the usage and standby power of the vertical. The cost is the
     * indexed {@code USAGE_COST_YEAR} when present (the value shown and filtered on), else the same formula, rounded
     * to the euro. Both are at the price of the market of the edition ({@link VerticalConfig#kwhCost}); a market
     * without a price has no energy fact.
     */
    Map<String, String> energyVariables(Product product, VerticalConfig vConfig, Formats formats) {
        Double hours = vConfig.getAverageHoursPerDay();
        Market market = formats.edition.market();
        Double kwhCost = vConfig.kwhCost(market);
        if (!StringUtils.hasText(vConfig.getUsagePowerAttribute()) || !isFinite(hours) || hours <= 0 || hours > 24
                || kwhCost == null) {
            return null;
        }
        Double usageWatts = numericAttribute(product, vConfig.getUsagePowerAttribute());
        if (usageWatts == null || usageWatts <= 0) {
            return null;
        }
        Double standbyWatts = numericAttribute(product, vConfig.getStandbyPowerAttribute());
        BigDecimal days = BigDecimal.valueOf(365);
        BigDecimal kwh = BigDecimal.valueOf(usageWatts).divide(BigDecimal.valueOf(1000), 5, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(hours)).multiply(days);
        if (standbyWatts != null && standbyWatts > 0) {
            kwh = kwh.add(BigDecimal.valueOf(standbyWatts).divide(BigDecimal.valueOf(1000), 5, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(24).subtract(BigDecimal.valueOf(hours))).multiply(days));
        }
        Double indexedCost = numericAttribute(product, USAGE_COST_ATTRIBUTE);
        Double factor = vConfig.usageCostFactor(market);
        BigDecimal cost = indexedCost != null && indexedCost > 0 && factor != null
                ? BigDecimal.valueOf(indexedCost).multiply(BigDecimal.valueOf(factor))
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
        variables.put("kwhPrice", EditionTexts.text(formats.edition, "format.kwh-price", kwhPrice));
        return variables;
    }

    /**
     * Energy label of a vertical without usage power: {@code energyClass}, the class A to G, or A+ to A+++, of
     * {@code CLASSE_ENERGY}, and {@code consumption}, the value of {@code factualSummary.energyConsumptionAttribute}
     * with the unit of its attribute, left out when missing or not positive.
     *
     * @return the variables, {@code null} without an energy class
     */
    Map<String, String> energyLabelVariables(Product product, VerticalConfig vConfig, Edition edition, Formats formats) {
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
        String unit = attributeConfig == null ? null : unit(attributeConfig, edition);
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
    private Map<String, String> yearsVariables(Product product, VerticalConfig vConfig, String key, Edition edition,
            Formats formats) {
        Double value = numericAttribute(product, key);
        AttributeConfig attributeConfig = attributeConfig(vConfig, key);
        String unit = attributeConfig == null ? null : unit(attributeConfig, edition);
        if (value == null || value <= 0 || unit == null) {
            return null;
        }
        return Map.of("years", formats.withUnit(formats.number(value, 1), unit, value));
    }

    /**
     * Best fresh price on the market of the edition, rounded to the euro: {@code price} and {@code merchants} for a new
     * product, {@code price} and, when there is one, {@code newPrice} for a used or refurbished one. No sentence when
     * the price cannot be checked against the median best price of the vertical, or is below
     * {@value #MIN_SHARE_OF_MEDIAN} of it.
     */
    private void addPrice(List<Sentence> sentences, Product product, AggregatedPrices fresh, Market market,
            FactualSummaryTemplates templates, Formats formats, long gtin) {
        AggregatedPrice best = fresh == null ? null : fresh.getMinPrice();
        if (!isPriceInEuros(best)) {
            return;
        }
        Double median = productRepository.verticalMedianBestPrice(product.getVertical(), market);
        if (!isFinite(median) || median <= 0 || best.getPrice() < MIN_SHARE_OF_MEDIAN * median) {
            return;
        }
        List<AggregatedPrice> newOffers = fresh.getOffers().stream()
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
     * Templates in the language of the edition, {@code null} when the vertical or front-api has no text in it.
     */
    private static FactualSummaryTemplates templates(VerticalConfig vConfig, Edition edition) {
        ProductI18nElements elements = edition.localise(vConfig.getI18n());
        return elements == null || !EditionTexts.available(edition) ? null : elements.getFactualSummary();
    }

    /**
     * Fingerprint of the templates of a language, so measures can tell text versions apart.
     */
    static String templateVersion(FactualSummaryTemplates templates, Edition edition) {
        StringBuilder sb = new StringBuilder(edition.language());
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

    private static Double indexValue(Product product, String key) {
        Double value = numericAttribute(product, key);
        return value != null && value >= 0 && value <= 10 ? value : null;
    }

    private static AttributeConfig attributeConfig(VerticalConfig vConfig, String key) {
        return vConfig.getAttributesConfig() == null ? null : vConfig.getAttributesConfig().getAttributeConfigByKey(key);
    }

    /**
     * Unit of an attribute (unit, else suffix) in the language of the edition.
     */
    private static String unit(AttributeConfig config, Edition edition) {
        String unit = strict(config.getUnit(), edition);
        return unit != null ? unit : strict(config.getSuffix(), edition);
    }

    private static String strict(Localisable<String, String> value, Edition edition) {
        String text = edition.localise(value);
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
     * @param key       template name, attribute key for a criterion
     * @param text      sentence
     * @param fact      whether it states a product fact (the advice does not)
     */
    record Sentence(int paragraph, String key, String text, boolean fact) {

        /** Key of the score that tells how far the fact is from the average of the vertical. */
        String scoreKey() {
            return SCORE_OF_SENTENCE.getOrDefault(key, key);
        }
    }

    /**
     * A citable ImpactScore criterion.
     *
     * @param key       attribute key
     * @param value     product value with its unit
     * @param average   vertical average with its unit
     * @param zero      whether the value is 0
     * @param deviation relative score minus the scale midpoint (positive is better than average)
     * @param weight    weight in the active matrix
     */
    record Criterion(String key, String value, String average, boolean zero, double deviation, double weight) {
    }

    /**
     * Number and money formats of a language: decimal comma and no-break spaces in French.
     */
    static final class Formats {

        /** Optional plural ending stuck to a word: "(s)" of "an(s)", "(e)" of "Jahr(e)". */
        private static final Pattern OPTIONAL_PLURAL = Pattern.compile("(?<=\\p{L})\\((\\p{L}+)\\)");

        private final Edition edition;
        private final DecimalFormatSymbols symbols;

        Formats(Edition edition) {
            this.edition = edition;
            this.symbols = DecimalFormatSymbols.getInstance(edition.locale());
            // Explicit separator: the JDK locale data may group French with U+00A0 instead of U+202F
            this.symbols.setGroupingSeparator(EditionTexts.text(edition, "format.grouping").charAt(0));
        }

        /** At most {@code decimals} decimals, thousands grouped like {@link #integer} ("0,6", "1 058,3"). */
        String number(double value, int decimals) {
            DecimalFormat format = new DecimalFormat(decimals == 0 ? "#,##0" : "#,##0." + "#".repeat(decimals),
                    symbols);
            format.setRoundingMode(RoundingMode.HALF_UP);
            return format.format(BigDecimal.valueOf(value));
        }

        /** Integer with thousands grouping ("2 133"). */
        String integer(long value) {
            return String.format(Locale.ROOT, "%,d", value).replace(',', symbols.getGroupingSeparator());
        }

        /** Percentage ("67 %"). */
        String percent(long value) {
            return EditionTexts.text(edition, "format.percent", String.valueOf(value));
        }

        /** Rank 2 or 3 in full letters ("deuxième"). */
        String podium(long rank) {
            return EditionTexts.text(edition, rank == 2 ? "format.rank.second" : "format.rank.third");
        }

        /** Said of a rank shared with other products. */
        String tied() {
            return EditionTexts.text(edition, "format.rank.tied");
        }

        /** Amount rounded to the euro, with grouping ("769 €", "1 300 €"). */
        String euros(BigDecimal amount) {
            String value = integer(amount.setScale(0, RoundingMode.HALF_UP).longValue());
            return EditionTexts.text(edition, "format.euros", value);
        }

        /**
         * Number and unit joined by a no-break space ("60 cm"); a symbol such as the inch mark sticks to the
         * number. A unit written with an optional plural ending ("an(s)", "Jahr(e)") is resolved by
         * {@link #resolvePlural}.
         */
        String withUnit(String number, String unit, double value) {
            String resolved = resolvePlural(edition, unit, value);
            boolean symbol = !Character.isLetterOrDigit(resolved.codePointAt(0));
            return number + (symbol ? "" : NBSP) + resolved;
        }

        /**
         * Unit with its optional plural ending kept or removed. French is plural from 2 ("1,5 an"), German for every
         * value but 1 ("1,5 Jahre", "0 Jahre").
         */
        static String resolvePlural(Edition edition, String unit, double value) {
            double absolute = Math.abs(value);
            boolean plural = "fr".equals(edition.language()) ? absolute >= 2 : absolute != 1;
            return OPTIONAL_PLURAL.matcher(unit).replaceAll(plural ? "$1" : "");
        }
    }
}
