package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.services.metriks.GoogleSearchConsoleService;
import org.open4goods.api.services.metriks.ProductPageClicks;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the duplicate groups step of {@link BatchService} (GOU-2733): the pages of the vertical are grouped,
 * excluded pages lose their group and pages moved to another vertical keep theirs. Then the same product proof (ADR
 * 0027), read from these groups and never written on them.
 */
class BatchServiceDuplicateGroupsTest {

	@Test
	void pagesOfTheVerticalAreGroupedWhateverTheFlag() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", false);

		BatchService.assignDuplicateGroups(List.of(master, other), vertical());

		assertThat(other.getDuplicateGroup().getMasterId()).isEqualTo(master.getId());
		assertThat(master.getDuplicateGroup().getGtins()).containsExactly("8000000000001", "8000000000009");
	}

	@Test
	void anExcludedPageLosesItsGroupAndAMovedPageKeepsIt() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", true);
		Product excluded = page(8_000_000_000_005L, "dishwasher", true);
		excluded.setExcluded(true);
		excluded.setDuplicateGroup(new ProductDuplicateGroup());
		Product moved = page(8_000_000_000_007L, "oven", true);
		ProductDuplicateGroup stale = new ProductDuplicateGroup();
		moved.setDuplicateGroup(stale);

		BatchService.assignDuplicateGroups(List.of(master, other, excluded, moved), vertical());

		assertThat(excluded.getDuplicateGroup()).isNull();
		assertThat(moved.getDuplicateGroup()).isSameAs(stale);
		assertThat(master.getDuplicateGroup().getGtins()).containsExactly("8000000000001", "8000000000009");
	}

	@Test
	void theCountsAreLoggedOnTheTimingsLogger() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", false);

		assertThat(timings(() -> BatchService.assignDuplicateGroups(List.of(master, other), vertical())))
				.containsExactly("Duplicate groups of vertical dishwasher (canonical to the master disabled) : 1 groups, "
						+ "2 pages, 1 pages canonicalised, 0 groups without indexable page, 0 master changes, "
						+ "0 pending challengers, 0 pages left out of a group (bundle, other product)");
	}

	// Same product proof (ADR 0027, GOU-5502)

	@Test
	void theProofFollowsTheGroupsWithoutChangingThem() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", false);
		Product excluded = page(8_000_000_000_005L, "dishwasher", true);
		excluded.setExcluded(true);
		excluded.setModelGroup(new ProductModelGroup());
		Product moved = page(8_000_000_000_007L, "oven", true);
		ProductModelGroup stale = new ProductModelGroup();
		moved.setModelGroup(stale);
		master.setOfferNames(Set.of("Lave-vaisselle Valberg 975370 14 S40 B"));
		other.setOfferNames(Set.of("Lave-vaisselle blanc"));
		List<Product> products = List.of(master, other, excluded, moved);
		BatchService.assignDuplicateGroups(products, vertical());
		String groups = JsonMapper.shared()
				.writeValueAsString(products.stream().map(Product::getDuplicateGroup).toList());

		List<String> lines = timings(
				() -> BatchService.assignSameProductGroups(products, vertical(), SameProductSettings.DEFAULT));

		assertThat(master.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(other.getModelGroup().getConfidence()).isEqualTo(Confidence.UNPROVEN);
		assertThat(excluded.getModelGroup()).isNull();
		assertThat(moved.getModelGroup()).isSameAs(stale);
		assertThat(JsonMapper.shared().writeValueAsString(products.stream().map(Product::getDuplicateGroup).toList()))
				.isEqualTo(groups);
		assertThat(lines).containsExactly("Same product proof of vertical dishwasher (joined view disabled) : 1 certain "
				+ "pages, 1 unproven, 0 contradicted, 0 corrected by the table, 0 pages joined in 0 groups");
	}

	@Test
	void theTableAndTheEnvironmentListAreApplied() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", false);
		master.setOfferNames(Set.of("Lave-vaisselle Valberg 975370 14 S40 B"));
		IndexedAttribute weight = new IndexedAttribute("WEIGHT", "42");
		weight.setProvenance(new ValueProvenance("ICECAT", "icecat.biz", "Weight", 94, 1L, null));
		master.getAttributes().getIndexed().put("WEIGHT", weight);
		List<Product> products = List.of(master, other);
		BatchService.assignDuplicateGroups(products, vertical());
		SameProductSettings settings = SameProductSettings.of(Set.of("dishwasher"),
				(id, otherId) -> Optional.of(new Correction(Decision.SAME, "https://example.org")),
				"dishwasher"::equals);

		assertThat(timings(() -> BatchService.assignSameProductGroups(products, vertical(), settings)))
				.containsExactly("Same product proof of vertical dishwasher (joined view enabled) : 2 certain pages, "
						+ "0 unproven, 0 contradicted, 1 corrected by the table, 2 pages joined in 1 groups");
		assertThat(other.getModelGroup().getHeadId()).isEqualTo(master.getId());
		// GOU-5504: the offer of the master on the other page, none on the master, whose twin has no offer
		assertThat(other.getModelGroup().getTwins().get(Market.FR).offers()).singleElement().satisfies(offer -> {
			assertThat(offer.getPrice()).isEqualTo(299.0);
			assertThat(offer.getGtin()).isEqualTo(master.gtin());
		});
		assertThat(master.getModelGroup().getTwins()).isNull();
		// GOU-5506: the weight of the master for the other page, which lacks it, outside its own attributes
		assertThat(other.getModelGroup().getTwinAttributes()).containsOnlyKeys("WEIGHT");
		assertThat(other.getModelGroup().getTwinAttributes().get("WEIGHT").gtin()).isEqualTo(master.gtin());
		assertThat(other.getAttributes().getIndexed()).isEmpty();
		assertThat(master.getModelGroup().getTwinAttributes()).isNull();

		// Joined all the same without the flag, but without any copy of offers
		BatchService.assignSameProductGroups(products, vertical(),
				new SameProductSettings(Set.of(), settings.corrections()));
		assertThat(other.getModelGroup().getGtins()).containsExactly(master.gtin(), other.gtin());
		assertThat(other.getModelGroup().getTwins()).isNull();
	}

	/**
	 * GOU-5750, GOU-5507: with the vertical files and no environment list, as in production, the batch copies the
	 * offers and the missing attributes of the twins for the dishwashers and the washing machines only. The
	 * televisions and refrigerators, on in beta by its list, keep the proof alone.
	 */
	@Test
	void withoutEnvironmentListOnlyTheDishwashersAndWashingMachinesCarryTheOffersAndAttributesOfTheirTwins() {
		VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		SameProductSettings production = new SameProductSettings(Set.of(),
				(id, otherId) -> Optional.of(new Correction(Decision.SAME, "https://example.org")));

		for (String id : List.of("dishwasher", "washing-machine", "tv", "refrigerator")) {
			VerticalConfig vertical = verticals.getConfigById(id);
			Product master = page(8_000_000_000_001L, id, true);
			Product other = page(8_000_000_000_009L, id, false);
			IndexedAttribute weight = new IndexedAttribute("WEIGHT", "42");
			weight.setProvenance(new ValueProvenance("ICECAT", "icecat.biz", "Weight", 94, 1L, null));
			master.getAttributes().getIndexed().put("WEIGHT", weight);
			List<Product> products = List.of(master, other);
			BatchService.assignDuplicateGroups(products, vertical);

			List<String> lines = timings(() -> BatchService.assignSameProductGroups(products, vertical, production));

			boolean on = Set.of("dishwasher", "washing-machine").contains(id);
			assertThat(lines).as(id).singleElement().asString()
					.startsWith("Same product proof of vertical " + id + " (joined view " + (on ? "enabled" : "disabled")
							+ ")")
					.endsWith("2 pages joined in 1 groups");
			ProductModelGroup group = other.getModelGroup();
			assertThat(group.getGtins()).as(id).containsExactly(master.gtin(), other.gtin());
			if (on) {
				assertThat(group.getTwins().get(Market.FR).offers()).as(id).singleElement()
						.satisfies(offer -> assertThat(offer.getGtin()).isEqualTo(master.gtin()));
				assertThat(group.getTwinAttributes()).as(id).containsOnlyKeys("WEIGHT");
			} else {
				assertThat(group.getTwins()).as(id).isNull();
				assertThat(group.getTwinAttributes()).as(id).isNull();
			}
		}
	}

	/** GOU-5506: the attributes of one group cannot be read, every group keeps its offers and the others their values. */
	@Test
	void aFailureOnTheAttributesOfAGroupLeavesTheOffersAndTheOtherGroups() {
		List<Product> products = new ArrayList<>();
		for (String model : List.of("975370 14 S40 B", "975371 14 S40 B", "975372 14 S40 B")) {
			for (int rank = 1; rank <= 2; rank++) {
				Product page = page(8_000_000_000_000L + 10L * products.size() + rank, "dishwasher", rank == 1);
				page.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
				page.setOfferNames(Set.of("Lave-vaisselle Valberg " + model));
				products.add(page);
			}
		}
		for (int i = 0; i < products.size(); i += 2) {
			boolean broken = i == 2;
			IndexedAttribute weight = new IndexedAttribute("WEIGHT", "42") {
				@Override
				public ValueProvenance getProvenance() {
					if (broken) {
						throw new IllegalStateException("unreadable");
					}
					return super.getProvenance();
				}
			};
			weight.setProvenance(new ValueProvenance("ICECAT", "icecat.biz", "Weight", 94, 1L, null));
			products.get(i).getAttributes().getIndexed().put("WEIGHT", weight);
		}
		BatchService.assignDuplicateGroups(products, vertical());

		BatchService.assignSameProductGroups(products, vertical(),
				new SameProductSettings(Set.of("dishwasher"), SameProductCorrections.NONE));

		for (int i = 1; i < products.size(); i += 2) {
			ProductModelGroup group = products.get(i).getModelGroup();
			assertThat(group.getTwins()).as("offers of page %s", i).containsOnlyKeys(Market.FR);
			if (i == 3) {
				assertThat(group.getTwinAttributes()).isNull();
			} else {
				assertThat(group.getTwinAttributes()).as("attributes of page %s", i).containsOnlyKeys("WEIGHT");
			}
		}
	}

	@Test
	void aFailureOfTheProofDoesNotStopTheBatch() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", false);
		master.setOfferNames(Set.of("Lave-vaisselle Valberg 975370 14 S40 B"));
		List<Product> products = List.of(master, other);
		BatchService.assignDuplicateGroups(products, vertical());
		SameProductSettings failing = new SameProductSettings(Set.of(), (id, otherId) -> {
			throw new IllegalStateException("expected by the test");
		});

		assertThatCode(() -> BatchService.assignSameProductGroups(products, vertical(), failing))
				.doesNotThrowAnyException();
		assertThat(products).allSatisfy(product -> {
			assertThat(product.getModelGroup()).isNull();
			assertThat(product.getDuplicateGroup()).isNotNull();
		});
	}

	@Test
	void anUnknownVerticalOfTheEnvironmentListStopsTheStart() {
		assertThatThrownBy(() -> SameProductSettings.of(Set.of("dishwashers"), SameProductCorrections.NONE,
				"dishwasher"::equals)).isInstanceOf(IllegalStateException.class).hasMessageContaining("dishwashers");
		assertThatThrownBy(() -> SameProductSettings.of(Set.of(), SameProductCorrections.NONE, Set.of("smartphone"),
				"smartphones"::equals)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("variants.enabled-verticals: smartphone");
	}

	/**
	 * ADR 0031 (GOU-5759): the smartphones get their name, proof and line from the titles, whatever the flags; the
	 * exact duplicates of a line get the offers of their twins only once the environment list turns the variants on.
	 */
	@Test
	void theSmartphonesGetTheirLinesAndTheOffersOfTheirTwinsOnlyWhenTurnedOn() throws Exception {
		VerticalConfig smartphones = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver())
				.getConfigById("smartphones");
		Product offered = phone(8_806_095_852_393L, true, "Samsung Galaxy S25 128 Go Bleu nuit");
		Product other = phone(8_806_095_800_001L, false, "Samsung Galaxy S25 5G 128Go Bleu nuit");
		Product light = phone(8_806_095_851_143L, false, "Samsung Galaxy S25 128 Go Bleu clair");
		List<Product> products = List.of(offered, other, light);

		assertThat(timings(() -> BatchService.assignSameProductGroups(products, smartphones,
				SameProductSettings.DEFAULT))).containsExactly("Variant lines of vertical smartphones (variants "
						+ "disabled) : 3 named pages, 3 certain, 0 unproven, 0 contradicted, 0 corrected by the table, "
						+ "3 pages in 1 lines, 2 pages joined as the same product, 0 pages with an unknown "
						+ "word after the name []");
		assertThat(other.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
		assertThat(other.getModelGroup().getLineKey()).isEqualTo("smartphones|SAMSUNG|S25|128");
		assertThat(light.getModelGroup().getRelation()).isEqualTo(Relation.VARIANT);
		assertThat(other.getModelGroup().getTwins()).isNull();

		BatchService.assignSameProductGroups(products, smartphones,
				SameProductSettings.of(Set.of(), SameProductCorrections.NONE, Set.of("smartphones"), id -> true));
		assertThat(other.getModelGroup().getTwins().get(Market.FR).offers()).singleElement()
				.satisfies(offer -> assertThat(offer.getGtin()).isEqualTo(offered.gtin()));
		assertThat(light.getModelGroup().getTwins()).isNull();
	}

	/**
	 * GOU-5762: a batch reads the Google clicks once, at its first vertical with variants; the most clicked page heads
	 * the line, and without clicks (no key, Google error) the master order elects it and the batch goes on.
	 */
	@Test
	void theBatchReadsTheClicksOnceAndTheMostClickedPageHeadsTheLine() throws Exception {
		VerticalConfig smartphones = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver())
				.getConfigById("smartphones");
		// Both offered: the master order elects the smallest GTIN, the light blue one
		Product[] pages = s25();
		BatchService batch = new BatchService(null, null, null, null, null, null, null, null, null);
		AtomicInteger reads = new AtomicInteger();
		batch.setPageClicks(new ProductPageClicks(null) {
			@Override
			public Map<Long, Long> read(org.slf4j.Logger log) {
				reads.incrementAndGet();
				return Map.of(pages[0].getId(), 12L);
			}
		});
		BatchService.assignSameProductGroups(List.of(pages), smartphones, SameProductSettings.DEFAULT,
				batch::clicksOfRun);
		BatchService.assignSameProductGroups(List.of(pages), smartphones, SameProductSettings.DEFAULT,
				batch::clicksOfRun);
		assertThat(reads).hasValue(1);
		assertThat(pages[1].getModelGroup().getLineHeadId()).isEqualTo(pages[0].getId());
		assertThat(pages[0].getModelGroup().getClicks()).isEqualTo(12L);
		assertThat(pages[1].getModelGroup().getClicks()).isZero();

		Product[] failing = s25();
		BatchService failingBatch = new BatchService(null, null, null, null, null, null, null, null, null);
		failingBatch.setPageClicks(new ProductPageClicks(
				new GoogleSearchConsoleService("{\"type\":\"not-a-key\"}", "", "sc-domain:nudger.fr", 28, 3)));
		List<String> lines = timings(() -> BatchService.assignSameProductGroups(List.of(failing), smartphones,
				SameProductSettings.DEFAULT, failingBatch::clicksOfRun));
		assertThat(lines.getFirst()).startsWith("Search Console : clé présente, lecture en échec (")
				.endsWith("), ordre MASTER_ORDER").doesNotContain("not-a-key");
		assertThat(lines).hasSize(2);
		assertThat(failing[0].getModelGroup().getLineHeadId()).as("master order").isEqualTo(failing[1].getId());
		assertThat(failing[0].getModelGroup().getClicks()).isNull();
	}

	private static Product[] s25() {
		return new Product[] { phone(8_806_095_852_393L, true, "Samsung Galaxy S25 128 Go Bleu nuit"),
				phone(8_806_095_851_143L, true, "Samsung Galaxy S25 128 Go Bleu clair") };
	}

	private static Product phone(long id, boolean offered, String title) {
		Product product = page(id, "smartphones", offered);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "SAMSUNG");
		product.getAttributes().getReferentielAttributes().remove(ReferentielKey.MODEL);
		product.getAttributes().getIndexed().put("STORAGE_CAPACITY", new IndexedAttribute("STORAGE_CAPACITY", "128"));
		product.getAttributes().getIndexed().put("RAM_CAPACITY", new IndexedAttribute("RAM_CAPACITY", "12"));
		product.setOfferNames(Set.of(title));
		return product;
	}

	private static List<String> timings(Runnable step) {
		Logger timings = (Logger) LoggerFactory.getLogger(BatchService.TIMINGS_LOGGER);
		Level level = timings.getLevel();
		timings.setLevel(Level.INFO);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		timings.addAppender(appender);
		try {
			step.run();
		} finally {
			timings.detachAppender(appender);
			timings.setLevel(level);
		}
		return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
	}

	private static Product page(long id, String vertical, boolean offered) {
		Product product = new Product(id);
		product.setVertical(vertical);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "VALBERG");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "975370 14 S40 B");
		if (offered) {
			AggregatedPrice offer = new AggregatedPrice();
			offer.setPrice(299.0);
			offer.setDatasourceName("shop");
			offer.setTimeStamp(System.currentTimeMillis());
			product.getPrice().getOffers().add(offer);
		}
		return product;
	}

	private static VerticalConfig vertical() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("dishwasher");
		AttributeConfig weight = new AttributeConfig();
		weight.setKey("WEIGHT");
		weight.setGovernance(new AttributeGovernance(MatrixStatus.LEGACY, List.of(), null, null, Set.of(), List.of(),
				null));
		vertical.setAttributesConfig(new AttributesConfig(List.of(weight)));
		return vertical;
	}
}
