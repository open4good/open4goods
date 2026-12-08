package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.TitleColorSuffixProperties;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Products sharing their page title label in a vertical (GOU-4033): {@link ProductTitleCollisionService} on products
 * given by a stubbed index, labelled by the real {@link ProductSeoMetaService}.
 */
class ProductTitleCollisionServiceTest {

    private final TitleColorSuffixProperties properties = new TitleColorSuffixProperties();
    private final ProductRepository repository = mock(ProductRepository.class);
    private final VerticalConfig smartphones = new VerticalConfig();
    private final List<Product> index = new ArrayList<>();
    private ProductTitleCollisionService collisions;

    private final Product black = apple(1L, "NOIR", 128.0);
    private final Product blue = apple(2L, "BLEU", 128.0);
    private final Product green = apple(3L, "VERT", 128.0);
    private final Product alone = apple(4L, "NOIR", 256.0);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        properties.getEnabledVerticals().add("smartphones");
        properties.getExcludedBrands().add("samsung");
        smartphones.setId("smartphones");
        CommercialNameProperties commercialNames = new CommercialNameProperties();
        commercialNames.getEnabledVerticals().add("smartphones");
        index.addAll(List.of(black, blue, green, alone));
        when(repository.exportAllInVerticals(eq(List.of("smartphones")), any(), anyInt()))
                .thenAnswer(invocation -> index.stream());
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigById("smartphones")).thenReturn(smartphones);
        ProductSeoMetaService seoMeta = new ProductSeoMetaService(
                new OfferFreshnessService(new OfferFreshnessProperties()),
                new ProductCommercialNameService(commercialNames));
        ObjectProvider<ProductSeoMetaService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(seoMeta);
        collisions = new ProductTitleCollisionService(properties, repository, verticals, provider);
    }

    @Test
    void threeColourVariantsShareTheirLabel_loneProductDoesNot() {
        collisions.refresh();

        assertThat(List.of(black, blue, green)).allMatch(product -> collisions.isSharedTitle(product, smartphones));
        assertThat(collisions.isSharedTitle(alone, smartphones)).isFalse();
        verify(repository).exportAllInVerticals(List.of("smartphones"), ProductTitleCollisionService.SOURCE_FIELDS,
                ProductTitleCollisionService.PAGE_SIZE);
    }

    @Test
    void labelsAreComparedWithoutCaseNorSpaces() {
        Product shouted = product(6L, "XIAOMI", "Redmi  note 17 5G");
        Product written = product(7L, "Xiaomi", "Redmi Note 17 5G");
        index.addAll(List.of(shouted, written));
        collisions.refresh();

        assertThat(collisions.isSharedTitle(shouted, smartphones)).isTrue();
        assertThat(collisions.isSharedTitle(written, smartphones)).isTrue();
    }

    @Test
    void excludedBrandIsNeverReported() {
        Product first = product(8L, "SAMSUNG", "Galaxy A17");
        Product second = product(9L, "Samsung", "Galaxy A17");
        index.addAll(List.of(first, second));
        collisions.refresh();

        assertThat(collisions.isSharedTitle(first, smartphones)).isFalse();
        assertThat(collisions.isSharedTitle(second, smartphones)).isFalse();
    }

    @Test
    void nothingReportedBeforeTheFirstComputationNorWhenItFails() {
        assertThat(collisions.isSharedTitle(black, smartphones)).isFalse();

        when(repository.exportAllInVerticals(any(), any(), anyInt())).thenThrow(new IllegalStateException("down"));
        collisions.refresh();

        assertThat(collisions.isSharedTitle(black, smartphones)).isFalse();
    }

    @Test
    void nullAlternateModelStillSharesTheLabel() {
        // Commercial name read in the alias tables, with "akaModels": [null] as in the production index (GOU-4054)
        properties.getExcludedBrands().clear();
        Product black = galaxyA17(10L, "NOIR");
        Product blue = galaxyA17(11L, "BLEU");
        blue.getAkaModels().add(null);
        index.addAll(List.of(black, blue));
        collisions.refresh();

        assertThat(collisions.isSharedTitle(black, smartphones)).isTrue();
        assertThat(collisions.isSharedTitle(blue, smartphones)).isTrue();
    }

    @Test
    void failingProductIsLeftOut_othersAreStillCompared() {
        Product broken = mock(Product.class, invocation -> {
            if ("getId".equals(invocation.getMethod().getName())) {
                return 5L;
            }
            throw new IllegalStateException("broken");
        });
        index.add(0, broken);
        collisions.refresh();

        assertThat(List.of(black, blue, green)).allMatch(product -> collisions.isSharedTitle(product, smartphones));
    }

    @Test
    void laterFailureKeepsThePreviousResult() {
        collisions.refresh();
        when(repository.exportAllInVerticals(any(), any(), anyInt())).thenThrow(new IllegalStateException("down"));
        collisions.refresh();

        assertThat(collisions.isSharedTitle(black, smartphones)).isTrue();
    }

    @Test
    void verticalOutsideTheSettingIsNotReported() {
        collisions.refresh();
        VerticalConfig tv = new VerticalConfig();
        tv.setId("tv");

        assertThat(collisions.isSharedTitle(black, tv)).isFalse();
        assertThat(collisions.isSharedTitle(black, null)).isFalse();
        assertThat(collisions.isSharedTitle(null, smartphones)).isFalse();
    }

    @Test
    void emptySettingByDefaultReadsNothingAndReportsNothing() {
        assertThat(new TitleColorSuffixProperties().getEnabledVerticals()).isEmpty();
        properties.getEnabledVerticals().clear();
        collisions.refresh();

        verify(repository, never()).exportAllInVerticals(any(), any(), anyInt());
        assertThat(index).noneMatch(product -> collisions.isSharedTitle(product, smartphones));
    }

    /** iPhone 15 with a regulatory model ({@code A3090}), named by its offers. */
    private static Product apple(long gtin, String colour, double gigabytes) {
        Product product = product(gtin, "APPLE", "A3090");
        product.setOfferNames(new LinkedHashSet<>(Set.of("Apple iPhone 15 " + (int) gigabytes + " Go")));
        product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", colour));
        IndexedAttribute capacity = new IndexedAttribute("STORAGE_CAPACITY", String.valueOf(gigabytes));
        capacity.setNumericValue(gigabytes);
        product.getAttributes().getIndexed().put("STORAGE_CAPACITY", capacity);
        return product;
    }

    /** Samsung Galaxy A17 named by its technical reference and its offers. */
    private static Product galaxyA17(long gtin, String colour) {
        Product product = product(gtin, "SAMSUNG", "SM-A175F/DSB");
        product.setOfferNames(new LinkedHashSet<>(List.of("Samsung Galaxy A17 4 Go 128 Go " + colour,
                "Smartphone Samsung Galaxy A17 128 Go", "Galaxy A17 4G 128 Go")));
        product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", colour));
        return product;
    }

    private static Product product(long gtin, String brand, String model) {
        Product product = new Product(gtin);
        product.setVertical("smartphones");
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
        return product;
    }
}
