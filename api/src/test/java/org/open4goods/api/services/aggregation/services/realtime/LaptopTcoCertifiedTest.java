package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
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
 * {@code ReferenceProjectionService.fragment}, as {@code ReferenceProjectionFamilyTest} projects it).
 */
class LaptopTcoCertifiedTest {

	private static final String TCO = "tco-certified";

	private static VerticalConfig laptop;

	private AttributeRealtimeAggregationService service;

	@BeforeAll
	static void loadLaptop() {
		laptop = new VerticalsConfigService(new SerialisationService(), Mockito.mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver()).getConfigById("laptop");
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

	private static DataFragment fragment(String datasource, Map<String, String> attributes) {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(datasource);
		attributes.forEach((name, value) -> fragment.addAttribute(name, value, SourcedAttribute.UNDETERMINED_LANGUAGE,
				null));
		return fragment;
	}

	private Map<String, IndexedAttribute> aggregate(DataFragment fragment) throws Exception {
		Product product = new Product(5397184976937L);
		product.getAttributes().setAll(new LinkedHashMap<>());
		service.onDataFragment(fragment, product, laptop);
		return product.getAttributes().getIndexed();
	}
}
