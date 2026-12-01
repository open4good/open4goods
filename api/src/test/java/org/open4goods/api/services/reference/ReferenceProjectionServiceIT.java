package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.reference.ReferenceProjectionReport.Outcome;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.referencedatasets.config.yml.MatchMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-3308: projection {@code ENRICH_EXISTING} of a reference source onto three products of a real Elasticsearch
 * with the production {@code product-mappings.json}, through the indexation queue, then retraction of a record that
 * disappeared from the source. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl api -Dit.test=ReferenceProjectionServiceIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ReferenceProjectionServiceIT {

	private static final String SOURCE = TestReferenceProvider.ID;
	private static final String KEPT = "3760123456784";
	private static final String REMOVED = "3760123456791";
	private static final String WITH_OFFER = "3760123456807";
	private static final String UNKNOWN = "3760123456814";

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	static ElasticsearchOperations operations;
	static ProductRepository repository;
	static StandardAggregator aggregator;

	@TempDir
	static Path folder;

	@BeforeAll
	static void connect() {
		ClientConfiguration clientConfiguration = ClientConfiguration.builder()
				.connectedTo(ELASTICSEARCH.getHttpHostAddress())
				.build();
		ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
		// The converter as Spring Boot builds it.
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		operations = new ElasticsearchTemplate(client, converter);
		IndexationConfig indexation = new IndexationConfig();
		indexation.setPauseDuration(100);
		repository = new ProductRepository(indexation, operations);
		IndexOperations index = operations.indexOps(Product.class);
		index.create(index.createSettings(), index.createMapping());

		VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		aggregator = new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(ReferenceProjectionServiceIT.class), Mockito.mock(IcecatFeatureResolver.class))),
				verticals);

		Product withOffer = product(WITH_OFFER);
		AggregatedPrice offer = new AggregatedPrice();
		offer.setDatasourceName("darty.com");
		offer.setUrl("https://darty.com/offer");
		offer.setOfferName("ACME WM");
		offer.setPrice(499.0);
		offer.setCurrency(Currency.EUR);
		offer.setTimeStamp(System.currentTimeMillis());
		withOffer.getPrice().getOffers().add(offer);
		withOffer.getPrice().setMinPrice(offer);
		withOffer.setOffersCount(1);
		withOffer.getDatasourceCategories().add("LAVE-LINGE");
		withOffer.getCategoriesByDatasources().put("darty.com", "LAVE-LINGE");
		operations.save(List.of(product(KEPT), product(REMOVED), withOffer), ProductRepository.CURRENT_INDEX);
		operations.indexOps(ProductRepository.CURRENT_INDEX).refresh();
	}

	private static Product product(String gtin) {
		Product product = new Product(Long.valueOf(gtin));
		product.setVertical("washing-machine");
		return product;
	}

	@Test
	void projectsExistingProductsThenRetractsADisappearedRecord() throws Exception {
		TestReferenceProvider provider = new TestReferenceProvider();
		provider.records = List.of(TestReferenceProvider.record("kept", KEPT, "washing-machine", "7.4"),
				TestReferenceProvider.record("removed", REMOVED, "washing-machine", "6.1"),
				TestReferenceProvider.record("offer", WITH_OFFER, "washing-machine", "8.0"),
				TestReferenceProvider.record("unknown", UNKNOWN, "washing-machine", "5.0"));
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.GTIN_ONLY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		// The second pass reads 3 rows of 4: below the default guard of 0.8, which would stop it.
		source.setMinRowsRatio(0.5);
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(SOURCE, source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));

		ReferenceProjectionReport first = service.project(SOURCE, false);

		assertThat(first.getOutcomes()).containsEntry(Outcome.MATCHED_GTIN, 3L).containsEntry(Outcome.PENDING, 1L);
		assertThat(first.getModifiedProducts()).isEqualTo(3);
		Product kept = awaitIndexed(KEPT, p -> p.getSourceAttributions().containsKey(SOURCE));
		assertThat(kept.getSourceAttributions().get(SOURCE).sourceRecordId()).isEqualTo("kept");
		assertThat(kept.getSourceAttributions().get(SOURCE).recordUrl()).isEqualTo("https://example.org/kept");
		assertThat(kept.getAttributes().getAll().get("DURABILITY_INDEX").getSource())
				.extracting(SourcedAttribute::getDataSourcename).containsExactly(SOURCE);
		assertThat(kept.getAttributes().getIndexed().get("DURABILITY_INDEX").getNumericValue()).isEqualTo(7.4);
		assertThat(kept.getSources()).contains(SOURCE);

		// P0-10: a reference source never writes a price nor a category.
		Product withOffer = awaitIndexed(WITH_OFFER, p -> p.getSourceAttributions().containsKey(SOURCE));
		assertThat(withOffer.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("darty.com");
		assertThat(withOffer.getOffersCount()).isEqualTo(1);
		assertThat(withOffer.getDatasourceCategories()).containsExactly("LAVE-LINGE");
		assertThat(withOffer.getCategoriesByDatasources()).containsOnlyKeys("darty.com");
		assertThat(withOffer.getVertical()).isEqualTo("washing-machine");
		awaitIndexed(REMOVED, p -> p.getSourceAttributions().containsKey(SOURCE));

		provider.records = List.of(TestReferenceProvider.record("kept", KEPT, "washing-machine", "7.4"),
				TestReferenceProvider.record("offer", WITH_OFFER, "washing-machine", "8.0"),
				TestReferenceProvider.record("unknown", UNKNOWN, "washing-machine", "5.0"));
		ReferenceProjectionReport second = service.project(SOURCE, false);

		assertThat(second.getUnchanged()).isEqualTo(2);
		assertThat(second.getImport().getRemoved()).isEqualTo(1);
		assertThat(second.getRetractedProducts()).isEqualTo(1);
		assertThat(second.getOutcomes()).containsExactly(Map.entry(Outcome.PENDING, 1L));
		Product removed = awaitIndexed(REMOVED, p -> !p.getSourceAttributions().containsKey(SOURCE));
		assertThat(removed.getSources()).doesNotContain(SOURCE);
		assertThat(removed.getDatasourceCodes()).doesNotContainKey(SOURCE);
		removed.getAttributes().getAll().values().forEach(attribute -> assertThat(attribute.getSource())
				.extracting(SourcedAttribute::getDataSourcename).doesNotContain(SOURCE));
		assertThat(operations.get(KEPT, Product.class, ProductRepository.CURRENT_INDEX).getSourceAttributions())
				.containsKey(SOURCE);
	}

	/** Reads the product until the indexation queue wrote the expected state (30 s at most). */
	private static Product awaitIndexed(String gtin, Predicate<Product> condition) throws InterruptedException {
		Product product = null;
		for (int i = 0; i < 150; i++) {
			operations.indexOps(ProductRepository.CURRENT_INDEX).refresh();
			product = operations.get(gtin, Product.class, ProductRepository.CURRENT_INDEX);
			if (product != null && condition.test(product)) {
				return product;
			}
			Thread.sleep(200);
		}
		throw new AssertionError("Product " + gtin + " not indexed as expected: " + product);
	}
}
