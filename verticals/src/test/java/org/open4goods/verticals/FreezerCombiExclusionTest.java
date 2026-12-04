package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The freezer and refrigerator verticals share the EPREL group {@code refrigeratingappliances2019}: a
 * refrigerator-freezer ({@code applianceType = COMBI}) confirms the refrigerator vertical only, through
 * {@code eprelExcludedApplianceTypes} of {@code freezer.yml} (GOU-3538). Categories read in {@code products-moustik}
 * (beta) on 04/12/2026.
 */
class FreezerCombiExclusionTest {

    private static final String REFRIGERATING_GROUP = "refrigeratingappliances2019";

    private static VerticalsConfigService service;

    @BeforeAll
    static void setUp() throws Exception {
        service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    private static String vertical(Map<String, String> categories, String applianceType) {
        VerticalConfig vertical = service.getVerticalForProduct(categories, null, REFRIGERATING_GROUP, applianceType);
        return vertical == null ? null : vertical.getId();
    }

    /** 5902230902817, Ravanson LKK-120ERB: 106 L refrigerator and 12 L freezer, filed as a freezer by ManoMano. */
    private static Map<String, String> ravansonCategories() {
        Map<String, String> categories = new LinkedHashMap<>();
        categories.put("ManoMano FR", "426 | GENERAL HOUSEHOLD | ELECTROMENAGER | ELECTROMENAGER > GROS ELECTROMENAGER"
                + " > CONGELATEUR | CONGELATEUR");
        categories.put("Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > FROID > REFRIGERATEUR COMBINE | FROID"
                + " | REFRIGERATEUR COMBINE");
        return categories;
    }

    @Test
    void combiGoesToRefrigeratorWhenACategoryMatchesIt() {
        assertThat(vertical(ravansonCategories(), "COMBI")).isEqualTo("refrigerator");
    }

    @Test
    void combiFiledOnlyAsFreezerGetsNoVertical() {
        Map<String, String> categories = ravansonCategories();
        categories.remove("Cdiscount FR");

        assertThat(vertical(categories, "COMBI")).isNull();
    }

    @Test
    void oneCompartmentFreezerStaysInFreezer() {
        Map<String, String> categories = ravansonCategories();
        categories.remove("Cdiscount FR");

        assertThat(vertical(categories, "ONE_COMPARTMENT")).isEqualTo("freezer");
        assertThat(vertical(categories, null)).isEqualTo("freezer");
    }

    @Test
    void combiStillConfirmsRefrigerator() {
        VerticalConfig freezer = service.getConfigById("freezer");
        VerticalConfig refrigerator = service.getConfigById("refrigerator");

        assertThat(service.isConfirmedByEprel(freezer, REFRIGERATING_GROUP, "combi")).isFalse();
        assertThat(service.isConfirmedByEprel(freezer, REFRIGERATING_GROUP, "ONE_COMPARTMENT")).isTrue();
        assertThat(service.isConfirmedByEprel(refrigerator, REFRIGERATING_GROUP, "COMBI")).isTrue();
    }
}
