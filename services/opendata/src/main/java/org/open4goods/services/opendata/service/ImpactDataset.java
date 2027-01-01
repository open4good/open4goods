package org.open4goods.services.opendata.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreBreakdown;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreNotApplicableRule;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ImpactScoreV3Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.opendata.model.ColumnManifest;
import org.open4goods.services.opendata.model.ImpactScaleFile;
import org.open4goods.services.opendata.model.ImpactScoreManifest;

/**
 * Columns and rows of the impact dataset of one vertical (GOU-2250): the raw values of the criteria of the ImpactScore
 * (from {@code impactscores/{vertical}.yml}), not the vertical YAML. Before version 3 of the methodology, the file holds
 * no aggregated score, normalised sub-score, percentile or rank. The criteria come first: those listed by
 * {@code availableImpactScoreCriterias}, then, from V2, the criteria of {@code v2.criteriasPonderation} that list does
 * not cover (GOU-3109), a derived criterion being published through its sources. The {@link #INFORMATION_ATTRIBUTES}
 * follow: they do not enter the score, and their description says so (GOU-5583). A column once published is never
 * removed, renamed nor moved: the V1 columns stay first, the V2 ones are appended. A missing value stays empty: no
 * default, no imputation.
 *
 * <p>For a vertical in version 3 only (GOU-5828), three groups close the file, after every column above: the raw value
 * and the sources of the criteria the V3 matrix adds, the {@link #SCORE_HEADER} (score, rank, coverage, status and the
 * revisions of the computation), then one note from 0 to 5 per weighted criterion. They are filled from the assessment
 * the product stores, never computed here: a row whose stored score the published scale does not give keeps them empty
 * and is counted ({@link #scoreManifest()}).
 */
final class ImpactDataset {

    /** Criterion that measures the data, not the product: never published. */
    static final String EXCLUDED_CRITERION = "DATA_QUALITY";

    /**
     * Attributes published for information (GOU-5583): the consumption of the energy label, in the unit of the label,
     * never converted. Each vertical whose attributes declare the key and whose criteria do not hold it gets the columns,
     * last of the file, in this order. The order of the file follows the criteria: when one of these keys, or any other attribute, becomes a
     * criterion of such a vertical, the published order must first be frozen here for that vertical, otherwise these
     * columns move ({@code ImpactDictionaryRealVerticalsTest} then fails).
     */
    static final List<String> INFORMATION_ATTRIBUTES = List.of("ENERGY_CONSUMPTION_ANNUAL", "ENERGY_CONSUMPTION_100_CYCLES");

    /**
     * End of the description of the columns of the {@link #INFORMATION_ATTRIBUTES} in the manifest;
     * {@code scripts/opendata/mirrors.py} recognises these columns by it.
     */
    static final String INFORMATION_NOTE = " ; colonne d'information, n'entre pas dans l'ImpactScore";

    /**
     * Columns of the ImpactScore of the product, for a vertical in version 3 (GOU-5828), in file order. The notes of
     * the criteria ({@code <criterion>_score}) follow them.
     */
    static final String[] SCORE_HEADER = {"impact_score", "impact_score_position", "impact_score_rated_count",
            "impact_score_coverage", "impact_score_status", "impact_score_reason", "impact_score_not_applicable",
            "methodology_version", "methodology_revision", "scale_revision", "scored_at"};

    /** Suffix of the column of the note of a criterion, after its key in lower case. */
    static final String CRITERION_SCORE_SUFFIX = "_score";

    /** Origin of the columns of the ImpactScore in the manifest. */
    private static final String SCORE_SOURCE = "Calcul de l'ImpactScore par Nudger";

    /** Prefix of the brand scores of the V2 matrix, which rate the brand and are not product attributes. */
    private static final String BRAND_SCORE_PREFIX = "BRAND_";

    static final String[] COMMON_HEADER = {"gtin", "brand", "model", "name", "vertical", "nudger_url",
            "eprel_registration_number", "offers_count", "last_updated"};

    /**
     * {@code _source} fields of the {@link #COMMON_HEADER} columns (GOU-2556): {@code gtin}, brand and model from the id
     * and the referential attributes, the name from the offer names, the URL from {@code names.url}. The impact pass
     * reads them with the {@link #sourceFields()} of each impact vertical.
     */
    static final List<String> COMMON_SOURCE_FIELDS = List.of("id", "vertical", "externalIds.eprel", "names.url",
            "lastChange", "offersCount", "offerNames", "attributes.referentielAttributes");

    private static final String SOURCE_SEPARATOR = " | ";

    /** Description of {@code offers_count} in the manifest (GOU-3369). */
    static final String OFFERS_COUNT_DESCRIPTION = "Nombre d'offres marchandes à la génération (instantané du samedi) ;"
            + " 0 pour un produit connu sans offre en cours ; peut baisser avant la publication suivante";

    /** Description of {@code last_updated} in the manifest (GOU-3369). */
    static final String LAST_UPDATED_DESCRIPTION = "Date de dernière modification du produit, ISO 8601 UTC (égale au"
            + " lastChange de la fiche) ; pas de date par source";

    private final String vertical;
    private final VerticalConfig verticalConfig;
    private final String siteBaseUrl;
    /** Published attributes, in column order: the criteria, the information attributes, then the criteria V3 adds. */
    private final List<String> attributes;
    private final String[] header;
    private final List<ColumnManifest> columnDocs;
    /** Index in the header of the value column of each published attribute, the source column follows it. */
    private final int[] valueColumns;
    /** ImpactScore configuration of a vertical in version 3, {@code null} before: the file then holds no score. */
    private final ImpactScoreConfig scored;
    /** Criteria with a {@code <criterion>_score} column, in column order; empty before version 3. */
    private final List<String> scoredCriteria;
    /** Index in the header of the first column of {@link #SCORE_HEADER}. */
    private final int scoreColumn;
    /** Rows that hold a score, see {@link #scoreManifest()}. */
    private long publishedScores;
    /** Rated products the next batch scores again whose row holds no score. */
    private long unexplainedScores;
    /** Part of {@link #publishedScores} from products without offers, when the batch of the vertical scores them. */
    private long publishedWithoutOffers;
    /** Part of {@link #unexplainedScores} from products without offers, when the batch of the vertical scores them. */
    private long unexplainedWithoutOffers;

    ImpactDataset(VerticalConfig verticalConfig, String siteBaseUrl) {
        this.verticalConfig = verticalConfig;
        this.vertical = verticalConfig.getId();
        this.siteBaseUrl = StringUtils.removeEnd(StringUtils.defaultString(siteBaseUrl).trim(), "/");
        ImpactScoreConfig impactScore = verticalConfig.getImpactScoreConfig();
        this.scored = impactScore != null && impactScore.isV3Active() ? impactScore : null;
        this.scoredCriteria = scored == null ? List.of() : scoredCriteriaOf(scored);
        List<String> information = informationAttributesOf(verticalConfig);
        this.attributes = Stream.of(criteriaOf(verticalConfig), information, addedCriteriaOf(verticalConfig))
                .flatMap(List::stream).toList();

        List<String> columns = new ArrayList<>(Arrays.asList(COMMON_HEADER));
        List<ColumnManifest> docs = new ArrayList<>();
        for (String name : COMMON_HEADER) {
            docs.add(switch (name) {
                case "offers_count" -> new ColumnManifest(name, 0, null, OFFERS_COUNT_DESCRIPTION, null);
                case "last_updated" -> new ColumnManifest(name, 0, null, LAST_UPDATED_DESCRIPTION, null);
                default -> new ColumnManifest(name, 0);
            });
        }
        Set<String> used = new LinkedHashSet<>(columns);
        this.valueColumns = new int[attributes.size()];
        for (int i = 0; i < attributes.size(); i++) {
            String key = attributes.get(i);
            AttributeConfig config = attributeConfig(verticalConfig, key);
            String unit = unitOf(config);
            String label = labelOf(config, key);
            // An information attribute the V3 matrix rates keeps its columns in place, without the note
            String note = information.contains(key) && !scoredCriteria.contains(key) ? INFORMATION_NOTE : "";

            String unitSlug = slug(unit);
            String valueName = unique(used, key.toLowerCase(Locale.ROOT) + (unitSlug.isEmpty() ? "" : "_" + unitSlug));
            String sourceName = unique(used, key.toLowerCase(Locale.ROOT) + "_source");
            valueColumns[i] = columns.size();
            columns.add(valueName);
            columns.add(sourceName);
            docs.add(new ColumnManifest(valueName, 0, unit.isEmpty() ? null : unit, label + note, "Valeur brute de l'attribut "
                    + key + " (EPREL, Icecat, marchands : source la plus fiable)"));
            docs.add(new ColumnManifest(sourceName, 0, null, sourceDescription(label) + note, "Sources de l'attribut " + key));
        }
        this.scoreColumn = columns.size();
        if (scored != null) {
            for (String name : SCORE_HEADER) {
                String column = unique(used, name);
                columns.add(column);
                docs.add(new ColumnManifest(column, 0, null, scoreDescription(name), SCORE_SOURCE));
            }
            for (String key : scoredCriteria) {
                String name = unique(used, key.toLowerCase(Locale.ROOT) + CRITERION_SCORE_SUFFIX);
                columns.add(name);
                docs.add(new ColumnManifest(name, 0, null, "Note de 0 à 5 du critère "
                        + labelOf(attributeConfig(verticalConfig, key), key) + " dans l'ImpactScore, 5 pour le meilleur ;"
                        + " vide si la valeur est inconnue ou si le critère ne s'applique pas au produit", SCORE_SOURCE));
            }
        }
        this.header = columns.toArray(new String[0]);
        this.columnDocs = List.copyOf(docs);
    }

    /**
     * @param config vertical configuration
     * @return criteria of the vertical without duplicates and without {@value #EXCLUDED_CRITERION}: the
     *         {@code availableImpactScoreCriterias} in YAML order, then, from V2, the criteria of the V2 matrix they
     *         miss, in alphabetical order. A derived V2 criterion is replaced by its sources (its value is computed at
     *         scoring time, never indexed); {@code BRAND_*} and composite scores are not product attributes. The same
     *         list in version 3: {@link #addedCriteriaOf(VerticalConfig)} gives what its matrix adds.
     */
    static List<String> criteriaOf(VerticalConfig config) {
        Set<String> criteria = new LinkedHashSet<>();
        if (config.getAvailableImpactScoreCriterias() != null) {
            config.getAvailableImpactScoreCriterias().forEach(key -> addCriterion(criteria, key));
        }
        ImpactScoreConfig impactScore = config.getImpactScoreConfig();
        if (impactScore != null && impactScore.isAtLeastV2()) {
            Map<String, Double> matrix = impactScore.activeCriteriasPonderation();
            if (impactScore.isV3Active()) {
                // The V2 block is read here for the order of the published columns only, never for a weight: the
                // V3 matrix would remove the columns of a criterion it leaves and sort a new one among those of V2.
                matrix = impactScore.getV2() == null ? null : impactScore.getV2().getCriteriasPonderation();
            }
            addMatrixCriteria(criteria, config, matrix);
        }
        return List.copyOf(criteria);
    }

    /**
     * @param config vertical configuration
     * @return in version 3, the criteria of its matrix that {@link #criteriaOf(VerticalConfig)} and the information
     *         attributes do not publish yet, in alphabetical order; empty before
     */
    static List<String> addedCriteriaOf(VerticalConfig config) {
        ImpactScoreConfig impactScore = config.getImpactScoreConfig();
        if (impactScore == null || !impactScore.isV3Active()) {
            return List.of();
        }
        Set<String> criteria = new LinkedHashSet<>();
        addMatrixCriteria(criteria, config, impactScore.activeCriteriasPonderation());
        criteria.removeAll(criteriaOf(config));
        criteria.removeAll(informationAttributesOf(config));
        return List.copyOf(criteria);
    }

    private static void addMatrixCriteria(Set<String> criteria, VerticalConfig config, Map<String, Double> matrix) {
        if (matrix == null) {
            return;
        }
        // Sorted: the matrix is a map, the column order must not depend on its implementation
        for (String key : new TreeSet<>(matrix.keySet())) {
            if (key.startsWith(BRAND_SCORE_PREFIX)
                    || (config.getCompositeScores() != null && config.getCompositeScores().contains(key))) {
                continue;
            }
            AttributeConfig attribute = attributeConfig(config, key);
            if (attribute != null && attribute.isDerivedScore()) {
                attribute.getScoreSources().forEach(source -> addCriterion(criteria, source));
            } else {
                addCriterion(criteria, key);
            }
        }
    }

    /**
     * @param impactScore configuration of a vertical in version 3
     * @return the criteria weighted above 0 in its {@code v3} block, brand criteria included, in alphabetical order. The
     *         block is read, not the active matrix: the brand criteria enter that one by a property of the
     *         environment, and a column must not come and go with it.
     */
    private static List<String> scoredCriteriaOf(ImpactScoreConfig impactScore) {
        Set<String> keys = new TreeSet<>();
        ImpactScoreV3Config v3 = impactScore.getV3();
        if (v3 != null) {
            Stream.of(v3.getCriteriasPonderation(), v3.getBrandCriteriasPonderation()).filter(Objects::nonNull)
                    .forEach(weights -> weights.forEach((key, weight) -> {
                        if (weight != null && weight > 0.0) {
                            keys.add(key);
                        }
                    }));
        }
        return List.copyOf(keys);
    }

    /**
     * @param config vertical configuration
     * @return the {@link #INFORMATION_ATTRIBUTES} its attributes declare and its criteria do not hold. They never make a
     *         dataset on their own: a vertical without criterion has none.
     */
    static List<String> informationAttributesOf(VerticalConfig config) {
        List<String> criteria = criteriaOf(config);
        return INFORMATION_ATTRIBUTES.stream()
                .filter(key -> attributeConfig(config, key) != null && !criteria.contains(key)).toList();
    }

    private static AttributeConfig attributeConfig(VerticalConfig config, String key) {
        return config.getAttributesConfig() == null ? null : config.getAttributesConfig().getAttributeConfigByKey(key);
    }

    private static void addCriterion(Set<String> criteria, String key) {
        if (StringUtils.isNotBlank(key) && !EXCLUDED_CRITERION.equals(key.trim())) {
            criteria.add(key.trim());
        }
    }

    String vertical() {
        return vertical;
    }

    String[] header() {
        return header;
    }

    List<ColumnManifest> columnDocs() {
        return columnDocs;
    }

    /**
     * @return the {@code _source} fields the rows read, on top of {@link #COMMON_SOURCE_FIELDS}: the value of
     *         each published attribute and, per source, the datasource name, raw and cleaned values (GOU-2327). Never the
     *         whole {@code attributes.indexed.<key>}, whose sources weigh tens of KB per product. In version 3, also
     *         whether the product is excluded, and what {@link #storedBreakdown} reads: the assessment, the rank,
     *         the score, the score of every criterion
     *         of the {@code v3} block, never a part of them, and the raw attributes of the "not applicable" rules.
     *         Without one of these, the stored score is not found again and the row holds no score. The offers count
     *         of the other markets of the cohort tells whether the next batch scores the product again.
     */
    List<String> sourceFields() {
        List<String> fields = new ArrayList<>(attributes.stream().flatMap(key -> Stream.of(
                "attributes.indexed." + key + ".value",
                "attributes.indexed." + key + ".source.dataSourcename",
                "attributes.indexed." + key + ".source.value",
                "attributes.indexed." + key + ".source.cleanedValue")).toList());
        if (scored != null) {
            fields.addAll(List.of("impactScoreMeta", "excluded", "ranking.globalPosition", "ranking.globalCount",
                    "scores." + Product.ECOSCORE_NAME));
            scored.getCohortMarkets().stream().filter(market -> market != Market.FR).sorted()
                    .forEach(market -> fields.add(MarketPriceFields.path(market, MarketPriceFields.OFFERS_COUNT)));
            ImpactScoreV3Config v3 = scored.getV3();
            if (v3 != null) {
                Stream.of(v3.getCriteriasPonderation(), v3.getBrandCriteriasPonderation()).filter(Objects::nonNull)
                        .flatMap(weights -> weights.keySet().stream()).sorted().distinct()
                        .forEach(key -> fields.add("scores." + key));
                Stream.ofNullable(v3.getNotApplicable()).flatMap(List::stream)
                        .map(ImpactScoreNotApplicableRule::getAttribute).sorted().distinct()
                        .forEach(attribute -> fields.add("attributes.all." + attribute + ".value"));
            }
        }
        return List.copyOf(fields);
    }

    boolean accepts(Product product) {
        return vertical.equals(product.getVertical());
    }

    String[] toRow(Product product) {
        String[] row = new String[header.length];
        Arrays.fill(row, "");
        row[0] = StringUtils.defaultString(product.gtin());
        row[1] = StringUtils.defaultString(product.brand());
        row[2] = StringUtils.defaultString(product.model());
        row[3] = StringUtils.defaultString(OpenDataService.exportName(product));
        row[4] = vertical;
        String slug = ProductCanonicalUrl.fullSlug(product, verticalConfig, Edition.FR_FR);
        row[5] = StringUtils.isBlank(slug) || siteBaseUrl.isEmpty() ? "" : siteBaseUrl + slug;
        if (product.getExternalIds() != null) {
            row[6] = StringUtils.defaultString(product.getExternalIds().getEprel());
        }
        if (product.getOffersCount() != null) {
            row[7] = String.valueOf(product.getOffersCount());
        }
        if (product.getLastChange() > 0) {
            row[8] = isoDate(product.getLastChange());
        }

        if (scored != null) {
            fillScore(row, product);
        }
        if (product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
            return row;
        }
        for (int i = 0; i < attributes.size(); i++) {
            IndexedAttribute attribute = product.getAttributes().getIndexed().get(attributes.get(i));
            if (attribute == null || StringUtils.isBlank(attribute.getValue())) {
                continue;
            }
            int column = valueColumns[i];
            row[column] = attribute.getValue().trim();
            row[column + 1] = sourcesOf(attributes.get(i), attribute);
        }
        return row;
    }

    /**
     * Fills the columns of the ImpactScore from the assessment the product stores. They stay empty for a product
     * without assessment (never scored, or excluded at its last batch) and for one excluded since, whose score the next
     * batch clears. A product that is not rated gets its status, its reason and its coverage when its assessment is of
     * the methodology revision of the vertical: a product the batch does not score again keeps the assessment of its
     * last batch, whatever its version, and a product moved from another vertical keeps the one of that vertical, both
     * computed on another matrix. A rated product gets every column when its stored score is the one the published
     * scale gives, without rank nor number of ranked products when the batch did not rank it; otherwise none: a score
     * the file cannot explain is not published. Such a product is counted when the next batch scores it again: a
     * product with offers, and one without offers when the batch of the vertical scores them too
     * ({@link ImpactScoreConfig#isScoredWithoutOffers()}), counted apart. Otherwise a product without offers keeps its
     * score for good, and would be counted for ever.
     */
    private void fillScore(String[] row, Product product) {
        ImpactScoreMeta meta = product.getImpactScoreMeta();
        if (meta == null || product.isExcluded()) {
            return;
        }
        ImpactScoreBreakdown breakdown = null;
        if (ImpactScoreMeta.Status.RATED.name().equals(meta.getStatus())) {
            boolean withOffers = scored.isInCohort(product);
            boolean scoredWithoutOffers = !withOffers && scored.isScoredWithoutOffers();
            breakdown = storedBreakdown(product).orElse(null);
            if (breakdown == null) {
                unexplainedScores += withOffers || scoredWithoutOffers ? 1 : 0;
                unexplainedWithoutOffers += scoredWithoutOffers ? 1 : 0;
                return;
            }
            publishedScores++;
            publishedWithoutOffers += scoredWithoutOffers ? 1 : 0;
        } else if (!scored.getMethodologyRevision().equals(meta.getMethodologyRevision())) {
            return;
        }
        if (breakdown != null) {
            score(row, "impact_score", decimal(breakdown.score(), 4));
            EcoScoreRanking ranking = product.getRanking();
            if (ranking != null && ranking.getGlobalCount() > 0) {
                score(row, "impact_score_position", String.valueOf(ranking.getGlobalPosition()));
                score(row, "impact_score_rated_count", String.valueOf(ranking.getGlobalCount()));
            }
            score(row, "impact_score_not_applicable", breakdown.criteria().stream()
                    .filter(criterion -> criterion.status() == ImpactScoreBreakdown.Status.NOT_APPLICABLE)
                    .map(ImpactScoreBreakdown.Criterion::key).sorted().collect(Collectors.joining(SOURCE_SEPARATOR)));
            score(row, "scale_revision", scored.getScaleRevision());
            for (ImpactScoreBreakdown.Criterion criterion : breakdown.criteria()) {
                int index = scoredCriteria.indexOf(criterion.key());
                boolean known = criterion.status() == ImpactScoreBreakdown.Status.KNOWN
                        || criterion.status() == ImpactScoreBreakdown.Status.BRAND_KNOWN;
                if (known && index >= 0) {
                    row[scoreColumn + SCORE_HEADER.length + index] = decimal(criterion.value(), 6);
                }
            }
        }
        score(row, "impact_score_coverage", decimal(meta.getRealWeightCoverage(), 4));
        score(row, "impact_score_status", meta.getStatus());
        score(row, "impact_score_reason", meta.getNotRatedReason());
        score(row, "methodology_version", meta.getMethodologyVersion() == null ? null
                : String.valueOf(meta.getMethodologyVersion()));
        score(row, "methodology_revision", meta.getMethodologyRevision());
        score(row, "scored_at", meta.getScoredAt() > 0 ? isoDate(meta.getScoredAt()) : null);
    }

    private void score(String[] row, String column, String value) {
        row[scoreColumn + Arrays.asList(SCORE_HEADER).indexOf(column)] = StringUtils.defaultString(value);
    }

    /**
     * The only reading of a stored ImpactScore: the engine holds every condition (version 3, rated product, both
     * revisions, stored score and known criteria equal to the computed ones).
     *
     * @return how the stored score adds up; empty for a score the published scale does not give, never a sign that the
     *         product is not rated
     */
    private Optional<ImpactScoreBreakdown> storedBreakdown(Product product) {
        return ImpactScoreBreakdown.ofStored(product, scored);
    }

    /**
     * @return what the manifest says of the ImpactScore of this dataset, {@code null} before version 3: the version and
     *         the revisions of the configuration, which every row with a score carries; the rows with a score so far,
     *         and the rated products the next batch scores again whose row holds none because the published scale
     *         does not give the stored one. None of these right after a batch; all of them between the start of
     *         version 3, or a change of weights or of scale, and the batch that follows. When the batch of the vertical
     *         scores the products without offers too, their part of the two counts.
     */
    ImpactScoreManifest scoreManifest() {
        return scored == null ? null : new ImpactScoreManifest(scored.effectiveMethodologyVersion(),
                scored.getMethodologyRevision(), scored.getScaleRevision(), publishedScores, unexplainedScores, null,
                scored.isScoredWithoutOffers()
                        ? new ImpactScoreManifest.WithoutOffers(publishedWithoutOffers, unexplainedWithoutOffers) : null);
    }

    /**
     * @return the scale file of the dataset, {@code null} before version 3: the weights of the active matrix, the low
     *         values, the bounds, the thresholds and the "not applicable" rules, read where
     *         {@link ImpactScoreBreakdown} reads them. With the rows, it gives each score again.
     */
    ImpactScaleFile scale() {
        if (scored == null) {
            return null;
        }
        Map<String, ImpactScaleFile.Criterion> criteria = new TreeMap<>();
        scored.activeCriteriasPonderation().forEach((key, weight) -> {
            if (weight == null || weight <= 0.0) {
                return;
            }
            String column = header[scoreColumn + SCORE_HEADER.length + scoredCriteria.indexOf(key)];
            if (scored.isOutOfCoverage(key)) {
                criteria.put(key, new ImpactScaleFile.Criterion(weight, column, ImpactScaleFile.Criterion.OUT_OF_TOTAL,
                        null, null, null, null, null));
                return;
            }
            ImpactScoreScale.Criterion frozen = scored.frozenCriterion(key);
            AttributeConfig attribute = attributeConfig(verticalConfig, key);
            criteria.put(key, new ImpactScaleFile.Criterion(weight, column, ImpactScaleFile.Criterion.LOW_VALUE,
                    frozen.getLowValue(), attribute == null ? null : attribute.getImpactBetterIs().name(),
                    frozen.getMin(), frozen.getMax(), frozen.getKnownCount()));
        });
        ImpactScoreScale scale = scored.getScale();
        List<ImpactScaleFile.NotApplicable> rules = Stream
                .ofNullable(scored.getV3() == null ? null : scored.getV3().getNotApplicable()).flatMap(List::stream)
                .map(rule -> new ImpactScaleFile.NotApplicable(rule.getCriterion(), rule.getAttribute(),
                        rule.getValues().stream().sorted().toList()))
                .sorted(Comparator.comparing(ImpactScaleFile.NotApplicable::criterion)
                        .thenComparing(ImpactScaleFile.NotApplicable::attribute))
                .toList();
        return new ImpactScaleFile(vertical, scored.effectiveMethodologyVersion(), scored.getMethodologyRevision(),
                scored.getScaleRevision(), scale.getSource(), scale.getExportDate(),
                scale.getLowValueRule() == null ? null : scale.getLowValueRule().name(), scale.getRatedCount(),
                new ImpactScaleFile.Thresholds(scored.minRealWeightCoverage(), scored.minRealCriteriaCount()), criteria,
                rules);
    }

    /**
     * @param value  a number, {@code null} for none
     * @param places decimal places kept
     * @return the number rounded half up, without trailing zeros; empty for none
     */
    static String decimal(Double value, int places) {
        return value == null ? "" : BigDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP).stripTrailingZeros()
                .toPlainString();
    }

    private static String scoreDescription(String column) {
        return switch (column) {
            case "impact_score" -> "ImpactScore du produit, de 0 à 20 ; vide pour un produit non noté, ou quand la note"
                    + " enregistrée n'est pas celle que donne l'échelle publiée";
            case "impact_score_position" -> "Rang parmi les produits classés de la catégorie, 1 pour le meilleur, les ex"
                    + " aequo au même rang ; vide pour un produit non classé, comme un produit noté sans offre au dernier"
                    + " calcul";
            case "impact_score_rated_count" -> "Nombre de produits classés de la catégorie, au moment du calcul ; vide"
                    + " pour un produit non classé";
            case "impact_score_coverage" -> "Part connue, de 0 à 1 : poids des critères connus sur poids des critères qui"
                    + " s'appliquent au produit, hors critères de marque";
            case "impact_score_status" -> "RATED (noté) ou NOT_RATED (non noté) ; vide pour un produit exclu de la"
                    + " notation, jamais évalué, évalué avec une autre révision de la méthode, ou noté sans que l'échelle"
                    + " publiée redonne sa note";
            case "impact_score_reason" -> "Raison d'un NOT_RATED : LOW_COVERAGE, FEW_CRITERIA ou NO_REAL_CRITERIA";
            case "impact_score_not_applicable" -> "Critères qui ne s'appliquent pas au produit et sortent du total des"
                    + " poids, par ordre alphabétique, séparés par une barre verticale ; produits notés seulement";
            case "methodology_version" -> "Version de la méthode du calcul";
            case "methodology_revision" -> "Empreinte de la méthode du calcul : version, poids, tables de valeurs";
            case "scale_revision" -> "Empreinte de l'échelle figée du calcul : bornes, valeurs basses, règles des critères"
                    + " sans objet, seuils ; produits notés seulement";
            case "scored_at" -> "Date du calcul, ISO 8601 UTC";
            default -> throw new IllegalArgumentException(column);
        };
    }

    /**
     * @return the datasources whose value is the published one; empty when none matches it (never all contributors)
     */
    private static String sourcesOf(String criterion, IndexedAttribute attribute) {
        String published = attribute.getValue().trim();
        Set<String> matching = new TreeSet<>();
        if (attribute.getSource() != null) {
            for (SourcedAttribute source : attribute.getSource()) {
                if (StringUtils.isBlank(source.getDataSourcename())) {
                    continue;
                }
                // The raw value is the one the aggregation parsers read; the generic cleaned one may differ (GOU-2313).
                String value = source.getValue() != null ? source.getValue() : source.getCleanedValue();
                if (SourceValueComparator.matches(criterion, value, published)
                        || SourceValueComparator.matches(criterion, source.getCleanedValue(), published)) {
                    matching.add(source.getDataSourcename());
                }
            }
        }
        return String.join(SOURCE_SEPARATOR, matching);
    }

    /**
     * @param label label of the criterion
     * @return description of its {@code _source} column (GOU-3369): what {@link #sourcesOf} writes
     */
    static String sourceDescription(String label) {
        return "Sources qui confirment la valeur publiée de " + label + ", par ordre alphabétique, séparées par une barre verticale ;"
                + " la fiche produit liste aussi les sources contraires";
    }

    /**
     * @param lastChange epoch milliseconds
     * @return ISO 8601 UTC, to the second
     */
    static String isoDate(long lastChange) {
        return Instant.ofEpochMilli(lastChange).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static String unitOf(AttributeConfig config) {
        if (config == null) {
            return "";
        }
        String unit = firstOf(config.getSuffix());
        return unit.isEmpty() ? firstOf(config.getUnit()) : unit;
    }

    private static String firstOf(Localisable<String, String> values) {
        if (values == null) {
            return "";
        }
        String value = values.get("default");
        if (value == null) {
            value = values.get("fr");
        }
        return StringUtils.defaultString(value).trim();
    }

    private static String labelOf(AttributeConfig config, String criterion) {
        if (config == null || config.getName() == null) {
            return criterion;
        }
        String name = config.getName().get("fr");
        if (StringUtils.isBlank(name)) {
            name = config.getName().get("default");
        }
        return StringUtils.defaultIfBlank(name, criterion);
    }

    /**
     * @param unit unit as written in the attribute YAML, for instance {@code Year(s)} or {@code kWh/cycle}
     * @return lowercase ASCII fragment for a column name ({@code year}, {@code kwh_cycle})
     */
    static String slug(String unit) {
        String slug = unit.toLowerCase(Locale.ROOT).replace("(s)", "").replace("%", "percent");
        slug = java.text.Normalizer.normalize(slug, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        slug = slug.replaceAll("[^a-z0-9]+", "_");
        return StringUtils.strip(slug, "_");
    }

    private static String unique(Set<String> used, String wanted) {
        String name = wanted;
        for (int i = 2; !used.add(name); i++) {
            name = wanted + "_" + i;
        }
        return name;
    }
}
