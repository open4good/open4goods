package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDuplicateGroupDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * What the product page sends to Google for the smartphone lines (ADR 0031, § 6, GOU-5765): the product group of the
 * line and the canonical of an exact duplicate. Read with the real {@code smartphones.yml}.
 */
class ProductVariantsGoogleTest {

    private static final String LINE_KEY = "smartphones|SAMSUNG|S25|128";
    private static final long NIGHT = 8_806_095_852_393L;
    private static final long LIGHT = 8_806_095_851_143L;
    private static final long ICY = 8_806_095_851_144L;
    private static final long BIG = 8_806_095_800_002L;
    private static final long NIGHT_AGAIN = 8_806_095_800_001L;

    private final Map<Long, Product> stored = new HashMap<>();
    private final VariantsProperties properties = new VariantsProperties();
    private ProductRepository repository;
    private VerticalConfig smartphones;
    private ProductVariantsService service;

    @BeforeEach
    void setUp() {
        repository = mock(ProductRepository.class);
        when(repository.multiGetFields(anyCollection(), any(String[].class))).thenAnswer(call -> {
            Map<Long, Product> found = new HashMap<>(stored);
            found.keySet().retainAll(call.<Collection<Long>>getArgument(0));
            return found;
        });
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        smartphones = verticals.getConfigById("smartphones");
        service = new ProductVariantsService(verticals, properties,
                new OfferFreshnessService(new OfferFreshnessProperties()), repository);
        stored.put(LIGHT, stored(LIGHT, LINE_KEY));
        stored.put(ICY, stored(ICY, LINE_KEY));
        stored.put(BIG, stored(BIG, "smartphones|SAMSUNG|S25|256"));
    }

    /** A line of three colours is one group; the 256 GB page is another group, left out of this one. */
    @Test
    void aLineOfThreeColoursIsOneGroupWithoutTheOtherCapacity() {
        properties.setGoogleVerticals(Set.of("smartphones"));

        ProductVariantsService.Group group = service.page(nightPage(), smartphones, Edition.FR_FR).group();

        assertThat(group.id()).isEqualTo(VariantLines.productGroupId(LINE_KEY)).hasSizeLessThanOrEqualTo(50);
        assertThat(group.name()).isEqualTo("Galaxy S25");
        assertThat(group.storage()).isEqualTo(128.0);
        assertThat(group.variants()).extracting(ProductVariantsService.Variant::gtin)
                .containsExactly(String.valueOf(NIGHT), String.valueOf(LIGHT), String.valueOf(ICY));
        assertThat(group.variants()).extracting(ProductVariantsService.Variant::current)
                .containsExactly(true, false, false);
        assertThat(group.variants()).allSatisfy(variant -> assertThat(variant.url()).endsWith("-galaxy-s25"));
        verify(repository).multiGetFields(List.of(LIGHT, ICY, BIG), "id", "vertical", "modelGroup.lineKey",
                "modelGroup.name");
    }

    @Test
    void noGroupWhenTheFlagIsOffTheLineIsUncertainOrHasASinglePage() {
        assertThat(service.page(nightPage(), smartphones, Edition.FR_FR).group()).as("flag off: nothing changes").isNull();
        verifyNoInteractions(repository);

        smartphones.getVariants().setGoogle(true);
        assertThat(service.page(nightPage(), smartphones, Edition.FR_FR).group()).as("the YAML flag").isNotNull();

        Product uncertain = nightPage();
        uncertain.getModelGroup().setConfidence(Confidence.UNPROVEN);
        assertThat(service.page(uncertain, smartphones, Edition.FR_FR).group()).isNull();

        stored.clear();
        assertThat(service.page(nightPage(), smartphones, Edition.FR_FR).group()).as("alone in its line").isNull();
    }

    /** The second "bleu nuit" page is the same product: its canonical is the head, flag on only. */
    @Test
    void anExactDuplicatePointsItsCanonicalToTheHeadOnlyWhenTheFlagIsOn() {
        ProductDuplicateGroupService duplicates = new ProductDuplicateGroupService(new MasterCanonicalProperties(),
                properties, (headId, vConfig, edition) -> true);
        Product duplicate = nightPage();
        duplicate.setId(NIGHT_AGAIN);
        duplicate.getModelGroup().setRelation(Relation.SAME_PRODUCT);
        duplicate.getModelGroup().setGtins(List.of(String.valueOf(NIGHT), String.valueOf(NIGHT_AGAIN)));

        assertThat(duplicates.map(duplicate, smartphones, Edition.FR_FR)).as("flag off: nothing changes").isNull();

        properties.setGoogleVerticals(Set.of("smartphones"));
        ProductDuplicateGroupDto canonical = duplicates.map(duplicate, smartphones, Edition.FR_FR);
        assertThat(canonical.master()).isFalse();
        assertThat(canonical.masterGtin()).isEqualTo(String.valueOf(NIGHT));
        assertThat(canonical.masterFullSlug()).endsWith("/" + NIGHT + "-galaxy-s25");
        assertThat(canonical.alternativeGtins()).containsExactly(String.valueOf(NIGHT));

        Product head = nightPage();
        head.getModelGroup().setRelation(Relation.SAME_PRODUCT);
        assertThat(duplicates.map(head, smartphones, Edition.FR_FR)).as("the head keeps its canonical").isNull();
    }

    /**
     * Every page of a line publishes the name of its line head, whatever its own title (GOU-5783): the three colours
     * and the exact duplicate of one of them.
     */
    @Test
    void everyPageOfALinePublishesTheNameOfItsLineHead() {
        properties.setGoogleVerticals(Set.of("smartphones"));
        Product night = linePage(NIGHT, "Galaxy S25 5G Enterprise Edition");
        Product light = linePage(LIGHT, "Samsung Galaxy S25");
        Product icy = linePage(ICY, "S25");
        Product nightAgain = linePage(NIGHT_AGAIN, "Galaxy S25 128 Go");
        nightAgain.getModelGroup().setRelation(Relation.SAME_PRODUCT);
        nightAgain.getModelGroup().setHeadId(NIGHT);
        stored.clear();
        List.of(night, light, icy, nightAgain).forEach(page -> stored.put(page.getId(), page));

        List<String> names = List.of(night, light, icy, nightAgain).stream()
                .map(page -> service.page(page, smartphones, Edition.FR_FR).group().name()).toList();

        assertThat(names).containsOnly("Samsung Galaxy S25");

        stored.remove(LIGHT);
        assertThat(service.page(icy, smartphones, Edition.FR_FR).group().name())
                .as("the line head left the line: the first variant of the grid").isEqualTo(night.getModelGroup()
                        .getName());
    }

    /**
     * The head of an exact duplicate is not indexable in the edition, or has no address in it: the duplicate keeps its
     * own canonical (GOU-5783), and so stays in the sitemap.
     */
    @Test
    void anExactDuplicateKeepsItsCanonicalWhenItsHeadIsNoindexOrHasNoAddress() throws Exception {
        properties.setGoogleVerticals(Set.of("smartphones"));
        Product duplicate = nightPage();
        duplicate.setId(NIGHT_AGAIN);
        duplicate.getModelGroup().setRelation(Relation.SAME_PRODUCT);
        duplicate.getModelGroup().setGtins(List.of(String.valueOf(NIGHT), String.valueOf(NIGHT_AGAIN)));
        Product head = nightPage();
        EditionIndexingService indexing = mock(EditionIndexingService.class);
        when(indexing.isIndexable(any(), any(), any())).thenReturn(true);
        @SuppressWarnings("unchecked")
        ObjectProvider<EditionIndexingService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(indexing);
        when(repository.getByIdWithoutEmbedding(NIGHT)).thenReturn(head);
        ProductDuplicateGroupService duplicates = new ProductDuplicateGroupService(new MasterCanonicalProperties(),
                properties, repository, provider);

        assertThat(duplicates.map(duplicate, smartphones, Edition.FR_FR)).as("indexable head").isNotNull()
                .extracting(ProductDuplicateGroupDto::masterGtin).isEqualTo(String.valueOf(NIGHT));
        verify(indexing).isIndexable(head, smartphones, Edition.FR_FR);

        assertThat(duplicates.map(duplicate, smartphones, Edition.DE_AT))
                .as("a head without address in the edition").isNull();

        when(indexing.isIndexable(any(), any(), any())).thenReturn(false);
        assertThat(duplicates.map(duplicate, smartphones, Edition.FR_FR)).as("noindex head").isNull();

        when(indexing.isIndexable(any(), any(), any())).thenReturn(true);
        head.setExcluded(true);
        assertThat(duplicates.map(duplicate, smartphones, Edition.FR_FR)).as("excluded head").isNull();

        head.setExcluded(false);
        head.setVertical("tv");
        assertThat(duplicates.map(duplicate, smartphones, Edition.FR_FR)).as("head of another vertical").isNull();

        when(repository.getByIdWithoutEmbedding(NIGHT)).thenThrow(new ResourceNotFoundException("gone"));
        assertThat(duplicates.map(duplicate, smartphones, Edition.FR_FR)).as("head not found").isNull();
    }

    /** A page of the line of three colours, its own title as name, {@link #LIGHT} as line head. */
    private static Product linePage(long id, String name) {
        Product page = nightPage();
        page.setId(id);
        page.getModelGroup().setHeadId(id);
        page.getModelGroup().setName(name);
        page.getModelGroup().setLineHeadId(LIGHT);
        return page;
    }

    private static Product nightPage() {
        Product page = new Product(NIGHT);
        page.setVertical("smartphones");
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("smartphones");
        group.setRelation(Relation.VARIANT);
        group.setConfidence(Confidence.CERTAIN);
        group.setHeadId(NIGHT);
        group.setName("Galaxy S25");
        group.setLineKey(LINE_KEY);
        group.setShade("BLEU NUIT");
        group.setVariants(new VariantList(4, List.of(variant(NIGHT, 128, "Bleu", "BLEU NUIT"),
                variant(LIGHT, 128, "Bleu", "BLEU CLAIR"), variant(ICY, 128, "Argent", "ARGENT GLACIER"),
                variant(BIG, 256, "Bleu", "BLEU NUIT"))));
        page.setModelGroup(group);
        return page;
    }

    private static Product stored(long id, String lineKey) {
        Product product = new Product(id);
        product.setVertical("smartphones");
        ProductModelGroup group = new ProductModelGroup();
        group.setLineKey(lineKey);
        product.setModelGroup(group);
        return product;
    }

    private static VariantList.Variant variant(long gtin, double storage, String color, String shade) {
        return new VariantList.Variant(String.valueOf(gtin), storage, 12.0, color, shade,
                Map.of("fr", gtin + "-galaxy-s25"), null);
    }
}
