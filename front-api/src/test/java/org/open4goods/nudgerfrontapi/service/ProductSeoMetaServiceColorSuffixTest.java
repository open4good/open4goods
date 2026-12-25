package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.Product;
import org.open4goods.model.Localisable;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.TitleColorSuffixProperties;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Colour suffix of the page title and meta title of colour variants sharing their title (GOU-4033):
 * {@link ProductSeoMetaService} with a stubbed {@link ProductTitleCollisionService#isSharedTitle}.
 */
class ProductSeoMetaServiceColorSuffixTest {

    private final ProductTitleCollisionService collisions = mock(ProductTitleCollisionService.class);
    private final ProductSeoMetaService seoMeta = new ProductSeoMetaService(
            new OfferFreshnessService(new OfferFreshnessProperties()),
            new ProductCommercialNameService(new CommercialNameProperties()), collisions);
    private final VerticalConfig smartphones = vertical("smartphones");

    @Test
    void sharedTitleEndsWithItsColourOnPageAndMetaTitleOnly() {
        Product black = shared(apple(1L, "NOIR"));

        assertThat(pageTitle(black)).isEqualTo("Apple iPhone 15 128 Go Noir");
        assertThat(metaTitle(black)).startsWith("Apple iPhone 15 128 Go Noir –");
        assertThat(seoMeta.commercialLabel(black, null, smartphones, Edition.FR_FR))
                .isEqualTo("Apple iPhone 15 128 Go");
        assertThat(seoMeta.withColorSuffix(shared(product(2L, "XIAOMI", "Redmi Note 17 5G", "BLEU NUIT")), smartphones,
                Edition.FR_FR, "Xiaomi Redmi Note 17 5G")).isEqualTo("Xiaomi Redmi Note 17 5G Bleu nuit");
    }

    @Test
    void colourCodeShowsItsLabelInTheRequestedLanguage() {
        // ADR 0025 section 10: COLOR indexed as a code reads the label of the catalogue, never another language
        Localisable<String, String> labels = new Localisable<>();
        labels.put("fr", "Noir");
        labels.put("de", "Schwarz");
        AttributeConfig colour = new AttributeConfig();
        colour.setKey("COLOR");
        colour.setValues(Map.of("BLACK", labels));
        smartphones.setAttributesConfig(new AttributesConfig(List.of(colour)));
        Product black = shared(apple(1L, "BLACK"));

        assertThat(pageTitle(black)).isEqualTo("Apple iPhone 15 128 Go Noir");
        assertThat(metaTitle(black)).startsWith("Apple iPhone 15 128 Go Noir –");
        assertThat(seoMeta.withColorSuffix(black, smartphones, Edition.DE_AT, "Apple iPhone 15 128 Go"))
                .isEqualTo("Apple iPhone 15 128 Go Schwarz");
        assertThat(seoMeta.withColorSuffix(black, smartphones, Edition.FR_BE, "Apple iPhone 15 128 Go"))
                .isEqualTo("Apple iPhone 15 128 Go Noir");
    }

    @Test
    void titleNotSharedIsUnchanged() {
        Product black = apple(1L, "NOIR");

        assertThat(pageTitle(black)).isEqualTo("Apple iPhone 15 128 Go");
        assertThat(metaTitle(black)).doesNotContain("Noir");
    }

    @Test
    void missingOrSeveralColoursAreNotAdded() {
        assertThat(pageTitle(shared(apple(1L, null)))).isEqualTo("Apple iPhone 15 128 Go");
        assertThat(pageTitle(shared(apple(2L, "NOIR/BLANC")))).isEqualTo("Apple iPhone 15 128 Go");
        assertThat(pageTitle(shared(apple(3L, "NOIR, BLANC")))).isEqualTo("Apple iPhone 15 128 Go");
    }

    @Test
    void colourAlreadyInTheLabelIsNotRepeated() {
        Product named = shared(product(10L, "XIAOMI", "Redmi 15C Noir", "NOIR"));

        assertThat(metaTitle(named)).startsWith("Xiaomi Redmi 15C Noir –").doesNotContain("Noir Noir");
        assertThat(seoMeta.withColorSuffix(named, smartphones, Edition.FR_FR, "Xiaomi Redmi 15C noir"))
                .isEqualTo("Xiaomi Redmi 15C noir");
    }

    @Test
    void metaTitleKeepsItsMaximumLength() {
        Product longName = shared(product(12L, "XIAOMI", "Redmi Note 17 Pro Plus 5G Edition Speciale 512", "MULTICOLORE"));

        assertThat(metaTitle(longName)).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
        assertThat(metaTitle(shared(apple(1L, "NOIR")))).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
    }

    @Test
    @SuppressWarnings("unchecked")
    void emptySettingByDefaultGivesTheSameTitles() {
        TitleColorSuffixProperties properties = new TitleColorSuffixProperties();
        assertThat(properties.getEnabledVerticals()).isEmpty();
        ProductRepository repository = mock(ProductRepository.class);
        ProductSeoMetaService[] withSetting = new ProductSeoMetaService[1];
        ObjectProvider<ProductSeoMetaService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenAnswer(invocation -> withSetting[0]);
        ProductTitleCollisionService realCollisions = new ProductTitleCollisionService(properties, repository,
                mock(VerticalsConfigService.class), provider);
        withSetting[0] = new ProductSeoMetaService(new OfferFreshnessService(new OfferFreshnessProperties()),
                new ProductCommercialNameService(new CommercialNameProperties()), realCollisions);
        ProductSeoMetaService withoutSuffix = new ProductSeoMetaService(
                new OfferFreshnessService(new OfferFreshnessProperties()),
                new ProductCommercialNameService(new CommercialNameProperties()));
        realCollisions.refresh();

        verify(repository, never()).exportAllInVerticals(any(), any(), anyInt());
        for (Product product : List.of(apple(1L, "NOIR"), apple(2L, "BLEU"), product(3L, "XIAOMI", "Redmi 15C", "VERT"))) {
            assertThat(withSetting[0].pageTitleLabel(product, null, smartphones, Edition.FR_FR))
                    .isEqualTo(withoutSuffix.pageTitleLabel(product, null, smartphones, Edition.FR_FR));
            assertThat(withSetting[0].buildMetaTitle(product, null, smartphones, Edition.FR_FR))
                    .isEqualTo(withoutSuffix.buildMetaTitle(product, null, smartphones, Edition.FR_FR));
            assertThat(withSetting[0].withColorSuffix(product, smartphones, Edition.FR_FR, "Label")).isEqualTo("Label");
        }
    }

    private Product shared(Product product) {
        when(collisions.isSharedTitle(product, smartphones)).thenReturn(true);
        return product;
    }

    private String pageTitle(Product product) {
        return seoMeta.pageTitleLabel(product, null, smartphones, Edition.FR_FR);
    }

    private String metaTitle(Product product) {
        return seoMeta.buildMetaTitle(product, null, smartphones, Edition.FR_FR);
    }

    private static VerticalConfig vertical(String id) {
        VerticalConfig vConfig = new VerticalConfig();
        vConfig.setId(id);
        return vConfig;
    }

    /** iPhone 15 128 Go with a regulatory model ({@code A3090}), named by its offers. */
    private static Product apple(long gtin, String colour) {
        Product product = product(gtin, "APPLE", "A3090", colour);
        product.setOfferNames(new LinkedHashSet<>(Set.of("Apple iPhone 15 128 Go")));
        IndexedAttribute capacity = new IndexedAttribute("STORAGE_CAPACITY", "128.0");
        capacity.setNumericValue(128.0);
        product.getAttributes().getIndexed().put("STORAGE_CAPACITY", capacity);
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
}
