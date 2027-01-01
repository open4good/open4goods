package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.services.batch.scores.Attribute2ScoreAggregationService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.icecat.util.IcecatConstants;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * GOU-4170: the shipped laptop matrix fills {@code TCO_CERTIFIED} from the {@code tco-certified} reference dataset
 * only, with the generation its fragment gives as {@code TCO_CERTIFIED_GENERATION} (fragment of
 * {@code ReferenceProjectionService.fragment}, as {@code ReferenceProjectionFamilyTest} projects it). GOU-5623: the
 * monitor matrix also reads the generation 0 ("not certified") and the end date, and its scores stay computable.
 */
class LaptopTcoCertifiedTest {

	private static final String TCO = "tco-certified";

	private static VerticalConfig laptop;

	private static VerticalConfig monitor;

	private AttributeRealtimeAggregationService service;

	@BeforeAll
	static void loadLaptop() {
		VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		laptop = verticals.getConfigById("laptop");
		monitor = verticals.getConfigById("monitor");
	}

	@BeforeEach
	void setUp() {
		service = new AttributeRealtimeAggregationService(Mockito.mock(BrandService.class),
				LoggerFactory.getLogger(LaptopTcoCertifiedTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER, new SimpleMeterRegistry());
	}

	@Test
	void theRegistryGenerationFillsTcoCertified() throws Exception {
		Map<String, IndexedAttribute> indexed = aggregate(fragment(TCO, Map.of("TCO_CERTIFIED_GENERATION", "10",
				"TCO_CERTIFIED_VALID_UNTIL", "2027-04-14")));

		assertThat(indexed.get("TCO_CERTIFIED").getValue()).isEqualTo("10");
		assertThat(indexed.get("TCO_CERTIFIED").getSource()).extracting(SourcedAttribute::getDataSourcename)
				.containsExactly(TCO);
		// No catalogue key for the expiry date: it is not indexed
		assertThat(indexed).doesNotContainKey("TCO_CERTIFIED_VALID_UNTIL");
	}

	@Test
	void aGenerationOutsideTheAdmittedValuesIsRejected() throws Exception {
		assertThat(aggregate(fragment(TCO, Map.of("TCO_CERTIFIED_GENERATION", "8")))).doesNotContainKey("TCO_CERTIFIED");
	}

	/** The registry is the only source: a merchant value and the Icecat sustainability certificates (42513) give none. */
	@Test
	void merchantsAndIcecatGiveNoValue() throws Exception {
		assertThat(aggregate(fragment("amazon.fr", Map.of("TCO_CERTIFIED", "10")))).doesNotContainKey("TCO_CERTIFIED");

		DataFragment icecat = new DataFragment();
		icecat.setDatasourceName(IcecatConstants.DATASOURCE_NAME);
		icecat.addAttribute("Certificats de durabilité", "TCO Certified,EPEAT Gold", "fr", "42513");
		assertThat(aggregate(icecat)).doesNotContainKey("TCO_CERTIFIED");
	}

	/** GOU-5623: "not certified" (0) is a real value of a monitor, the lowest one, and never fails the scoring. */
	@Test
	void aMonitorNotCertifiedIsRatedZero() throws Exception {
		Product absent = product(1L, monitor, fragment(TCO, Map.of("TCO_CERTIFIED_GENERATION", "0")));
		Product nine = product(2L, monitor, fragment(TCO, Map.of("TCO_CERTIFIED_GENERATION", "9")));
		Product ten = product(3L, monitor, fragment(TCO, Map.of("TCO_CERTIFIED_GENERATION", "10")));
		assertThat(absent.getAttributes().getIndexed().get("TCO_CERTIFIED").getValue()).isEqualTo("0");

		List<Product> products = List.of(absent, nine, ten);
		Attribute2ScoreAggregationService scoring = new Attribute2ScoreAggregationService(
				LoggerFactory.getLogger(LaptopTcoCertifiedTest.class));
		scoring.init(products);
		for (Product product : products) {
			scoring.onProduct(product, monitor);
		}
		scoring.done(products, monitor);

		assertThat(products).extracting(product -> product.getScores().get("TCO_CERTIFIED").getVirtual())
				.containsOnly(false);
		assertThat(products).extracting(product -> product.getScores().get("TCO_CERTIFIED").getValue())
				.containsExactly(0.0, 1.0, 2.0);
		assertThat(products).extracting(product -> product.getScores().get("TCO_CERTIFIED").getRelativ().getValue())
				.containsExactly(0.0, 2.5, 5.0);
	}

	/** An expired certificate only leaves its end date: displayed, without a value to rate (GOU-5621). */
	@Test
	void anExpiredMonitorCertificateIsDisplayedButNotRated() throws Exception {
		Map<String, IndexedAttribute> indexed = product(1L, monitor,
				fragment(TCO, Map.of("TCO_CERTIFIED_VALID_UNTIL", "2026-08-22"))).getAttributes().getIndexed();

		assertThat(indexed.get("TCO_CERTIFIED_VALID_UNTIL").getValue()).isEqualTo("2026-08-22");
		assertThat(indexed).doesNotContainKey("TCO_CERTIFIED");
		assertThat(monitor.getAttributesConfig().getAttributeConfigByKey("TCO_CERTIFIED_VALID_UNTIL").isAsScore())
				.isFalse();
	}

	/** GOU-5623: "not certified" is a decision about monitors, a laptop never takes it. */
	@Test
	void aLaptopNeverTakesTheNotCertifiedGeneration() throws Exception {
		assertThat(aggregate(fragment(TCO, Map.of("TCO_CERTIFIED_GENERATION", "0")))).doesNotContainKey("TCO_CERTIFIED");
	}

	/** GOU-5623: the EPREL warranty of a monitor wins over a longer merchant one, which only fills a gap. */
	@Test
	void theEprelWarrantyOfAMonitorComesBeforeTheMerchants() throws Exception {
		DataFragment merchant = fragment("amazon.fr", Map.of("GARANTIE", "5 ans"));
		assertThat(product(1L, monitor, merchant).getAttributes().getIndexed().get("WARRANTY").getNumericValue())
				.isEqualTo(5.0);
		assertThat(product(1L, monitor, merchant, fragment("eprel", Map.of("minGuaranteedGuarantee", "3")))
				.getAttributes().getIndexed().get("WARRANTY").getNumericValue()).isEqualTo(3.0);
	}

	private static DataFragment fragment(String datasource, Map<String, String> attributes) {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(datasource);
		attributes.forEach((name, value) -> fragment.addAttribute(name, value, SourcedAttribute.UNDETERMINED_LANGUAGE,
				null));
		return fragment;
	}

	private Map<String, IndexedAttribute> aggregate(DataFragment fragment) throws Exception {
		return product(5397184976937L, laptop, fragment).getAttributes().getIndexed();
	}

	private Product product(long gtin, VerticalConfig vertical, DataFragment... fragments) throws Exception {
		Product product = new Product(gtin);
		product.getAttributes().setAll(new LinkedHashMap<>());
		for (DataFragment fragment : fragments) {
			service.onDataFragment(fragment, product, vertical);
		}
		return product;
	}
}
