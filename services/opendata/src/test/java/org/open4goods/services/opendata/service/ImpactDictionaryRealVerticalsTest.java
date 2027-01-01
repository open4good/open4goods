package org.open4goods.services.opendata.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.opendata.config.OpenDataConfig;
import org.open4goods.services.opendata.model.ColumnManifest;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The impact CSV headers built from the real vertical YAML must match the published dictionary
 * ({@code docs/architecture/opendata-impact-dictionary.md}), and no criterion may lose its unit (GOU-2308).
 */
class ImpactDictionaryRealVerticalsTest {

    private static final Path DICTIONARY = findDictionary();

    /** Walks up from the working directory to the repository root, so the test does not depend on where it runs. */
    private static Path findDictionary() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve("docs/architecture/opendata-impact-dictionary.md");
            if (Files.exists(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("opendata-impact-dictionary.md introuvable depuis " + Path.of("").toAbsolutePath());
    }

    /** Tokens that a parser strips because they are the unit of the value. */
    private static final Set<String> UNIT_TOKENS = Set.of("W", "KW", "KWH", "KWH/H", "KG", "G", "DB", "L", "CM", "MM", "KM",
            "A", "V", "HZ", "WH", "MAH", "GB", "TB", "MB", "ANS", "AN", "YEARS", "YEAR");

    private static List<VerticalConfig> realVerticals() {
        VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        return service.getConfigsWithoutDefault().stream()
                .filter(config -> !ImpactDataset.criteriaOf(config).isEmpty()).toList();
    }

    /** @return per vertical, the dictionary rows (column to unit) in file order */
    private static Map<String, Map<String, String>> dictionary() throws IOException {
        Map<String, Map<String, String>> sections = new LinkedHashMap<>();
        Map<String, String> current = null;
        for (String line : Files.readAllLines(DICTIONARY, StandardCharsets.UTF_8)) {
            if (line.startsWith("## ")) {
                String title = line.substring(3).trim();
                int paren = title.indexOf(" (`impact-");
                current = paren > 0 ? sections.computeIfAbsent(title.substring(0, paren), k -> new LinkedHashMap<>()) : null;
            } else if (current != null && line.startsWith("| `")) {
                String[] cells = line.split("\\|");
                String unit = cells[2].trim();
                current.put(cells[1].trim().replace("`", ""), "-".equals(unit) ? "" : unit);
            }
        }
        return sections;
    }

    @Test
    void impactHeadersShouldMatchTheDictionaryForEveryRealVertical() throws IOException {
        List<VerticalConfig> verticals = realVerticals();
        Map<String, Map<String, String>> dictionary = dictionary();
        assertThat(verticals).hasSize(12);
        for (VerticalConfig config : verticals) {
            ImpactDataset impact = new ImpactDataset(config, "https://nudger.fr");
            Map<String, String> actual = new LinkedHashMap<>();
            List<ColumnManifest> docs = impact.columnDocs();
            for (ColumnManifest column : docs.subList(ImpactDataset.COMMON_HEADER.length, docs.size())) {
                actual.put(column.name(), column.unit() == null ? "" : column.unit());
            }
            assertThat(dictionary).as("dictionary section of %s", config.getId()).containsKey(config.getId());
            assertThat(new ArrayList<>(dictionary.get(config.getId()).entrySet()))
                    .as("columns and units of %s", config.getId())
                    .isEqualTo(new ArrayList<>(actual.entrySet()));
        }
        assertThat(dictionary.keySet()).containsExactlyInAnyOrderElementsOf(
                verticals.stream().map(VerticalConfig::getId).toList());
    }

    /** GOU-5928: with every real vertical open, laptop included, laptop is the only one without an impact dataset. */
    @Test
    void openLaptopShouldHaveNoImpactDataset() {
        List<VerticalConfig> verticals = realVerticals();
        verticals.forEach(config -> config.setEnabled(true));
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(verticals);
        OpenDataService service = new OpenDataService(mock(ProductRepository.class), new OpenDataConfig(),
                new SimpleMeterRegistry(), verticalsConfigService);

        assertThat(verticals).extracting(VerticalConfig::getId).contains("laptop");
        assertThat(service.impactDatasets()).extracting(ImpactDataset::vertical).containsExactlyInAnyOrder(
                "air-conditioner", "dishwasher", "freezer", "monitor", "oven", "refrigerator", "smartphones", "tablet",
                "tv", "washing-machine", "wine-cooler");
    }

    /** ADR 0028, section 9: no image, of a brand or of a merchant, is read by a dataset nor published by a column. */
    @Test
    void noDatasetReadsAnImage() {
        String image = "(?i).*(image|resource|cover|picture|photo|media).*";
        assertThat(OpenDataService.EXPORT_SOURCE_FIELDS).isNotEmpty().noneMatch(field -> field.matches(image));
        assertThat(OpenDataService.GTIN_HEADER).noneMatch(column -> column.matches(image));
        assertThat(OpenDataService.ISBN_HEADER).noneMatch(column -> column.matches(image));
        assertThat(ImpactDataset.COMMON_SOURCE_FIELDS).isNotEmpty().noneMatch(field -> field.matches(image));
        for (VerticalConfig config : realVerticals()) {
            ImpactDataset impact = new ImpactDataset(config, "https://nudger.fr");
            assertThat(impact.sourceFields()).as(config.getId()).noneMatch(field -> field.matches(image));
            assertThat(impact.columnDocs()).as(config.getId()).extracting(ColumnManifest::name)
                    .noneMatch(column -> column.matches(image));
        }
    }

    /**
     * The V2 energy criterion of dishwashers and washing machines (GOU-3095) enters the score, so it is published
     * (GOU-3109); the V1 columns stay first and unchanged, the kWh for 100 cycles of dishwashers included.
     */
    @Test
    void v2CriteriaShouldBeAppendedAfterTheV1Columns() {
        Map<String, VerticalConfig> verticals = new LinkedHashMap<>();
        realVerticals().forEach(config -> verticals.put(config.getId(), config));

        for (String id : List.of("dishwasher", "washing-machine")) {
            VerticalConfig config = verticals.get(id);
            assertThat(config.getImpactScoreConfig().isAtLeastV2()).as("%s in V2", id).isTrue();
            ImpactDataset impact = new ImpactDataset(config, "https://nudger.fr");
            List<String> header = List.of(impact.header());
            List<String> v1 = config.getAvailableImpactScoreCriterias().stream()
                    .filter(key -> !ImpactDataset.EXCLUDED_CRITERION.equals(key)).toList();
            assertThat(ImpactDataset.criteriaOf(config)).as("criteria of %s", id)
                    .startsWith(v1.toArray(String[]::new)).contains("ENERGY_EFFICIENCY_INDEX");
            assertThat(header).as("header of %s", id).contains("energy_efficiency_index", "energy_efficiency_index_source");

            Product product = new Product(3_000_000_000_017L);
            product.setVertical(id);
            IndexedAttribute eei = new IndexedAttribute("ENERGY_EFFICIENCY_INDEX", "52.3");
            SourcedAttribute source = new SourcedAttribute();
            source.setDataSourcename("eprel");
            source.setValue("52.3");
            eei.getSource().add(source);
            product.getAttributes().getIndexed().put("ENERGY_EFFICIENCY_INDEX", eei);

            String[] row = impact.toRow(product);
            int column = header.indexOf("energy_efficiency_index");
            assertThat(row[column]).isEqualTo("52.3");
            assertThat(row[column + 1]).isEqualTo("eprel");
            // Absence is not zero: the other criteria stay empty
            assertThat(row[header.indexOf("water_consumption_l_cycle")]).isEmpty();
        }
        assertThat(ImpactDataset.criteriaOf(verticals.get("dishwasher"))).as("V1 energy column kept")
                .contains("ENERGY_CONSUMPTION_100_CYCLES");
        // A derived V2 criterion is published through its sources, never as a column that no product fills
        assertThat(ImpactDataset.criteriaOf(verticals.get("washing-machine")))
                .contains("DURABILITY_INDEX", "REPAIRABILITY_INDEX").doesNotContain("REPAIRABILITY_OR_DURABILITY_INDEX");
        assertThat(ImpactDataset.criteriaOf(verticals.get("air-conditioner"))).contains("REFRIGERANT_GWP")
                .doesNotContain(ImpactDataset.EXCLUDED_CRITERION);
    }

    /**
     * The consumption of the energy label (GOU-5583) closes the files of the two verticals that declare it without scoring
     * it, and its description says that it does not enter the score. No other vertical gets an information column.
     */
    @Test
    void labelConsumptionOutOfTheScoreShouldCloseTheFile() {
        Map<String, String> expected = Map.of(
                "refrigerator", "energy_consumption_annual_kwh_year",
                "washing-machine", "energy_consumption_100_cycles_kwh_100_cycles");
        Map<String, String> keys = Map.of(
                "refrigerator", "ENERGY_CONSUMPTION_ANNUAL",
                "washing-machine", "ENERGY_CONSUMPTION_100_CYCLES");
        for (VerticalConfig config : realVerticals()) {
            String id = config.getId();
            ImpactDataset impact = new ImpactDataset(config, "https://nudger.fr");
            List<ColumnManifest> docs = impact.columnDocs();
            List<ColumnManifest> information = docs.stream()
                    .filter(column -> column.description() != null
                            && column.description().endsWith("n'entre pas dans l'ImpactScore")).toList();
            if (!expected.containsKey(id)) {
                assertThat(ImpactDataset.informationAttributesOf(config)).as("information attributes of %s", id).isEmpty();
                assertThat(information).as("information columns of %s", id).isEmpty();
                continue;
            }
            String key = keys.get(id);
            assertThat(ImpactDataset.criteriaOf(config)).as("criteria of %s", id).doesNotContain(key);
            assertThat(impact.header()).as("header of %s", id)
                    .endsWith(expected.get(id), key.toLowerCase(Locale.ROOT) + "_source")
                    .hasSize(ImpactDataset.COMMON_HEADER.length + 2 * ImpactDataset.criteriaOf(config).size() + 2);
            assertThat(information).as("information columns of %s", id).isEqualTo(docs.subList(docs.size() - 2, docs.size()));
            // Projected by the vertical itself: the union of the impact pass also holds the fields of the other verticals
            assertThat(impact.sourceFields()).as("projection of %s", id).contains(
                    "attributes.indexed." + key + ".value",
                    "attributes.indexed." + key + ".source.dataSourcename",
                    "attributes.indexed." + key + ".source.value",
                    "attributes.indexed." + key + ".source.cleanedValue");
        }
    }

    /**
     * The columns of every published dataset, by {@code datasetVersion} ({@code published-dataset-columns.json}). A
     * column added by a vertical YAML, a matrix or the code without a new version fails here (GOU-5611). A vertical that
     * opens needs its entry, version 1, unless it is unpublished (GOU-5928). {@code impact-all} has no columns of its own.
     */
    @Test
    void publishedColumnsShouldNotChangeWithoutANewDatasetVersion() throws IOException {
        Map<String, List<String>> current = new LinkedHashMap<>();
        current.put("gtin", List.of(OpenDataService.GTIN_HEADER));
        current.put("isbn", List.of(OpenDataService.ISBN_HEADER));
        List<String> unpublished = new OpenDataConfig().getUnpublishedVerticals();
        realVerticals().stream().filter(VerticalConfig::isEnabled)
                .filter(config -> !unpublished.contains(config.getId())).forEach(config -> current.put("impact-" + config.getId(),
                List.of(new ImpactDataset(config, "https://nudger.fr").header())));
        Map<String, TreeMap<Integer, List<String>>> frozen;
        try (InputStream input = getClass().getResourceAsStream("/published-dataset-columns.json")) {
            frozen = JsonMapper.builder().build().readValue(input, new TypeReference<>() { });
        }

        assertThat(frozen.keySet()).as("published datasets").containsExactlyInAnyOrderElementsOf(current.keySet())
                .containsAll(OpenDataService.DATASET_VERSIONS.keySet());
        current.forEach((id, columns) -> {
            TreeMap<Integer, List<String>> versions = frozen.get(id);
            int version = OpenDataService.DATASET_VERSIONS.getOrDefault(id, OpenDataService.DEFAULT_DATASET_VERSION);
            assertThat(versions.lastKey()).as("last version of %s listed in published-dataset-columns.json", id)
                    .isEqualTo(version);
            assertThat(columns).as("columns of %s, datasetVersion %s: add 1 to its version in"
                    + " OpenDataService.DATASET_VERSIONS and a new entry in published-dataset-columns.json, never edit a"
                    + " published one", id, version).isEqualTo(versions.get(version));
            // A column is only appended: never removed, renamed nor moved
            for (int previous : versions.headMap(version).keySet()) {
                assertThat(columns).as("%s keeps the columns of version %s first", id, previous)
                        .startsWith(versions.get(previous).toArray(String[]::new));
            }
        });
    }

    @Test
    void criterionWhoseParserRemovesTheUnitShouldPublishItsUnit() {
        List<String> missing = new ArrayList<>();
        for (VerticalConfig config : realVerticals()) {
            List<String> published = new ArrayList<>(ImpactDataset.criteriaOf(config));
            published.addAll(ImpactDataset.informationAttributesOf(config));
            for (String key : published) {
                AttributeConfig attribute = config.getAttributesConfig() == null ? null
                        : config.getAttributesConfig().getAttributeConfigByKey(key);
                if (attribute == null) {
                    missing.add(config.getId() + ":" + key + " (no attribute config)");
                    continue;
                }
                boolean parserRemovesUnit = attribute.getParser() != null && attribute.getParser().getDeleteTokens() != null
                        && attribute.getParser().getDeleteTokens().stream()
                                .anyMatch(token -> UNIT_TOKENS.contains(token.trim().toUpperCase(Locale.ROOT)));
                boolean hasUnit = (attribute.getSuffix() != null && !attribute.getSuffix().isEmpty())
                        || (attribute.getUnit() != null && !attribute.getUnit().isEmpty());
                if (parserRemovesUnit && !hasUnit) {
                    missing.add(config.getId() + ":" + key);
                }
            }
        }
        assertThat(missing).isEmpty();
    }
}
