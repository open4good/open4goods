package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.InputStream;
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
 * Opening of the wine-cooler vertical (GOU-3690): the wine coolers left in the refrigerator vertical.
 *
 * <p>Both verticals read the EPREL group {@code refrigeratingappliances2019}. A wine cooler confirmed by EPREL for
 * both stayed in refrigerator, the first candidate by id; {@code eprelExcludedApplianceTypes: WINE_STORAGE} of
 * {@code refrigerator.yml} now leaves it to wine-cooler.
 *
 * <p>{@code wine-cooler/refrigerator-wine-categories-2026-12-05.json} holds the 63 products of the refrigerator
 * vertical with an offer, read in {@code products-moustik} on 05/12/2026, that carry a wine cooler category (59) or
 * the EPREL appliance type {@code WINE_STORAGE} (63 - 59 = 4 more): categories, offer names, EPREL group, appliance
 * type and compartment types.
 */
class RefrigeratorWineCoolerSplitTest {

    /** Drink mini-fridges registered in EPREL as wine storage appliances, filed under no wine cooler category. */
    private static final Set<String> WINE_STORAGE_WITHOUT_WINE_CATEGORY = Set.of("4060656522642", "4262544231241",
            "8414271697050", "850076222253");

    /** The cigar humidor Klarstein El Presidente 23, without EPREL. */
    private static final String HUMIDOR = "4060656452123";

    private static VerticalsConfigService service;

    /** One product of the fixture. */
    record MeasuredProduct(String id, Map<String, String> categories, List<String> offerNames, String eprelGroup,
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
        try (InputStream input = RefrigeratorWineCoolerSplitTest.class
                .getResourceAsStream("/wine-cooler/refrigerator-wine-categories-2026-12-05.json")) {
            List<MeasuredProduct> products = JsonMapper.builder().build().readValue(input,
                    new TypeReference<List<MeasuredProduct>>() {
                    });
            assertThat(products).hasSize(63);
            return products.stream();
        }
    }

    private static String vertical(MeasuredProduct product) {
        VerticalConfig vertical = service.getVerticalForProduct(product.categories(), product.offerNames(),
                product.eprelGroup(), product.applianceType(), product.compartmentTypes());
        return vertical == null ? null : vertical.getId();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("measuredProducts")
    void eprelWineCoolersLeaveTheRefrigeratorVertical(MeasuredProduct product) {
        if (WINE_STORAGE_WITHOUT_WINE_CATEGORY.contains(product.id()) || HUMIDOR.equals(product.id())) {
            assertThat(vertical(product)).isNull();
        } else if ("WINE_STORAGE".equals(product.applianceType())) {
            assertThat(vertical(product)).isEqualTo("wine-cooler");
        } else {
            // No EPREL wine cooler: a maturing cabinet, a beer bar fridge and a thermoelectric wine cooler registered
            // as LOW_NOISE, which EPREL keeps in refrigerator
            assertThat(vertical(product)).isEqualTo("refrigerator");
        }
    }

    @Test
    void theFixtureHoldsFiftyFiveEprelWineCoolers() throws Exception {
        assertThat(measuredProducts().filter(product -> "WINE_STORAGE".equals(product.applianceType()))
                .filter(product -> !WINE_STORAGE_WITHOUT_WINE_CATEGORY.contains(product.id()))).hasSize(55);
    }

    @Test
    void wineStorageNoLongerConfirmsTheRefrigerator() {
        VerticalConfig refrigerator = service.getConfigById("refrigerator");
        VerticalConfig wineCooler = service.getConfigById("wine-cooler");

        assertThat(service.isConfirmedByEprel(refrigerator, "refrigeratingappliances2019", "WINE_STORAGE",
                List.of("WINE_STORAGE"))).isFalse();
        assertThat(service.isConfirmedByEprel(wineCooler, "refrigeratingappliances2019", "WINE_STORAGE",
                List.of("WINE_STORAGE"))).isTrue();
        // A refrigerator with a wine compartment is still a refrigerator
        assertThat(service.isConfirmedByEprel(refrigerator, "refrigeratingappliances2019", "COMBI",
                List.of("FRESH_FOOD", "WINE_STORAGE"))).isTrue();
    }
}
