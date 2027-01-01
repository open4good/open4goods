package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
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
	private static final LongPredicate INDEXABLE = id -> true;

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

		assertThat(VariantLines.isCanonicalisedVariant(nightAgain, smartphones, null, INDEXABLE))
				.as("flag off: nothing changes").isFalse();
		assertThat(VariantLines.canonicalHead(nightAgain, smartphones, BETA, INDEXABLE).gtin()).isEqualTo("8806095852393");
		assertThat(VariantLines.canonicalHead(nightAgain, smartphones, BETA, INDEXABLE).url())
				.containsEntry("fr", "8806095852393-galaxy-s25");
		assertThat(VariantLines.isCanonicalisedVariant(night, smartphones, BETA, INDEXABLE)).as("the head").isFalse();
		assertThat(VariantLines.isCanonicalisedVariant(light, smartphones, BETA, INDEXABLE)).as("another colour").isFalse();
		assertThat(VariantLines.isCanonicalisedVariant(big, smartphones, BETA, INDEXABLE)).as("another capacity").isFalse();

		nightAgain.setVertical("tv");
		assertThat(VariantLines.isCanonicalisedVariant(nightAgain, smartphones, BETA, INDEXABLE))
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
		assertThat(VariantLines.canonicalHead(duplicate, smartphones, BETA, INDEXABLE)).isNotNull()
				.extracting(VariantList.Variant::gtin).isEqualTo("0840023292187");
		assertThat(VariantLines.isCanonicalisedVariant(head, smartphones, BETA, INDEXABLE)).as("the head").isFalse();
	}

	/**
	 * The head of an exact duplicate is not indexable in the edition (noindex): the duplicate keeps its own canonical
	 * and stays in the sitemap, the CSS feed still leaves it for its head (GOU-5783).
	 */
	@Test
	void anExactDuplicateOfANoindexHeadKeepsItsOwnCanonical() {
		Product night = phone(8806095852393L, 128, "Samsung Galaxy S25 128 Go Bleu nuit");
		Product nightAgain = phone(8806095800001L, 128, "Galaxy S25 128 Go bleu nuit");
		night.getPrice().getOffers().add(offer());
		List<Product> pages = List.of(night, nightAgain);
		VariantLines.assign(pages, smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE);
		VariantSummaries.assign(pages, smartphones, NOW, MAX_OFFER_AGE);

		assertThat(VariantLines.canonicalHead(nightAgain, smartphones, BETA, id -> id != night.getId()))
				.as("noindex head").isNull();
		assertThat(VariantLines.isCanonicalisedVariant(nightAgain, smartphones, BETA, id -> false)).isFalse();
		assertThat(VariantLines.variantHead(nightAgain, smartphones, BETA)).as("the CSS feed rule").isNotNull();
		assertThat(VariantLines.isDuplicateHead(night, smartphones, BETA)).isTrue();
		assertThat(VariantLines.isDuplicateHead(night, smartphones, null)).as("flag off").isFalse();
		assertThat(VariantLines.isDuplicateHead(nightAgain, smartphones, BETA)).as("the duplicate").isFalse();
	}

	/**
	 * A model of more than {@link VariantSummaries#LISTED_VARIANTS} variant heads: the batch cuts the list of each page,
	 * the head of an exact duplicate stays in it, even last of the model and without any offer (GOU-5783).
	 */
	@Test
	void theHeadOfAnExactDuplicateStaysInACutList() {
		List<Product> pages = new ArrayList<>();
		for (int i = 0; i < VariantSummaries.LISTED_VARIANTS + 10; i++) {
			Product variant = linked(phone(8806095900000L + i, 128, "Samsung Galaxy S25 128 Go"), null);
			variant.getPrice().getOffers().add(offer());
			pages.add(variant);
		}
		Product head = linked(phone(8806095999998L, 128, "Samsung Galaxy S25 128 Go"), null);
		Product duplicate = linked(phone(8806095999999L, 128, "Samsung Galaxy S25 128 Go"), head.getId());
		duplicate.getModelGroup().setRelation(Relation.SAME_PRODUCT);
		duplicate.getPrice().getOffers().add(offer());
		pages.add(head);
		pages.add(duplicate);

		VariantSummaries.assign(pages, smartphones, NOW, MAX_OFFER_AGE);

		VariantList list = duplicate.getModelGroup().getVariants();
		assertThat(list.count()).isEqualTo(VariantSummaries.LISTED_VARIANTS + 11);
		assertThat(list.pages()).hasSize(VariantSummaries.LISTED_VARIANTS);
		assertThat(VariantLines.canonicalHead(duplicate, smartphones, BETA, INDEXABLE)).isNotNull()
				.extracting(VariantList.Variant::gtin).isEqualTo("8806095999998");
	}

	/** A head missing from a cut list (a list stored by an older batch): the page keeps its own canonical. */
	@Test
	void aHeadMissingFromACutListLeavesTheDuplicateWithItsOwnCanonical() {
		Product duplicate = linked(phone(8806095999999L, 128, "Samsung Galaxy S25 128 Go"), 8806095999998L);
		duplicate.getModelGroup().setRelation(Relation.SAME_PRODUCT);
		List<VariantList.Variant> others = new ArrayList<>();
		for (int i = 0; i < VariantSummaries.LISTED_VARIANTS; i++) {
			others.add(new VariantList.Variant(String.valueOf(8806095900000L + i), 128.0, 12.0, "Bleu", null,
					Map.of("fr", (8806095900000L + i) + "-galaxy-s25"), null));
		}
		duplicate.getModelGroup().setVariants(new VariantList(VariantSummaries.LISTED_VARIANTS + 5, others));

		assertThat(VariantLines.variantHead(duplicate, smartphones, BETA)).isNull();
		assertThat(VariantLines.isCanonicalisedVariant(duplicate, smartphones, BETA, INDEXABLE)).isFalse();
	}

	/** A page of the model, linked as the batch does it: each its own variant head but {@code headId}. */
	private static Product linked(Product product, Long headId) {
		ProductModelGroup group = new ProductModelGroup();
		group.setVertical("smartphones");
		group.setCandidateKey("smartphones|SAMSUNG|S25");
		group.setLineKey("smartphones|SAMSUNG|S25|128");
		group.setConfidence(Confidence.CERTAIN);
		group.setHeadId(headId == null ? product.getId() : headId);
		product.setModelGroup(group);
		return product;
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
		product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", "BLUE"));
		product.getNames().getUrl().put("fr", id + "-galaxy-s25");
		product.setOfferNames(new LinkedHashSet<>(List.of(title)));
		return product;
	}
}
