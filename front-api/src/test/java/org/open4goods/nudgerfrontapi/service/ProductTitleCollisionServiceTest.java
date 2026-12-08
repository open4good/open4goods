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
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.TitleColorSuffixProperties;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Colour suffix of the page title and meta title of colour variants sharing their title (GOU-4033):
 * {@link ProductTitleCollisionService} on products given by a stubbed index (the projection is checked against a
 * real Elasticsearch by {@code ProductTitleCollisionServiceIT}) and {@link ProductSeoMetaService} labels.
 */
class ProductTitleCollisionServiceTest {

    private final TitleColorSuffixProperties properties = new TitleColorSuffixProperties();
    private final ProductRepository repository = mock(ProductRepository.class);
    private final VerticalConfig smartphones = new VerticalConfig();
    private final List<Product> index = new ArrayList<>();
    private ProductTitleCollisionService collisions;
    private ProductSeoMetaService seoMeta;

    private final Product black = apple(1L, "A3090", "NOIR");
    private final Product blue = apple(2L, "A3090", "BLEU");
    private final Product green = apple(3L, "A3090", "VERT");
    private final Product noColour = apple(4L, "A3090", null);
    private final Product alone = apple(5L, "A3090", "NOIR");

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        properties.getEnabledVerticals().add("smartphones");
        properties.getExcludedBrands().add("samsung");
        smartphones.setId("smartphones");
        storage(alone, 256.0);
        index.addAll(List.of(black, blue, green, noColour, alone));
        when(repository.exportAllInVerticals(eq(List.of("smartphones")), any(), anyInt()))
                .thenAnswer(invocation -> index.stream());
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigById("smartphones")).thenReturn(smartphones);
        ObjectProvider<ProductSeoMetaService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenAnswer(invocation -> seoMeta);
        collisions = new ProductTitleCollisionService(properties, repository, verticals, provider);
        seoMeta = new ProductSeoMetaService(new OfferFreshnessService(new OfferFreshnessProperties()),
                new ProductCommercialNameService(new CommercialNameProperties()), collisions);
    }

    @Test
    void threeColourVariantsGetThreeDistinctTitles() {
        collisions.refresh();

        assertThat(List.of(pageTitle(black), pageTitle(blue), pageTitle(green))).containsExactly(
                "Apple iPhone 15 128 Go Noir", "Apple iPhone 15 128 Go Bleu", "Apple iPhone 15 128 Go Vert");
        assertThat(metaTitle(black)).startsWith("Apple iPhone 15 128 Go Noir");
        // Card and display names keep the short form
        assertThat(seoMeta.commercialLabel(black, null, smartphones, DomainLanguage.fr))
                .isEqualTo("Apple iPhone 15 128 Go");
    }

    @Test
    void loneProductAndMissingColourAreUnchanged() {
        collisions.refresh();

        assertThat(pageTitle(alone)).isEqualTo("Apple iPhone 15 256 Go");
        assertThat(collisions.isSharedTitle(noColour, smartphones)).isTrue();
        assertThat(pageTitle(noColour)).isEqualTo("Apple iPhone 15 128 Go");
        assertThat(metaTitle(noColour)).doesNotContain("Noir");
    }

    @Test
    void labelsAreComparedWithoutCaseNorSpaces() {
        Product shouted = product(6L, "XIAOMI", "Redmi  note 17 5G", "NOIR");
        Product written = product(7L, "Xiaomi", "Redmi Note 17 5G", "BLANC");
        index.addAll(List.of(shouted, written));
        collisions.refresh();

        assertThat(metaTitle(shouted)).startsWith("Xiaomi Redmi note 17 5G Noir");
        assertThat(metaTitle(written)).startsWith("Xiaomi Redmi Note 17 5G Blanc");
    }

    @Test
    void excludedBrandIsUnchanged() {
        Product first = product(8L, "SAMSUNG", "Galaxy A17", "NOIR");
        Product second = product(9L, "SAMSUNG", "Galaxy A17", "BLEU");
        index.addAll(List.of(first, second));
        collisions.refresh();

        assertThat(collisions.isSharedTitle(first, smartphones)).isFalse();
        assertThat(metaTitle(first)).startsWith("Samsung Galaxy A17 –");
    }

    @Test
    void noSuffixBeforeTheFirstComputationNorWhenItFails() {
        assertThat(pageTitle(black)).isEqualTo("Apple iPhone 15 128 Go");

        when(repository.exportAllInVerticals(any(), any(), anyInt())).thenThrow(new IllegalStateException("down"));
        collisions.refresh();

        assertThat(pageTitle(black)).isEqualTo("Apple iPhone 15 128 Go");
    }

    @Test
    void laterFailureKeepsThePreviousResult() {
        collisions.refresh();
        when(repository.exportAllInVerticals(any(), any(), anyInt())).thenThrow(new IllegalStateException("down"));
        collisions.refresh();

        assertThat(pageTitle(black)).isEqualTo("Apple iPhone 15 128 Go Noir");
    }

    @Test
    void verticalOutsideTheSettingIsUnchanged() {
        collisions.refresh();
        VerticalConfig tv = new VerticalConfig();
        tv.setId("tv");

        assertThat(seoMeta.pageTitleLabel(black, null, tv, DomainLanguage.fr)).isEqualTo("Apple iPhone 15 128 Go");
    }

    @Test
    void emptySettingByDefaultChangesNothingAndReadsNothing() {
        properties.getEnabledVerticals().clear();
        ProductSeoMetaService withoutSuffix = new ProductSeoMetaService(
                new OfferFreshnessService(new OfferFreshnessProperties()),
                new ProductCommercialNameService(new CommercialNameProperties()));
        collisions.refresh();

        verify(repository, never()).exportAllInVerticals(any(), any(), anyInt());
        assertThat(new TitleColorSuffixProperties().getEnabledVerticals()).isEmpty();
        for (Product product : index) {
            assertThat(pageTitle(product))
                    .isEqualTo(withoutSuffix.pageTitleLabel(product, null, smartphones, DomainLanguage.fr));
            assertThat(metaTitle(product))
                    .isEqualTo(withoutSuffix.buildMetaTitle(product, null, smartphones, DomainLanguage.fr));
        }
    }

    @Test
    void colourAlreadyInTheLabelOrSeveralColoursAreNotAdded() {
        Product named = product(10L, "XIAOMI", "Redmi 15C Noir", "NOIR");
        Product twin = product(11L, "XIAOMI", "Redmi 15C Noir", "NOIR/BLANC");
        index.addAll(List.of(named, twin));
        collisions.refresh();

        assertThat(metaTitle(named)).startsWith("Xiaomi Redmi 15C Noir –").doesNotContain("Noir Noir");
        assertThat(metaTitle(twin)).startsWith("Xiaomi Redmi 15C Noir –").doesNotContain("Blanc");
    }

    @Test
    void metaTitleKeepsItsMaximumLength() {
        Product first = product(12L, "XIAOMI", "Redmi Note 17 Pro Plus 5G Edition Speciale 512", "MULTICOLORE");
        Product second = product(13L, "XIAOMI", "Redmi Note 17 Pro Plus 5G Edition Speciale 512", "BLEU");
        index.addAll(List.of(first, second));
        collisions.refresh();

        assertThat(metaTitle(first)).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
        assertThat(metaTitle(black)).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
    }

    private String pageTitle(Product product) {
        return seoMeta.pageTitleLabel(product, null, smartphones, DomainLanguage.fr);
    }

    private String metaTitle(Product product) {
        return seoMeta.buildMetaTitle(product, null, smartphones, DomainLanguage.fr);
    }

    /** iPhone 15 with a regulatory model, named by its offers. */
    private static Product apple(long gtin, String model, String colour) {
        Product product = product(gtin, "APPLE", model, colour);
        product.setOfferNames(new LinkedHashSet<>(Set.of("Apple iPhone 15 128 Go")));
        storage(product, 128.0);
        return product;
    }

    private static Product product(long gtin, String brand, String model, String colour) {
        Product product = new Product(gtin);
        product.setVertical("smartphones");
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
        if (colour != null) {
            product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", colour));
        }
        return product;
    }

    private static void storage(Product product, double gigabytes) {
        IndexedAttribute capacity = new IndexedAttribute("STORAGE_CAPACITY", String.valueOf(gigabytes));
        capacity.setNumericValue(gigabytes);
        product.getAttributes().getIndexed().put("STORAGE_CAPACITY", capacity);
    }
}
