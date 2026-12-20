package org.open4goods.nudgerfrontapi.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import org.open4goods.model.vertical.FactualSummaryConfig;
import org.open4goods.model.vertical.FactualSummaryTemplates;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ProductI18nElements;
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
 * Builds the factual summary of a product page (SEO lot I.8, GOU-2802): a 80 to 150 word text built by rules from
 * the product data, without AI, rendered in the server HTML under the hero.
 * <p>
 * One sentence per fact, in this order, each dropped when its fact is missing:
 * </p>
 * <ol>
 * <li>position in the vertical ImpactScore ranking (current methodology only, as the score block);</li>
 * <li>up to two strong and one weak ImpactScore criteria with their value, unit and vertical average, picked
 * like the "why this score" block (distance of the relative score to the scale midpoint, then weight, then
 * key), among the criteria with a numeric value and a unit whose value is also better (or worse) than the
 * vertical average shown, given {@code impactBetterIs};</li>
 * <li>yearly energy use (kWh) and cost (euros), when the vertical sets {@code usagePowerAttribute},
 * {@code averageHoursPerDay} and {@code averageKwhCost} (same formula as {@code UsageCostAggregationService});
 * otherwise the energy label: class of {@code CLASSE_ENERGY} and, when the vertical sets
 * {@code factualSummary.energyConsumptionAttribute}, the declared consumption (GOU-4669);</li>
 * <li>official durability index when the vertical has a durability template, else repairability index, out of
 * 10; spare parts and software updates availability; warranty;</li>
 * <li>gap of the best fresh price to the median best price of the vertical, with the date of the price;</li>
 * <li>the usage advice of the vertical (not counted as a fact).</li>
 * </ol>
 * <p>
 * Templates come from {@code i18n.<lang>.factualSummary} of the vertical ({@link FactualSummaryTemplates}). Their
 * inline alternatives ({@code ||a | b||}, the syntax of the vertical URL prefix) are picked by a stable hash of
 * the GTIN and of the sentence, so a product always gets the same text and two products of a vertical get
 * different wordings. Placeholders are {@code {name}}; a sentence with a placeholder that has no value is dropped,
 * never filled, except inside an optional segment {@code [[...]]}, dropped alone. With fewer than {@value #MIN_FACTS} facts, or a text outside {@value #MIN_WORDS} to
 * {@value #MAX_WORDS} words once trimmed, no summary is returned. The vertical flag
 * {@code factualSummary.enabled} must be {@code true}, or the vertical listed in
 * {@code front.factual-summary.enabled-verticals} (one environment only, for the beta check).
 * </p>
 */
@Service
public class ProductFactualSummaryService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductFactualSummaryService.class);

    /** Minimum number of product facts for a summary. */
    public static final int MIN_FACTS = 4;

    /** Minimum number of words of a summary. */
    public static final int MIN_WORDS = 80;

    /** Maximum number of words of a summary. */
    public static final int MAX_WORDS = 150;

    /** Below this gap to the median, in percent, the price is "near" the median (as the price verdict block). */
    static final double NEAR_MEDIAN_PERCENT = 5.0;

    /** Minimum gap between a cited criterion and the vertical average, as a share of the average. */
    static final double MIN_GAP_TO_AVERAGE = 0.05;

    /** Midpoint of the 0-5 relative scale of the ImpactScore criteria. */
    static final double RELATIVE_SCALE_MIDPOINT = 2.5;

    static final String USAGE_COST_ATTRIBUTE = "USAGE_COST_YEAR";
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
    private static final ZoneId PRICE_DATE_ZONE = ZoneId.of("Europe/Paris");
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
        add(sentences, "position", true, templates.getPosition(), positionVariables(product, vConfig, formats), gtin);
        List<Criterion> criteria = criteria(product, vConfig, lang, formats);
        List<Criterion> strengths = pick(criteria, true, MAX_STRENGTHS);
        List<Criterion> weaknesses = pick(criteria, false, MAX_WEAKNESSES);
        add(sentences, "strengths", true, templates.getStrengths(),
                criteriaVariables(strengths, templates, formats, gtin), gtin);
        add(sentences, "weakness", true, templates.getWeakness(),
                criteriaVariables(weaknesses, templates, formats, gtin), gtin);
        if (!add(sentences, "energy", true, templates.getEnergy(), energyVariables(product, vConfig, formats), gtin)) {
            Set<String> cited = new HashSet<>();
            strengths.forEach(criterion -> cited.add(criterion.key()));
            weaknesses.forEach(criterion -> cited.add(criterion.key()));
            add(sentences, "energyLabel", true, templates.getEnergyLabel(),
                    energyLabelVariables(product, vConfig, lang, formats, cited), gtin);
        }
        // A vertical without durability template (its legal index is the repairability one) cites the
        // repairability index even when a merchant gives a DURABILITY_INDEX (GOU-4572).
        Double durability = StringUtils.hasText(templates.getDurability())
                ? indexValue(product, DURABILITY_INDEX_ATTRIBUTE)
                : null;
        if (durability != null) {
            add(sentences, "durability", true, templates.getDurability(),
                    Map.of("index", formats.number(durability, 1)), gtin);
        } else {
            Double repairability = indexValue(product, REPAIRABILITY_INDEX_ATTRIBUTE);
            add(sentences, "repairability", true, templates.getRepairability(),
                    repairability == null ? null : Map.of("index", formats.number(repairability, 1)), gtin);
        }
        add(sentences, "spareParts", true, templates.getSpareParts(),
                yearsVariables(product, vConfig, SPARE_PARTS_ATTRIBUTE, lang, formats), gtin);
        add(sentences, "softwareUpdates", true, templates.getSoftwareUpdates(),
                yearsVariables(product, vConfig, SOFTWARE_UPDATES_ATTRIBUTE, lang, formats), gtin);
        add(sentences, "warranty", true, templates.getWarranty(),
                yearsVariables(product, vConfig, WARRANTY_ATTRIBUTE, lang, formats), gtin);
        addPrice(sentences, product, templates, formats, gtin);
        add(sentences, "advice", false, templates.getAdvice(), Map.of(), gtin);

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
        String text = String.join(" ", sentences.stream().map(Sentence::text).toList());
        return new ProductFactualSummaryDto(text, countFacts(sentences), templateVersion(templates, lang));
    }

    /**
     * Render a sentence and append it when all its placeholders have a value.
     *
     * @return {@code true} when the sentence was appended
     */
    private static boolean add(List<Sentence> sentences, String key, boolean fact, String template,
            Map<String, String> variables, long gtin) {
        if (variables == null || !StringUtils.hasText(template)) {
            return false;
        }
        String text = render(template, variables, random(gtin, key));
        if (text == null) {
            return false;
        }
        sentences.add(new Sentence(key, text, fact));
        return true;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Facts
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Position in the ImpactScore ranking: {@code score}, {@code position}, {@code count} and, when computable,
     * {@code percent} (share of the rated products ranked below, as the score block, with its sign).
     */
    Map<String, String> positionVariables(Product product, VerticalConfig vConfig, Formats formats) {
        ImpactScoreConfig impactScoreConfig = vConfig.getImpactScoreConfig();
        if (!ImpactScoreConfig.isCurrentMethodology(impactScoreConfig, product)) {
            return null;
        }
        Score ecoscore = product.ecoscore();
        EcoScoreRanking ranking = product.getRanking();
        if (ecoscore == null || !isFinite(ecoscore.getValue()) || ranking == null || ranking.getGlobalCount() <= 1
                || ranking.getGlobalPosition() < 1 || ranking.getGlobalPosition() > ranking.getGlobalCount()) {
            return null;
        }
        Map<String, String> variables = new HashMap<>();
        variables.put("score", formats.fixed(ecoscore.getValue(), 1));
        variables.put("position", formats.ordinal(ranking.getGlobalPosition()));
        variables.put("count", formats.integer(ranking.getGlobalCount()));
        if (ecoscore.getRanking() != null) {
            variables.put("percent", formats.percent(
                    ImpactScorePosition.betterThanPercent(ecoscore.getRanking(), ranking.getGlobalCount())));
        }
        return variables;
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
        List<Criterion> criteria = new ArrayList<>();
        for (Map.Entry<String, Double> entry : matrix.entrySet()) {
            String key = entry.getKey();
            if (key == null || DEDICATED_CRITERIA.contains(key) || Product.ECOSCORE_NAME.equals(key)) {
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
     * indexed as a letter, {@code energyClass}, from the usage and standby power of the vertical. The cost is the indexed {@code USAGE_COST_YEAR} when present (the
     * value shown and filtered on), else the same formula.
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
        variables.put("cost", formats.money(cost.setScale(2, RoundingMode.HALF_UP), Currency.EUR));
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
     * with the unit of its attribute, left out when missing, not positive or already cited as a strong or weak
     * criterion.
     *
     * @param citedCriteria keys of the criteria cited as strong or weak points
     * @return the variables, {@code null} without an energy class
     */
    Map<String, String> energyLabelVariables(Product product, VerticalConfig vConfig, String lang, Formats formats,
            Set<String> citedCriteria) {
        String energyClass = textAttribute(product, ENERGY_CLASS_ATTRIBUTE);
        if (energyClass == null || !ENERGY_LABEL_CLASS.matcher(energyClass).matches()) {
            return null;
        }
        Map<String, String> variables = new HashMap<>();
        variables.put("energyClass", energyClass);
        String key = vConfig.getFactualSummary() == null ? null
                : vConfig.getFactualSummary().getEnergyConsumptionAttribute();
        if (!StringUtils.hasText(key) || citedCriteria.contains(key)) {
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
     * Best fresh price against the median best price of the vertical: {@code price}, {@code date},
     * {@code median}, {@code gap} (absolute, in percent) and, from 2 fresh offers, {@code offers}.
     */
    private void addPrice(List<Sentence> sentences, Product product, FactualSummaryTemplates templates,
            Formats formats, long gtin) {
        AggregatedPrice best = offerFreshnessService.bestPrice(product);
        if (best == null || !isFinite(best.getPrice()) || best.getPrice() <= 0 || best.getTimeStamp() == null
                || (best.getCurrency() != null && best.getCurrency() != Currency.EUR)) {
            return;
        }
        Double median = productRepository.verticalMedianBestPrice(product.getVertical());
        if (!isFinite(median) || median <= 0) {
            return;
        }
        BigDecimal price = BigDecimal.valueOf(best.getPrice()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal medianPrice = BigDecimal.valueOf(median).setScale(2, RoundingMode.HALF_UP);
        double gap = price.subtract(medianPrice).divide(medianPrice, 6, RoundingMode.HALF_UP).doubleValue() * 100;
        String key;
        String template;
        if (Math.abs(gap) < NEAR_MEDIAN_PERCENT) {
            key = "priceNear";
            template = templates.getPriceNear();
        } else if (gap < 0) {
            key = "priceBelow";
            template = templates.getPriceBelow();
        } else {
            key = "priceAbove";
            template = templates.getPriceAbove();
        }
        Map<String, String> variables = new HashMap<>();
        variables.put("price", formats.money(price, Currency.EUR));
        variables.put("median", formats.money(medianPrice, Currency.EUR));
        variables.put("gap", formats.percent(Math.round(Math.abs(gap))));
        variables.put("date", formats.date(best.getTimeStamp()));
        int offers = offerFreshnessService.offersCount(product);
        if (offers >= 2) {
            variables.put("offers", formats.integer(offers));
        }
        add(sentences, key, true, template, variables, gtin);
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

    private static boolean isFinite(Double value) {
        return value != null && Double.isFinite(value);
    }

    private static String languageTag(DomainLanguage domainLanguage) {
        return domainLanguage == null ? DomainLanguage.fr.languageTag() : domainLanguage.languageTag();
    }

    /**
     * A rendered sentence.
     *
     * @param key  template name
     * @param text sentence
     * @param fact whether it states a product fact (the advice does not)
     */
    record Sentence(String key, String text, boolean fact) {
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
    }

    /**
     * Number, money, date and list formats of a language: decimal comma and no-break spaces in French.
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

        /** Exactly {@code decimals} decimals ("13,0"). */
        String fixed(double value, int decimals) {
            String plain = BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).toPlainString();
            return fr ? plain.replace('.', ',') : plain;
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

        /** Ordinal ("1er", "707e"; "1st", "707th"). */
        String ordinal(long value) {
            String number = integer(value);
            if (fr) {
                return number + (value == 1 ? "er" : "e");
            }
            long lastTwo = value % 100;
            String suffix = lastTwo >= 11 && lastTwo <= 13 ? "th" : switch ((int) (value % 10)) {
                case 1 -> "st";
                case 2 -> "nd";
                case 3 -> "rd";
                default -> "th";
            };
            return number + suffix;
        }

        /** Amount with grouping, decimals only when not whole ("768 €", "1 299,99 €"; "€768"). */
        String money(BigDecimal amount, Currency currency) {
            BigDecimal value = amount.stripTrailingZeros().scale() <= 0 ? amount.setScale(0, RoundingMode.HALF_UP)
                    : amount.setScale(2, RoundingMode.HALF_UP);
            String integerPart = integer(value.toBigInteger().longValue());
            String decimals = value.scale() > 0 ? (fr ? "," : ".") + value.toPlainString().substring(
                    value.toPlainString().indexOf('.') + 1) : "";
            String symbol = currency == null || currency == Currency.EUR ? "€" : currency.name();
            return fr ? integerPart + decimals + NBSP + symbol : symbol + integerPart + decimals;
        }

        /** Day of the price, in the French time zone ("27 novembre 2026", "27 November 2026"). */
        String date(long epochMillis) {
            return DateTimeFormatter.ofPattern("d MMMM yyyy", locale)
                    .format(Instant.ofEpochMilli(epochMillis).atZone(PRICE_DATE_ZONE));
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
