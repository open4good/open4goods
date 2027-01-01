package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreModels;
import org.open4goods.model.impactscore.ImpactScoreHistory;
import org.open4goods.model.impactscore.ImpactScoreHistory.Cause;
import org.open4goods.model.impactscore.ImpactScoreHistory.Change;
import org.open4goods.model.impactscore.ImpactScoreHistory.Point;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.impactscore.ImpactScoreHistoryRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;

/**
 * Index of the ImpactScore history (GOU-5827) on a real Elasticsearch, from files written by
 * {@link ImpactScoreHistoryWriter} itself: what a batch updates, and the full rebuild.
 */
@SharedElasticsearch
class ImpactScoreHistoryIndexerIT {

	private static final long TV = 8_806_091_548_818L;
	/** Fewer than 13 digits: the files pad it with zeros, the product id does not. */
	private static final long SHORT_GTIN = 4_242_005L;

	static ElasticsearchOperations operations;

	@TempDir
	Path folder;

	@BeforeAll
	static void connect() {
		operations = new ElasticsearchTemplate(ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(
				ClientConfiguration.builder().connectedTo(SharedElasticsearchContainer.httpHostAddress()).build())));
	}

	@AfterEach
	void deleteIndex() {
		repository().deleteAll();
	}

	@Test
	void aBatchUpdatesTheProductsOfItsVerticalAndARebuildFindsThemAllAgain() throws Exception {
		assertThat(repository().findByGtin(TV)).as("no index yet").isEmpty();

		batch("tv", "2026-12-21", 1.0, rated(TV, 12.4, 2, 2, 4), rated(SHORT_GTIN, 12.4, 2, 2, 4),
				rated(3, 15, 2, 1, 4), rated(4, 5, 2, 4, 4));
		batch("tv", "2026-12-30", 1.0, rated(TV, 11.8, 3, 1, 2), rated(SHORT_GTIN, 9, 3, 2, 2));
		// Same Paris day: the second batch replaces the first
		batch("tv", "2027-01-05", 1.0, rated(TV, 3, 3, 2, 2));
		batch("tv", "2027-01-05", 1.0, rated(TV, 11.2, 3, 1, 2), rated(SHORT_GTIN, 9, 3, 2, 2));
		// Out of the vertical, then rated in another one: its history follows the vertical that rates it
		batch("monitor", "2027-01-06", 1.0, rated(3, 10, 3, 1, 1), notRated(5));

		ImpactScoreHistory tv = history(TV);
		assertThat(tv.verticalId()).isEqualTo("tv");
		assertThat(tv.points()).extracting(Point::date, Point::score, Point::placedAfter, Point::ratedCount,
				Point::methodologyVersion).containsExactly(
						tuple("2026-12-21", 12.4, 1L, 4L, 2),
						tuple("2026-12-30", 11.8, 1L, 2L, 3),
						tuple("2027-01-05", 11.2, 1L, 2L, 3));
		assertThat(tv.points()).allSatisfy(p -> assertThat(p.scaleId()).hasSize(8));
		assertThat(tv.noteSince()).isEqualTo("2027-01-05");
		assertThat(tv.lastChange()).isEqualTo(new Change("2027-01-05", 11.8, 11.2, Cause.PRODUCT_DATA, 3));
		assertThat(history(SHORT_GTIN).lastChange()).isEqualTo(new Change("2026-12-30", 12.4, 9, Cause.NEW_VERSION, 3));
		assertThat(history(3).verticalId()).isEqualTo("monitor");
		assertThat(history(4).points()).hasSize(1);
		assertThat(repository().findByGtin(5)).as("never rated").isEmpty();

		List<ImpactScoreHistory> before = Stream.of(TV, SHORT_GTIN, 3L, 4L).map(this::history).toList();
		Files.createDirectories(folder.resolve("opendata/2027-01-06"));
		repository().saveAll(List.of(new ImpactScoreHistory("99", "gone", tv.points(), "2026-12-21", null)));

		assertThat(indexer().rebuild()).isEqualTo(new ImpactScoreHistoryIndexer.Rebuild(2, 4, 4));

		assertThat(Stream.of(TV, SHORT_GTIN, 3L, 4L).map(this::history)).isEqualTo(before);
		assertThat(repository().findByGtin(99)).as("not in the files").isEmpty();
	}

	@Test
	void aScaleThatMovedIsNotAChangeOfTheProductAndABadFileStopsNoBatch() throws Exception {
		batch("tv", "2026-12-21", 1.0, rated(TV, 12.4, 2, 1, 1));
		batch("tv", "2026-12-30", 0.5, rated(TV, 11.8, 2, 1, 1));
		assertThat(history(TV).lastChange().cause()).isEqualTo(Cause.UNKNOWN);

		Files.writeString(folder.resolve("tv/2026-12-31.csv.gz"), "not a gzip");
		indexer().index("tv");
		indexer().index("no-such-vertical");

		assertThat(history(TV).points()).as("the last good index stays").hasSize(2);
	}

	/** GOU-5976: the white page and the steel one share a score on the second day only, on the same scale. */
	@Test
	void aPageThatEntersOrLeavesAModelNeverBlamesTheProduct() throws Exception {
		Product white = linked(rated(TV, 12.4, 3, 2, 2), ProductModelGroup.Relation.SAME_PRODUCT,
				ProductModelGroup.Confidence.CERTAIN, List.of());
		Product steel = linked(rated(SHORT_GTIN, 13, 3, 1, 2), ProductModelGroup.Relation.UNCERTAIN,
				ProductModelGroup.Confidence.CONTRADICTED, List.of(new ProductModelGroup.Evidence(
						ProductModelGroup.EvidenceKind.MEASURE, "COLOR", "INOX", "WHITE", white.gtin())));
		batch("tv", "2026-12-21", 1.0, white, steel);

		batch("tv", "2026-12-22", 1.0, vertical -> ImpactScoreModels.of(List.of(white, steel), vertical),
				rescored(white, 14, 1, 1), rescored(steel, 14, 1, 1));

		assertThat(history(TV).lastChange()).isEqualTo(new Change("2026-12-22", 12.4, 14, Cause.UNKNOWN, 3));
		assertThat(history(SHORT_GTIN).lastChange()).isEqualTo(new Change("2026-12-22", 13, 14, Cause.UNKNOWN, 3));
		assertThat(history(SHORT_GTIN).points().getLast().ratedCount()).as("one model").isEqualTo(1);

		batch("tv", "2026-12-23", 1.0, rescored(white, 12.4, 2, 2), rescored(steel, 13, 1, 2));
		assertThat(history(TV).lastChange()).isEqualTo(new Change("2026-12-23", 14, 12.4, Cause.UNKNOWN, 3));

		batch("tv", "2026-12-24", 1.0, rescored(white, 11, 2, 2), rescored(steel, 13, 1, 2));
		assertThat(history(TV).lastChange()).as("scored alone on both days")
				.isEqualTo(new Change("2026-12-24", 12.4, 11, Cause.PRODUCT_DATA, 3));
	}

	private static Product linked(Product product, ProductModelGroup.Relation relation,
			ProductModelGroup.Confidence confidence, List<ProductModelGroup.Evidence> evidence) {
		product.setVertical("tv");
		ProductModelGroup group = new ProductModelGroup();
		group.setVertical("tv");
		group.setRelation(relation);
		group.setConfidence(confidence);
		group.setEvidence(evidence);
		group.setGtins(List.of(product.gtin()));
		group.setHeadId(product.getId());
		group.setHead(true);
		product.setModelGroup(group);
		return product;
	}

	private static Product rescored(Product product, double score, long position, long count) {
		Product day = rated(product.getId(), score, 3, position, count);
		product.setScores(day.getScores());
		product.setRanking(day.getRanking());
		return product;
	}

	/** What {@code BatchService} does after the scoring of a vertical. */
	private void batch(String verticalId, String day, double weight, Product... cohort) {
		batch(verticalId, day, weight, vertical -> ImpactScoreModels.NONE, cohort);
	}

	private void batch(String verticalId, String day, double weight, Function<VerticalConfig, ImpactScoreModels> models,
			Product... cohort) {
		ImpactScoreConfig config = new ImpactScoreConfig();
		config.setCriteriasPonderation(Map.of("WARRANTY", weight));
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(verticalId);
		vertical.setImpactScoreConfig(config);
		AttributeConfig warranty = new AttributeConfig();
		warranty.setKey("WARRANTY");
		vertical.setAttributesConfig(new AttributesConfig(List.of(warranty)));
		Clock clock = Clock.fixed(LocalDate.parse(day).atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
		new ImpactScoreHistoryWriter(folder, null, null, clock).write(vertical, List.of(cohort), Map.of(),
				models.apply(vertical));
		indexer().index(verticalId);
	}

	private static Product rated(long gtin, double score, int version, long position, long count) {
		Product product = notRated(gtin);
		product.getImpactScoreMeta().setStatus(ImpactScoreMeta.Status.RATED.name());
		product.getImpactScoreMeta().setNotRatedReason(null);
		product.getImpactScoreMeta().setMethodologyVersion(version);
		product.getImpactScoreMeta().setMethodologyRevision("rev" + version);
		Score ecoscore = new Score();
		ecoscore.setName("ECOSCORE");
		ecoscore.setValue(score);
		Cardinality relative = new Cardinality();
		relative.setValue(score / 4);
		ecoscore.setRelativ(relative);
		product.getScores().put("ECOSCORE", ecoscore);
		EcoScoreRanking ranking = new EcoScoreRanking();
		ranking.setGlobalPosition(position);
		ranking.setGlobalCount(count);
		product.setRanking(ranking);
		return product;
	}

	private static Product notRated(long gtin) {
		Product product = new Product(gtin);
		ImpactScoreMeta meta = new ImpactScoreMeta();
		meta.setStatus(ImpactScoreMeta.Status.NOT_RATED.name());
		meta.setNotRatedReason(ImpactScoreMeta.NotRatedReason.LOW_COVERAGE.name());
		product.setImpactScoreMeta(meta);
		return product;
	}

	private ImpactScoreHistory history(long gtin) {
		return repository().findByGtin(gtin).orElseThrow();
	}

	private ImpactScoreHistoryIndexer indexer() {
		return new ImpactScoreHistoryIndexer(folder, repository());
	}

	private static ImpactScoreHistoryRepository repository() {
		return new ImpactScoreHistoryRepository(operations);
	}
}
