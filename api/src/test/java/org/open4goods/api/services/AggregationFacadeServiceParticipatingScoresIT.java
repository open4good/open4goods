package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.commons.services.BarcodeForensicsService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.Gs1PrefixService;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ScoringAggregationConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.open4goods.brand.service.BrandService;

class AggregationFacadeServiceParticipatingScoresIT {

    @Test
    void scoringAggregatorShouldProduceAggregatedScoreFromParticipations() throws Exception {
        VerticalConfig verticalConfig = verticalConfig();
        Product first = productWithAttributes(1L, "5", "1");
        Product second = productWithAttributes(2L, "1", "5");
        List<Product> dataset = List.of(first, second);

        AggregationFacadeService facade = aggregationFacadeService();
        ScoringBatchedAggregator aggregator = facade.getScoringAggregator();

        aggregator.score(dataset, verticalConfig);

        Score aggregated = first.getScores().get("AGG");
        assertThat(aggregated).isNotNull();
        assertThat(aggregated.getAggregates()).containsEntry("SCORE_A", 0.6).containsEntry("SCORE_B", 0.4);
        // AGG = relativize(5)×0.6 + relativize(1)×0.4 = 3.75×0.6 + 1.25×0.4 = 2.75
        // (sigma-based relativization with batch mean=3, sigma=2, DEFAULT_MAX_RATING=5)
        assertThat(aggregated.getAbsolute().getValue()).isCloseTo(2.75, within(1e-6));
    }

    private AggregationFacadeService aggregationFacadeService() {
        ProductRepository repository = mock(ProductRepository.class);
        ApiProperties apiProperties = new ApiProperties();
        apiProperties.setRootFolder("/tmp/open4goods/");

        return new AggregationFacadeService(
                repository,
                apiProperties,
                mock(Gs1PrefixService.class),
                mock(VerticalsConfigService.class),
                mock(BarcodeValidationService.class),
                mock(BrandService.class),
                mock(BlablaService.class),
                mock(IcecatFeatureResolver.class),
                mock(BarcodeForensicsService.class),
                ShippedSourceClasses.RESOLVER);
    }

    private VerticalConfig verticalConfig() {
        AttributeConfig first = new AttributeConfig();
        first.setKey("SCORE_A");
        first.setAsScore(true);
        first.setFilteringType(AttributeType.NUMERIC);
        first.setParticipateInScores(Set.of("AGG"));

        AttributeConfig second = new AttributeConfig();
        second.setKey("SCORE_B");
        second.setAsScore(true);
        second.setFilteringType(AttributeType.NUMERIC);
        second.setParticipateInScores(Set.of("AGG"));

        AttributesConfig attributesConfig = new AttributesConfig(List.of(first, second));
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(Map.of("SCORE_A", 0.6, "SCORE_B", 0.4));

        VerticalConfig config = new VerticalConfig();
        config.setId("vertical-test");
        config.setAttributesConfig(attributesConfig);
        config.setImpactScoreConfig(impactScoreConfig);
        config.setScoringAggregationConfig(new ScoringAggregationConfig());
        // Required: ParticipatingScoreHelper skips all attrs when this list is empty
        config.setAvailableImpactScoreCriterias(List.of("SCORE_A", "SCORE_B"));
        return config;
    }

    private Product productWithAttributes(Long id, String scoreAValue, String scoreBValue) {
        Product product = new Product(id);
        product.getAttributes().getIndexed().put("SCORE_A", new IndexedAttribute("SCORE_A", scoreAValue));
        product.getAttributes().getIndexed().put("SCORE_B", new IndexedAttribute("SCORE_B", scoreBValue));
        return product;
    }
}
