package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;

import tools.jackson.databind.json.JsonMapper;

/**
 * Grouping of the variants of a model: same category, brand, model and capacity; the first of the list stands for the
 * others; a product without capacity joins the only capacity of its model in the list. The Crosscall CORE-X5 cases are
 * the GTINs read on beta on 2026-11-29 and 2026-11-30 (64 and 128 GB or none, model written {@code CORE-X5} or
 * {@code CORE X5 }).
 */
class ModelVariantsTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final ProductViewMapper mapper = new ProductViewMapper(new LinkService(new Editions(properties())), properties());

    @Test
    void coloursOfOneModelAndCapacityAreOneLineLedByTheFirst() {
        List<ProductSummary> products = group(
                phone(3700764737187L, "CROSSCALL", "CORE-X5", 64.0),
                phone(3700764734926L, "CROSSCALL", "STELLAR-M6E", 64.0),
                phone(3700764733707L, "Crosscall", "CORE X5 ", 64.0));

        assertThat(products).extracting(ProductSummary::gtin, ProductSummary::variantGtins)
                .containsExactly(tuple("3700764737187", List.of("3700764733707")), tuple("3700764734926", null));
    }

    @Test
    void differentCapacitiesStayTwoLines() {
        List<ProductSummary> products = group(
                phone(3700764731116L, "CROSSCALL", "CORE-X5", 128.0),
                phone(3700764737187L, "CROSSCALL", "CORE-X5", 64.0),
                dishwasher(4061275230406L, "MEDION", "MD 37763", 2.0),
                dishwasher(4061275230390L, "MEDION", "MD 37763", 6.0));

        assertThat(products).extracting(ProductSummary::gtin).containsExactly("3700764731116", "3700764737187",
                "4061275230406", "4061275230390");
        assertThat(products).extracting(ProductSummary::variantGtins).containsOnlyNulls();
    }

    @Test
    void aProductWithoutCapacityJoinsTheOnlyCapacityOfItsModelInTheList() {
        // Beta, 2026-11-30 (GOU-3207): one CORE-X5 without storage was listed next to the 128 GB one.
        List<ProductSummary> products = group(
                phone(3700764733707L, "CROSSCALL", "CORE X5 ", null),
                phone(3700764731116L, "CROSSCALL", "CORE-X5", 128.0),
                phone(3700764734926L, "CROSSCALL", "STELLAR-M6E", 64.0),
                phone(3700764737569L, "CROSSCALL", "CORE-X5", 128.0),
                dishwasher(4061275230390L, "MEDION", "MD 37763", 6.0),
                dishwasher(4061275230406L, "MEDION", "MD 37763", null));

        assertThat(products).extracting(ProductSummary::gtin, ProductSummary::variantGtins).containsExactly(
                tuple("3700764733707", List.of("3700764731116", "3700764737569")),
                tuple("3700764734926", null),
                tuple("4061275230390", List.of("4061275230406")));
    }

    @Test
    void aProductWithoutCapacityStaysAloneWhenItsModelHasSeveralCapacitiesOrNone() {
        // Beta, 2026-11-29: both yellow iPhone 15 Plus are model A3094 without storage, and only one is 128 GB.
        List<ProductSummary> products = group(
                phone(3700764737187L, "CROSSCALL", "CORE-X5", 64.0),
                phone(3700764737569L, "CROSSCALL", "CORE X5 ", null),
                phone(3700764731116L, "CROSSCALL", "CORE-X5", 128.0),
                phone(195949041020L, "APPLE", "A3094", null),
                phone(195949041099L, "APPLE", "A3094", null),
                dishwasher(4061275230406L, "MEDION", "MD 37763", null),
                dishwasher(4061275230390L, "MEDION", "MD 37763", null));

        assertThat(products).extracting(ProductSummary::gtin).containsExactly("3700764737187", "3700764737569",
                "3700764731116", "0195949041020", "0195949041099", "4061275230406", "4061275230390");
        assertThat(products).extracting(ProductSummary::variantGtins).containsOnlyNulls();
    }

    @Test
    void aProductWithoutBrandOrModelStaysAlone() {
        List<ProductSummary> products = group(
                phone(4000000000001L, "CROSSCALL", null, 64.0),
                phone(4000000000002L, "CROSSCALL", null, 64.0),
                phone(4000000000003L, null, "CORE-X5", 64.0),
                phone(4000000000004L, "CROSSCALL", " - ", 64.0),
                phone(4000000000005L, "CROSSCALL", " - ", 64.0));

        assertThat(products).hasSize(5);
        assertThat(products).extracting(ProductSummary::variantGtins).containsOnlyNulls();
    }

    @Test
    void aCategoryWithoutCapacityGroupsOnBrandAndModelAndCategoriesNeverMix() {
        List<ProductSummary> products = group(
                product(5000000000001L, "freezer", "BEKO", "RFNE290L41WN", null, null),
                product(5000000000002L, "freezer", "Beko", "rfne290l41wn", null, null),
                product(5000000000003L, "wine-cooler", "BEKO", "RFNE290L41WN", null, null));

        assertThat(products).extracting(ProductSummary::gtin, ProductSummary::variantGtins)
                .containsExactly(tuple("5000000000001", List.of("5000000000002")), tuple("5000000000003", null));
    }

    @Test
    void theCounterCountsModels() {
        ModelVariants.Counter counter = new ModelVariants.Counter();
        ModelVariants.Line black = line(phone(3700764737187L, "CROSSCALL", "CORE-X5", 64.0));
        ModelVariants.Line grey = line(phone(3700764733707L, "CROSSCALL", "CORE X5", 64.0));
        ModelVariants.Line alone = line(phone(4000000000001L, "CROSSCALL", null, 64.0));

        assertThat(List.of(counter.add(black), counter.add(grey), counter.add(alone))).containsExactly(true, false,
                true);
        assertThat(counter.models()).isEqualTo(2);
        assertThat(counter.has(grey.key())).isTrue();
        assertThat(counter.has(null)).isFalse();
    }

    @Test
    void theCounterCountsAProductWithoutCapacityAsGroupWould() {
        ModelVariants.Counter counter = new ModelVariants.Counter();
        ModelVariants.Line unsized = line(phone(3700764733707L, "CROSSCALL", "CORE-X5", null));
        ModelVariants.Line large = line(phone(3700764731116L, "CROSSCALL", "CORE-X5", 128.0));
        ModelVariants.Line small = line(phone(3700764737187L, "CROSSCALL", "CORE-X5", 64.0));

        // Alone at first, then one model with the 128 GB, then three once a 64 GB makes its storage unknown.
        assertThat(counter.add(unsized)).isTrue();
        assertThat(counter.has(unsized.key())).isFalse();
        assertThat(counter.add(large)).isFalse();
        assertThat(counter.models()).isEqualTo(1);
        assertThat(counter.has(unsized.key())).isTrue();
        assertThat(counter.add(small)).isTrue();
        assertThat(counter.models()).isEqualTo(3);
        assertThat(counter.has(unsized.key())).isFalse();
        assertThat(counter.models()).isEqualTo(ModelVariants.group(List.of(unsized, large, small)).size());
    }

    @Test
    void normalizationIgnoresCaseAccentsSpacesAndPunctuation() {
        assertThat(ModelVariants.normalized(" Galaxy-S24 Ultra ")).isEqualTo("GALAXYS24ULTRA");
        assertThat(ModelVariants.normalized("Éco.Phone")).isEqualTo("ECOPHONE");
        assertThat(ModelVariants.normalized(" -/ ")).isNull();
        assertThat(ModelVariants.normalized(null)).isNull();
    }

    private List<ProductSummary> group(Product... products) {
        return ModelVariants.group(Arrays.stream(products).map(this::line).toList());
    }

    private ModelVariants.Line line(Product product) {
        return ModelVariants.line(product, mapper.summary(Edition.FR_FR, product, true, null, "claude"));
    }

    private Product phone(long gtin, String brand, String model, Double storage) {
        return product(gtin, "smartphones", brand, model, "STORAGE_CAPACITY", storage);
    }

    private Product dishwasher(long gtin, String brand, String model, Double placeSettings) {
        return product(gtin, "dishwasher", brand, model, "PLACE_SETTINGS", placeSettings);
    }

    private Product product(long gtin, String category, String brand, String model, String capacityKey,
            Double capacity) {
        String attributes = capacity == null ? "{}"
                : "{\"" + capacityKey + "\":{\"name\":\"" + capacityKey + "\",\"value\":\"" + capacity.intValue()
                        + "\",\"numericValue\":" + capacity + "}}";
        return jsonMapper.readValue("{\"gtin\":" + gtin + ",\"base\":{\"vertical\":\"" + category + "\"},"
                + "\"identity\":{\"brand\":" + quoted(brand) + ",\"model\":" + quoted(model) + "},"
                + "\"attributes\":{\"indexedAttributes\":" + attributes + "}}", Product.class);
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static McpServerProperties properties() {
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl("https://nudger.fr/");
        return properties;
    }
}
