package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The Icecat category rule of the verticals with {@code icecatCategoryRequired} (GOU-3919), on the real vertical
 * configuration. Icecat categories of real fiches (Open Icecat, 08/12/2026): 151 "Laptops" for the ASUS Zenbook 14
 * UX3405CA (4711636364959), 2282 "PC tout en un" for the ASUS ExpertCenter P400 AiO (4711636009836). Merchant
 * categories: matching categories of {@code laptop.yml} and {@code tv.yml}.
 */
class IcecatCategoryPurityTest {

    private static final int LAPTOPS = 151;
    private static final int ALL_IN_ONE_PCS = 2282;

    private static final String LAPTOP_CATEGORY = "INFORMATIQUE | ORDINATEUR PORTABLE";

    private static VerticalsConfigService service;

    @BeforeAll
    static void setUp() throws Exception {
        service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    private static String vertical(Map<String, String> categories, Integer icecatCategoryId) {
        VerticalConfig vertical = service.getVerticalForProduct(categories, List.of(), null, null, null,
                icecatCategoryId);
        return vertical == null ? null : vertical.getId();
    }

    @Test
    void laptopRequiresItsIcecatCategory() {
        VerticalConfig laptop = service.getConfigById("laptop");

        assertThat(laptop.isIcecatCategoryRequired()).isTrue();
        assertThat(laptop.getIcecatTaxonomyId()).isEqualTo(LAPTOPS);
        assertThat(laptop.getExcludingTokensFromCategoriesMatching()).doesNotContain("TOUT-EN-UN");
    }

    @Test
    void aLaptopFiledInIcecatCategory151StaysALaptop() {
        assertThat(vertical(Map.of("Fnac FR", LAPTOP_CATEGORY), LAPTOPS)).isEqualTo("laptop");
    }

    @Test
    void anIcecatFicheOutsideCategory151IsNotALaptop() {
        assertThat(vertical(Map.of("Fnac FR", LAPTOP_CATEGORY), ALL_IN_ONE_PCS)).isNull();
    }

    @Test
    void aProductWithoutIcecatCategoryKeepsTheRuleOfItsCategories() {
        assertThat(vertical(Map.of("Fnac FR", LAPTOP_CATEGORY), null)).isEqualTo("laptop");
    }

    @Test
    void anAllInOneMerchantCategoryNoLongerRemovesALaptopOfCategory151() {
        Map<String, String> categories = new LinkedHashMap<>();
        categories.put("Fnac FR", LAPTOP_CATEGORY);
        categories.put("Rue du Commerce FR", "ORDINATEUR TOUT-EN-UN");

        assertThat(vertical(categories, LAPTOPS)).isEqualTo("laptop");
        assertThat(vertical(categories, null)).isEqualTo("laptop");
        assertThat(vertical(categories, ALL_IN_ONE_PCS)).isNull();
    }

    @Test
    void aVerticalWithoutTheFlagIgnoresTheIcecatCategory() {
        Map<String, String> tv = Map.of("Darty Pro - Cashback", "TV, VIDEO, HOME CINEMA | TELEVISEUR");

        assertThat(service.getConfigById("tv").isIcecatCategoryRequired()).isFalse();
        assertThat(vertical(tv, ALL_IN_ONE_PCS)).isEqualTo("tv");
        assertThat(vertical(tv, null)).isEqualTo("tv");
    }

    @Test
    void theLoaderRefusesTheFlagWithoutIcecatCategory() {
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("test");
        vertical.setIcecatCategoryRequired(true);
        AttributeMatrix withoutCategory = new AttributeMatrix();
        AttributeMatrix noCategory = new AttributeMatrix();
        noCategory.setIcecatCategoryId(-1);
        AttributeMatrix withCategory = new AttributeMatrix();
        withCategory.setIcecatCategoryId(LAPTOPS);

        assertThat(AttributeMatrixRules.verticalViolations(withoutCategory, vertical))
                .containsExactly("icecatCategoryRequired without an icecatCategoryId in the matrix of the vertical test");
        assertThat(AttributeMatrixRules.verticalViolations(noCategory, vertical)).hasSize(1);
        assertThat(AttributeMatrixRules.verticalViolations(withCategory, vertical)).isEmpty();
    }
}
