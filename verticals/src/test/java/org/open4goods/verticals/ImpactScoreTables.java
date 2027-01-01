package org.open4goods.verticals;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.open4goods.model.Localisable;
import org.open4goods.model.vertical.AttributeComparisonRule;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalConfig.NumericBoundsConfig;
import org.open4goods.model.vertical.VerticalConfig.WarrantyParserConfig;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.model.vertical.scoring.ScoreNormalizationConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationMethod;
import org.open4goods.model.vertical.scoring.ScoreNormalizationParams;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.open4goods.model.vertical.scoring.ScoreTransform;

/**
 * Writes the tables of the ImpactScore method, in French, from the configuration loaded by
 * {@link VerticalsConfigService} (GOU-5829). A Markdown file asks for a table with two markers, each alone on its line;
 * only the lines between them are replaced:
 *
 * <pre>
 * &lt;!-- impactscore:poids tv --&gt;
 * &lt;!-- /impactscore --&gt;
 * </pre>
 *
 * A table is one entry of {@link #TABLES}. A case the tables cannot describe (another normalization, another parser)
 * stops the generation: a table is never silently wrong.
 */
final class ImpactScoreTables {

    /** The tables, by the name used in the markers. */
    static final Map<String, Function<VerticalConfig, String>> TABLES = tables();

    private static final Pattern OPENING = Pattern.compile("(?m)^<!-- impactscore:");
    private static final Pattern BLOCK = Pattern.compile(
            "(?m)^(<!-- impactscore:(\\S+) (\\S+) -->\\n)((?:(?!<!-- /?impactscore).*\\n)*)(<!-- /impactscore -->)$");

    private static final String NONE = "aucune";

    private final Map<String, VerticalConfig> openVerticals = new LinkedHashMap<>();

    /**
     * @param verticals the loaded verticals; only the open ones ({@code enabled: true}) have tables
     */
    ImpactScoreTables(Collection<VerticalConfig> verticals) {
        verticals.stream().filter(VerticalConfig::isEnabled).sorted(Comparator.comparing(VerticalConfig::getId))
                .forEach(vertical -> openVerticals.put(vertical.getId(), vertical));
    }

    private static Map<String, Function<VerticalConfig, String>> tables() {
        Map<String, Function<VerticalConfig, String>> tables = new LinkedHashMap<>();
        tables.put("poids", ImpactScoreTables::weights);
        tables.put("echelles", ImpactScoreTables::scales);
        tables.put("classes", ImpactScoreTables::classes);
        tables.put("seuils", ImpactScoreTables::thresholds);
        tables.put("sources", ImpactScoreTables::sources);
        tables.put("bornes-ecart", ImpactScoreTables::droppingBounds);
        tables.put("bornes-alerte", ImpactScoreTables::warningBounds);
        tables.put("calcules", ImpactScoreTables::derived);
        return tables;
    }

    Set<String> openVerticals() {
        return openVerticals.keySet();
    }

    static boolean hasBlock(String markdown) {
        return OPENING.matcher(markdown).find();
    }

    static String openingMarker(String table, String vertical) {
        return "<!-- impactscore:" + table + " " + vertical + " -->";
    }

    /**
     * @param markdown a document, lines ending with {@code \n}
     * @return the document with every block filled from the configuration, the text around them unchanged
     * @throws IllegalStateException when a marker is malformed or not closed, or names an unknown table or a vertical
     *                               that is not open
     */
    String fill(String markdown) {
        long openings = OPENING.matcher(markdown).results().count();
        long blocks = BLOCK.matcher(markdown).results().count();
        if (openings != blocks) {
            throw new IllegalStateException(openings + " impactscore markers but " + blocks
                    + " complete blocks: '<!-- impactscore:<table> <vertical> -->' ... '<!-- /impactscore -->'");
        }
        return BLOCK.matcher(markdown).replaceAll(block -> Matcher.quoteReplacement(
                block.group(1) + "\n" + table(block.group(2), block.group(3)) + "\n" + block.group(5)));
    }

    private String table(String name, String verticalId) {
        Function<VerticalConfig, String> table = TABLES.get(name);
        VerticalConfig vertical = openVerticals.get(verticalId);
        if (table == null || vertical == null) {
            throw new IllegalStateException(openingMarker(name, verticalId) + ": tables " + TABLES.keySet()
                    + ", open verticals " + openVerticals.keySet()
                    + ". A vertical was closed? Remove its section by hand, then regenerate.");
        }
        return table.apply(vertical);
    }

    // ---- Tables

    private static String weights(VerticalConfig vertical) {
        Map<String, Double> weights = vertical.getImpactScoreConfig().activeCriteriasPonderation();
        return markdown(List.of("Critère", "Clé", "Poids", "Sens"), criteria(vertical).stream()
                .map(criterion -> List.of(title(criterion), code(criterion.getKey()),
                        number(100 * weights.get(criterion.getKey())) + " %", direction(criterion)))
                .toList());
    }

    private static String scales(VerticalConfig vertical) {
        List<String> header = new ArrayList<>(List.of("Critère", "Méthode", "Bornes", "Unité", "Sens", "Note"));
        if (vertical.getImpactScoreConfig().isV3Active()) {
            header.add("Note si la valeur est inconnue");
        }
        return markdown(header,
                criteria(vertical).stream().map(criterion -> {
                    ScoreNormalizationConfig normalization = normalization(vertical, criterion);
                    ScoreNormalizationParams params = normalization.getParams();
                    ScoreScoringConfig scoring = criterion.getScoring();
                    String method;
                    String bounds;
                    switch (normalization.getMethod()) {
                    case MINMAX_FIXED -> {
                        method = "bornes fixes";
                        bounds = number(params.getFixedMin()) + " à " + number(params.getFixedMax());
                    }
                    case MINMAX_OBSERVED -> {
                        method = "bornes observées";
                        bounds = "minimum et maximum de la catégorie";
                    }
                    case MINMAX_QUANTILE -> {
                        method = "centiles";
                        bounds = "centiles " + number(100 * params.getQuantileLow()) + " et "
                                + number(100 * params.getQuantileHigh()) + " de la catégorie";
                    }
                    case SIGMA -> {
                        method = "écart-type";
                        bounds = "moyenne ± " + number(params.getSigmaK()) + " écarts-types de la catégorie";
                    }
                    default -> throw new IllegalStateException(
                            "No description of " + normalization.getMethod() + " for " + criterion.getKey());
                    }
                    List<String> row = new ArrayList<>(List.of(title(criterion), method, bounds,
                            criterion.getNumericMapping().isEmpty() ? unit(criterion) : "points", direction(criterion),
                            number(scoring.getScale().getMin()) + " à " + number(scoring.getScale().getMax())));
                    if (vertical.getImpactScoreConfig().isV3Active()) {
                        row.add(number(frozenScale(vertical, criterion).getLowValue()));
                    }
                    return row;
                }).toList());
    }

    private static String classes(VerticalConfig vertical) {
        List<List<String>> rows = new ArrayList<>();
        for (AttributeConfig criterion : criteria(vertical)) {
            ImpactScoreCriterionValueTable table = vertical.getImpactScoreConfig()
                    .criterionValueTable(criterion.getKey());
            if (table != null) {
                rows.add(List.of(title(criterion), name(attribute(vertical, table.getSource())),
                        values(table.getValues(), criterion)));
                continue;
            }
            for (AttributeConfig read : readAttributes(vertical, criterion)) {
                if (!read.getNumericMapping().isEmpty()) {
                    rows.add(List.of(title(criterion), name(read), values(read.getNumericMapping(), criterion)));
                }
            }
        }
        return markdown(List.of("Critère", "Donnée lue", "Valeur retenue"), rows);
    }

    private static String thresholds(VerticalConfig vertical) {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        // Same precedence as ExclusionRules (api)
        boolean eprelRequired = vertical.getEprelRequired() != null ? vertical.getEprelRequired()
                : config.isEprelRequired();
        Double coverage = config.minRealWeightCoverage();
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("Version de la méthode", String.valueOf(config.effectiveMethodologyVersion())));
        rows.add(List.of("Empreinte des poids et des tables de valeurs", code(config.getMethodologyRevision())));
        rows.add(List.of("Part connue minimale, en poids des critères",
                coverage == null ? NONE : number(100 * coverage) + " %"));
        rows.add(List.of("Nombre minimal de critères connus",
                config.minRealCriteriaCount() == null ? "aucun" : String.valueOf(config.minRealCriteriaCount())));
        rows.add(List.of("Fiche EPREL exigée", eprelRequired ? "oui"
                : Boolean.FALSE.equals(vertical.getLowCoverageExclusion()) ? "non"
                        : "non, mais sans elle un produit n'entre que s'il atteint les deux minimums ci-dessus"));
        rows.add(List.of("Caractéristiques exigées", list(vertical.getRequiredAttributes().stream().sorted()
                .map(key -> name(attribute(vertical, key))).toList())));
        rows.add(List.of("Catégories EPREL exclues",
                list(config.excludedEprelCategories().stream().sorted().map(ImpactScoreTables::code).toList())));
        rows.add(List.of("Références de modèles exclues", String.valueOf(
                config.excludedModels().values().stream().mapToInt(List::size).sum())));
        return markdown(List.of("Règle", "Valeur"), rows);
    }

    private static String sources(VerticalConfig vertical) {
        List<List<String>> rows = new ArrayList<>();
        for (AttributeConfig criterion : criteria(vertical)) {
            for (AttributeConfig read : readAttributes(vertical, criterion)) {
                rows.add(List.of(title(criterion), name(read), sourceOrder(read), election(vertical, read)));
            }
        }
        return markdown(List.of("Critère", "Donnée lue", "Sources, par rang", "Choix entre les sources"), rows);
    }

    private static String droppingBounds(VerticalConfig vertical) {
        Set<AttributeConfig> read = new LinkedHashSet<>();
        criteria(vertical).forEach(criterion -> read.addAll(readAttributes(vertical, criterion)));
        List<List<String>> rows = new ArrayList<>();
        for (AttributeConfig attribute : read) {
            NumericBoundsConfig bounds = bounds(vertical, attribute);
            String condition = droppingRule(vertical, attribute);
            if (bounds.getMin() != null || bounds.getMax() != null || !condition.isEmpty()) {
                rows.add(List.of(name(attribute), number(bounds.getMin()), number(bounds.getMax()), unit(attribute),
                        condition));
            }
        }
        return markdown(List.of("Donnée lue", "Minimum", "Maximum", "Unité", "Autre règle"), rows);
    }

    private static String warningBounds(VerticalConfig vertical) {
        var checks = vertical.getImpactScoreConfig().criteriaChecks();
        return markdown(List.of("Critère", "Minimum", "Maximum", "Unité", "Source officielle attendue"),
                criteria(vertical).stream().filter(criterion -> checks.containsKey(criterion.getKey()))
                        .map(criterion -> {
                            var check = checks.get(criterion.getKey());
                            return List.of(title(criterion), number(check.getMin()), number(check.getMax()),
                                    unit(criterion), check.isOfficialSource() ? "oui" : "non");
                        }).toList());
    }

    private static String derived(VerticalConfig vertical) {
        List<List<String>> rows = new ArrayList<>();
        for (AttributeConfig criterion : criteria(vertical)) {
            String method;
            if (vertical.getImpactScoreConfig().criterionValueTable(criterion.getKey()) != null) {
                method = "valeur fixée pour chaque donnée lue (table des classes) ; sans correspondance, pas de valeur";
            } else if (criterion.isDerivedScore()) {
                method = switch (criterion.scoreDerivationMethod()) {
                case FIRST_AVAILABLE -> "première donnée connue, dans cet ordre, jamais une moyenne";
                case SCREEN_AREA_DENSITY -> "première donnée divisée par la surface de l'écran en dm², tirée de la "
                        + "diagonale au format " + number(criterion.getScoreDerivation().getAspectRatioWidth()) + ":"
                        + number(criterion.getScoreDerivation().getAspectRatioHeight());
                case OVEN_ELECTRIC_EQUIVALENT -> "four électrique : consommation lue ; four à gaz : consommation d'une "
                        + "cavité électrique de même volume et de même indice d'efficacité (règlement (UE) "
                        + "65/2014) ; autre énergie : pas de valeur";
                };
            } else {
                continue;
            }
            rows.add(List.of(title(criterion), readAttributes(vertical, criterion).stream()
                    .map(ImpactScoreTables::name).collect(Collectors.joining(", ")), method));
        }
        return markdown(List.of("Critère", "Données lues", "Calcul"), rows);
    }

    // ---- Reading of the configuration

    /** The criteria weighted by the active matrix, heaviest first, then by key: the row order of every table. */
    private static List<AttributeConfig> criteria(VerticalConfig vertical) {
        return vertical.getImpactScoreConfig().activeCriteriasPonderation().entrySet().stream()
                .filter(entry -> entry.getValue() > 0.0)
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .map(entry -> attribute(vertical, entry.getKey())).toList();
    }

    private static AttributeConfig attribute(VerticalConfig vertical, String key) {
        return Objects.requireNonNull(vertical.getAttributesConfig().getAttributeConfigByKey(key),
                () -> vertical.getId() + " has no attribute " + key);
    }

    /** The attributes a criterion takes its value from: itself, unless it is derived or read from a value table. */
    private static List<AttributeConfig> readAttributes(VerticalConfig vertical, AttributeConfig criterion) {
        ImpactScoreCriterionValueTable table = vertical.getImpactScoreConfig().criterionValueTable(criterion.getKey());
        if (table != null) {
            return List.of(attribute(vertical, table.getSource()));
        }
        return criterion.isDerivedScore()
                ? criterion.getScoreSources().stream().map(key -> attribute(vertical, key)).toList()
                : List.of(criterion);
    }

    /**
     * The normalization the api applies (AbstractScoreAggregationService.effectiveScoring): in version 3 the frozen
     * bounds, else the override of the {@code v2} block when it names a method, else the one of the attribute.
     */
    private static ScoreNormalizationConfig normalization(VerticalConfig vertical, AttributeConfig criterion) {
        ScoreScoringConfig override = vertical.getImpactScoreConfig().criteriaScoring(criterion.getKey());
        ScoreScoringConfig scoring = criterion.getScoring();
        if (scoring == null || scoring.getTransform() != ScoreTransform.NONE) {
            throw new IllegalStateException("No description of the scoring of " + criterion.getKey());
        }
        if (vertical.getImpactScoreConfig().isV3Active()) {
            ImpactScoreScale.Criterion frozen = frozenScale(vertical, criterion);
            ScoreNormalizationConfig bounds = new ScoreNormalizationConfig();
            bounds.setMethod(ScoreNormalizationMethod.MINMAX_FIXED);
            bounds.setParams(new ScoreNormalizationParams());
            bounds.getParams().setFixedMin(frozen.getMin());
            bounds.getParams().setFixedMax(frozen.getMax());
            return bounds;
        }
        ScoreNormalizationMethod overriding = override == null ? null : override.getNormalization().getMethod();
        ScoreNormalizationConfig normalization = overriding == null ? scoring.getNormalization()
                : override.getNormalization();
        if (normalization.getMethod() == null) {
            throw new IllegalStateException(criterion.getKey() + " has no normalization method");
        }
        return normalization;
    }

    /** The frozen scale of a criterion, in version 3 only. */
    private static ImpactScoreScale.Criterion frozenScale(VerticalConfig vertical, AttributeConfig criterion) {
        return Objects.requireNonNull(
                vertical.getImpactScoreConfig().getScale().getCriteria().get(criterion.getKey()),
                () -> vertical.getId() + " has no frozen scale for " + criterion.getKey());
    }

    /** The range outside which the aggregation drops a value (AttributeRealtimeAggregationService.checkBounds). */
    private static NumericBoundsConfig bounds(VerticalConfig vertical, AttributeConfig attribute) {
        if (isWarranty(attribute)) {
            WarrantyParserConfig warranty = vertical.getParsers().getWarranty();
            return new NumericBoundsConfig(warranty.getMinYears(), warranty.getMaxYears());
        }
        NumericBoundsConfig bounds = vertical.getParsers().boundsFor(attribute.getKey());
        if (bounds == null && attribute.getGovernance().range() != null) {
            bounds = new NumericBoundsConfig(attribute.getGovernance().range().min(),
                    attribute.getGovernance().range().max());
        }
        return bounds != null ? bounds
                : new NumericBoundsConfig(attribute.getParser().getMinValue(), attribute.getParser().getMaxValue());
    }

    /** The rules that drop a value inside its range. */
    private static String droppingRule(VerticalConfig vertical, AttributeConfig attribute) {
        List<String> rules = new ArrayList<>();
        String reference = vertical.getParsers().getIgnoredUnlessAbove().get(attribute.getKey());
        if (reference != null) {
            rules.add("écartée si elle ne dépasse pas : " + name(attribute(vertical, reference)));
        }
        if (isWarranty(attribute)) {
            WarrantyParserConfig warranty = vertical.getParsers().getWarranty();
            if (warranty.getEprelIgnoredFromYearsWhenEqualToSupport() != null) {
                rules.add("valeur EPREL de " + number(warranty.getEprelIgnoredFromYearsWhenEqualToSupport())
                        + " ans ou plus écartée si elle égale la durée de support, de mises à jour ou de pièces");
            }
            if (warranty.getEprelIgnoredBelowRawValue() != null) {
                rules.add("valeur EPREL écartée sous " + number(warranty.getEprelIgnoredBelowRawValue()) + " mois");
            }
        }
        return String.join(" ; ", rules);
    }

    private static String sourceOrder(AttributeConfig attribute) {
        List<String> excluded = attribute.getExcludedSources() == null ? List.of() : attribute.getExcludedSources();
        String order = attribute.getGovernance().sources().stream()
                .filter(source -> !attribute.isExcludedSource(SourceClassResolver.datasourceName(source)))
                .map(ImpactScoreTables::label).collect(Collectors.joining(", "));
        // A merchant is counted, never named
        SourceClassResolver resolver = new SourceClassResolver(List.of());
        List<SourceClass> classes = excluded.stream().map(resolver::resolve).toList();
        List<String> labels = classes.stream().filter(source -> source.kind() != SourceKind.MERCHANT)
                .map(ImpactScoreTables::label).sorted().collect(Collectors.toCollection(ArrayList::new));
        long merchants = classes.stream().filter(source -> source.kind() == SourceKind.MERCHANT).count();
        if (merchants > 0) {
            labels.add(merchants + (merchants == 1 ? " autre source" : " autres sources"));
        }
        return labels.isEmpty() ? order : order + " (non lues : " + String.join(", ", labels) + ")";
    }

    /** How the aggregation chooses between the sources: by rank, unless the attribute has a parser of its own. */
    private static String election(VerticalConfig vertical, AttributeConfig attribute) {
        return switch (parser(attribute)) {
        case "" -> "le premier rang l'emporte";
        case "UnitAwareNumericParser" -> "le rang décide, puis l'ordre alphabétique des sources";
        // The sources reach the parser by rank, and its sort by confidence is stable
        case "WeightParser" -> "la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du "
                + "fabricant donne une valeur, le rang passe en premier";
        case "WarrantyParser" -> warrantyElection(vertical.getParsers().getWarranty());
        default -> throw new IllegalStateException(
                "No description of the parser of " + attribute.getKey() + ": " + parser(attribute));
        };
    }

    private static String warrantyElection(WarrantyParserConfig warranty) {
        String rule = Boolean.TRUE.equals(warranty.getEprelOnlyWhenPresent())
                ? "EPREL seul s'il donne une durée, sinon la durée la plus longue"
                : "la durée la plus longue l'emporte, quel que soit le rang";
        if (warranty.getFallbackDatasources() == null || warranty.getFallbackDatasources().isEmpty()) {
            return rule;
        }
        SourceClassResolver resolver = new SourceClassResolver(List.of());
        return rule + " ; en dernier recours seulement : "
                + warranty.getFallbackDatasources().stream().map(resolver::resolve).map(ImpactScoreTables::label)
                        .collect(Collectors.joining(", "))
                + (warranty.getFallbackMaxYears() == null ? ""
                        : ", jusqu'à " + number(warranty.getFallbackMaxYears()) + " ans");
    }

    private static boolean isWarranty(AttributeConfig attribute) {
        return "WarrantyParser".equals(parser(attribute));
    }

    private static String parser(AttributeConfig attribute) {
        String clazz = attribute.getParser().getClazz();
        return clazz == null ? "" : clazz.substring(clazz.lastIndexOf('.') + 1);
    }

    // ---- Texts

    private static String label(SourceClass source) {
        return switch (source.kind()) {
        case REGISTRY -> "registre " + code(source.name());
        case EPREL -> "EPREL";
        case ICECAT -> "Icecat";
        case WIKIDATA -> "Wikidata";
        case MERCHANT -> "marchands";
        case MANUFACTURER -> "site du fabricant";
        case TITLE_RULES -> "titres des offres";
        case TITLE_AI -> "titres des offres lus par un modèle";
        case COMPUTED -> "valeur déduite";
        case ANY -> "toute autre source";
        };
    }

    /** Label of a criterion, as the site shows it. */
    private static String title(AttributeConfig criterion) {
        return criterion.getScoreTitle() == null ? name(criterion) : french(criterion.getScoreTitle());
    }

    private static String name(AttributeConfig attribute) {
        return french(attribute.getName());
    }

    private static String unit(AttributeConfig attribute) {
        Localisable<String, String> suffix = attribute.getSuffix() != null ? attribute.getSuffix() : attribute.getUnit();
        String unit = suffix == null ? null : french(suffix);
        if (unit == null) {
            return "";
        }
        return "\"".equals(unit) ? "pouces" : unit.startsWith("/") ? "sur " + unit.substring(1) : unit;
    }

    private static String french(Localisable<String, String> text) {
        return text.i18n("fr");
    }

    private static String direction(AttributeConfig criterion) {
        return criterion.getImpactBetterIs() == AttributeComparisonRule.LOWER ? "plus bas = mieux"
                : "plus haut = mieux";
    }

    /** A value table, best value first. */
    private static String values(Map<String, Double> values, AttributeConfig criterion) {
        Comparator<Map.Entry<String, Double>> ascending = Map.Entry.comparingByValue();
        return values.entrySet().stream()
                .sorted((criterion.getImpactBetterIs() == AttributeComparisonRule.LOWER ? ascending
                        : ascending.reversed()).thenComparing(Map.Entry.comparingByKey()))
                .map(entry -> entry.getKey() + " = " + number(entry.getValue())).collect(Collectors.joining(", "));
    }

    private static String list(List<String> values) {
        return values.isEmpty() ? NONE : String.join(", ", values);
    }

    /** A number with a decimal comma whatever the locale; 10 decimals drop the noise of the binary products. */
    private static String number(Double value) {
        return value == null ? "" : BigDecimal.valueOf(value).setScale(10, RoundingMode.HALF_UP).stripTrailingZeros()
                .toPlainString().replace('.', ',');
    }

    private static String code(String value) {
        return "`" + value + "`";
    }

    private static String markdown(List<String> header, List<List<String>> rows) {
        if (rows.isEmpty()) {
            return "Sans objet dans cette catégorie.\n";
        }
        StringBuilder table = new StringBuilder(row(header)).append("|").append(" --- |".repeat(header.size()))
                .append("\n");
        rows.forEach(cells -> table.append(row(cells)));
        return table.toString();
    }

    private static String row(List<String> cells) {
        return cells.stream().map(cell -> cell.replace("|", "\\|")).collect(Collectors.joining(" | ", "| ", " |\n"));
    }
}
