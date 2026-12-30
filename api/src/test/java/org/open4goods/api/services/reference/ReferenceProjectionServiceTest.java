package org.open4goods.api.services.reference;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.function.UnaryOperator;

import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.api.services.aggregation.services.realtime.MediaAggregationService;
import org.open4goods.api.services.resource.SourceImageCap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.reference.ReferenceProjectionReport.Outcome;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.services.referencedatasets.provider.ReferenceDatasetProvider;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.services.referencedatasets.config.yml.MatchMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.open4goods.services.referencedatasets.model.EntryState;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronTrigger;

/**
 * GOU-3308: the projection skips unchanged records, keeps unknown products pending, writes attributes only, and
 * refuses what this lot does not allow. Elasticsearch is covered by {@code ReferenceProjectionServiceIT}.
 */
class ReferenceProjectionServiceTest {

	private static final String GTIN = "3760123456784";

	@TempDir
	Path folder;

	private final Map<Long, Product> index = new HashMap<>();
	private final TestReferenceProvider provider = new TestReferenceProvider();
	private ProductRepository repository;
	private StandardAggregator aggregator;

	@BeforeEach
	void setUp() {
		repository = mock(ProductRepository.class);
		aggregator = mock(StandardAggregator.class);
		when(repository.multiGetForAggregation(anyCollection())).thenAnswer(invocation -> {
			Map<Long, Product> found = new HashMap<>();
			for (Object id : invocation.getArgument(0, Collection.class)) {
				if (index.containsKey(id)) {
					found.put((Long) id, index.get(id));
				}
			}
			return new AggregationLookup(found, Set.of());
		});
		provider.records = List.of(TestReferenceProvider.record("line-1", GTIN, "washing-machine", "7.4"));
	}

	private ReferenceProjectionService service(ReferenceSourceProperties source) {
		return new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(TestReferenceProvider.ID, source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));
	}

	private static ReferenceSourceProperties source() {
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.GTIN_ONLY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		return source;
	}

	private static Product product(String gtin, String vertical) {
		Product product = new Product(Long.valueOf(gtin));
		product.setVertical(vertical);
		return product;
	}

	@Test
	void unchangedProjectedRecordIsNeitherReadNorWritten() throws Exception {
		index.put(Long.valueOf(GTIN), product(GTIN, "washing-machine"));
		ReferenceProjectionService service = service(source());

		ReferenceProjectionReport first = service.project(TestReferenceProvider.ID, false);
		ReferenceProjectionReport second = service.project(TestReferenceProvider.ID, false);

		assertThat(first.getOutcomes()).containsEntry(Outcome.MATCHED_GTIN, 1L);
		assertThat(first.getModifiedProducts()).isEqualTo(1);
		assertThat(second.getUnchanged()).isEqualTo(1);
		assertThat(second.getOutcomes()).isEmpty();
		assertThat(second.getModifiedProducts()).isZero();
		verify(repository, times(1)).multiGetForAggregation(anyCollection());
		verify(repository, times(1)).addToFullindexationQueue(anyCollection());
		verify(aggregator, times(1)).onDatafragment(any(DataFragment.class), any(Product.class));
	}

	@Test
	void unknownProductStaysPendingAndIsRetried() throws Exception {
		ReferenceProjectionService service = service(source());

		ReferenceProjectionReport first = service.project(TestReferenceProvider.ID, false);

		assertThat(first.getOutcomes()).containsExactly(Map.entry(Outcome.PENDING, 1L));
		assertThat(first.getByVertical()).containsOnlyKeys("washing-machine");
		assertThat(new ReferenceSnapshotService(folder.resolve("snapshots")).load(TestReferenceProvider.ID)
				.orElseThrow().entries().get("line-1").state()).isEqualTo(EntryState.PENDING);
		verify(repository, never()).addToFullindexationQueue(anyCollection());

		index.put(Long.valueOf(GTIN), product(GTIN, "washing-machine"));
		ReferenceProjectionReport second = service.project(TestReferenceProvider.ID, false);

		assertThat(second.getOutcomes()).containsExactly(Map.entry(Outcome.MATCHED_GTIN, 1L));
		assertThat(new ReferenceSnapshotService(folder.resolve("snapshots")).load(TestReferenceProvider.ID)
				.orElseThrow().entries().get("line-1").state()).isEqualTo(EntryState.PROJECTED);
	}

	@Test
	void categoryConflictIsRejectedAndKeptPending() {
		index.put(Long.valueOf(GTIN), product(GTIN, "tv"));

		ReferenceProjectionReport report = service(source()).project(TestReferenceProvider.ID, false);

		assertThat(report.getOutcomes()).containsExactly(Map.entry(Outcome.CATEGORY_CONFLICT, 1L));
		verifyNoInteractions(aggregator);
	}

	@Test
	void productWithoutVerticalIsProjectedAndCountedInconsistent() {
		index.put(Long.valueOf(GTIN), product(GTIN, null));

		ReferenceProjectionReport report = service(source()).project(TestReferenceProvider.ID, true);

		assertThat(report.getOutcomes()).containsExactly(Map.entry(Outcome.MATCHED_GTIN, 1L));
		assertThat(report.getInconsistentVertical()).isEqualTo(1);
		verify(repository, never()).addToFullindexationQueue(anyCollection());
	}

	/**
	 * GOU-4166: a record that no longer emits an attribute takes the stale value of its source off the product,
	 * and the value of another source wins again; an attribute still emitted is updated without a second source
	 * entry. Real attribute chain on the tv vertical, as {@code 8055776237671} on the beta.
	 */
	@Test
	void reprojectedRecordReplacesThePreviousContributionOfItsSource() throws Exception {
		String spareParts = "MINAVAILABILITYSPAREPARTSYEARS";
		StandardAggregator realAggregator = realAggregator();
		Product product = product(GTIN, "tv");
		DataFragment eprel = new DataFragment();
		eprel.setDatasourceName("eprel");
		eprel.setDatasourceConfigName("eprel");
		eprel.addReferentielAttribute(ReferentielKey.GTIN, GTIN);
		eprel.addAttribute(spareParts, "7", SourcedAttribute.UNDETERMINED_LANGUAGE, null);
		realAggregator.onDatafragment(eprel, product);
		index.put(Long.valueOf(GTIN), product);
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(TestReferenceProvider.ID, source())),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, realAggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));

		provider.records = List.of(tvRecord(Map.of("DURABILITY_INDEX", "6.2", spareParts, "11")));
		service.project(TestReferenceProvider.ID, false);

		assertThat(sources(product, spareParts)).containsExactlyInAnyOrder(TestReferenceProvider.ID, "eprel");

		provider.records = List.of(tvRecord(Map.of("DURABILITY_INDEX", "6.8")));
		ReferenceProjectionReport second = service.project(TestReferenceProvider.ID, false);

		assertThat(second.getOutcomes()).containsExactly(Map.entry(Outcome.MATCHED_GTIN, 1L));
		IndexedAttribute minimum = product.getAttributes().getIndexed().get(spareParts);
		assertThat(minimum.getNumericValue()).isEqualTo(7.0);
		assertThat(minimum.getSource()).extracting(SourcedAttribute::getDataSourcename).containsExactly("eprel");
		assertThat(sources(product, spareParts)).containsExactly("eprel");
		IndexedAttribute durability = product.getAttributes().getIndexed().get("DURABILITY_INDEX");
		assertThat(durability.getNumericValue()).isEqualTo(6.8);
		assertThat(durability.getSource()).extracting(SourcedAttribute::getDataSourcename)
				.containsExactly(TestReferenceProvider.ID);
		assertThat(product.getSourceAttributions()).containsKey(TestReferenceProvider.ID);
		assertThat(product.getDatasourceCodes()).containsKey(TestReferenceProvider.ID);
	}

	/**
	 * QA note 1 of GOU-5535: the settings, the snapshot and the report of a brand are those of {@code brand-smeg},
	 * everything written on the product is named {@code manufacturer}, dated by the reading of the page. A source that
	 * names no datasource keeps writing under its identifier.
	 */
	@Test
	void aBrandWritesUnderTheSharedDatasourceNameAndKeepsItsOwnSnapshot() throws Exception {
		StandardAggregator realAggregator = realAggregator();
		index.put(Long.valueOf(GTIN), product(GTIN, "tv"));
		provider.records = List.of(tvRecord(Map.of("DURABILITY_INDEX", "6.2")));
		TestBrandProvider smeg = new TestBrandProvider("smeg");
		Instant readAt = Instant.parse("2026-12-29T08:00:00Z");
		smeg.records = List.of(brandRecord("smeg", Map.of("WEIGHT", "12 kg"), readAt));
		ReferenceProjectionService service = service(realAggregator, Map.of(TestReferenceProvider.ID, source(),
				"brand-smeg", source()), smeg);

		service.project(TestReferenceProvider.ID, false);
		ReferenceProjectionReport report = service.project("brand-smeg", false);

		Product product = index.get(Long.valueOf(GTIN));
		assertThat(report.getSourceId()).isEqualTo("brand-smeg");
		assertThat(folder.resolve("snapshots/brand-smeg.json")).exists();
		assertThat(product.getSourceAttributions()).containsOnlyKeys(TestReferenceProvider.ID, "manufacturer");
		assertThat(product.getDatasourceCodes()).containsOnlyKeys(TestReferenceProvider.ID, "manufacturer");
		assertThat(product.getSourceAttributions().get("manufacturer").sourceRecordId()).isEqualTo("smeg:REF1");
		assertThat(product.getSourceAttributions().get("manufacturer").retrievedAt()).isEqualTo(readAt.toEpochMilli());
		assertThat(product.getSourceAttributions().get("manufacturer").sourceUpdatedAt()).isNull();
		assertThat(sources(product, "WEIGHT")).containsExactly("manufacturer");
		assertThat(sources(product, "DURABILITY_INDEX")).containsExactly(TestReferenceProvider.ID);
		ValueProvenance provenance = product.getAttributes().getIndexed().get("WEIGHT").getProvenance();
		assertThat(provenance.sourceClass()).isEqualTo("MANUFACTURER");
		assertThat(provenance.date()).isEqualTo(readAt.toEpochMilli());
	}

	/**
	 * GOU-5536: an image still listed keeps its analysis and stays the cover when the page is written again, an image no
	 * longer listed leaves, and an address a merchant gave first stays to the merchant. Without {@code resources}, the
	 * next pass removes them.
	 */
	@Test
	void aRecordWrittenAgainKeepsTheAnalysisOfItsImages() throws Exception {
		String merchantUrl = "https://media.example/shared.webp";
		Product product = product(GTIN, "tv");
		Resource merchant = new Resource(merchantUrl);
		merchant.setDatasourceName("shop.example");
		merchant.setTags(Set.of("merchant"));
		product.getResources().add(merchant);
		index.put(Long.valueOf(GTIN), product);
		TestBrandProvider bosch = new TestBrandProvider("bosch");
		ReferenceSourceProperties settings = source();
		settings.setProject(List.of(ProjectionPart.ATTRIBUTES, ProjectionPart.RESOURCES));
		ReferenceProjectionService service = service(realAggregator(), Map.of("brand-bosch", settings), bosch);
		List<String> images = List.of("https://media.example/1.webp", "https://media.example/2.webp", merchantUrl);
		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "12 kg"), images));
		service.project("brand-bosch", false);
		Resource first = brandImages(product).get("https://media.example/1.webp");
		assertThat(brandImages(product)).containsOnlyKeys(images.get(0), images.get(1));
		assertThat(first.getTags()).containsExactly(ReferenceProjectionService.BRAND_IMAGE_RANK_TAG + "0");
		assertThat(first.getHardTags()).isEmpty();
		assertThat(merchant.getTags()).containsExactly("merchant");
		first.setProcessed(true);
		first.setResourceType(ResourceType.IMAGE);
		first.setImageInfo(new ImageInfo());
		first.getImageInfo().setAddedText(false);
		product.setCoverImagePath(first.path());

		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "13 kg"), images.subList(0, 1)));
		service.project("brand-bosch", false);

		assertThat(product.getAttributes().getIndexed().get("WEIGHT").getValue()).isEqualTo("13");
		assertThat(brandImages(product)).containsOnlyKeys(images.get(0));
		assertThat(brandImages(product).get(images.get(0)).getImageInfo().getAddedText()).isFalse();
		assertThat(brandImages(product).get(images.get(0)).isProcessed()).isTrue();
		assertThat(product.getCoverImagePath()).isEqualTo(first.path());

		// The images are no longer projected: the provider lists none
		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "13 kg"), List.of()));
		service.project("brand-bosch", false);
		assertThat(product.getResources()).containsExactly(merchant);
		assertThat(product.getCoverImagePath()).isNull();
	}

	/**
	 * GOU-5536: without {@code resources} a page that gave images only gives no record any more. Many of them stop the
	 * pass on the row guard, which writes nothing; a disabled brand does not go through the guard.
	 */
	@Test
	void theImagesOfPagesWithoutValueLeaveWithTheBrandWhateverTheRowGuard() throws Exception {
		String second = "3760123456791";
		index.put(Long.valueOf(GTIN), product(GTIN, "tv"));
		index.put(Long.valueOf(second), product(second, "tv"));
		TestBrandProvider bosch = new TestBrandProvider("bosch");
		ReferenceRecord withValue = brandRecord("bosch", Map.of("WEIGHT", "12 kg"), List.of());
		bosch.records = List.of(withValue, new ReferenceRecord("bosch:REF2", Set.of(second), "bosch", Set.of("REF2"), "tv",
				Map.of(), Map.of(), "https://example.org/REF2", null, RecordState.ACTIVE, null,
				List.of("https://media.example/1.webp")));
		ReferenceSourceProperties settings = source();
		settings.setProject(List.of(ProjectionPart.ATTRIBUTES, ProjectionPart.RESOURCES));
		service(realAggregator(), Map.of("brand-bosch", settings), bosch).project("brand-bosch", false);
		assertThat(brandImages(index.get(Long.valueOf(second)))).hasSize(1);

		bosch.records = List.of(withValue);
		ReferenceProjectionReport stopped = service(realAggregator(), Map.of("brand-bosch", source()), bosch)
				.project("brand-bosch", false);
		assertThat(stopped.getImport().getAbortReason()).isNotBlank();
		assertThat(brandImages(index.get(Long.valueOf(second)))).hasSize(1);

		when(repository.exportAllWithSource(eq("manufacturer"), any(), anyInt()))
				.thenAnswer(invocation -> index.values().stream());
		service(realAggregator(), Map.of("brand-bosch", disabled()), bosch).project("brand-bosch", false);
		assertThat(brandImages(index.get(Long.valueOf(second)))).isEmpty();
		assertThat(index.get(Long.valueOf(second)).getSourceAttributions()).isEmpty();
	}

	/**
	 * GOU-5536: an address a merchant sends after the brand becomes the one of the merchant, with its analysis. The next
	 * projection does not take it back, and disabling the brand leaves it, cover included.
	 */
	@Test
	void anImageAMerchantSendsAfterTheBrandBelongsToTheMerchant() throws Exception {
		String url = "https://media.example/1.webp";
		StandardAggregator realAggregator = realAggregator();
		Product product = product(GTIN, "tv");
		index.put(Long.valueOf(GTIN), product);
		TestBrandProvider bosch = new TestBrandProvider("bosch");
		ReferenceSourceProperties settings = source();
		settings.setProject(List.of(ProjectionPart.ATTRIBUTES, ProjectionPart.RESOURCES));
		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "12 kg"), List.of(url)));
		service(realAggregator, Map.of("brand-bosch", settings), bosch).project("brand-bosch", false);
		Resource image = brandImages(product).get(url);
		image.setProcessed(true);
		image.setResourceType(ResourceType.IMAGE);
		product.setCoverImagePath(image.path());
		DataFragment offer = new DataFragment();
		offer.setDatasourceName("shop.example");
		offer.setDatasourceConfigName("shop.example");
		offer.addReferentielAttribute(ReferentielKey.GTIN, GTIN);
		offer.addResource(url, Set.of("merchant"));

		realAggregator.onDatafragment(offer, product);
		assertThat(product.getResources()).extracting(Resource::getDatasourceName).containsExactly("shop.example");
		assertThat(product.getResources()).singleElement().satisfies(r -> {
			assertThat(r.getTags()).containsExactly("merchant");
			assertThat(r.isProcessed()).isTrue();
		});

		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "13 kg"), List.of(url)));
		service(realAggregator, Map.of("brand-bosch", settings), bosch).project("brand-bosch", false);
		assertThat(product.getAttributes().getIndexed().get("WEIGHT").getValue()).isEqualTo("13");
		assertThat(product.getResources()).extracting(Resource::getDatasourceName).containsExactly("shop.example");

		when(repository.exportAllWithSource(eq("manufacturer"), any(), anyInt()))
				.thenAnswer(invocation -> index.values().stream());
		service(realAggregator, Map.of("brand-bosch", disabled()), bosch).project("brand-bosch", false);
		assertThat(product.getSourceAttributions()).isEmpty();
		assertThat(product.getResources()).extracting(Resource::getDatasourceName).containsExactly("shop.example");
		assertThat(product.getCoverImagePath()).isEqualTo(image.path());
	}

	/** ADR 0028, section 5: the images are for the brand sites only. */
	@Test
	void imagesAreRefusedForAnyOtherSource() {
		ReferenceSourceProperties settings = source();
		settings.setProject(List.of(ProjectionPart.ATTRIBUTES, ProjectionPart.RESOURCES));

		ReferenceProjectionReport report = service(settings).project(TestReferenceProvider.ID, false);

		assertThat(report.getImport().getAbortReason()).contains("brand sites only");
		assertThat(provider.reads).isZero();
		verifyNoInteractions(repository);
	}

	private static Map<String, Resource> brandImages(Product product) {
		return product.getResources().stream().filter(r -> "manufacturer".equals(r.getDatasourceName()))
				.collect(Collectors.toMap(Resource::getUrl, Function.identity()));
	}

	private static ReferenceRecord brandRecord(String brand, Map<String, String> attributes, List<String> images) {
		return new ReferenceRecord(brand + ":REF1", Set.of(GTIN), brand, Set.of("REF1"), "tv", attributes, Map.of(),
				"https://example.org/REF1", null, RecordState.ACTIVE, null, images);
	}

	/** GOU-5535: a brand that never projected anything costs no product read and no write while it is disabled. */
	@Test
	void aDisabledBrandWithoutProjectedValueReadsNothing() {
		TestBrandProvider bosch = new TestBrandProvider("bosch");
		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "12 kg"), (Instant) null));
		ReferenceProjectionService service = service(aggregator, Map.of("brand-bosch", disabled()), bosch);

		ReferenceProjectionReport report = service.project("brand-bosch", false);

		assertThat(service.sourcesToRetract()).isEmpty();
		assertThat(service.canWrite("brand-bosch")).isTrue();
		assertThat(report.getRetractedProducts()).isZero();
		assertThat(bosch.reads).isZero();
		assertThat(folder.resolve("snapshots/brand-bosch.json")).doesNotExist();
		verifyNoInteractions(repository, aggregator);
	}

	/** GOU-5535: the usual cron of a disabled brand runs the pass that removes its values, and none once they are gone. */
	@Test
	void theCronOfADisabledBrandRemovesItsValues() throws Exception {
		StandardAggregator realAggregator = realAggregator();
		index.put(Long.valueOf(GTIN), product(GTIN, "tv"));
		TestBrandProvider bosch = new TestBrandProvider("bosch");
		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "12 kg"), (Instant) null));
		service(realAggregator, Map.of("brand-bosch", source()), bosch).project("brand-bosch", false);
		when(repository.exportAllWithSource(eq("manufacturer"), any(), anyInt()))
				.thenAnswer(invocation -> index.values().stream());
		ReferenceSourceProperties settings = disabled();
		settings.setCron("0 0 11 * * *");
		Map<String, ReferenceSourceProperties> sources = Map.of("brand-bosch", settings);
		ReferenceProjectionService disabled = service(realAggregator, sources, bosch);
		TaskScheduler tasks = mock(TaskScheduler.class);

		new ReferenceDatasetScheduler(disabled, new ReferenceDatasetsProperties(sources), tasks)
				.afterSingletonsInstantiated();

		ArgumentCaptor<Runnable> pass = ArgumentCaptor.forClass(Runnable.class);
		verify(tasks).schedule(pass.capture(), eq(new CronTrigger("0 0 11 * * *")));
		pass.getValue().run();
		await().atMost(Duration.ofSeconds(20)).until(() -> disabled.sourcesToRetract().isEmpty());
		assertThat(index.get(Long.valueOf(GTIN)).getSourceAttributions()).isEmpty();

		TaskScheduler none = mock(TaskScheduler.class);
		new ReferenceDatasetScheduler(disabled, new ReferenceDatasetsProperties(sources), none)
				.afterSingletonsInstantiated();
		verifyNoInteractions(none);
	}

	/** GOU-5535: a product that could not be read keeps the values to remove, and the next pass removes them. */
	@Test
	void theValuesOfADisabledBrandAreRemovedAgainAfterAFailedRead() throws Exception {
		StandardAggregator realAggregator = realAggregator();
		index.put(Long.valueOf(GTIN), product(GTIN, "tv"));
		TestBrandProvider bosch = new TestBrandProvider("bosch");
		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "12 kg"), (Instant) null));
		service(realAggregator, Map.of("brand-bosch", source()), bosch).project("brand-bosch", false);
		when(repository.exportAllWithSource(eq("manufacturer"), any(), anyInt()))
				.thenAnswer(invocation -> index.values().stream());
		ReferenceProjectionService disabled = service(realAggregator, Map.of("brand-bosch", disabled()), bosch);
		when(repository.multiGetForAggregation(anyCollection()))
				.thenReturn(new AggregationLookup(Map.of(), Set.of(Long.valueOf(GTIN))));

		disabled.project("brand-bosch", false);

		assertThat(disabled.sourcesToRetract()).containsExactly("brand-bosch");

		when(repository.multiGetForAggregation(anyCollection())).thenReturn(new AggregationLookup(index, Set.of()));
		assertThat(disabled.project("brand-bosch", false).getRetractedProducts()).isEqualTo(1);

		assertThat(disabled.sourcesToRetract()).isEmpty();
		assertThat(index.get(Long.valueOf(GTIN)).getSourceAttributions()).isEmpty();
		assertThat(index.get(Long.valueOf(GTIN)).getAttributes().getIndexed()).doesNotContainKey("WEIGHT");
	}

	/**
	 * GOU-5535: a removal whose write is not confirmed in time is done again, and a brand enabled again meanwhile gets
	 * back the values already removed.
	 */
	@Test
	void aRemovalNotConfirmedIsDoneAgainAndEnablingTheBrandRestoresItsValues() throws Exception {
		StandardAggregator realAggregator = realAggregator();
		index.put(Long.valueOf(GTIN), product(GTIN, "tv"));
		TestBrandProvider bosch = new TestBrandProvider("bosch");
		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "12 kg"), (Instant) null));
		ReferenceProjectionService enabled = service(realAggregator, Map.of("brand-bosch", source()), bosch);
		enabled.project("brand-bosch", false);
		when(repository.exportAllWithSource(eq("manufacturer"), any(), anyInt()))
				.thenAnswer(invocation -> index.values().stream());
		when(repository.awaitQueuedProductsWritten(any())).thenReturn(1L);
		ReferenceProjectionService disabled = service(realAggregator, Map.of("brand-bosch", disabled()), bosch);

		assertThat(disabled.project("brand-bosch", false).getError()).contains("not confirmed");

		assertThat(disabled.sourcesToRetract()).containsExactly("brand-bosch");
		assertThat(index.get(Long.valueOf(GTIN)).getSourceAttributions()).isEmpty();
		enabled.project("brand-bosch", false);
		assertThat(index.get(Long.valueOf(GTIN)).getSourceAttributions()).containsKey("manufacturer");
	}

	/** GOU-5535: a first pass cut before its end leaves enough to remove what it had written, once the brand is off. */
	@Test
	void theValuesOfAFirstPassCutBeforeItsEndAreRemovedOnceTheBrandIsDisabled() throws Exception {
		StandardAggregator realAggregator = realAggregator();
		index.put(Long.valueOf(GTIN), product(GTIN, "tv"));
		TestBrandProvider bosch = new TestBrandProvider("bosch");
		bosch.records = List.of(brandRecord("bosch", Map.of("WEIGHT", "12 kg"), (Instant) null));
		doThrow(new IllegalStateException("cut")).doNothing().when(repository).addToFullindexationQueue(anyCollection());
		assertThat(service(realAggregator, Map.of("brand-bosch", source()), bosch).project("brand-bosch", false).getError())
				.contains("cut");
		assertThat(index.get(Long.valueOf(GTIN)).getSourceAttributions()).containsKey("manufacturer");
		when(repository.exportAllWithSource(eq("manufacturer"), any(), anyInt()))
				.thenAnswer(invocation -> index.values().stream());
		ReferenceProjectionService disabled = service(realAggregator, Map.of("brand-bosch", disabled()), bosch);

		assertThat(disabled.sourcesToRetract()).containsExactly("brand-bosch");
		assertThat(disabled.project("brand-bosch", false).getRetractedProducts()).isEqualTo(1);

		assertThat(index.get(Long.valueOf(GTIN)).getSourceAttributions()).isEmpty();
		assertThat(disabled.sourcesToRetract()).isEmpty();
	}

	/** GOU-5535: turning off a source already in service still keeps its values: its writing pass is refused. */
	@Test
	void aDisabledRegistryIsStillRefused() {
		ReferenceProjectionService service = service(disabled());

		ReferenceProjectionReport report = service.project(TestReferenceProvider.ID, false);

		assertThat(report.getImport().getAbortReason()).contains("the source is disabled");
		assertThat(service.canWrite(TestReferenceProvider.ID)).isFalse();
		assertThat(service.sourcesToRetract()).isEmpty();
		verifyNoInteractions(repository);
	}

	private ReferenceProjectionService service(StandardAggregator chain, Map<String, ReferenceSourceProperties> sources,
			ReferenceDatasetProvider brand) {
		return new ReferenceProjectionService(List.of(provider, brand), new ReferenceDatasetsProperties(sources),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, chain,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));
	}

	private static ReferenceSourceProperties disabled() {
		ReferenceSourceProperties source = source();
		source.setEnabled(false);
		return source;
	}

	private static ReferenceRecord brandRecord(String brand, Map<String, String> attributes, Instant readAt) {
		return new ReferenceRecord(brand + ":REF1", Set.of(GTIN), brand, Set.of("REF1"), "tv", attributes, Map.of(),
				"https://example.org/REF1", null, RecordState.ACTIVE, readAt);
	}

	/** A brand site as the projection sees it ({@code BrandSiteReferenceProvider}), without its store. */
	private static final class TestBrandProvider extends TestReferenceProvider {

		private final String brand;

		TestBrandProvider(String brand) {
			this.brand = brand;
		}

		@Override
		public String id() {
			return "brand-" + brand;
		}

		@Override
		public String datasourceName() {
			return "manufacturer";
		}

		@Override
		public boolean owns(String sourceRecordId) {
			return sourceRecordId.startsWith(brand + ":");
		}

		@Override
		public boolean retractsWhenDisabled() {
			return true;
		}

		@Override
		public boolean emitsImages() {
			return true;
		}
	}

	private static ReferenceRecord tvRecord(Map<String, String> attributes) {
		return new ReferenceRecord("line-1", Set.of(GTIN), "ACME", Set.of("TV-1"), "tv", attributes, Map.of(),
				"https://example.org/line-1", Instant.parse("2026-11-30T00:00:00Z"), RecordState.ACTIVE);
	}

	private static List<String> sources(Product product, String attribute) {
		return product.getAttributes().getAll().get(attribute).getSource().stream()
				.map(SourcedAttribute::getDataSourcename).toList();
	}

	private static StandardAggregator realAggregator() {
		VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		BrandService brandService = Mockito.mock(BrandService.class);
		when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		return new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(ReferenceProjectionServiceTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER), new MediaAggregationService(
						LoggerFactory.getLogger(ReferenceProjectionServiceTest.class), new SourceImageCap(50))), verticals);
	}

	/** P0-10: whatever the record holds, the fragment carries its attributes and the GTIN only. */
	@Test
	void fragmentCarriesNoPriceNoCategoryNoName() {
		ReferenceRecord record = TestReferenceProvider.record("line-1", GTIN, "washing-machine", "7.4");

		DataFragment fragment = ReferenceProjectionService.fragment(TestReferenceProvider.ID, product(GTIN, null), record);

		assertThat(fragment.getReferentielData()).isTrue();
		assertThat(fragment.getDatasourceName()).isEqualTo(TestReferenceProvider.ID);
		assertThat(fragment.getAttributes()).extracting(a -> a.getName()).containsExactly("DURABILITY_INDEX");
		assertThat(fragment.getPrice()).isNull();
		assertThat(fragment.getCategory()).isNull();
		assertThat(fragment.getNames()).isNullOrEmpty();
		assertThat(fragment.getResources()).isNullOrEmpty();
	}

	@Test
	void createModeAndEmptyWhitelistAreRefusedBeforeAnyRead() {
		ReferenceSourceProperties create = source();
		// CREATE stops the start of an enabled source: disabled, its dry run reaches the refusal.
		create.setEnabled(false);
		create.setProjection(ProjectionMode.CREATE);
		ReferenceSourceProperties nothing = source();
		nothing.setProject(List.of(ProjectionPart.NONE));

		ReferenceProjectionReport createReport = service(create).project(TestReferenceProvider.ID, true);
		ReferenceProjectionReport nothingReport = service(nothing).project(TestReferenceProvider.ID, true);

		assertThat(createReport.getImport().getAbortReason()).contains("P0-11");
		assertThat(nothingReport.getImport().getAbortReason()).contains("P0-10");
		assertThat(provider.reads).isZero();
		verifyNoInteractions(repository);
	}
}
