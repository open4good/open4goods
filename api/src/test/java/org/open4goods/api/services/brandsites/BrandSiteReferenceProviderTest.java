package org.open4goods.api.services.brandsites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.uudc.UUDCRegistry;
import org.open4goods.api.util.SpringContextHolder;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalConfig.NumericBoundsConfig;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.CategoryRule;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.LabelRule;
import org.open4goods.services.brandsites.model.BrandPageRecord;
import org.open4goods.services.brandsites.model.PageOutcome;
import org.open4goods.services.brandsites.model.PageRow;
import org.open4goods.services.brandsites.service.BrandSite;
import org.open4goods.services.brandsites.service.BrandSiteCatalog;
import org.open4goods.services.brandsites.service.BrandSiteStore;
import org.open4goods.services.brandsites.service.ExtractedPage;
import org.open4goods.services.brandsites.service.PageExtractor;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-5535: the stored pages of a brand as the records of a reference source, on the reduced real pages of the
 * {@code brand-sites} module, with the shipped brand files and verticals.
 */
class BrandSiteReferenceProviderTest {

	private static final Path FIXTURES = Path.of("../services/brand-sites/src/test/resources/fixtures");
	private static final Instant READ_AT = Instant.parse("2026-12-29T07:00:00Z");
	private static final BrandSiteCatalog CATALOG = BrandSiteCatalog.load();

	private static VerticalsConfigService verticals;
	private static AttributeRealtimeAggregationService attributes;

	@TempDir
	Path folder;

	@BeforeAll
	static void loadRealVerticals() {
		verticals = new VerticalsConfigService(new SerialisationService(), Mockito.mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
		attributes = new AttributeRealtimeAggregationService(Mockito.mock(BrandService.class),
				LoggerFactory.getLogger(BrandSiteReferenceProviderTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
		// The dimensions parser (UnitAwareNumericParser) reads the unit registry from the Spring context
		UUDCRegistry registry = new UUDCRegistry(new SerialisationService());
		registry.init();
		StaticApplicationContext context = new StaticApplicationContext();
		context.getBeanFactory().registerSingleton("uudcRegistry", registry);
		context.refresh();
		new SpringContextHolder().setApplicationContext(context);
	}

	@AfterAll
	static void clearSpringContext() {
		new SpringContextHolder().setApplicationContext(null);
	}

	/** Section 5 and 9 of the ADR: the listed labels only, as the site writes them, and nothing else of the page. */
	@Test
	void aPageGivesItsListedRowsByCatalogueKeyOrDisplayName() throws Exception {
		store().save("smeg", fixture("smeg", "STL233CLH", "dishwasher"));

		ReferenceRecord record = read("smeg").getFirst();

		assertThat(record.sourceRecordId()).isEqualTo("smeg:STL233CLH");
		assertThat(record.gtins()).containsExactly("8017709307424");
		assertThat(record.category()).isEqualTo("dishwasher");
		assertThat(record.recordUrl()).isEqualTo("https://www.smeg.com/fr/produits/STL233CLH");
		assertThat(record.retrievedAt()).isEqualTo(READ_AT);
		assertThat(record.sourceUpdatedAt()).isNull();
		assertThat(record.payload()).isEmpty();
		// Two rows give the noise level, 43 then a range: the first one stays
		assertThat(record.attributes()).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
				Map.entry("WEIGHT", "44.000 kg"), Map.entry("CLASSE_ENERGY", "C"),
				Map.entry("ENERGY_CONSUMPTION_100_CYCLES", "73 kWh"), Map.entry("WATER_CONSUMPTION", "8.5 litres"),
				Map.entry("ENERGY_EFFICIENCY_INDEX", "43.8"), Map.entry("NOISE_LEVEL", "43 dB(A) re 1 pW"),
				Map.entry("NOISE_CLASS", "B"), Map.entry("PLACE_SETTINGS", "13"), Map.entry("PROGRAM_COUNT", "10+1"),
				Map.entry("WIDTH", "598 mm"), Map.entry("HEIGHT", "858 mm"), Map.entry("DEPTH", "550 mm"),
				Map.entry("Longueur du cordon électrique", "140 cm"), Map.entry("Pays de fabrication", "IT")));
	}

	/** The raw texts of the two sites, read by the real parsers of the catalogue and elected on a bare product. */
	@ParameterizedTest(name = "{0} {1}: {3} = {4}")
	@CsvSource({
			"bosch, KIL32NSE0, refrigerator, WEIGHT, 33.8",
			"bosch, KIL32NSE0, refrigerator, ENERGY_CONSUMPTION_ANNUAL, 145",
			"bosch, KIL32NSE0, refrigerator, FRIDGE_NET_CAPACITY, 132",
			"bosch, KIL32NSE0, refrigerator, NOISE_LEVEL, 35",
			"bosch, SMS25GI09F, dishwasher, ENERGY_CONSUMPTION_100_CYCLES, 92",
			"bosch, SMS25GI09F, dishwasher, CLASSE_ENERGY, E",
			"smeg, FAB32LRD6, refrigerator, WEIGHT, 103.4",
			"smeg, FAB32LRD6, refrigerator, WIDTH, 60.1",
			"smeg, FAB32LRD6, refrigerator, ENERGY_EFFICIENCY_INDEX, 64",
			"smeg, FAB32LRD6, refrigerator, TOTAL_VOLUME, 331",
			"smeg, FAB32LRD6, refrigerator, HEIGHT, 196.8",
			"smeg, FAB32LRD6, refrigerator, DEPTH, 72.8",
			"smeg, CVI138LG, wine-cooler, HEIGHT, 82",
			"smeg, CVI138LG, wine-cooler, WIDTH, 59.5",
			"smeg, CVI138LG, wine-cooler, DEPTH, 56.6",
			"smeg, STL233CLH, dishwasher, WATER_CONSUMPTION, 8.5",
			"smeg, STL233CLH, dishwasher, HEIGHT, 85.8",
			"smeg, SF6100VB3, oven, OVEN_CAPACITY, 70",
			"smeg, SF6100VB3, oven, WEIGHT, 32.5" })
	void theTextOfTheSiteGivesTheExpectedValue(String brand, String reference, String vertical, String key,
			String expected) throws Exception {
		store().save(brand, fixture(brand, reference, vertical));
		ReferenceRecord record = read(brand).getFirst();
		Product product = new Product(Long.valueOf(record.gtins().iterator().next()));
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName("manufacturer");
		record.attributes().forEach((name, value) -> fragment.addAttribute(name, value, "xx", null));

		attributes.onDataFragment(fragment, product, verticals.getConfigById(vertical));

		assertThat(product.getAttributes().getIndexed().get(key).getValue()).isEqualTo(expected);
	}

	/** Section 6: out of the range of the brand file or of the bounds of the vertical, the value is left out. */
	@Test
	void aValueOutsideThePlausibleRangeOrOfAnotherVerticalIsLeftOut() {
		store().save("bosch", page("bosch", "OUT1", "refrigerator", PageOutcome.PRODUCT, "4242005321537",
				new PageRow("Niveau sonore", "350 dB(A)"), new PageRow("Poids net", "900 kg"),
				new PageRow("Classe d'efficacité énergétique", "E"), new PageRow("Nombre maximum de couverts", "12"),
				new PageRow("Poids brut", "36.9 kg"), new PageRow("Description", "Un beau réfrigérateur")));

		ReferenceImportReport report = new ReferenceImportReport("brand-bosch");
		List<ReferenceRecord> records = provider("bosch").read(null, report).toList();

		assertThat(records).singleElement().extracting(ReferenceRecord::attributes)
				.isEqualTo(Map.of("CLASSE_ENERGY", "E"));
		assertThat(report.getRejected()).containsEntry(BrandSiteReferenceProvider.REJECTED_OUT_OF_RANGE, 1L)
				.containsEntry(BrandSiteReferenceProvider.REJECTED_UNREADABLE, 1L);
	}

	/** Two labels of one key: the order of the brand file decides, not the one of the page; a range is not a height. */
	@Test
	void theFirstLabelOfTheBrandFileWinsAndARangeIsLeftOut() {
		store().save("smeg", page("smeg", "BOTH1", "dishwasher", PageOutcome.PRODUCT, "8017709307424",
				new PageRow("Hauteur du produit avec pieds", "870 mm"), new PageRow("Hauteur du produit", "850 mm"),
				new PageRow("Profondeur du produit sans poignée", "560 mm"), new PageRow("Profondeur du produit", "600 mm")));
		store().save("smeg", page("smeg", "RANGE1", "wine-cooler", PageOutcome.PRODUCT, "8017709325244",
				new PageRow("Hauteur du produit avec pieds", "820 - 870 mm"), new PageRow("Largeur du produit", "595 mm")));

		ReferenceImportReport report = new ReferenceImportReport("brand-smeg");
		assertThat(provider("smeg").read(null, report)).extracting(ReferenceRecord::attributes)
				.containsExactly(Map.of("HEIGHT", "850 mm", "DEPTH", "600 mm"), Map.of("WIDTH", "595 mm"));
		assertThat(report.getRejected()).containsOnly(Map.entry(BrandSiteReferenceProvider.REJECTED_UNREADABLE, 1L));
	}

	/** GOU-5938: EPREL gives the noise of the spin, 20 dB above the one of the wash, which the page shows first. */
	@Test
	void theNoiseOfABoschWashingMachineIsTheOneOfTheSpin() {
		store().save("bosch", page("bosch", "WGH2440SFR", "washing-machine", PageOutcome.PRODUCT, "4242005321537",
				new PageRow("Niveau sonore au lavage", "52 dB(A) re 1 pW"),
				new PageRow("Niveau sonore à l'essorage", "72 dB(A) re 1 pW")));

		assertThat(read("bosch")).singleElement().extracting(ReferenceRecord::attributes)
				.isEqualTo(Map.of("NOISE_LEVEL", "72 dB(A) re 1 pW"));
	}

	/** "Volume net" alone is the cavity of an oven: in the range of an oven, it still gives nothing elsewhere. */
	@ParameterizedTest
	@CsvSource({ "oven, true", "refrigerator, false", "freezer, false", "wine-cooler, false", "dishwasher, false",
			"washing-machine, false" })
	void theNetVolumeOfAnOvenEntersNoOtherVertical(String vertical, boolean projected) {
		store().save("smeg", page("smeg", "VOLUME1", vertical, PageOutcome.PRODUCT, "8017709327965",
				new PageRow("Volume net", "100 l"), new PageRow("Largeur du produit", "597 mm")));

		assertThat(read("smeg")).singleElement().extracting(ReferenceRecord::attributes).isEqualTo(
				projected ? Map.of("OVEN_CAPACITY", "100 l", "WIDTH", "597 mm") : Map.of("WIDTH", "597 mm"));
	}

	/** Each numeric key of a brand file has a plausible range, in the vertical or in the file. */
	@Test
	void everyNumericKeyOfABrandFileIsBounded() {
		for (String brand : CATALOG.brands()) {
			for (BrandSite site : CATALOG.sites(brand)) {
				for (String id : site.definition().categories().stream().map(CategoryRule::vertical).distinct().toList()) {
					VerticalConfig vertical = verticals.getConfigById(id);
					for (String key : site.definition().labels().stream().map(LabelRule::key).filter(Objects::nonNull)
							.toList()) {
						AttributeConfig config = vertical.getAttributesConfig().getAttributeConfigByKey(key);
						if (config != null && config.getFilteringType() == AttributeType.NUMERIC) {
							assertThat(site.range(key).isPresent() || vertical.getParsers().boundsFor(key) != null)
									.as("range of %s for %s in %s", key, brand, id).isTrue();
							// The vertical decides where it has bounds: the file, shared by the categories, is never narrower
							NumericBoundsConfig bounds = vertical.getParsers().boundsFor(key);
							if (bounds != null && site.range(key).isPresent()) {
								assertThat(site.range(key).get().contains(bounds.getMin())
										&& site.range(key).get().contains(bounds.getMax()))
										.as("range of %s for %s against %s", key, brand, id).isTrue();
							}
						}
					}
				}
			}
		}
	}

	/** Section 4: a page the brand removed keeps its values; a page without proof or out of scope gives none. */
	@Test
	void onlyAPageProvenByItsGtinGivesARecordAndAPageGoneKeepsIt() {
		PageRow weight = new PageRow("Poids net", "33.8 kg");
		store().save("bosch", page("bosch", "GONE1", "refrigerator", PageOutcome.GONE, "4242005321537", weight));
		store().save("bosch", page("bosch", "UNPROVEN1", "refrigerator", PageOutcome.UNPROVEN, null, weight));
		store().save("bosch", page("bosch", "SCOPE1", null, PageOutcome.OUT_OF_SCOPE, "4242005498581", weight));
		store().save("bosch", page("bosch", "EMPTY1", "refrigerator", PageOutcome.PRODUCT, "4242005498581",
				new PageRow("Poids brut", "36.9 kg")));

		assertThat(read("bosch")).extracting(ReferenceRecord::sourceRecordId).containsExactly("bosch:GONE1");
	}

	/** A file cut or damaged is named in the report, and the other pages are read. */
	@Test
	void aPageWhoseFileCannotBeReadIsReportedAndNotForgotten() throws Exception {
		PageRow weight = new PageRow("Poids net", "33.8 kg");
		store().save("bosch", page("bosch", "GOOD1", "refrigerator", PageOutcome.PRODUCT, "4242005321537", weight));
		store().save("bosch", page("bosch", "CUT-1", "refrigerator", PageOutcome.PRODUCT, "4242005498581", weight));
		Files.writeString(store().folder().resolve("bosch/CUT-1.json"), "{ cut");
		ReferenceImportReport report = new ReferenceImportReport("brand-bosch");

		assertThat(provider("bosch").read(null, report)).extracting(ReferenceRecord::sourceRecordId)
				.containsExactly("bosch:GOOD1");
		assertThat(report.getUnreadable()).containsExactly("bosch:CUT-1");
	}

	/** ADR 0028, section 8 (GOU-5536): the first six images of the page, in its order, once their file is in the cache. */
	@Test
	void aPageGivesItsFirstSixImagesOnceTheyAreInTheCache() {
		List<String> images = new ArrayList<>(List.of("https://elsewhere.example/0.webp"));
		IntStream.rangeClosed(1, 8).forEach(i -> images.add("https://media3.bsh-group.com/" + i + ".webp"));
		store().save("bosch", withImages(page("bosch", "WITH1", "refrigerator", PageOutcome.PRODUCT, "4242005321537",
				new PageRow("Poids net", "33.8 kg")), images));
		store().save("bosch", withImages(page("bosch", "NOVALUE1", "refrigerator", PageOutcome.PRODUCT, "4242005498581"),
				images.subList(1, 2)));

		assertThat(read("bosch")).singleElement().satisfies(record -> {
			assertThat(record.sourceRecordId()).isEqualTo("bosch:WITH1");
			assertThat(record.images()).as("no file in the cache, or images not projected").isEmpty();
		});
		assertThat(provider("bosch", url -> !url.endsWith("/3.webp")).read(null, new ReferenceImportReport("brand-bosch")))
				.extracting(ReferenceRecord::sourceRecordId, ReferenceRecord::images)
				.containsExactly(tuple("bosch:NOVALUE1", images.subList(1, 2)),
						tuple("bosch:WITH1", List.of(images.get(1), images.get(2), images.get(4), images.get(5),
								images.get(6))));
	}

	private static BrandPageRecord withImages(BrandPageRecord page, List<String> images) {
		return new BrandPageRecord(page.url(), page.finalUrl(), page.reference(), page.gtin(), page.category(),
				page.vertical(), page.rows(), images, page.readAt(), page.checkedAt(), page.contentHash(), page.outcome(),
				page.httpStatus());
	}

	private List<ReferenceRecord> read(String brand) {
		return provider(brand).read(null, new ReferenceImportReport("brand-" + brand)).toList();
	}

	private static BrandPageRecord page(String brand, String reference, String vertical, PageOutcome outcome, String gtin,
			PageRow... rows) {
		String url = url(brand, reference);
		return new BrandPageRecord(url, url, reference, gtin, null, vertical, List.of(rows), List.of(), READ_AT, READ_AT,
				"hash", outcome, 200);
	}

	private static String url(String brand, String reference) {
		return "bosch".equals(brand) ? "https://www.bosch-home.fr/fr/product/" + reference
				: "https://www.smeg.com/fr/produits/" + reference;
	}

	private BrandSiteStore store() {
		return new BrandSiteStore(folder);
	}

	private BrandSiteReferenceProvider provider(String brand) {
		return provider(brand, url -> false);
	}

	private BrandSiteReferenceProvider provider(String brand, Predicate<String> imageReady) {
		return new BrandSiteReferenceProvider(brand, CATALOG.sites(brand), store(), verticals::getConfigById, attributes,
				imageReady);
	}

	private static BrandPageRecord fixture(String brand, String reference, String vertical) throws IOException {
		BrandSite site = CATALOG.sites(brand).getFirst();
		String url = url(brand, reference);
		ExtractedPage page = new PageExtractor().extract(site,
				Files.readString(FIXTURES.resolve(brand + "-" + reference + ".html")), url);
		return new BrandPageRecord(url, url, reference, page.gtin(), null, vertical, page.rows(), page.images(), READ_AT,
				READ_AT, "hash", PageOutcome.PRODUCT, 200);
	}
}
