package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantSummaries;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The Google rules of the smartphone lines (ADR 0031, § 6, GOU-5765): ID of the product group, canonical of an exact
 * duplicate. Read with the real {@code smartphones.yml}, linked by the batch code.
 */
class SmartphoneVariantsGoogleTest {

	private static final long NOW = 1_767_052_800_000L;
	private static final Duration MAX_OFFER_AGE = Duration.ofDays(2);
	private static final Set<String> BETA = Set.of("smartphones");

	private static VerticalConfig smartphones;

	@BeforeAll
	static void setUp() throws Exception {
		smartphones = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver()).getConfigById("smartphones");
	}

	@Test
	void theGroupIdIsAShortStableHashOfTheLineKey() {
		String id = VariantLines.productGroupId("smartphones|SAMSUNG|S25|128");

		assertThat(id).hasSize(VariantLines.PRODUCT_GROUP_ID_LENGTH).hasSizeLessThanOrEqualTo(50).matches("[0-9a-f]+")
				.isEqualTo(VariantLines.productGroupId("smartphones|SAMSUNG|S25|128"))
				.isNotEqualTo(VariantLines.productGroupId("smartphones|SAMSUNG|S25|256"));
		assertThat(id).as("frozen: Merchant Center and Google keep the groups they read")
				.isEqualTo("0dbab23384c209b2bbf20af98a95d23c");
		assertThat(VariantLines.productGroupId(null)).isNull();
		assertThat(VariantLines.productGroupId(" ")).isNull();
	}

	/**
	 * Two "bleu nuit" pages are one product: the one that is not its head points to the head. The "bleu clair" page and
	 * the 256 GB page keep their own canonical.
	 */
	@Test
	void anExactDuplicatePointsToItsHeadOnlyWhenGoogleIsOn() {
		Product night = phone(8806095852393L, 128, "Samsung Galaxy S25 128 Go Bleu nuit");
		Product nightAgain = phone(8806095800001L, 128, "Galaxy S25 128 Go bleu nuit");
		Product light = phone(8806095851143L, 128, "Samsung Galaxy S25 128 Go Bleu clair");
		Product big = phone(8806095800002L, 256, "Samsung Galaxy S25 256 Go Bleu nuit");
		night.getPrice().getOffers().add(offer());
		List<Product> pages = List.of(night, nightAgain, light, big);
		VariantLines.assign(pages, smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE);
		VariantSummaries.assign(pages, smartphones, NOW, MAX_OFFER_AGE);

		assertThat(nightAgain.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
		assertThat(nightAgain.getModelGroup().getHeadId()).isEqualTo(night.getId());

		assertThat(VariantLines.isCanonicalisedVariant(nightAgain, smartphones, null))
				.as("flag off: nothing changes").isFalse();
		assertThat(VariantLines.canonicalHead(nightAgain, smartphones, BETA).gtin()).isEqualTo("8806095852393");
		assertThat(VariantLines.canonicalHead(nightAgain, smartphones, BETA).url())
				.containsEntry("fr", "8806095852393-galaxy-s25");
		assertThat(VariantLines.isCanonicalisedVariant(night, smartphones, BETA)).as("the head").isFalse();
		assertThat(VariantLines.isCanonicalisedVariant(light, smartphones, BETA)).as("another colour").isFalse();
		assertThat(VariantLines.isCanonicalisedVariant(big, smartphones, BETA)).as("another capacity").isFalse();

		nightAgain.setVertical("tv");
		assertThat(VariantLines.isCanonicalisedVariant(nightAgain, smartphones, BETA))
				.as("left the vertical since the batch").isFalse();
	}

	/** Apple, Google and Motorola write a UPC of 12 digits: the GTIN keeps the zero that the id of the page loses. */
	@Test
	void anExactDuplicatePointsToAHeadWhoseGtinStartsWithZero() {
		Product head = withGtin(phone(840023292187L, 256, "Motorola Moto G56 256 Go Bleu nuit"), "0840023292187");
		Product duplicate = withGtin(phone(840023292194L, 256, "Moto G56 256 Go bleu nuit"), "0840023292194");
		head.getPrice().getOffers().add(offer());
		List<Product> pages = List.of(head, duplicate);
		VariantLines.assign(pages, smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE);
		VariantSummaries.assign(pages, smartphones, NOW, MAX_OFFER_AGE);

		assertThat(duplicate.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
		assertThat(duplicate.getModelGroup().getHeadId()).isEqualTo(head.getId());
		assertThat(VariantLines.canonicalHead(duplicate, smartphones, BETA)).isNotNull()
				.extracting(VariantList.Variant::gtin).isEqualTo("0840023292187");
		assertThat(VariantLines.isCanonicalisedVariant(head, smartphones, BETA)).as("the head").isFalse();
	}

	private static Product withGtin(Product product, String gtin) {
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "MOTOROLA");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, gtin);
		return product;
	}

	private static AggregatedPrice offer() {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setPrice(799.0);
		offer.setDatasourceName("shop");
		offer.setTimeStamp(NOW - Duration.ofHours(3).toMillis());
		return offer;
	}

	private static Product phone(long id, int storage, String title) {
		Product product = new Product(id);
		product.setVertical("smartphones");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "SAMSUNG");
		product.getAttributes().getIndexed().put("STORAGE_CAPACITY",
				new IndexedAttribute("STORAGE_CAPACITY", String.valueOf(storage)));
		product.getAttributes().getIndexed().put("RAM_CAPACITY", new IndexedAttribute("RAM_CAPACITY", "12"));
		product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", "Bleu"));
		product.getNames().getUrl().put("fr", id + "-galaxy-s25");
		product.setOfferNames(new LinkedHashSet<>(List.of(title)));
		return product;
	}
}
