package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.offer;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.product;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.google.shopping.css.v1.CssProductInput;

/**
 * The CSS feed of the smartphone lines (ADR 0031, § 6, GOU-5765): {@code item_group_id} and {@code color} on every
 * page of a line, the exact duplicates of a variant head left out. Only the YAML flag {@code variants.google} turns
 * it on: the beta feed writes to the production CSS domain, so the beta list {@code variants.google-verticals} is not
 * read here.
 */
class CssVariantsGoogleTest {

    private static final String LINE_KEY = "smartphones|SAMSUNG|S25|128";
    private static final long HEAD = 5_000_000_000_005L;

    private final CssEligibilityService eligibility = CssTestFixtures.eligibility();
    private final CssProductInputMapper mapper = CssTestFixtures.mapper(new CssProperties(),
            Clock.fixed(Instant.parse("2026-12-30T10:00:00Z"), ZoneOffset.UTC));
    private VerticalConfig smartphones;

    @BeforeEach
    void setUp() {
        smartphones = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver()).getConfigById("smartphones");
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
