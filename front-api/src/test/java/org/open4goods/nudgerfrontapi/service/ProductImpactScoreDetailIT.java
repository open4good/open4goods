package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.icecat.services.IcecatService;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreNotApplicableRule;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.AmazonSearchLinkProperties;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.FactualSummaryProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.MerchantDomainsProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductImpactScoreCriterionDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImpactScoreStatusDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.cache.CacheManager;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.web.client.RestClient;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-5825: the page of a product and its calculation file read what the engine needs to explain a score of
 * methodology version 3: every score of the product, its whole {@code impactScoreMeta} (the criteria known on the day
 * of the batch) and {@code attributes.all} (the "not applicable" rules). The products are written to a real
 * Elasticsearch with the production product mapping, then read by {@link ProductRepository#getByIdWithoutEmbedding},
 * the read of {@code GET /products/{gtin}} and of {@code GET /products/{gtin}/impact-score/calculation}: a projection
 * that left one of these out would give a score without its detail. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl front-api -am -Dit.test=ProductImpactScoreDetailIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ProductImpactScoreDetailIT {

    private static final long FIRST_ID = 3_000_000_582_500L;

    static ProductRepository repository;
    static VerticalsConfigService verticals;
    static ProductMappingService service;
    /** The products as the batch stored them, by vertical: every value known, then one "not applicable" rule each. */
    static final Map<String, List<Product>> STORED = new LinkedHashMap<>();

    @BeforeAll
    static void storeRatedProducts() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        ElasticsearchOperations operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(Product.class).createWithMapping();
        repository = new ProductRepository(operations);
        verticals = ProductMappingServiceTest.realVerticals(true);

        long id = FIRST_ID;
        List<Product> all = new ArrayList<>();
        for (String vertical : ProductMappingServiceTest.RATED_VERTICALS) {
            VerticalConfig config = verticals.getConfigById(vertical);
            Map<String, Double> values = ProductMappingServiceTest.someValues(config);
            List<Product> products = new ArrayList<>();
            // One criterion left unknown, so that the known ones are not simply "all of them"
            Map<String, Double> partial = new LinkedHashMap<>(values);
            partial.remove(partial.keySet().iterator().next());
            products.add(ProductMappingServiceTest.ratedInVersionThree(config, partial, Map.of()));
            for (ImpactScoreNotApplicableRule rule : config.getImpactScoreConfig().getV3().getNotApplicable()) {
                Map<String, Double> others = new LinkedHashMap<>(values);
                others.remove(rule.getCriterion());
                products.add(ProductMappingServiceTest.ratedInVersionThree(config, others,
                        Map.of(rule.getAttribute(), rule.getValues().getFirst())));
            }
            for (Product product : products) {
                product.setId(id++);
            }
            STORED.put(vertical, products);
            all.addAll(products);
        }
        operations.save(all, IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
        service = service();
    }

    /** The mapping service on the real repository and the real verticals; what a score does not read is a mock. */
    private static ProductMappingService service() {
        ApiProperties apiProperties = new ApiProperties();
        apiProperties.setResourceRootPath("https://static.example");
        OfferFreshnessService offerFreshnessService = new OfferFreshnessService(new OfferFreshnessProperties());
        AffiliationService affiliationService = mock(AffiliationService.class);
        ProductSeoMetaService seoMetaService = new ProductSeoMetaService(offerFreshnessService,
                new ProductCommercialNameService(new CommercialNameProperties()));
        ProductDuplicateGroupService duplicateGroupService = new ProductDuplicateGroupService(
                new MasterCanonicalProperties());
        SameProductViewService viewService = new SameProductViewService(verticals, new SameProductProperties());
        BrandPageService brandPageService = mock(BrandPageService.class);
        when(brandPageService.servedSlug(anyString())).thenReturn(Optional.empty());
        return new ProductMappingService(repository, apiProperties, verticals, mock(SearchService.class),
                affiliationService, mock(IcecatService.class), mock(CacheManager.class), new ProductTimelineService(),
                seoMetaService, offerFreshnessService,
                new AmazonSearchLinkService(new AmazonSearchLinkProperties(), affiliationService),
                new DatasourceAttributionService(mock(RestClient.class)),
                new ProductFactualSummaryService(offerFreshnessService, repository, new FactualSummaryProperties()),
                duplicateGroupService,
                new MerchantDomainsService(mock(RestClient.class), new MerchantDomainsProperties(),
                        mock(AffiliationPartnerService.class), offerFreshnessService, java.time.Clock.systemUTC()),
                brandPageService,
                new EditionIndexingService(apiProperties, offerFreshnessService, seoMetaService, duplicateGroupService),
                viewService, new ProductNearModelService(repository, viewService),
                new ProductVariantsService(verticals, new VariantsProperties(), offerFreshnessService, repository));
    }

    @Test
    void thePageAndTheFileOfAStoredProductCarryTheDetailOfItsScore_forEachVertical() throws Exception {
        int notApplicable = 0;
        for (Map.Entry<String, List<Product>> entry : STORED.entrySet()) {
            ImpactScoreConfig config = verticals.getConfigById(entry.getKey()).getImpactScoreConfig();
            for (Product stored : entry.getValue()) {
                String label = entry.getKey() + " " + stored.getId();
                double score = stored.ecoscore().getValue();

                // The read of the page: nothing the engine needs is left out
                Product read = repository.getByIdWithoutEmbedding(stored.getId());
                assertThat(read.getScores().keySet()).as("%s: every score", label)
                        .containsExactlyInAnyOrderElementsOf(stored.getScores().keySet());
                assertThat(read.getImpactScoreMeta().getRealCriteria()).as("%s: the criteria known at the batch", label)
                        .containsExactlyInAnyOrderElementsOf(stored.getImpactScoreMeta().getRealCriteria());
                assertThat(read.getImpactScoreMeta().getMethodologyRevision()).isEqualTo(config.getMethodologyRevision());
                assertThat(read.getAttributes().getAll().keySet()).as("%s: attributes.all", label)
                        .containsExactlyInAnyOrderElementsOf(stored.getAttributes().getAll().keySet());

                ProductImpactScoreStatusDto page = service.getProduct(stored.getId(), Set.of("scores"), Edition.FR_FR)
                        .scores().impactScore();
                assertThat(page.status()).as(label).isEqualTo("RATED");
                assertThat(page.criteria()).as("%s: the detail of the score", label).isNotNull();
                assertThat(page.criteria().stream().filter(line -> line.points() != null)
                        .mapToDouble(ProductImpactScoreCriterionDto::points).sum())
                        .as("%s: the points add up to the stored score", label).isCloseTo(score, offset(1e-9));
                assertThat(page.criteria().stream().filter(line -> "known".equals(line.status()))
                        .map(ProductImpactScoreCriterionDto::criterion))
                        .as("%s: the known criteria of the page are those of the batch", label)
                        .containsExactlyInAnyOrderElementsOf(stored.getImpactScoreMeta().getRealCriteria());
                notApplicable += (int) page.criteria().stream().filter(line -> "notApplicable".equals(line.status()))
                        .count();
                assertThat(page.scaleRevision()).isEqualTo(config.getScaleRevision());

                @SuppressWarnings("unchecked")
                Map<String, Object> file = ProductDtoFixtures.MAPPER.readValue(ProductDtoFixtures.MAPPER
                        .writeValueAsString(service.getImpactScoreCalculation(stored.getId(), Edition.FR_FR)), Map.class);
                assertThat(ProductMappingServiceTest.scoreFromFile(file))
                        .as("%s: score computed again from the file", label).isCloseTo(score, offset(1e-9));
            }
        }
        assertThat(notApplicable).as("\"not applicable\" is read on attributes.all: one line per stored rule")
                .isEqualTo((int) STORED.values().stream().mapToLong(products -> products.size() - 1).sum())
                .isPositive();
    }
}
