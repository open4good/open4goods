package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.offer;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.product;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.service.OfferFreshnessService;
import org.open4goods.nudgerfrontapi.service.SameProductViewService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.google.shopping.css.v1.CssProductInput;

/**
 * The CSS feed of the smartphone lines (ADR 0031, § 6, GOU-5765): {@code item_group_id} and {@code color} on every
 * page of a line, the exact duplicates of a variant head left out. Only the YAML flag {@code variants.google} turns
 * it on: the list {@code variants.google-verticals} of an environment is not read here.
 */
class CssVariantsGoogleTest {

    private static final String LINE_KEY = "smartphones|SAMSUNG|S25|128";
    private static final long HEAD = 5_000_000_000_005L;
    private static final long DUPLICATE = 4_006_381_333_948L;

    private final CssEligibilityService eligibility = CssTestFixtures.eligibility();
    private final CssProductInputMapper mapper = CssTestFixtures.mapper(new CssProperties(),
            Clock.fixed(Instant.parse("2026-12-30T10:00:00Z"), ZoneOffset.UTC));
    private VerticalsConfigService verticals;
    private VerticalConfig smartphones;

    @BeforeEach
    void setUp() {
        verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
        smartphones = verticals.getConfigById("smartphones");
    }

    @Test
    void everyPageOfTheLineCarriesTheGroupIdAndItsShadeOnlyWhenGoogleIsOn() {
        Product page = linePage(Relation.VARIANT, Long.parseLong(CssTestFixtures.GTIN));

        CssProductInput off = mapper.map(page, smartphones);
        assertThat(off.getAttributes().hasItemGroupId()).as("flag off: nothing changes").isFalse();
        assertThat(off.getAttributes().hasColor()).isFalse();

        smartphones.getVariants().setGoogle(true);
        CssProductInput on = mapper.map(page, smartphones);
        assertThat(on.getAttributes().getItemGroupId()).isEqualTo(VariantLines.productGroupId(LINE_KEY))
                .hasSizeLessThanOrEqualTo(50);
        assertThat(on.getAttributes().getColor()).isEqualTo("Bleu nuit");

        page.getModelGroup().setConfidence(Confidence.UNPROVEN);
        assertThat(mapper.map(page, smartphones).getAttributes().hasItemGroupId()).as("an uncertain line").isFalse();
    }

    @Test
    void anExactDuplicateOfAVariantHeadIsLeftOutOnlyByTheYamlFlag() {
        Product duplicate = linePage(Relation.SAME_PRODUCT, HEAD);

        assertThat(eligibility.evaluate(duplicate, smartphones, CssTestFixtures.resolver()).reasons())
                .as("flag off: nothing changes").doesNotContain(CssExclusionReason.NOT_VARIANT_HEAD);

        smartphones.getVariants().setGoogle(true);
        assertThat(eligibility.evaluate(duplicate, smartphones, CssTestFixtures.resolver()).reasons())
                .contains(CssExclusionReason.NOT_VARIANT_HEAD);

        Product head = linePage(Relation.SAME_PRODUCT, Long.parseLong(CssTestFixtures.GTIN));
        assertThat(eligibility.evaluate(head, smartphones, CssTestFixtures.resolver()).reasons())
                .as("the head stays in the feed").doesNotContain(CssExclusionReason.NOT_VARIANT_HEAD);
    }

    /**
     * The head of exact duplicates carries their offers (GOU-5783): without any offer of its own, it is sent at the
     * price of its duplicate, the duplicate being left out. Without any offer on both, the reasons stay those of today.
     */
    @Test
    void aHeadWithoutOffersIsSentAtThePriceOfItsDuplicate() {
        long headId = Long.parseLong(CssTestFixtures.GTIN);
        Product head = linePage(Relation.SAME_PRODUCT, headId);
        head.getPrice().setOffers(new HashSet<>());
        Product duplicate = linePage(Relation.SAME_PRODUCT, headId);
        duplicate.setId(DUPLICATE);
        duplicate.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, String.valueOf(DUPLICATE));
        duplicate.getPrice().setOffers(new HashSet<>(List.of(french(offer("darty.com", 749)),
                french(offer("boulanger.com", 759)))));
        List<String> gtins = List.of(CssTestFixtures.GTIN, String.valueOf(DUPLICATE));
        head.getModelGroup().setGtins(gtins);
        duplicate.getModelGroup().setGtins(gtins);
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.multiGetFields(List.of(DUPLICATE), VariantLines.DUPLICATE_OFFER_FIELDS))
                .thenReturn(Map.of(DUPLICATE, duplicate));
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties());
        CssEligibilityService joined = CssTestFixtures.eligibility(new CssProperties(),
                mock(SameProductViewService.class), new CssDuplicateOffers(repository, verticals, freshness));
        CssProductInputMapper joinedMapper = new CssProductInputMapper(joined, CssTestFixtures.seoMeta(),
                CssTestFixtures.affiliation(), new CssProperties(), Clock.systemUTC());

        assertThat(joined.evaluate(copy(head), smartphones, CssTestFixtures.resolver()).reasons())
                .as("flag off: nothing changes").contains(CssExclusionReason.NO_FRESH_OFFER);
        verifyNoInteractions(repository);

        smartphones.getVariants().setGoogle(true);
        Product sent = copy(head);
        assertThat(joined.evaluate(sent, smartphones, CssTestFixtures.resolver()).reasons()).isEmpty();
        CssProductInput input = joinedMapper.map(sent, smartphones);
        assertThat(input.getAttributes().getLowPrice().getAmountMicros()).isEqualTo(749_000_000L);
        assertThat(input.getAttributes().getHeadlineOfferPrice().getAmountMicros()).isEqualTo(749_000_000L);
        assertThat(input.getAttributes().getNumberOfOffers()).isEqualTo(2);
        assertThat(input.getAttributes().getItemGroupId()).isEqualTo(VariantLines.productGroupId(LINE_KEY));
        assertThat(joined.evaluate(duplicate, smartphones, CssTestFixtures.resolver()).reasons())
                .as("the duplicate stays out").contains(CssExclusionReason.NOT_VARIANT_HEAD);

        duplicate.getPrice().setOffers(new HashSet<>());
        assertThat(joined.evaluate(copy(head), smartphones, CssTestFixtures.resolver()).reasons())
                .as("no offer on both").contains(CssExclusionReason.NO_FRESH_OFFER);
    }

    /**
     * Under {@code variants.enabled} alone, the product page shows the offers of the exact duplicates, stored by the
     * batch as twins: the feed sends the same headline offer (ADR 0027, GOU-5783). Off, the page keeps its own offers.
     */
    @Test
    void theFeedReadsTheOffersOfTheExactDuplicatesAsSoonAsTheVariantsAreEnabled() {
        long headId = Long.parseLong(CssTestFixtures.GTIN);
        Product head = linePage(Relation.SAME_PRODUCT, headId);
        head.getPrice().setOffers(new HashSet<>(List.of(french(offer("darty.com", 500)))));
        Product duplicate = linePage(Relation.SAME_PRODUCT, headId);
        duplicate.setId(DUPLICATE);
        duplicate.getPrice().setOffers(new HashSet<>(List.of(french(offer("boulanger.com", 480)))));
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties());
        head.getModelGroup().setTwins(
                TwinOffers.of(head, List.of(head, duplicate), freshness.now(), freshness.maxAge()));
        ProductRepository repository = mock(ProductRepository.class);
        CssEligibilityService joined = CssTestFixtures.eligibility(new CssProperties(),
                mock(SameProductViewService.class), new CssDuplicateOffers(repository, verticals, freshness));
        CssProductInputMapper joinedMapper = new CssProductInputMapper(joined, CssTestFixtures.seoMeta(),
                CssTestFixtures.affiliation(), new CssProperties(), Clock.systemUTC());

        assertThat(joinedMapper.map(head, smartphones).getAttributes().getHeadlineOfferPrice().getAmountMicros())
                .as("flag off: its own offer").isEqualTo(500_000_000L);

        smartphones.getVariants().setEnabled(true);
        assertThat(joined.evaluate(head, smartphones, CssTestFixtures.resolver()).reasons()).isEmpty();
        CssProductInput input = joinedMapper.map(head, smartphones);
        assertThat(input.getAttributes().getHeadlineOfferPrice().getAmountMicros())
                .as("the offer the page puts forward").isEqualTo(480_000_000L);
        assertThat(input.getAttributes().getLowPrice().getAmountMicros()).isEqualTo(480_000_000L);
        assertThat(input.getAttributes().getNumberOfOffers()).isEqualTo(2);
        verifyNoInteractions(repository);
    }

    /** An offer of the French market, as the batch stores it. */
    private static AggregatedPrice french(AggregatedPrice offer) {
        offer.setMarket(Market.FR);
        return offer;
    }

    /** A page as the feed reads it from the index, without the offers a previous evaluation joined on it. */
    private static Product copy(Product page) {
        page.getModelGroup().setTwins(null);
        return page;
    }

    private static Product linePage(Relation relation, long headId) {
        Product page = product(offer("darty.com", 799), offer("boulanger.com", 809));
        page.setVertical("smartphones");
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("smartphones");
        group.setRelation(relation);
        group.setConfidence(Confidence.CERTAIN);
        group.setHeadId(headId);
        group.setName("Galaxy S25");
        group.setLineKey(LINE_KEY);
        group.setShade("BLEU NUIT");
        group.setVariants(new VariantList(1, List.of(new VariantList.Variant(String.valueOf(headId), 128.0, 12.0,
                "Bleu", "BLEU NUIT", Map.of("fr", headId + "-galaxy-s25"), null))));
        page.setModelGroup(group);
        return page;
    }
}
