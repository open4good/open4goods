package org.open4goods.services.opendata.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.opendata.model.ColumnManifest;

/**
 * Columns and rows of the impact dataset of one vertical (GOU-2250): the raw values of the criteria of the ImpactScore
 * (from {@code impactscores/{vertical}.yml}), not the vertical YAML, without any aggregated score, normalised
 * sub-score, percentile or rank. The criteria come first: those listed by {@code availableImpactScoreCriterias}, then,
 * when the V2 methodology is active, the criteria of {@code v2.criteriasPonderation} that list does not cover
 * (GOU-3109), a derived criterion being published through its sources. The {@link #INFORMATION_ATTRIBUTES} follow at the
 * end of the file: they do not enter the score, and their description says so (GOU-5583). A column once published is
 * never removed nor renamed: the V1 columns stay first, the V2 ones are appended. A missing value stays empty: no
 * default, no imputation and no computed value.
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
    /** Published attributes, in column order: the criteria, then the information attributes. */
    private final List<String> attributes;
    private final String[] header;
    private final List<ColumnManifest> columnDocs;
    /** Index in the header of the value column of each published attribute, the source column follows it. */
    private final int[] valueColumns;

    ImpactDataset(VerticalConfig verticalConfig, String siteBaseUrl) {
        this.verticalConfig = verticalConfig;
        this.vertical = verticalConfig.getId();
        this.siteBaseUrl = StringUtils.removeEnd(StringUtils.defaultString(siteBaseUrl).trim(), "/");
        List<String> information = informationAttributesOf(verticalConfig);
        this.attributes = Stream.concat(criteriaOf(verticalConfig).stream(), information.stream()).toList();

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
            String note = information.contains(key) ? INFORMATION_NOTE : "";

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
        this.header = columns.toArray(new String[0]);
        this.columnDocs = List.copyOf(docs);
    }

    /**
     * @param config vertical configuration
     * @return criteria of the vertical without duplicates and without {@value #EXCLUDED_CRITERION}: the
     *         {@code availableImpactScoreCriterias} in YAML order, then, in V2, the criteria of the active matrix they
     *         miss, in alphabetical order. A derived V2 criterion is replaced by its sources (its value is computed at
     *         scoring time, never indexed); {@code BRAND_*} and composite scores are not product attributes.
     */
    static List<String> criteriaOf(VerticalConfig config) {
        Set<String> criteria = new LinkedHashSet<>();
        if (config.getAvailableImpactScoreCriterias() != null) {
            config.getAvailableImpactScoreCriterias().forEach(key -> addCriterion(criteria, key));
        }
        ImpactScoreConfig impactScore = config.getImpactScoreConfig();
        if (impactScore != null && impactScore.isAtLeastV2()) {
            // Sorted: the matrix is a map, the column order must not depend on its implementation
            for (String key : new TreeSet<>(impactScore.activeCriteriasPonderation().keySet())) {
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
        return List.copyOf(criteria);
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
     *         whole {@code attributes.indexed.<key>}, whose sources weigh tens of KB per product.
     */
    List<String> sourceFields() {
        return attributes.stream().flatMap(key -> Stream.of(
                "attributes.indexed." + key + ".value",
                "attributes.indexed." + key + ".source.dataSourcename",
                "attributes.indexed." + key + ".source.value",
                "attributes.indexed." + key + ".source.cleanedValue")).toList();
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
