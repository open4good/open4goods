package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * The wine-cooler and refrigerator verticals share the EPREL group {@code refrigeratingappliances2019}: the group
 * confirms the wine cooler vertical only with a wine storage compartment, through
 * {@code eprelConfirmingCompartmentTypes} of {@code wine-cooler.yml} (GOU-3569). Without one, the categories and the
 * titles decide.
 *
 * <p>{@code wine-cooler/eprel-without-wine-storage-2026-12-04.json} holds the 29 visible products of the vertical
 * without wine storage compartment, read in {@code products-moustik} on 04/12/2026: categories, offer names and EPREL
 * appliance and compartment types.
 */
class WineCoolerEprelCompartmentTest {

    private static final String REFRIGERATING_GROUP = "refrigeratingappliances2019";

    /** The cool box MESTIC MCC-25 and the cigar humidor LA SOMMELIERE CIG260. */
    private static final Set<String> NOT_WINE_COOLERS = Set.of("8712757465941", "3541362503145");

    private static VerticalsConfigService service;

    /** One product of the fixture. */
    record MeasuredProduct(String id, Map<String, String> categories, List<String> offerNames, String applianceType,
            boolean wineStorageAppliance, List<String> compartmentTypes) {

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
        try (InputStream input = WineCoolerEprelCompartmentTest.class
                .getResourceAsStream("/wine-cooler/eprel-without-wine-storage-2026-12-04.json")) {
            List<MeasuredProduct> products = JsonMapper.builder().build().readValue(input,
                    new TypeReference<List<MeasuredProduct>>() {
                    });
            assertThat(products).hasSize(29);
            return products.stream();
        }
    }

    private static String vertical(MeasuredProduct product) {
        VerticalConfig vertical = service.getVerticalForProduct(product.categories(), product.offerNames(),
                REFRIGERATING_GROUP, product.applianceType(), product.compartmentTypes());
        return vertical == null ? null : vertical.getId();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("measuredProducts")
    void onlyTheCoolBoxAndTheCigarHumidorLeaveTheVertical(MeasuredProduct product) {
        assertThat(product.wineStorageAppliance()).isFalse();
        assertThat(product.compartmentTypes()).doesNotContain("WINE_STORAGE");

        if (NOT_WINE_COOLERS.contains(product.id())) {
            assertThat(vertical(product)).isNull();
        } else {
            assertThat(vertical(product)).isEqualTo("wine-cooler");
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("measuredProducts")
    void theGroupAloneStillKeepsEveryProduct(MeasuredProduct product) {
        // Before GOU-3569: without compartment types, the group confirms the vertical whatever the titles say
        VerticalConfig vertical = service.getVerticalForProduct(product.categories(), product.offerNames(),
                REFRIGERATING_GROUP, product.applianceType());

        assertThat(vertical).isNotNull();
        assertThat(vertical.getId()).isEqualTo("wine-cooler");
    }

    @Test
    void aWineStorageCompartmentStillProtectsTheVertical() {
        // A wine cooler filed under a cigar humidor category by one merchant keeps its vertical
        Map<String, String> categories = new LinkedHashMap<>();
        categories.put("Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > FROID > CAVE A VIN | FROID | CAVE A VIN");
        categories.put("Darty FR", "GROS ELECTROMENAGER / AUTRES CAVES / CAVE A CIGARE | AUTRES CAVES | CAVE A CIGARE");
        List<String> titles = List.of("Cave à vin et cigares 24 bouteilles");

        VerticalConfig vertical = service.getVerticalForProduct(categories, titles, REFRIGERATING_GROUP,
                "WINE_STORAGE", List.of("WINE_STORAGE"));

        assertThat(vertical).isNotNull();
        assertThat(vertical.getId()).isEqualTo("wine-cooler");
    }

    @Test
    void wineStorageCompartmentConfirmsOnlyTheWineCooler() {
        VerticalConfig wineCooler = service.getConfigById("wine-cooler");
        VerticalConfig refrigerator = service.getConfigById("refrigerator");
        VerticalConfig freezer = service.getConfigById("freezer");

        assertThat(service.isConfirmedByEprel(wineCooler, REFRIGERATING_GROUP, "ONE_COMPARTMENT", List.of("PANTRY")))
                .isFalse();
        assertThat(service.isConfirmedByEprel(wineCooler, REFRIGERATING_GROUP, "LOW_NOISE",
                List.of("PANTRY", "wine_storage"))).isTrue();
        assertThat(service.isConfirmedByEprel(wineCooler, REFRIGERATING_GROUP, "ONE_COMPARTMENT", null)).isTrue();
        // The other verticals of the group are unchanged
        assertThat(service.isConfirmedByEprel(refrigerator, REFRIGERATING_GROUP, "ONE_COMPARTMENT",
                List.of("PANTRY"))).isTrue();
        assertThat(service.isConfirmedByEprel(freezer, REFRIGERATING_GROUP, "ONE_COMPARTMENT", List.of("FOUR_STAR")))
                .isTrue();
        assertThat(service.isConfirmedByEprel(freezer, REFRIGERATING_GROUP, "COMBI", List.of("FOUR_STAR"))).isFalse();
    }
}
