package org.open4goods.nudgerfrontapi.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreCriterionRationale;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreCriterionConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreCriterionSourceDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreGradeDto;

/**
 * What front-api says of the ImpactScore in methodology version 3 (GOU-5825, {@code docs/impactscore/v3-design.md}):
 * the frozen scale of a category and why each criterion has its weight. The only place of front-api that reads the
 * scale of the engine: a note is always {@link ImpactScoreConfig#relative}, a low value and a bound those of
 * {@link ImpactScoreConfig#frozenCriterion}, never a formula written here. Nothing is exposed before version 3, so
 * that the JSON is unchanged.
 */
final class ImpactScoreV3Mapping {

    /** {@code type} of a brand criterion. */
    static final String BRAND = "brand";
    /** {@code scaleType} of a criterion placed between two bounds. */
    static final String BOUNDS = "bounds";
    /** {@code scaleType} of a criterion rated by class. */
    static final String GRADES = "grades";

    private ImpactScoreV3Mapping() {
    }

    /**
     * The scale of one criterion, as the category and the calculation file publish it.
     *
     * @param type       {@link #BOUNDS} or {@link #GRADES}
     * @param worstValue value worth 0, {@code null} for grades
     * @param bestValue  value worth 5, {@code null} for grades
     * @param grades     number and note of each class, or of each value of a value table of codes, best first,
     *                   {@code null} for bounds
     * @param lowValue   note counted for an unknown value
     */
    record Scale(String type, Double worstValue, Double bestValue, List<ImpactScoreGradeDto> grades, double lowValue) {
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
            return new Scale(GRADES, null, null, grades, frozen.getLowValue());
        }
        boolean minIsBest = config.relative(attribute, frozen.getMin()) > config.relative(attribute, frozen.getMax());
        return new Scale(BOUNDS, minIsBest ? frozen.getMax() : frozen.getMin(),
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

    /** A text to serve, {@code null} when there is none: an empty text is absent from the JSON, never served empty. */
    static String text(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
