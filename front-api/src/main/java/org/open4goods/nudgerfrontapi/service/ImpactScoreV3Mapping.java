package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.model.StandardiserService;

import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreBreakdown;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreCriterionRationale;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreCriterionConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreCriterionSourceDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreGradeDto;
import org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationCriterionDto;
import org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImpactScoreCriterionDto;

/**
 * What front-api says of the ImpactScore in methodology version 3 (GOU-5825, {@code docs/impactscore/v3-design.md}):
 * the frozen scale of a category, why each criterion has its weight, and what each criterion gives to the stored score
 * of a product. The only place of front-api that reads the engine for it:
 * <ul>
 * <li>a stored score is explained by {@link #stored} alone, which asks the engine whether its breakdown is the one of
 * that score. Empty means "the score without its detail", never "not rated": {@code impactScoreMeta.status} says
 * that;</li>
 * <li>a note is always {@link ImpactScoreConfig#relative} or the one of the breakdown, a low value and a bound those of
 * {@link ImpactScoreConfig#frozenCriterion}: no scale formula is written here.</li>
 * </ul>
 * Nothing is exposed before version 3, so that the JSON is unchanged.
 */
final class ImpactScoreV3Mapping {

    /** {@code type} of a brand criterion. */
    static final String BRAND = "brand";
    /** {@code scaleType} of a criterion placed between two bounds. */
    static final String BOUNDS = "bounds";
    /** {@code scaleType} of a criterion rated by class. */
    static final String GRADES = "grades";
    /** {@code status} of a criterion whose value the product holds. */
    static final String KNOWN = "known";
    /** {@code status} of a criterion counted at its low value. */
    static final String UNKNOWN = "unknown";
    /** {@code status} of a criterion that does not concern the product. */
    static final String NOT_APPLICABLE = "notApplicable";

    /** Highest ImpactScore. */
    private static final double TOP_SCORE = 20.0;
    /** Decimals kept by a possible score: enough for any display, and free of the last bits of an addition. */
    private static final double POSSIBLE_SCORE_STEP = 1e9;

    private ImpactScoreV3Mapping() {
    }

    /**
     * The scale of one criterion, as the category and the calculation file publish it.
     *
     * @param key        the criterion
     * @param type       {@link #BOUNDS} or {@link #GRADES}
     * @param worstValue value worth 0, {@code null} for grades
     * @param bestValue  value worth 5, {@code null} for grades
     * @param grades     number and note of each class, or of each value of a value table of codes, best first,
     *                   {@code null} for bounds
     * @param lowValue   note counted for an unknown value
     */
    record Scale(String key, String type, Double worstValue, Double bestValue, List<ImpactScoreGradeDto> grades,
            double lowValue) {
    }

    /**
     * The criteria rated on the frozen scale of a vertical: those whose {@code scoring} block no longer describes the
     * note.
     *
     * @param config the ImpactScore configuration of the vertical, may be {@code null}
     * @return the keys of the criteria weighted above 0, without the brand criteria; empty before version 3
     */
    static Set<String> frozenCriteria(ImpactScoreConfig config) {
        if (config == null || !config.isV3Active()) {
            return Set.of();
        }
        return config.activeCriteriasPonderation().entrySet().stream()
                .filter(entry -> entry.getValue() != null && entry.getValue() > 0.0)
                .map(Map.Entry::getKey).filter(key -> !config.isOutOfCoverage(key)).collect(Collectors.toSet());
    }

    /**
     * The weighted criteria of a vertical in version 3, heaviest first.
     *
     * @param vertical the vertical
     * @param edition  edition of the site, for the reason of a weight
     * @return one entry per criterion weighted above 0, {@code null} before version 3
     */
    static List<ImpactScoreCriterionConfigDto> criteria(VerticalConfig vertical, Edition edition) {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        if (config == null || !config.isV3Active()) {
            return null;
        }
        Set<String> frozen = frozenCriteria(config);
        return config.activeCriteriasPonderation().entrySet().stream()
                .filter(entry -> entry.getValue() != null && entry.getValue() > 0.0)
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .map(entry -> {
                    String key = entry.getKey();
                    ImpactScoreCriterionRationale rationale = config.criterionRationale(key);
                    Scale scale = frozen.contains(key) ? scale(vertical, key, edition) : null;
                    return new ImpactScoreCriterionConfigDto(key, entry.getValue(), frozen.contains(key) ? null : BRAND,
                            rationale == null ? null : text(edition.localise(rationale.getSentence())),
                            sources(rationale),
                            scale == null ? null : scale.type(), scale == null ? null : scale.worstValue(),
                            scale == null ? null : scale.bestValue(), scale == null ? null : scale.grades(),
                            scale == null ? null : scale.lowValue());
                })
                .toList();
    }

    /**
     * The frozen scale of a criterion of {@link #frozenCriteria}. A criterion read as a class of its own attribute
     * gives the note of each class, and one whose value table gives a code the note of each value of the table
     * ({@link #isCode}); any other one gives the two values worth 0 and 5, found by asking the engine which bound is the
     * best, so that the direction of the criterion is the one the scores were computed with.
     *
     * @param vertical the vertical, in version 3
     * @param key      the criterion
     * @param edition  edition of the site, for the labels of the values of a value table
     * @return its scale
     */
    static Scale scale(VerticalConfig vertical, String key, Edition edition) {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        ImpactScoreScale.Criterion frozen = config.frozenCriterion(key);
        AttributeConfig attribute = vertical.getAttributesConfig() == null ? null
                : vertical.getAttributesConfig().getAttributeConfigByKey(key);
        if (attribute == null) {
            // Refused at load time: a matrix only weighs attributes of the vertical
            throw new IllegalStateException("ImpactScore version 3 weighs " + key + ", which is not an attribute of "
                    + vertical.getId());
        }
        ImpactScoreCriterionValueTable table = config.criterionValueTable(key);
        if (table == null ? isGraded(attribute) : isCode(attribute)) {
            Map<String, Double> values = table == null ? attribute.getNumericMapping() : table.getValues();
            List<ImpactScoreGradeDto> grades = values.entrySet().stream()
                    .filter(entry -> entry.getValue() != null)
                    .map(entry -> new ImpactScoreGradeDto(
                            table == null ? entry.getKey() : tableValueLabel(vertical, table, entry.getKey(), edition),
                            entry.getValue(), config.relative(attribute, entry.getValue())))
                    .sorted(Comparator.comparingDouble(ImpactScoreGradeDto::relativeValue).reversed()
                            .thenComparing(ImpactScoreGradeDto::grade))
                    .toList();
            return new Scale(key, GRADES, null, null, grades, frozen.getLowValue());
        }
        boolean minIsBest = config.relative(attribute, frozen.getMin()) > config.relative(attribute, frozen.getMax());
        return new Scale(key, BOUNDS, minIsBest ? frozen.getMax() : frozen.getMin(),
                minIsBest ? frozen.getMin() : frozen.getMax(), null, frozen.getLowValue());
    }

    /**
     * Whether the value of a criterion without value table is the number its own class is mapped to: neither derived
     * from other attributes, nor numeric. With the value table, the three ways are those of the scale revision of the
     * engine.
     */
    private static boolean isGraded(AttributeConfig attribute) {
        return !attribute.isDerivedScore() && attribute.getFilteringType() != AttributeType.NUMERIC
                && isCode(attribute);
    }

    /**
     * Whether the numbers of a criterion are codes, each one named in its {@code numericMapping} (panel family: LCD 1,
     * OLED 0), and not a measure (GWP of a refrigerant). For a criterion read in a value table, it tells the table of
     * codes, served as grades, from the table of measures, served between two bounds: the bounds of a frozen scale come
     * from the products, so they cannot tell it.
     */
    private static boolean isCode(AttributeConfig attribute) {
        return attribute.getNumericMapping() != null && !attribute.getNumericMapping().isEmpty();
    }

    /**
     * The label of a value of a value table: the one of the source attribute in the language of the edition, the code
     * as the table writes it when the attribute has none.
     *
     * @param vertical the vertical
     * @param table    the value table of a criterion
     * @param code     a key of the table
     * @param edition  edition of the site
     * @return the label, never {@code null}
     */
    static String tableValueLabel(VerticalConfig vertical, ImpactScoreCriterionValueTable table, String code,
            Edition edition) {
        AttributeConfig source = vertical.getAttributesConfig() == null ? null
                : vertical.getAttributesConfig().getAttributeConfigByKey(table.getSource());
        String label = source == null ? null : source.valueLabel(code, edition.language());
        return label == null ? code : label;
    }

    /** The sources of a rationale that have a title and an address, {@code null} when none. */
    private static List<ImpactScoreCriterionSourceDto> sources(ImpactScoreCriterionRationale rationale) {
        if (rationale == null) {
            return null;
        }
        List<ImpactScoreCriterionSourceDto> sources = rationale.getSources().stream()
                .filter(source -> source != null && text(source.getTitle()) != null && source.getUrl() != null
                        && source.getUrl().startsWith("https://"))
                .map(source -> new ImpactScoreCriterionSourceDto(source.getTitle().trim(), source.getUrl())).toList();
        return sources.isEmpty() ? null : sources;
    }

    /**
     * The breakdown of the ImpactScore a product was stored with. The only call of front-api to the engine for it: no
     * condition is written here.
     *
     * @param product the product, loaded with its {@code scores}, {@code impactScoreMeta} and {@code attributes.all}
     * @param config  the ImpactScore configuration of its vertical, may be {@code null}
     * @return the breakdown, empty when it would not explain the stored score, always so before version 3
     */
    static Optional<ImpactScoreBreakdown> stored(Product product, ImpactScoreConfig config) {
        return ImpactScoreBreakdown.ofStored(product, config);
    }

    /**
     * What one criterion gives to a stored score.
     *
     * @param key           the criterion
     * @param status        {@link #KNOWN}, {@link #UNKNOWN} or {@link #NOT_APPLICABLE}
     * @param brand         whether it is a brand criterion
     * @param value         the value of the product, {@code null} unless known
     * @param grade         the class of the product, {@code null} unless known and rated by class
     * @param valueLabel    the label of the value its value table read, {@code null} unless known and read in a table
     * @param relativeValue the note counted, {@code null} when not applicable
     * @param weight        the weight in the matrix
     * @param points        the points given out of 20, {@code null} when not applicable
     * @param maxPoints     the points of the best value, {@code null} when not applicable
     * @param scale         the frozen scale, {@code null} for a brand criterion and when not applicable
     */
    private record Line(String key, String status, boolean brand, Double value, String grade, String valueLabel,
            Double relativeValue, double weight, Double points, Double maxPoints, Scale scale) {
    }

    /**
     * The criteria of a stored score, heaviest first. A brand criterion the brand has no value for does not count and
     * is left out: {@code brandCriteria} already says it.
     */
    private static List<Line> lines(Product product, VerticalConfig vertical, ImpactScoreBreakdown stored,
            Edition edition) {
        List<Line> lines = new ArrayList<>();
        double top = StandardiserService.DEFAULT_MAX_RATING;
        for (ImpactScoreBreakdown.Criterion criterion : stored.criteria()) {
            String key = criterion.key();
            // The share of the score a criterion carries: 4 x weight x value / countedWeight points out of 20
            double share = TOP_SCORE * criterion.weight() / stored.countedWeight();
            Double points = criterion.value() == null ? null : share * criterion.value() / top;
            Score score = product.getScores().get(key);
            switch (criterion.status()) {
                case KNOWN -> {
                    Scale scale = scale(vertical, key, edition);
                    ImpactScoreCriterionValueTable table = vertical.getImpactScoreConfig().criterionValueTable(key);
                    lines.add(new Line(key, KNOWN, false, score.getValue(),
                            table == null ? grade(vertical, scale, score.getValue()) : null,
                            table == null ? null : valueLabel(product, vertical, table, score.getValue(), edition),
                            criterion.value(), criterion.weight(), points, share, scale));
                }
                case UNKNOWN -> lines.add(new Line(key, UNKNOWN, false, null, null, null, criterion.value(),
                        criterion.weight(), points, share, scale(vertical, key, edition)));
                case NOT_APPLICABLE -> lines.add(new Line(key, NOT_APPLICABLE, false, null, null, null, null,
                        criterion.weight(), null, null, null));
                case BRAND_KNOWN -> lines.add(new Line(key, KNOWN, true, score.getValue(), null, null,
                        criterion.value(), criterion.weight(), points, share, null));
                case BRAND_UNKNOWN -> {
                    // Not counted
                }
            }
        }
        lines.sort(Comparator.comparingDouble(Line::weight).reversed().thenComparing(Line::key));
        return lines;
    }

    /**
     * The label of the value a value table read for a product: the value of the source attribute, named as in the
     * grades of the category ({@link #tableValueLabel}). The attributes of a product may have changed since its score
     * was stored: a value the table no longer reads the stored number at is not named.
     *
     * @param product the product, with its indexed attributes
     * @param table   the value table of the criterion
     * @param value   the stored value of the criterion
     * @return the label, {@code null} when the source attribute no longer gives the stored value
     */
    private static String valueLabel(Product product, VerticalConfig vertical, ImpactScoreCriterionValueTable table,
            Double value, Edition edition) {
        IndexedAttribute source = product.getAttributes() == null || table.getSource() == null ? null
                : product.getAttributes().getIndexed().get(table.getSource());
        AttributeConfig sourceConfig = vertical.getAttributesConfig().getAttributeConfigByKey(table.getSource());
        String code = source == null ? null
                : table.keyFor(source.getValue(), sourceConfig == null ? null : sourceConfig.getMappings());
        if (code == null || value == null || !value.equals(table.getValues().get(code))) {
            return null;
        }
        return tableValueLabel(vertical, table, code, edition);
    }

    /** The class whose number in the grading table is the value of the product, {@code null} without such a table. */
    private static String grade(VerticalConfig vertical, Scale scale, Double value) {
        if (scale.grades() == null || value == null) {
            return null;
        }
        return vertical.getAttributesConfig().getAttributeConfigByKey(scale.key()).getNumericMapping().entrySet()
                .stream().filter(entry -> value.equals(entry.getValue())).map(Map.Entry::getKey).sorted().findFirst()
                .orElse(null);
    }

    /**
     * The score with the worst ({@code best} false) or the best value for each unknown criterion: the stored score,
     * where the points of the low values are replaced by 0 or by all the points of these criteria. Equal to the score
     * when no value is unknown, and never on the wrong side of it.
     */
    private static double possibleScore(ImpactScoreBreakdown stored, List<Line> lines, boolean best) {
        List<Line> unknown = lines.stream().filter(line -> UNKNOWN.equals(line.status())).toList();
        if (unknown.isEmpty()) {
            return stored.score();
        }
        double possible = stored.score() - unknown.stream().mapToDouble(Line::points).sum()
                + (best ? unknown.stream().mapToDouble(Line::maxPoints).sum() : 0.0);
        possible = Math.rint(possible * POSSIBLE_SCORE_STEP) / POSSIBLE_SCORE_STEP;
        return best ? Math.min(TOP_SCORE, Math.max(possible, stored.score()))
                : Math.max(0.0, Math.min(possible, stored.score()));
    }

    /** The unit of the values of a criterion: its unit, else the suffix shown after its values; {@code null} without. */
    private static String unit(AttributeConfig attribute, Edition edition) {
        String unit = text(edition.localise(attribute.getUnit()));
        return unit != null ? unit : text(edition.localise(attribute.getSuffix()));
    }

    /**
     * The detail of a stored score, for the page of the product.
     *
     * @param possibleMin the score with the worst value for each unknown criterion
     * @param possibleMax the score with the best value for each unknown criterion
     * @param criteria    what each criterion gives, heaviest first
     */
    record ProductDetail(double possibleMin, double possibleMax, List<ProductImpactScoreCriterionDto> criteria) {
    }

    /**
     * What each criterion gives to the stored score of a product, and the scores it could have.
     *
     * @param product  the product
     * @param vertical its vertical, in version 3
     * @param stored   the breakdown of its stored score ({@link #stored})
     * @param edition  edition of the site, for the label of a value read in a value table
     * @return the detail
     */
    static ProductDetail productDetail(Product product, VerticalConfig vertical, ImpactScoreBreakdown stored,
            Edition edition) {
        List<Line> lines = lines(product, vertical, stored, edition);
        return new ProductDetail(possibleScore(stored, lines, false), possibleScore(stored, lines, true),
                lines.stream().map(line -> new ProductImpactScoreCriterionDto(line.key(), line.status(),
                        line.brand() ? BRAND : null, line.value(), line.grade(), line.valueLabel(),
                        line.relativeValue(), line.weight(), line.points(), line.maxPoints())).toList());
    }

    /**
     * The calculation file of a product: its values, the scales, the weights and the rule.
     *
     * @param product  the product
     * @param vertical its vertical, in version 3
     * @param stored   the breakdown of its stored score ({@link #stored})
     * @param edition  edition of the site, for the names and the units
     * @return the file
     */
    static ImpactScoreCalculationDto calculation(Product product, VerticalConfig vertical, ImpactScoreBreakdown stored,
            Edition edition) {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        ImpactScoreMeta meta = product.getImpactScoreMeta();
        ImpactScoreScale frozen = config.getScale();
        List<Line> lines = lines(product, vertical, stored, edition);
        List<ImpactScoreCalculationCriterionDto> criteria = lines.stream().map(line -> {
            AttributeConfig attribute = vertical.getAttributesConfig() == null ? null
                    : vertical.getAttributesConfig().getAttributeConfigByKey(line.key());
            Scale scale = line.scale();
            return new ImpactScoreCalculationCriterionDto(line.key(),
                    attribute == null ? null : edition.localise(attribute.getName()),
                    attribute == null ? null : unit(attribute, edition), line.status(),
                    line.brand() ? BRAND : null, line.value(), line.grade(), line.valueLabel(), line.relativeValue(),
                    line.weight(), line.points(), line.maxPoints(), scale == null ? null : scale.type(),
                    scale == null ? null : scale.worstValue(), scale == null ? null : scale.bestValue(),
                    scale == null ? null : scale.grades(), scale == null ? null : scale.lowValue());
        }).toList();
        // The version and the revisions of the score: the engine gave a breakdown, so they are the current ones
        return new ImpactScoreCalculationDto(product.getId(), vertical.getId(), stored.score(),
                product.impactScoreMethodologyVersion(), meta.getMethodologyRevision(), config.getScaleRevision(),
                frozen.getExportDate(), frozen.getLowValueRule() == null ? null : frozen.getLowValueRule().name(),
                meta.getScoredAt(), ImpactScoreCalculationDto.FORMULA, stored.countedWeight(),
                possibleScore(stored, lines, false), possibleScore(stored, lines, true), criteria);
    }

    /** A text to serve, {@code null} when there is none: an empty text is absent from the JSON, never served empty. */
    static String text(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
