package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.open4goods.services.referencedatasets.config.yml.EprelModelRule;
import org.open4goods.model.eprel.EprelProduct;
import java.time.ZoneOffset;
import java.time.LocalDate;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.model.resource.Resource;
import org.open4goods.api.services.aggregation.services.realtime.MediaAggregationService;
import org.open4goods.api.services.resource.SourceImageCap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.reference.ReferenceProjectionReport.Outcome;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.BarcodeForensicsService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.Gs1PrefixService;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.SourceAttribution;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.referencedatasets.config.yml.MatchMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.open4goods.api.services.brandsites.BrandSiteReferenceProvider;
import org.open4goods.services.brandsites.model.BrandPageRecord;
import org.open4goods.services.brandsites.model.PageOutcome;
import org.open4goods.services.brandsites.model.PageRow;
import org.open4goods.services.brandsites.service.BrandSiteCatalog;
import org.open4goods.services.brandsites.service.BrandSiteStore;
import org.open4goods.services.referencedatasets.provider.ReferenceDatasetProvider;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.provider.EnergyStarComputersProvider;
import org.open4goods.services.referencedatasets.provider.TcoCertifiedProvider;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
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

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-3308: projection {@code ENRICH_EXISTING} of a reference source onto three products of a real Elasticsearch
 * with the production {@code product-mappings.json}, through the indexation queue, then retraction of a record that
 * disappeared from the source; GOU-3419: the enrichment survives the batch rewrite of the vertical, with the full
 * standard chain. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl api -am -Dit.test=ReferenceProjectionServiceIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ReferenceProjectionServiceIT {

	private static final String SOURCE = TestReferenceProvider.ID;
	private static final String KEPT = "3760123456784";
	private static final String REMOVED = "3760123456791";
	private static final String WITH_OFFER = "3760123456807";
	private static final String UNKNOWN = "3760123456814";

	private static final String BATCHED = "3760123456821";

	static ElasticsearchOperations operations;
	static ProductRepository repository;
	static StandardAggregator aggregator;
	static VerticalsConfigService verticals;
	static BrandService brandService;

	@TempDir
	static Path folder;

	@BeforeAll
	static void connect() {
		ClientConfiguration clientConfiguration = ClientConfiguration.builder()
				.connectedTo(SharedElasticsearchContainer.httpHostAddress())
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
		// No worker: its threads would outlive the class on the cluster shared by the JVM; indexed() writes the queue
		IndexationConfig indexation = new IndexationConfig();
		indexation.setProductWorkers(0);
		indexation.setPartialProductWorkers(0);
		repository = new ProductRepository(indexation, operations);
		IndexOperations index = operations.indexOps(Product.class);
		index.create(index.createSettings(), index.createMapping());

		verticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		aggregator = new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(ReferenceProjectionServiceIT.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER),
				new MediaAggregationService(LoggerFactory.getLogger(ReferenceProjectionServiceIT.class), new SourceImageCap(50))),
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
		// A product as a feed leaves it: an offer with its condition, a category the taxonomy maps to the vertical.
		Product batched = product(BATCHED);
		AggregatedPrice newOffer = new AggregatedPrice();
		newOffer.setDatasourceName("Boulanger");
		newOffer.setUrl("https://boulanger.com/offer");
		newOffer.setOfferName("ACME WM");
		newOffer.setPrice(549.0);
		newOffer.setCurrency(Currency.EUR);
		newOffer.setProductState(ProductCondition.NEW);
		newOffer.setTimeStamp(System.currentTimeMillis());
		batched.getPrice().getOffers().add(newOffer);
		batched.getPrice().setMinPrice(newOffer);
		batched.setOffersCount(1);
		String category = "GROS ELECTROMENAGER>LAVE-LINGE>LAVE-LINGE HUBLOT | LAVE-LINGE HUBLOT";
		batched.getDatasourceCategories().add(category);
		batched.getCategoriesByDatasources().put("Boulanger", category);
		operations.save(List.of(product(KEPT), product(REMOVED), withOffer, batched), IndexCoordinates.of(Product.INDEX_ALIAS));
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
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
		Product kept = indexed(KEPT, p -> p.getSourceAttributions().containsKey(SOURCE));
		assertThat(kept.getSourceAttributions().get(SOURCE).sourceRecordId()).isEqualTo("kept");
		assertThat(kept.getSourceAttributions().get(SOURCE).recordUrl()).isEqualTo("https://example.org/kept");
		assertThat(kept.getAttributes().getAll().get("DURABILITY_INDEX").getSource())
				.extracting(SourcedAttribute::getDataSourcename).containsExactly(SOURCE);
		assertThat(kept.getAttributes().getIndexed().get("DURABILITY_INDEX").getNumericValue()).isEqualTo(7.4);
		assertThat(kept.getSources()).contains(SOURCE);

		// P0-10: a reference source never writes a price nor a category.
		Product withOffer = indexed(WITH_OFFER, p -> p.getSourceAttributions().containsKey(SOURCE));
		assertThat(withOffer.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("darty.com");
		assertThat(withOffer.getOffersCount()).isEqualTo(1);
		assertThat(withOffer.getDatasourceCategories()).containsExactly("LAVE-LINGE");
		assertThat(withOffer.getCategoriesByDatasources()).containsOnlyKeys("darty.com");
		assertThat(withOffer.getVertical()).isEqualTo("washing-machine");
		indexed(REMOVED, p -> p.getSourceAttributions().containsKey(SOURCE));

		provider.records = List.of(TestReferenceProvider.record("kept", KEPT, "washing-machine", "7.4"),
				TestReferenceProvider.record("offer", WITH_OFFER, "washing-machine", "8.0"),
				TestReferenceProvider.record("unknown", UNKNOWN, "washing-machine", "5.0"));
		ReferenceProjectionReport second = service.project(SOURCE, false);

		assertThat(second.getUnchanged()).isEqualTo(2);
		assertThat(second.getImport().getRemoved()).isEqualTo(1);
		assertThat(second.getRetractedProducts()).isEqualTo(1);
		assertThat(second.getOutcomes()).containsExactly(Map.entry(Outcome.PENDING, 1L));
		Product removed = indexed(REMOVED, p -> !p.getSourceAttributions().containsKey(SOURCE));
		assertThat(removed.getSources()).doesNotContain(SOURCE);
		assertThat(removed.getDatasourceCodes()).doesNotContainKey(SOURCE);
		removed.getAttributes().getAll().values().forEach(attribute -> assertThat(attribute.getSource())
				.extracting(SourcedAttribute::getDataSourcename).doesNotContain(SOURCE));
		assertThat(operations.get(KEPT, Product.class, IndexCoordinates.of(Product.INDEX_ALIAS)).getSourceAttributions())
				.containsKey(SOURCE);
	}

	/**
	 * GOU-3419: the vertical batch reads the products of its vertical back from the index, without the synthetic
	 * fragment, runs the full standard chain on them ({@code BatchService.batch}, step "aggregation") and rewrites
	 * them in full. The record attribution and the attribute sourced by the reference source must survive it.
	 */
	@Test
	void enrichmentSurvivesTheBatchRewrite() throws Exception {
		ApiProperties apiProperties = new ApiProperties();
		apiProperties.setRootFolder(folder.resolve("aggregation-logs") + "/");
		BarcodeValidationService barcodes = new BarcodeValidationService();
		Gs1PrefixService gs1 = Mockito.mock(Gs1PrefixService.class);
		AggregationFacadeService facade = new AggregationFacadeService(repository, apiProperties, gs1, verticals,
				barcodes, brandService, Mockito.mock(BlablaService.class), Mockito.mock(IcecatFeatureResolver.class),
				new BarcodeForensicsService(barcodes, gs1), ShippedSourceClasses.RESOLVER);
		TestReferenceProvider provider = new TestReferenceProvider();
		provider.records = List.of(TestReferenceProvider.record("batched", BATCHED, "washing-machine", "6.8"));
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.GTIN_ONLY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(SOURCE, source)),
				new ReferenceSnapshotService(folder.resolve("batch-snapshots")), repository,
				facade.getStandardAggregator(), barcodes, vertical -> UnaryOperator.identity(), null,
				folder.resolve("batch-work"));

		assertThat(service.project(SOURCE, false).getModifiedProducts()).isEqualTo(1);
		indexed(BATCHED, p -> p.getSourceAttributions().containsKey(SOURCE));

		// The batch of the vertical, hours later: read back from the index by a search (the projection write is
		// visible to it once refreshed), aggregated by the standard chain, rewritten in full.
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
		VerticalConfig vertical = verticals.getConfigById("washing-machine");
		Set<Product> loaded;
		try (Stream<Product> products = repository.getProductsMatchingVerticalId(vertical)) {
			loaded = products.filter(p -> Long.valueOf(BATCHED).equals(p.getId())).collect(Collectors.toSet());
		}
		assertThat(loaded).hasSize(1);
		facade.aggregateProducts(vertical, loaded);
		repository.store(loaded);
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();

		Product batched = operations.get(BATCHED, Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));
		assertThat(batched.getSourceAttributions()).containsOnlyKeys(SOURCE);
		assertThat(batched.getSourceAttributions().get(SOURCE).sourceRecordId()).isEqualTo("batched");
		assertThat(batched.getSources()).contains(SOURCE);
		assertThat(batched.getAttributes().getAll().get("DURABILITY_INDEX").getSource())
				.extracting(SourcedAttribute::getDataSourcename).containsExactly(SOURCE);
		assertThat(batched.getAttributes().getIndexed().get("DURABILITY_INDEX").getNumericValue()).isEqualTo(6.8);
		assertThat(batched.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("Boulanger");
		assertThat(batched.getVertical()).isEqualTo("washing-machine");
	}

	/**
	 * GOU-4168: {@code match: FAMILY} on a laptop of the index, read through the adaptive export: the active G10
	 * certificate of HP ProBook 445 G11 is written with the {@code FAMILY} scope, its archived G9 one is not.
	 */
	@Test
	void familyProjectionWritesTheCertificateTheLaptopKeeps() throws Exception {
		String gtin = "3760123456838";
		Product laptop = new Product(Long.valueOf(gtin));
		laptop.setVertical("laptop");
		laptop.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "HP");
		laptop.setOfferNames(Set.of("HP ProBook 445 G11 14\" Ryzen 5 7535U 16 Go 512 Go SSD"));
		operations.save(laptop, IndexCoordinates.of(Product.INDEX_ALIAS));
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
		Path certificates = Files.writeString(folder.resolve("certificates.json"), """
				[{"status": "Archived", "number": "N924040471", "model_name": "HSN-Q39C-4", "sales_name": ["HP ProBook 445 14 inch G11 Notebook PC"], "certified_on": "2024-04-14", "expiry_date": "2026-04-14"},
				 {"status": "Active", "number": "N1026020221", "model_name": "HSN-Q39C-4", "sales_name": ["HP ProBook 445 14 inch G11 Notebook PC"], "certified_on": "2026-02-10", "expiry_date": "2027-04-14"}]
				""");
		TcoCertifiedProvider provider = new TcoCertifiedProvider() {
			@Override
			public List<URI> resolveDownloadUrls() {
				return List.of();
			}

			@Override
			public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
				return super.read(certificates, report);
			}
		};
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.FAMILY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(provider.id(), source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));

		ReferenceProjectionReport report = service.project(provider.id(), false);

		assertThat(report.getOutcomes()).containsOnly(Map.entry(Outcome.MATCHED_FAMILY, 1L),
				Map.entry(Outcome.OUTRANKED, 1L));
		Product projected = indexed(gtin, p -> p.getSourceAttributions().containsKey(provider.id()));
		SourceAttribution attribution = projected.getSourceAttributions().get(provider.id());
		assertThat(attribution.sourceRecordId()).isEqualTo("N1026020221");
		assertThat(attribution.scope()).isEqualTo(SourceAttribution.Scope.FAMILY);
		assertThat(projected.getAttributes().getAll().get(TcoCertifiedProvider.GENERATION).getValue()).isEqualTo("10");
		assertThat(projected.getSources()).contains(provider.id());
	}

	/**
	 * GOU-5644: the generation that an archived notebook certificate gave before the rule (beta of 2026-12-29) is
	 * removed by the next family pass: the record now carries its expiry date only, its content hash changes and the
	 * whole contribution of the source is written again. The laptop keeps the certificate, without generation.
	 */
	@Test
	void archivedNotebookCertificateRemovesTheGenerationAnEarlierPassWrote() throws Exception {
		String gtin = "3760123456876";
		Product laptop = new Product(Long.valueOf(gtin));
		laptop.setVertical("laptop");
		laptop.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "HP");
		laptop.setOfferNames(Set.of("HP EliteBook 640 G11 14\" Core Ultra 5 125U 16 Go 512 Go SSD"));
		operations.save(laptop, IndexCoordinates.of(Product.INDEX_ALIAS));
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
		Path certificates = Files.writeString(folder.resolve("archived-certificates.json"), """
				[{"status": "Archived", "number": "N924040470", "model_name": "HSN-Q38C-4", "sales_name": ["HP EliteBook 640 14 inch G11 Notebook PC"], "certified_on": "2024-04-14", "expiry_date": "2026-04-14"}]
				""");
		boolean[] legacy = {true};
		TcoCertifiedProvider provider = new TcoCertifiedProvider() {
			@Override
			public List<URI> resolveDownloadUrls() {
				return List.of();
			}

			/** First pass: the record as the provider wrote it before GOU-5644, with the generation. */
			@Override
			public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
				Stream<ReferenceRecord> records = super.read(certificates, report);
				return !legacy[0] ? records : records.map(r -> {
					Map<String, String> attributes = new HashMap<>(r.attributes());
					attributes.put(TcoCertifiedProvider.GENERATION, "9");
					return new ReferenceRecord(r.sourceRecordId(), r.gtins(), r.brand(), r.models(), r.category(),
							attributes, r.payload(), r.recordUrl(), r.sourceUpdatedAt(), r.state());
				});
			}
		};
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.FAMILY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(provider.id(), source)),
				new ReferenceSnapshotService(folder.resolve("archived-snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));

		service.project(provider.id(), false);
		Product before = indexed(gtin, p -> p.getSourceAttributions().containsKey(provider.id()));
		assertThat(before.getAttributes().getAll().get(TcoCertifiedProvider.GENERATION).getValue()).isEqualTo("9");

		legacy[0] = false;
		ReferenceProjectionReport report = service.project(provider.id(), false);

		assertThat(report.getOutcomes()).containsOnly(Map.entry(Outcome.MATCHED_FAMILY, 1L));
		Product after = indexed(gtin, p -> !p.getAttributes().getAll().containsKey(TcoCertifiedProvider.GENERATION));
		assertThat(after.getSourceAttributions().get(provider.id()).sourceRecordId()).isEqualTo("N924040470");
		assertThat(after.getAttributes().getAll().get(TcoCertifiedProvider.VALID_UNTIL).getValue())
				.isEqualTo("2026-04-14");
		assertThat(after.getAttributes().getIndexed()).doesNotContainKey("TCO_CERTIFIED");
		assertThat(after.getSources()).contains(provider.id());
	}

	/**
	 * GOU-5621: the EPREL model rule of the monitors, read through the adaptive export: the iiyama monitor named by an
	 * active certificate takes it, a monitor placed on the market in 2023 that no certificate names is not certified, a
	 * monitor placed in 2021 gets nothing.
	 */
	@Test
	void eprelModelProjectionReadsTheEprelModelAndDateOfTheIndex() throws Exception {
		String certified = "3760123456845";
		String absent = "3760123456852";
		String old = "3760123456869";
		operations.save(List.of(monitor(certified, "IIYAMA CORPORATION", "T2754MSC-B2AG", 2025),
				monitor(absent, "AOC", "Q27B3MA", 2023), monitor(old, "AOC", "Q27P2Q", 2021)),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
		Path certificates = Files.writeString(folder.resolve("display-certificates.json"), """
				[{"status": "Active", "number": "D1025070176", "model_name": "PLT2754M", "sales_name": ["ProLite T2754MSC-B2AG"], "certified_on": "2025-07-15", "expiry_date": "2027-07-15"}]
				""");
		TcoCertifiedProvider provider = new TcoCertifiedProvider() {
			@Override
			public List<URI> resolveDownloadUrls() {
				return List.of();
			}

			@Override
			public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
				return super.read(certificates, report);
			}
		};
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.FAMILY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		EprelModelRule rule = new EprelModelRule();
		rule.setAbsentFromYear(2022);
		source.setEprelModel(Map.of("monitor", rule));
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(provider.id(), source)),
				new ReferenceSnapshotService(folder.resolve("display-snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));

		ReferenceProjectionReport report = service.project(provider.id(), false);

		assertThat(report.getOutcomes()).containsOnly(Map.entry(Outcome.MATCHED_EPREL_MODEL, 1L));
		assertThat(report.getNotCertified()).isEqualTo(1);
		Product iiyama = indexed(certified, p -> p.getSourceAttributions().containsKey(provider.id()));
		assertThat(iiyama.getSourceAttributions().get(provider.id()).sourceRecordId()).isEqualTo("D1025070176");
		Product notCertified = indexed(absent, p -> p.getSourceAttributions().containsKey(provider.id()));
		assertThat(notCertified.getSourceAttributions().get(provider.id()).sourceRecordId())
				.isEqualTo(TcoCertifiedProvider.ABSENCE_RECORD_ID);
		Product before2022 = operations.get(old, Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));
		assertThat(before2022.getSourceAttributions()).doesNotContainKey(provider.id());
	}

	private static Product monitor(String gtin, String supplier, String model, int year) {
		Product product = new Product(Long.valueOf(gtin));
		product.setVertical("monitor");
		EprelProduct eprel = new EprelProduct();
		eprel.setSupplierOrTrademark(supplier);
		eprel.setModelIdentifier(model);
		Long seconds = LocalDate.of(year, 3, 1).atStartOfDay(ZoneOffset.UTC).toEpochSecond();
		eprel.setOnMarketStartDate(seconds);
		eprel.setOnMarketFirstStartDate(seconds);
		product.setEprelDatas(eprel);
		return product;
	}

	/**
	 * GOU-4181: ENERGY STAR rows {@code X1605V} (15.4) and {@code X1605VAP} (13.4) on three laptops of the index. The
	 * {@code X1605VAP} gets 13.4 with the {@code FAMILY} scope; the {@code X1605VA} and the {@code X1605V}, which may
	 * be {@code X1605VAP}, get nothing.
	 */
	@Test
	void energyStarFamilyProjectionWritesTheTecTheFullCodeDecides() throws Exception {
		List<Product> laptops = ReferenceProjectionEnergyStarTest.laptops();
		for (Product laptop : laptops) {
			operations.save(laptop, IndexCoordinates.of(Product.INDEX_ALIAS));
		}
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
		Path rows = Files.writeString(folder.resolve("computers.json"), ReferenceProjectionEnergyStarTest.ROWS);
		EnergyStarComputersProvider provider = new EnergyStarComputersProvider() {
			@Override
			public List<URI> resolveDownloadUrls() {
				return List.of();
			}

			@Override
			public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
				return super.read(rows, report);
			}
		};
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.FAMILY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(provider.id(), source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));

		ReferenceProjectionReport report = service.project(provider.id(), false);

		assertThat(report.getOutcomes()).containsOnly(Map.entry(Outcome.MATCHED_FAMILY, 1L),
				Map.entry(Outcome.OUTRANKED, 1L));
		assertThat(report.getFamilyConflicts()).isEqualTo(2);
		Product vap = indexed(String.valueOf(laptops.get(0).getId()),
				p -> p.getSourceAttributions().containsKey(provider.id()));
		SourceAttribution attribution = vap.getSourceAttributions().get(provider.id());
		assertThat(attribution.sourceRecordId()).isEqualTo("4517949");
		assertThat(attribution.scope()).isEqualTo(SourceAttribution.Scope.FAMILY);
		assertThat(vap.getAttributes().getAll().get(EnergyStarComputersProvider.TEC).getValue()).isEqualTo("13.4");
		// GOU-4171: the specification version that the laptop matrix reads as ENERGY_STAR_CERTIFIED
		assertThat(vap.getAttributes().getAll().get(EnergyStarComputersProvider.SPEC_VERSION).getValue()).isEqualTo("9");
		for (Product other : laptops.subList(1, 3)) {
			Product read = operations.get(String.valueOf(other.getId()), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));
			assertThat(read.getSourceAttributions()).doesNotContainKey(provider.id());
			assertThat(read.getAttributes().getAll()).doesNotContainKeys(EnergyStarComputersProvider.TEC,
					EnergyStarComputersProvider.SPEC_VERSION);
		}
	}

	/**
	 * GOU-5535 (ADR 0028, section 5), with the real source of the brands and their store on disk: a product of one brand
	 * is not taken by the other (QA note 2), disabling a brand removes its values only, and enabling it again restores
	 * them from the untouched store (QA note 3).
	 */
	@Test
	void aBrandNeverTouchesTheValuesOfAnotherAndComesBackFromItsStore() throws Exception {
		String shared = "4242005321537";
		String boschOnly = "4242005498581";
		String merchantImage = "https://shop.example/1.jpg";
		String boschImage = "https://media3.bsh-group.com/BO2.webp";
		Product withMerchantImage = brandProduct(boschOnly);
		Resource merchant = new Resource(merchantImage);
		merchant.setDatasourceName("shop.example");
		withMerchantImage.getResources().add(merchant);
		operations.save(List.of(brandProduct(shared), withMerchantImage), IndexCoordinates.of(Product.INDEX_ALIAS));
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
		BrandSiteStore store = new BrandSiteStore(folder.resolve("brand-sites"));
		store.save("smeg", brandPage("https://www.smeg.com/fr/produits/SM1", "SM1", shared,
				List.of(), new PageRow("Poids net", "61.000 kg"), new PageRow("Niveau sonore", "35 dB(A)")));
		store.save("bosch", brandPage("https://www.bosch-home.fr/fr/product/BO1", "BO1", shared,
				List.of("https://media3.bsh-group.com/BO1.webp"), new PageRow("Poids net", "50 kg")));
		store.save("bosch", brandPage("https://www.bosch-home.fr/fr/product/BO2", "BO2", boschOnly,
				List.of(boschImage), new PageRow("Poids net", "33.8 kg"), new PageRow("Niveau sonore", "36 dB(A) re 1 pW")));
		ReferenceProjectionService enabled = brandService(store, true);

		assertThat(enabled.project("brand-smeg", false).getOutcomes()).containsOnly(Map.entry(Outcome.MATCHED_GTIN, 1L));
		indexed(shared, p -> p.getSourceAttributions().containsKey("manufacturer"));
		ReferenceProjectionReport bosch = enabled.project("brand-bosch", false);

		assertThat(bosch.getOutcomes()).containsOnly(Map.entry(Outcome.AMBIGUOUS, 1L), Map.entry(Outcome.MATCHED_GTIN, 1L));
		assertThat(bosch.getModifiedProducts()).isEqualTo(1);
		Product boschBefore = indexed(boschOnly, p -> p.getSourceAttributions().containsKey("manufacturer"));
		Product smegBefore = indexed(shared, p -> "smeg:SM1".equals(p.getSourceAttributions().get("manufacturer").sourceRecordId()));
		assertThat(values(smegBefore)).containsEntry("WEIGHT", "61").containsEntry("NOISE_LEVEL", "35");
		assertThat(values(boschBefore)).containsEntry("WEIGHT", "33.8").containsEntry("NOISE_LEVEL", "36");
		// GOU-5536: the images follow the record, and the product of another brand gets none
		assertThat(images(boschBefore)).containsExactlyInAnyOrder("manufacturer " + boschImage, "shop.example " + merchantImage);
		assertThat(images(smegBefore)).isEmpty();
		Map<Path, String> stored = files(store.folder());

		ReferenceProjectionService disabled = brandService(store, false);
		assertThat(disabled.sourcesToRetract()).containsExactly("brand-bosch");
		// Elasticsearch refuses the write: the values are still there, and the next pass removes them
		ReferenceProjectionReport refused = projectWhileIndexing(disabled, "brand-bosch", false);
		assertThat(refused.getError()).contains("not confirmed");
		assertThat(values(indexed(boschOnly, p -> p.getSourceAttributions().containsKey("manufacturer"))))
				.isEqualTo(values(boschBefore));
		assertThat(disabled.sourcesToRetract()).containsExactly("brand-bosch");
		ReferenceProjectionReport removal = projectWhileIndexing(disabled, "brand-bosch", true);
		assertThat(removal.getError()).isNull();
		assertThat(removal.getRetractedProducts()).isEqualTo(1);

		Product boschRemoved = indexed(boschOnly, p -> p.getSourceAttributions().isEmpty());
		assertThat(boschRemoved.getSources()).doesNotContain("manufacturer");
		assertThat(values(boschRemoved)).doesNotContainKeys("WEIGHT", "NOISE_LEVEL");
		assertThat(boschRemoved.getAttributes().getAll()).isEmpty();
		assertThat(images(boschRemoved)).containsExactly("shop.example " + merchantImage);
		Product smegAfter = indexed(shared, p -> p.getSourceAttributions().containsKey("manufacturer"));
		assertThat(values(smegAfter)).isEqualTo(values(smegBefore));
		assertThat(smegAfter.getLastChange()).isEqualTo(smegBefore.getLastChange());
		assertThat(disabled.sourcesToRetract()).isEmpty();
		assertThat(files(store.folder())).isEqualTo(stored);

		ReferenceProjectionReport again = brandService(store, true).project("brand-bosch", false);

		assertThat(again.getOutcomes()).containsOnly(Map.entry(Outcome.AMBIGUOUS, 1L), Map.entry(Outcome.MATCHED_GTIN, 1L));
		Product boschAgain = indexed(boschOnly, p -> p.getSourceAttributions().containsKey("manufacturer"));
		assertThat(values(boschAgain)).isEqualTo(values(boschBefore));
		assertThat(images(boschAgain)).isEqualTo(images(boschBefore));
		assertThat(boschAgain.getSourceAttributions()).isEqualTo(boschBefore.getSourceAttributions());
		assertThat(files(store.folder())).isEqualTo(stored);

		// A page whose file cannot be read is not a page gone: its values stay
		Files.writeString(store.folder().resolve("bosch/BO2.json"), "{ cut");
		ReferenceProjectionReport unreadable = brandService(store, true).project("brand-bosch", false);
		assertThat(unreadable.getImport().getUnreadable()).containsExactly("bosch:BO2");
		assertThat(unreadable.getRetractedProducts()).isZero();
		assertThat(values(indexed(boschOnly, p -> p.getSourceAttributions().containsKey("manufacturer"))))
				.isEqualTo(values(boschBefore));
	}

	/** Runs a pass that waits for its writes, with this thread as the indexation worker; it may refuse every write. */
	private static ReferenceProjectionReport projectWhileIndexing(ReferenceProjectionService service, String sourceId,
			boolean accepted) throws Exception {
		CompletableFuture<ReferenceProjectionReport> pass = CompletableFuture
				.supplyAsync(() -> service.project(sourceId, false));
		while (!pass.isDone()) {
			var queued = repository.getFullProductQueue().take(Integer.MAX_VALUE, 50);
			if (queued != null) {
				if (accepted) {
					repository.store(queued.items());
				}
				repository.getFullProductQueue().done(queued, accepted ? 0 : queued.items().size());
			}
		}
		return pass.get();
	}

	/** Both brands on one snapshot folder; {@code brand-smeg} stays enabled. */
	private static ReferenceProjectionService brandService(BrandSiteStore store, boolean boschEnabled) {
		BrandSiteCatalog catalog = BrandSiteCatalog.load();
		AttributeRealtimeAggregationService attributes = new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(ReferenceProjectionServiceIT.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
		List<ReferenceDatasetProvider> providers = List.of("bosch", "smeg").stream()
				.<ReferenceDatasetProvider>map(brand -> new BrandSiteReferenceProvider(brand, catalog.sites(brand), store,
						verticals::getConfigById, attributes, url -> true)).toList();
		Map<String, ReferenceSourceProperties> sources = new HashMap<>();
		for (String brand : List.of("bosch", "smeg")) {
			ReferenceSourceProperties source = new ReferenceSourceProperties();
			source.setEnabled("smeg".equals(brand) || boschEnabled);
			source.setProjection(ProjectionMode.ENRICH_EXISTING);
			source.setMatch(MatchMode.GTIN_ONLY);
			source.setProject(List.of(ProjectionPart.ATTRIBUTES, ProjectionPart.RESOURCES));
			sources.put("brand-" + brand, source);
		}
		return new ReferenceProjectionService(providers, new ReferenceDatasetsProperties(sources),
				new ReferenceSnapshotService(folder.resolve("brand-snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("brand-work"));
	}

	private static Product brandProduct(String gtin) {
		Product product = new Product(Long.valueOf(gtin));
		product.setVertical("refrigerator");
		return product;
	}

	private static BrandPageRecord brandPage(String url, String reference, String gtin, List<String> images,
			PageRow... rows) {
		Instant readAt = Instant.parse("2026-12-29T08:00:00Z");
		return new BrandPageRecord(url, url, reference, gtin, null, "refrigerator", List.of(rows), images, readAt, readAt,
				"hash", PageOutcome.PRODUCT, 200);
	}

	private static Set<String> images(Product product) {
		return product.getResources().stream().map(r -> r.getDatasourceName() + " " + r.getUrl()).collect(Collectors.toSet());
	}

	private static Map<String, String> values(Product product) {
		return product.getAttributes().getIndexed().entrySet().stream()
				.collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().getValue()));
	}

	private static Map<Path, String> files(Path root) throws IOException {
		Map<Path, String> files = new HashMap<>();
		try (Stream<Path> paths = Files.walk(root)) {
			for (Path file : paths.filter(Files::isRegularFile).toList()) {
				files.put(file, Files.getLastModifiedTime(file) + Files.readString(file));
			}
		}
		return files;
	}

	/** Writes the indexation queue as its worker does, in order, then reads the product in the expected state. */
	private static Product indexed(String gtin, Predicate<Product> condition) throws InterruptedException {
		var queued = repository.getFullProductQueue().take(Integer.MAX_VALUE, 0);
		if (queued != null) {
			repository.store(queued.items());
			repository.getFullProductQueue().done(queued, 0);
		}
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
		Product product = operations.get(gtin, Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));
		if (product == null || !condition.test(product)) {
			throw new AssertionError("Product " + gtin + " not indexed as expected: " + product);
		}
		return product;
	}
}
