package org.open4goods.api.services.question;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;

/**
 * Unit tests for {@link ElasticCatalogLookup}: only an ImpactScore of the vertical's current methodology is a score
 * (GOU-4666).
 */
class ElasticCatalogLookupTest {

    private static final long GTIN = 3_000_000_000_017L;

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
    private final ElasticCatalogLookup lookup = new ElasticCatalogLookup(productRepository, verticalsConfigService);

    @Test
    void v1OrLegacyScoreOfAVerticalInV2IsNotAScore() throws Exception {
        VerticalConfig tv = vertical(ImpactScoreConfig.METHODOLOGY_V2);
        when(verticalsConfigService.getConfigById("tv")).thenReturn(tv);

        when(productRepository.getByIdWithoutEmbedding(GTIN)).thenReturn(scored(tv, 1));
        assertThat(lookup.product(String.valueOf(GTIN)).orElseThrow().impactScore()).isNull();

        when(productRepository.getByIdWithoutEmbedding(GTIN)).thenReturn(scored(tv, null));
        assertThat(lookup.product(String.valueOf(GTIN)).orElseThrow().impactScore()).isNull();
    }

    @Test
    void scoreOfTheCurrentMethodologyIsKept() throws Exception {
        VerticalConfig tv = vertical(ImpactScoreConfig.METHODOLOGY_V2);
        when(verticalsConfigService.getConfigById("tv")).thenReturn(tv);
        when(productRepository.getByIdWithoutEmbedding(GTIN)).thenReturn(scored(tv, 2));

        assertThat(lookup.product(String.valueOf(GTIN)).orElseThrow().impactScore()).isEqualTo(14.0);
    }

    @Test
    void verticalWithoutConfigurationHasNoMethodologyRule() throws Exception {
        when(productRepository.getByIdWithoutEmbedding(GTIN)).thenReturn(scored(vertical(null), 1));

        assertThat(lookup.product(String.valueOf(GTIN)).orElseThrow().impactScore()).isEqualTo(14.0);
    }

    private static Product scored(VerticalConfig vertical, Integer methodologyVersion) {
        Product product = new Product(GTIN);
        product.setVertical("tv");
        Map<String, Score> scores = new HashMap<>();
        scores.put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, 14.0));
        product.setScores(scores);
        if (methodologyVersion != null) {
            ImpactScoreMeta meta = new ImpactScoreMeta();
            meta.setMethodologyVersion(methodologyVersion);
            meta.setMethodologyRevision(vertical.getImpactScoreConfig().getMethodologyRevision());
            product.setImpactScoreMeta(meta);
        }
        return product;
    }

    private static VerticalConfig vertical(Integer methodologyVersionOverride) {
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("tv");
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setMethodologyVersionOverride(methodologyVersionOverride);
        vertical.setImpactScoreConfig(impactScoreConfig);
        return vertical;
    }
}
