package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The freezer and refrigerator verticals share the EPREL group {@code refrigeratingappliances2019}: the group confirms
 * the freezer vertical only with a freezing or variable temperature compartment, through
 * {@code eprelConfirmingCompartmentTypes} of {@code freezer.yml} (GOU-5274). A one-door refrigerator filed as a freezer
 * by one merchant goes to the refrigerator vertical.
 *
 * <p>{@code freezer/eprel-compartments-2026-12-26.json} holds products read on 26/12/2026 in the index named by
 * {@code readIn} (production or beta): categories, first offer names, EPREL appliance and compartment types. All were
 * stored in the freezer vertical.
 */
class FreezerEprelCompartmentTest {

    private static final String REFRIGERATING_GROUP = "refrigeratingappliances2019";

    private static final Map<String, String> EXPECTED = Map.ofEntries(
            // One-door refrigerators and minibars: FRESH_FOOD, CHILL or CELLAR, one category names a refrigerator
            Map.entry("8435484036177", "refrigerator"), // Cecotec 46 L
            Map.entry("8435484036184", "refrigerator"), // Cecotec 46 L, black
            Map.entry("3662970204306", "refrigerator"), // HOMCOM 90 L
            Map.entry("4242005157716", "refrigerator"), // Bosch KSV36VLDP
            Map.entry("6921727054869", "refrigerator"), // Hisense RL481N4BIE
            Map.entry("8003437613975", "refrigerator"), // Whirlpool SW8 AM2Y WR 2
            Map.entry("8017709312534", "refrigerator"), // Smeg MTE30 minibar
            // Not confirmed, but the only matching category names a freezer: the votes keep them
            Map.entry("3666749442159", "freezer"), // Dometic TCX 35, cool box
            Map.entry("5907265029638", "freezer"), // Campingaz 36 L, cool box
            Map.entry("4716172862259", "freezer"), // mini freezer with the EPREL record of a wine cabinet
            // Confirmed
            Map.entry("8435484023924", "freezer"), // Cecotec 380 L, FOUR_STAR
            Map.entry("8435484019736", "freezer"), // Cecotec 31 L, VARIABLE_TEMP
            Map.entry("3615993770877", "freezer")); // VARIABLE_TEMP

    private static VerticalsConfigService service;

    /** One product of the fixture. */
    record MeasuredProduct(String id, String readIn, Map<String, String> categories, List<String> offerNames,
            String applianceType, List<String> compartmentTypes) {

        @Override
        public String toString() {
            return id + " " + offerNames.getFirst();
        }
    }

    @BeforeAll
    static void setUp() throws Exception {
        service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    static Stream<MeasuredProduct> measuredProducts() throws Exception {
        try (InputStream input = FreezerEprelCompartmentTest.class
                .getResourceAsStream("/freezer/eprel-compartments-2026-12-26.json")) {
            List<MeasuredProduct> products = JsonMapper.builder().build().readValue(input,
                    new TypeReference<List<MeasuredProduct>>() {
                    });
            assertThat(products).extracting(MeasuredProduct::id)
                    .containsExactlyInAnyOrderElementsOf(EXPECTED.keySet());
            return products.stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("measuredProducts")
    void theCompartmentDecidesBetweenFreezerAndRefrigerator(MeasuredProduct product) {
        VerticalConfig vertical = service.getVerticalForProduct(product.categories(), product.offerNames(),
                REFRIGERATING_GROUP, product.applianceType(), product.compartmentTypes());

        assertThat(vertical).isNotNull();
        assertThat(vertical.getId()).isEqualTo(EXPECTED.get(product.id()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("measuredProducts")
    void theGroupAloneKeptEveryProductInFreezer(MeasuredProduct product) {
        // Before GOU-5274, and still today without compartment data
        VerticalConfig vertical = service.getVerticalForProduct(product.categories(), product.offerNames(),
                REFRIGERATING_GROUP, product.applianceType());

        assertThat(vertical).isNotNull();
        assertThat(vertical.getId()).isEqualTo("freezer");
    }

    @Test
    void onlyAFreezingOrVariableCompartmentConfirmsTheFreezer() {
        VerticalConfig freezer = service.getConfigById("freezer");

        for (String type : List.of("FOUR_STAR", "THREE_STAR", "VARIABLE_TEMP")) {
            assertThat(service.isConfirmedByEprel(freezer, REFRIGERATING_GROUP, "ONE_COMPARTMENT", List.of(type)))
                    .as(type).isTrue();
        }
        for (String type : List.of("FRESH_FOOD", "CHILL", "CELLAR", "PANTRY", "WINE_STORAGE")) {
            assertThat(service.isConfirmedByEprel(freezer, REFRIGERATING_GROUP, "ONE_COMPARTMENT", List.of(type)))
                    .as(type).isFalse();
        }
        assertThat(service.isConfirmedByEprel(freezer, REFRIGERATING_GROUP, "ONE_COMPARTMENT", null)).isTrue();
    }
}
