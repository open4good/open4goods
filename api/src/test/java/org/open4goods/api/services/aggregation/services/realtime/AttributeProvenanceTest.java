package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.SourceAttribution;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.AttributeScope;
import org.open4goods.model.vertical.matrix.AttributeGovernance.DeclaredConfidence;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceConfidence;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3941: the provenance of each elected indexed value (source class, field, date, confidence of the matrix).
 */
class AttributeProvenanceTest {

	private static final SourceClass ICECAT = SourceClass.of(SourceKind.ICECAT);
	private static final SourceClass MERCHANT = SourceClass.of(SourceKind.MERCHANT);
	private static final SourceClass REPAIRABILITY = SourceClass.registry("fr-indice-reparabilite");

	private static final long ICECAT_CALL = 1_764_547_200_000L;
	private static final long OFFER_READ = 1_764_633_600_000L;

	private static VerticalsConfigService realVerticals;

	private AttributeRealtimeAggregationService service;
	private VerticalConfig vertical;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
	}

	@BeforeEach
	void setUp() {
		service = new AttributeRealtimeAggregationService(Mockito.mock(BrandService.class),
				LoggerFactory.getLogger(AttributeProvenanceTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
		AttributeConfig config = new AttributeConfig();
		config.setKey("INDEX");
		config.setSynonyms(Map.of("all", Set.of("A", "B", "C")));
		config.setPreferredSources(List.of("fr-indice-reparabilite", "icecat.biz", SourcableAttribute.OTHER_SOURCES));
		config.setGovernance(new AttributeGovernance(MatrixStatus.GOVERNED, List.of(REPAIRABILITY, ICECAT, MERCHANT),
				null, null, Set.of(), List.of(), null,
				List.of(new DeclaredConfidence(REPAIRABILITY, null, SourceConfidence.VERIFIED),
						new DeclaredConfidence(ICECAT, 1766, SourceConfidence.HIGH),
						new DeclaredConfidence(MERCHANT, null, SourceConfidence.MEDIUM)), AttributeScope.MODEL));
		vertical = new VerticalConfig();
		vertical.setAttributesConfig(new AttributesConfig(List.of(config)));
	}

	@Test
	void anIcecatValueCarriesItsFeatureTheDateOfTheCallAndTheConfidenceOfTheMatrix() throws Exception {
		Product product = new Product(123L);
		product.getAttributes().setAll(new LinkedHashMap<>());
		Attribute icecat = new Attribute("A", "Noir");
		icecat.setIcecatFeatureId(1766);
		add(product, icecat, "icecat.biz");
		add(product, new Attribute("B", "Rouge"), "shop-a.com");
		product.getDatasourceCodes().put("icecat.biz", ICECAT_CALL);

		service.onProduct(product, vertical);

		ValueProvenance provenance = indexed(product).getProvenance();
		assertThat(indexed(product).getValue()).isEqualToIgnoringCase("Noir");
		assertThat(provenance.sourceClass()).isEqualTo("ICECAT");
		assertThat(provenance.datasource()).isEqualTo("icecat.biz");
		assertThat(provenance.path()).isEqualTo("A");
		assertThat(provenance.icecatFeatureId()).isEqualTo(1766);
		assertThat(provenance.date()).isEqualTo(ICECAT_CALL);
		assertThat(provenance.confidence()).isEqualTo(SourceConfidence.HIGH);
	}

	@Test
	void anIcecatFeatureTheMatrixDoesNotListHasNoConfidence() throws Exception {
		Product product = new Product(123L);
		Attribute icecat = new Attribute("A", "Noir");
		icecat.setIcecatFeatureId(42);
		add(product, icecat, "icecat.biz");

		service.onProduct(product, vertical);

		assertThat(indexed(product).getProvenance().sourceClass()).isEqualTo("ICECAT");
		assertThat(indexed(product).getProvenance().confidence()).isNull();
	}

	@Test
	void aMerchantValueCarriesMerchantAndItsLatestOffer() throws Exception {
		Product product = new Product(123L);
		add(product, new Attribute("B", "Rouge"), "shop-a.com");
		product.getPrice().getOffers().add(offer("shop-a.com", OFFER_READ - 1000));
		product.getPrice().getOffers().add(offer("shop-a.com", OFFER_READ));
		product.getPrice().getOffers().add(offer("shop-b.com", OFFER_READ + 1000));

		service.onProduct(product, vertical);

		ValueProvenance provenance = indexed(product).getProvenance();
		assertThat(provenance.sourceClass()).isEqualTo("MERCHANT");
		assertThat(provenance.datasource()).isEqualTo("shop-a.com");
		assertThat(provenance.path()).isEqualTo("B");
		assertThat(provenance.icecatFeatureId()).isNull();
		assertThat(provenance.date()).isEqualTo(OFFER_READ);
		assertThat(provenance.confidence()).isEqualTo(SourceConfidence.MEDIUM);
	}

	@Test
	void aRegistryValueCarriesTheReadingOfItsRecord() throws Exception {
		Product product = new Product(123L);
		add(product, new Attribute("C", "7.5"), "fr-indice-reparabilite");
		add(product, new Attribute("B", "6"), "shop-a.com");
		product.getSourceAttributions().put("fr-indice-reparabilite",
				new SourceAttribution("42", null, null, ICECAT_CALL, "beef"));

		service.onProduct(product, vertical);

		ValueProvenance provenance = indexed(product).getProvenance();
		assertThat(provenance.sourceClass()).isEqualTo("REGISTRY:fr-indice-reparabilite");
		assertThat(provenance.path()).isEqualTo("C");
		assertThat(provenance.date()).isEqualTo(ICECAT_CALL);
		assertThat(provenance.confidence()).isEqualTo(SourceConfidence.VERIFIED);
	}

	/** A legacy matrix (washing-machine) declares no confidence: the provenance is kept, the confidence is absent. */
	@Test
	void aVerticalWithoutDeclaredConfidenceLeavesItAbsent() throws Exception {
		Product product = new Product(123L);
		add(product, new Attribute("POIDS", "68 kg"), "some-merchant.com");

		service.onProduct(product, realVerticals.getConfigById("washing-machine"));

		IndexedAttribute weight = product.getAttributes().getIndexed().get("WEIGHT");
		assertThat(weight.getValue()).isEqualTo("68");
		assertThat(weight.getProvenance().sourceClass()).isEqualTo("MERCHANT");
		assertThat(weight.getProvenance().path()).isEqualTo("POIDS");
		assertThat(weight.getProvenance().confidence()).isNull();
	}

	/** The compiled laptop matrix gives the confidence of each source, by Icecat feature when it has one. */
	@Test
	void theLaptopMatrixDeclaresTheConfidenceOfEachSource() {
		VerticalConfig laptop = realVerticals.getConfigById("laptop");
		AttributeGovernance type = laptop.getAttributesConfig().getAttributeConfigByKey("TYPE_DE_PRODUIT")
				.getGovernance();
		assertThat(type.confidenceOf(ICECAT, 14052)).isEqualTo(SourceConfidence.HIGH);
		assertThat(type.confidenceOf(ICECAT, 1)).isNull();
		assertThat(type.confidenceOf(MERCHANT, null)).isEqualTo(SourceConfidence.MEDIUM);
		assertThat(type.confidenceOf(SourceClass.of(SourceKind.EPREL), null)).isNull();
		AttributeGovernance repairability = laptop.getAttributesConfig().getAttributeConfigByKey("REPAIRABILITY_INDEX")
				.getGovernance();
		assertThat(repairability.confidenceOf(REPAIRABILITY, null)).isEqualTo(SourceConfidence.VERIFIED);
	}

	private static void add(Product product, Attribute attribute, String datasource) {
		ProductAttribute productAttribute = new ProductAttribute();
		productAttribute.setName(attribute.getName());
		productAttribute.addSourceAttribute(new SourcedAttribute(attribute, datasource));
		product.getAttributes().getAll().put(attribute.getName(), productAttribute);
	}

	private static AggregatedPrice offer(String datasource, long timeStamp) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setDatasourceName(datasource);
		offer.setTimeStamp(timeStamp);
		return offer;
	}

	private static IndexedAttribute indexed(Product product) {
		return product.getAttributes().getIndexed().get("INDEX");
	}
}
