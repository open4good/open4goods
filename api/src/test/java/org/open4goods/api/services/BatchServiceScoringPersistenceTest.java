package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.ImpactScoreGuardProperties;
import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreModels;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ImpactScoreV3Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.impactscore.ImpactScoreSnapshotRepository;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Verifies which scores {@link BatchService} is allowed to publish once a scoring run has ended.
 */
class BatchServiceScoringPersistenceTest {

	@Test
	void excludedProductLosesItsScoresAndRanking() {
		Product product = scoredProduct();
		product.setExcluded(true);

		BatchService.clearObsoleteScores(List.of(product), vertical());

		assertThat(product.getScores()).isEmpty();
		assertThat(product.getRanking().getGlobalPosition()).isZero();
		assertThat(product.getImpactScoreMeta()).isNull();
	}

	@Test
	void productUnmatchedFromTheVerticalLosesItsScores() {
		Product product = scoredProduct();
		product.setVertical(null);

		BatchService.clearObsoleteScores(List.of(product), vertical());

		assertThat(product.getScores()).isEmpty();
		assertThat(product.getImpactScoreMeta()).isNull();
	}

	@Test
	void productWithoutOffersKeepsItsLastScore() {
		Product product = scoredProduct();
		product.setOffersCount(0);

		BatchService.clearObsoleteScores(List.of(product), vertical());

		assertThat(product.ecoscore().getValue()).isEqualTo(12.0);
		assertThat(product.getImpactScoreMeta().getMethodologyVersion()).isEqualTo(1);
		assertThat(product.getRanking().getGlobalCount()).isZero();
		assertThat(product.getRanking().getGlobalPosition()).isZero();
		assertThat(product.getScores().values()).allSatisfy(score -> {
			assertThat(score.getRanking()).isNull();
			assertThat(score.getLowestScoreId()).isNull();
			assertThat(score.getHighestScoreId()).isNull();
		});
		assertThat(product.getScores().get("WARRANTY").getValue()).isEqualTo(2.0);
	}

	@Test
	void productWithNullOffersCountIsTreatedAsWithoutOffers() {
		Product product = scoredProduct();
		product.setOffersCount(null);

		BatchService.clearObsoleteScores(List.of(product), vertical());

		assertThat(product.getRanking().getGlobalCount()).isZero();
		assertThat(product.ecoscore().getRanking()).isNull();
	}

	@Test
	void productWithOffersKeepsItsRanks() {
		Product product = scoredProduct();
		product.ecoscore().setRanking(4);

		BatchService.clearObsoleteScores(List.of(product), vertical());

		assertThat(product.getRanking().getGlobalPosition()).isEqualTo(3);
		assertThat(product.getRanking().getGlobalCount()).isEqualTo(10);
		assertThat(product.ecoscore().getRanking()).isEqualTo(4);
	}

	@Test
	void compositeImpactScoreIsRecomputedFromTheStoredSubScores() {
		Product product = scoredProduct();
		product.setOffersCount(0);
		product.ecoscore().setAggregates(Map.of("REFRIGERANT_GWP", 1.0));
		product.ecoscore().setValue(1.2);

		BatchService.clearObsoleteScores(List.of(product), vertical());

		Score impactScore = product.ecoscore();
		// WARRANTY relative 3.0 / 5, single criterion: 3.0 * 4 = 12 / 20
		assertThat(impactScore.getValue()).isEqualTo(12.0);
		assertThat(impactScore.getAggregates()).isEmpty();
		assertThat(impactScore.getRelativ().getValue()).isEqualTo(3.0);
		// no offers: the rank of the earlier cohort is cleared after the recomputation
		assertThat(impactScore.getRanking()).isNull();
		assertThat(product.getRanking().getGlobalPosition()).isZero();
		assertThat(product.getRanking().getGlobalCount()).isZero();
	}

	@Test
	void compositeImpactScoreIsRemovedWhenItCannotBeRecomputed() {
		Product product = scoredProduct();
		product.setOffersCount(0);
		product.ecoscore().setAggregates(Map.of("REFRIGERANT_GWP", 1.0));

		BatchService.clearObsoleteScores(List.of(product), new VerticalConfig());

		assertThat(product.ecoscore()).isNull();
		assertThat(product.getScores()).containsKey("WARRANTY");
		assertThat(product.getRanking().getGlobalPosition()).isZero();
	}

	/**
	 * GOU-1879: in methodology V2, {@code clearObsoleteScores} neither recomputes nor clears a product without offers,
	 * even when its stored ImpactScore is the lot 0 composite defect: the scoring has just rescored it (GOU-5912).
	 */
	@Test
	void v2ProductWithoutOffersIsNeitherRecomputedNorCleared() {
		Product product = scoredProduct();
		product.setOffersCount(0);
		product.ecoscore().setAggregates(Map.of("REFRIGERANT_GWP", 1.0));
		product.ecoscore().setValue(1.2);

		BatchService.clearObsoleteScores(List.of(product), v2Vertical());

		assertThat(product.ecoscore().getValue()).isEqualTo(1.2);
		assertThat(product.ecoscore().getAggregates()).containsKey("REFRIGERANT_GWP");
		assertThat(product.getRanking().getGlobalPosition()).isZero();
		assertThat(product.getImpactScoreMeta().getMethodologyVersion()).isEqualTo(1);
	}

	@Test
	void v2ExcludedProductLosesItsScores() {
		Product product = scoredProduct();
		product.setExcluded(true);

		BatchService.clearObsoleteScores(List.of(product), v2Vertical());

		assertThat(product.getScores()).isEmpty();
		assertThat(product.getImpactScoreMeta()).isNull();
	}

	/**
	 * GOU-2273: a product the classification moved to another vertical is scored by the batch of that vertical,
	 * with its weights and cohort. Neither its scores nor its ranks are touched here.
	 */
	@Test
	void productMovedToAnotherVerticalKeepsItsScores() {
		Product product = scoredProduct();
		product.setVertical("oven");
		product.setOffersCount(0);
		product.ecoscore().setRanking(4);
		product.ecoscore().setAggregates(Map.of("REFRIGERANT_GWP", 1.0));
		product.ecoscore().setValue(1.2);

		BatchService.clearObsoleteScores(List.of(product), vertical());

		assertThat(product.ecoscore().getValue()).isEqualTo(1.2);
		assertThat(product.ecoscore().getAggregates()).containsKey("REFRIGERANT_GWP");
		assertThat(product.ecoscore().getRanking()).isEqualTo(4);
		assertThat(product.getRanking().getGlobalPosition()).isEqualTo(3);
		assertThat(product.getImpactScoreMeta()).isNotNull();
	}

	/** GOU-2273: the cohort of the vertical is the products still in it after the classification. */
	@Test
	void productMovedByTheClassificationIsNotScoredInTheVertical() {
		VerticalConfig vertical = vertical();
		Product staying = scoredProduct();
		Product moved = scoredProduct(9876543210987L);
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		doAnswer(call -> {
			moved.setVertical("oven");
			return null;
		}).when(aggregation).classificationAggregator(eq(vertical), anySet());
		CompletionFacadeService completion = mock(CompletionFacadeService.class);
		ProductRepository repository = repository(vertical, staying, moved);

		batchService(aggregation, completion, repository).batch(vertical);

		assertThat(ids(captureCompleted(completion, vertical))).containsExactly(staying.getId());
		assertThat(ids(captureScored(aggregation, vertical))).containsExactly(staying.getId());
		assertThat(ids(captureIndexed(repository))).containsExactlyInAnyOrder(staying.getId(), moved.getId());
		assertThat(moved.ecoscore().getValue()).isEqualTo(12.0);
		assertThat(moved.getRanking().getGlobalPosition()).isEqualTo(3);
	}

	/** GOU-2273: the aggregation replays the taxonomy after the EPREL completion, the cohort is filtered again. */
	@Test
	void productMovedByTheAggregationIsNotScoredInTheVertical() {
		VerticalConfig vertical = vertical();
		Product staying = scoredProduct();
		Product moved = scoredProduct(9876543210987L);
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		doAnswer(call -> {
			moved.setVertical("oven");
			return null;
		}).when(aggregation).aggregateProducts(eq(vertical), anySet());
		CompletionFacadeService completion = mock(CompletionFacadeService.class);
		ProductRepository repository = repository(vertical, staying, moved);

		batchService(aggregation, completion, repository).batch(vertical);

		assertThat(ids(captureCompleted(completion, vertical))).containsExactlyInAnyOrder(staying.getId(), moved.getId());
		assertThat(ids(captureScored(aggregation, vertical))).containsExactly(staying.getId());
		assertThat(ids(captureIndexed(repository))).containsExactlyInAnyOrder(staying.getId(), moved.getId());
		assertThat(moved.ecoscore().getValue()).isEqualTo(12.0);
	}

	/** GOU-2273: a null offers count used to throw a NullPointerException and stop the whole batch. */
	@Test
	void productWithNullOffersCountDoesNotStopTheVertical() {
		VerticalConfig vertical = vertical();
		Product withOffers = scoredProduct();
		Product unknownOffers = scoredProduct(9876543210987L);
		unknownOffers.setOffersCount(null);
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		CompletionFacadeService completion = mock(CompletionFacadeService.class);
		ProductRepository repository = repository(vertical, withOffers, unknownOffers);

		batchService(aggregation, completion, repository).batch(vertical);

		assertThat(ids(captureCompleted(completion, vertical))).containsExactly(withOffers.getId());
		assertThat(ids(captureScored(aggregation, vertical))).containsExactly(withOffers.getId());
		assertThat(ids(captureIndexed(repository))).containsExactlyInAnyOrder(withOffers.getId(), unknownOffers.getId());
	}

	/**
	 * GOU-4375: with France alone in the cohort, an offer in Austria neither brings a product into it nor changes who
	 * is scored; the setting of the vertical opens it.
	 */
	@Test
	void anOfferOfAMarketOutsideTheCohortDoesNotBringTheProductIntoIt() {
		VerticalConfig vertical = vertical();
		Product french = scoredProduct();
		Product austrian = scoredProduct(9876543210987L);
		austrian.setOffersCount(0);
		austrian.setOffersCount(Market.AT, 2);
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		ProductRepository repository = repository(vertical, french, austrian);

		batchService(aggregation, mock(CompletionFacadeService.class), repository).batch(vertical);

		assertThat(ids(captureScored(aggregation, vertical))).containsExactly(french.getId());
		assertThat(ids(captureIndexed(repository))).containsExactlyInAnyOrder(french.getId(), austrian.getId());
		assertThat(austrian.getRanking().getGlobalPosition()).as("no rank outside the cohort").isZero();
		assertThat(french.getRanking().getGlobalPosition()).isEqualTo(3);

		VerticalConfig withAustria = vertical();
		withAustria.getImpactScoreConfig().setCohortMarkets(EnumSet.of(Market.FR, Market.AT));
		AggregationFacadeService opened = mock(AggregationFacadeService.class);
		batchService(opened, mock(CompletionFacadeService.class), repository(withAustria, french, austrian))
				.batch(withAustria);

		assertThat(ids(captureScored(opened, withAustria))).containsExactlyInAnyOrder(french.getId(), austrian.getId());
	}

	/**
	 * GOU-5820: with {@code impactscore.score-without-offers-verticals}, the products of the vertical that the cohort and
	 * the rescoring of GOU-5912 leave out are scored apart, after them, and none keeps a rank: one never rated, and one
	 * that gets its first offer during the batch.
	 */
	@Test
	void theProductsWithoutOffersAreScoredApartInTheListedVerticals() {
		VerticalConfig vertical = vertical();
		vertical.getImpactScoreConfig().setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V3);
		ImpactScoreV3Config v3 = new ImpactScoreV3Config();
		v3.setCriteriasPonderation(Map.of("WARRANTY", 1.0));
		vertical.getImpactScoreConfig().setV3(v3);
		vertical.getImpactScoreConfig().setScoredWithoutOffers(true);
		Product offered = scoredProduct();
		Product withoutOffers = scoredProduct(9876543210987L);
		withoutOffers.setOffersCount(0);
		Product neverRated = scoredProduct(5678901234567L);
		neverRated.setOffersCount(0);
		neverRated.getScores().remove("ECOSCORE");
		Product offeredMeanwhile = scoredProduct(2345678901234L);
		offeredMeanwhile.setOffersCount(0);
		Product excluded = scoredProduct(3456789012345L);
		excluded.setOffersCount(0);
		excluded.setExcluded(true);
		Product moved = scoredProduct(4567890123456L);
		moved.setOffersCount(0);
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		doAnswer(call -> {
			offeredMeanwhile.setOffersCount(1);
			moved.setVertical("oven");
			return null;
		}).when(aggregation).aggregateProducts(eq(vertical), anySet());
		CompletionFacadeService completion = mock(CompletionFacadeService.class);
		ProductRepository repository = repository(vertical, offered, withoutOffers, neverRated,
				offeredMeanwhile, excluded, moved);

		batchService(aggregation, completion, repository).batch(vertical);

		ArgumentCaptor<Set<Product>> scored = ArgumentCaptor.captor();
		ArgumentCaptor<Set<Product>> rescored = ArgumentCaptor.captor();
		verify(aggregation, times(2)).score(eq(vertical), scored.capture(), rescored.capture());
		assertThat(ids(scored.getAllValues().getFirst())).containsExactly(offered.getId());
		assertThat(ids(scored.getAllValues().getLast()))
				.containsExactlyInAnyOrder(neverRated.getId(), offeredMeanwhile.getId());
		assertThat(ids(rescored.getAllValues().getFirst())).as("as in any vertical").containsExactly(withoutOffers.getId());
		assertThat(rescored.getAllValues().getLast()).isEmpty();
		assertThat(ids(captureCompleted(completion, vertical))).as("no completion for them").containsExactly(offered.getId());
		assertThat(offered.getRanking().getGlobalPosition()).isEqualTo(3);
		assertThat(withoutOffers.getRanking().getGlobalPosition()).isZero();
		assertThat(neverRated.getRanking().getGlobalPosition()).isZero();
		assertThat(offeredMeanwhile.getRanking().getGlobalPosition()).as("ranked by the next batch").isZero();
		assertThat(moved.getRanking().getGlobalPosition()).as("left to its new vertical").isEqualTo(3);
		assertThat(excluded.getScores()).isEmpty();
		assertThat(ids(captureIndexed(repository))).hasSize(6);
	}

	/** GOU-5912: the rated products without offers are rescored beside the cohort; the others keep their state. */
	@Test
	void ratedProductsWithoutOffersAreScoredOutsideTheCohort() {
		VerticalConfig vertical = v2Vertical();
		Product offered = scoredProduct(1L);
		Product withoutOffers = scoredProduct(2L);
		withoutOffers.setOffersCount(0);
		Product neverRated = scoredProduct(3L);
		neverRated.setOffersCount(0);
		neverRated.getScores().clear();
		Product excluded = scoredProduct(4L);
		excluded.setOffersCount(0);
		excluded.setExcluded(true);
		Product moved = scoredProduct(5L);
		moved.setOffersCount(0);
		moved.setVertical("oven");
		List<Product> products = List.of(offered, withoutOffers, neverRated, excluded, moved);

		assertThat(BatchService.ratedWithoutOffers(products, List.of(offered), vertical)).containsExactly(withoutOffers);
	}

	/** GOU-5912: without cohort or weights there is no scale of the day, and the scoring would only erase the scores. */
	@Test
	void productsWithoutOffersKeepTheirScoreWhenThereIsNoScale() {
		Product withoutOffers = scoredProduct();
		withoutOffers.setOffersCount(0);

		assertThat(BatchService.ratedWithoutOffers(List.of(withoutOffers), List.of(), v2Vertical())).isEmpty();
		VerticalConfig unweighted = new VerticalConfig();
		unweighted.setId("tv");
		assertThat(BatchService.ratedWithoutOffers(List.of(withoutOffers), List.of(scoredProduct(2L)), unweighted))
				.isEmpty();
	}

	@Test
	void nothingIsIndexedWhenScoringFails() {
		VerticalConfig vertical = vertical();
		Product product = scoredProduct();

		ProductRepository repository = mock(ProductRepository.class);
		when(repository.getProductsMatchingVerticalId(vertical)).thenReturn(Stream.of(product));
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		doThrow(new IllegalStateException("scoring failure")).when(aggregation).score(eq(vertical), anySet(), anySet());

		new BatchService(aggregation, mock(CompletionFacadeService.class), mock(VerticalsConfigService.class),
				repository, mock(FeedIndexingService.class), mock(FeedService.class),
				mock(SerialisationService.class), mock(ResourceService.class), mock(ApiProperties.class))
				.batch(vertical);

		verify(repository, never()).addToFullindexationQueue(anyCollection());
	}

	/**
	 * GOU-5878: unless a vertical is both in version 3 and listed, the batch scores once, before the proof of the same
	 * products and the writing of the twins, by the same calls as without the setting.
	 */
	@Test
	void outsideTheListOrTheVersion3TheBatchScoresOnceBeforeTheProof() {
		VerticalConfig version3 = v3Vertical();
		for (Map.Entry<VerticalConfig, SameProductSettings> off : List.of(
				Map.entry(version3, SameProductSettings.DEFAULT),
				Map.entry(version3, sameProduct(Set.of("tv"), Set.of())),
				Map.entry(version3, sameProduct(Set.of("tv"), Set.of("oven"))),
				Map.entry(v2Vertical(), sameProduct(Set.of("tv"), Set.of("tv"))),
				Map.entry(vertical(), sameProduct(Set.of("tv"), Set.of("tv"))))) {
			VerticalConfig vertical = off.getKey();
			Product[] pages = twins();
			AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
			when(aggregation.score(eq(vertical), anySet(), anySet())).thenAnswer(call -> {
				assertThat(pages).as("scored before the proof").allSatisfy(page -> {
					assertThat(page.getDuplicateGroup()).isNull();
					assertThat(page.getModelGroup()).isNull();
				});
				return Map.of();
			});
			BatchService batch = batchService(aggregation, mock(CompletionFacadeService.class), repository(vertical, pages));
			batch.setSameProduct(off.getValue());

			batch.batch(vertical);

			verify(aggregation).score(eq(vertical), anySet(), anySet());
			verify(aggregation, never()).score(any(), any(), any(), any());
			assertThat(pages).allSatisfy(page -> {
				assertThat(page.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
				assertThat(page.getModelGroup().getTwins() != null).as("joined view")
						.isEqualTo(!off.getValue().enabledVerticals().isEmpty());
			});
		}
	}

	/**
	 * GOU-5878: a listed vertical in version 3 is scored, proven, then scored again with the models, the products without
	 * offers rated before the batch included both times; the twins are written last. The checks, the snapshot and the
	 * history see the second scores only.
	 */
	@Test
	void aVerticalScoredByModelIsScoredAgainBetweenTheProofAndTheTwins() throws Exception {
		VerticalConfig vertical = v3Vertical();
		Product[] pages = twins();
		Product former = scoredProduct(4_000_000_000_009L);
		former.setOffersCount(0);
		List<Product> all = List.of(pages[0], pages[1], former);
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		when(aggregation.score(eq(vertical), anySet(), anySet())).thenAnswer(call -> {
			// As a product that only its model makes rated: the second list must not be read again
			former.getScores().remove("ECOSCORE");
			all.forEach(page -> assertThat(page.getModelGroup()).isNull());
			return Map.of();
		});
		when(aggregation.score(eq(vertical), anySet(), anySet(), any())).thenAnswer(call -> {
			assertThat(ids(call.getArgument(1))).containsExactlyInAnyOrder(pages[0].getId(), pages[1].getId());
			assertThat(ids(call.getArgument(2))).containsExactly(former.getId());
			assertThat(((ImpactScoreModels) call.getArgument(3)).pageCount()).isEqualTo(2);
			assertThat(pages).allSatisfy(page -> {
				assertThat(page.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
				assertThat(page.getModelGroup().getTwins()).as("the score must not see the twins").isNull();
				assertThat(page.getModelGroup().getTwinAttributes()).isNull();
			});
			all.forEach(page -> page.getScores().put("ECOSCORE", new Score("ECOSCORE", 15.0)));
			return Map.of();
		});
		ProductRepository repository = repository(vertical, all.toArray(Product[]::new));
		BatchService batch = batchService(aggregation, mock(CompletionFacadeService.class), repository);
		batch.setSameProduct(sameProduct(Set.of("tv"), Set.of("tv")));
		ImpactScoreBatchGuard guard = mock(ImpactScoreBatchGuard.class);
		when(guard.verify(eq(vertical), anyCollection())).thenAnswer(call -> {
			Collection<Product> checked = call.getArgument(1);
			assertThat(checked).allSatisfy(page -> assertThat(page.ecoscore().getValue()).isEqualTo(15.0));
			return new ImpactScoreBatchGuard.Report("tv", null, List.of());
		});
		batch.setImpactScoreGuard(guard);
		ImpactScoreHistoryWriter history = mock(ImpactScoreHistoryWriter.class);
		batch.setImpactScoreHistoryWriter(history);

		batch.batch(vertical);

		InOrder order = inOrder(aggregation, guard, history, repository);
		order.verify(aggregation).score(eq(vertical), anySet(), anySet());
		order.verify(aggregation).score(eq(vertical), anySet(), anySet(), any());
		order.verify(guard).verify(eq(vertical), anyCollection());
		order.verify(history).write(eq(vertical), anyCollection(), any(), any());
		order.verify(repository).addToFullindexationQueue(anyCollection());
		assertThat(pages).allSatisfy(page -> assertThat(page.getModelGroup().getTwins()).as("joined view").isNotNull());
	}

	/** GOU-5878: no half-written state. A failure of the proof or of the second scoring leaves everything as indexed. */
	@Test
	void nothingIsIndexedWhenTheProofOrTheSecondScoringFails() throws Exception {
		VerticalConfig vertical = v3Vertical();
		SameProductSettings failingProof = new SameProductSettings(Set.of(), (id, otherId) -> {
			throw new IllegalStateException("proof failure");
		}, Set.of(), Set.of("tv"));
		for (SameProductSettings settings : List.of(failingProof, sameProduct(Set.of(), Set.of("tv")))) {
			AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
			when(aggregation.score(eq(vertical), anySet(), anySet(), any()))
					.thenThrow(new IllegalStateException("second scoring failure"));
			ProductRepository repository = repository(vertical, twins());
			BatchService batch = batchService(aggregation, mock(CompletionFacadeService.class), repository);
			batch.setSameProduct(settings);
			ImpactScoreBatchGuard guard = mock(ImpactScoreBatchGuard.class);
			batch.setImpactScoreGuard(guard);
			ImpactScoreSnapshotRepository snapshots = mock(ImpactScoreSnapshotRepository.class);
			batch.setImpactScoreSnapshotRepository(snapshots);
			ImpactScoreHistoryWriter history = mock(ImpactScoreHistoryWriter.class);
			batch.setImpactScoreHistoryWriter(history);

			OnDemandBatchStatus status = onDemand(batch, vertical);

			assertThat(status.state()).isEqualTo(OnDemandBatchStatus.State.NOT_INDEXED);
			assertThat(status.error()).contains(settings == failingProof ? "proof failure" : "second scoring failure");
			verify(repository, never()).addToFullindexationQueue(anyCollection());
			verifyNoInteractions(snapshots, history);
			verify(guard, never()).verify(eq(vertical), anyCollection());
		}
	}

	/** GOU-5867: the state of a batch on demand tells that nothing was indexed, whichever of both causes. */
	@Test
	void theStateOfTheBatchOnDemandTellsThatNothingWasIndexed() {
		VerticalConfig vertical = vertical();
		AggregationFacadeService failing = mock(AggregationFacadeService.class);
		doThrow(new IllegalStateException("scoring failure")).when(failing).score(eq(vertical), anySet(), anySet());

		OnDemandBatchStatus scoringFailure = onDemand(
				batchService(failing, mock(CompletionFacadeService.class), repository(vertical, scoredProduct())), vertical);

		assertThat(scoringFailure.state()).isEqualTo(OnDemandBatchStatus.State.NOT_INDEXED);
		assertThat(scoringFailure.error()).contains("scoring failure");
		assertThat(scoringFailure.endLine()).isNull();
		assertThat(scoringFailure.alerts()).isEmpty();

		Product outOfBounds = scoredProduct();
		outOfBounds.ecoscore().setValue(42.0);
		ProductRepository repository = repository(vertical, outOfBounds);
		BatchService checked = batchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class),
				repository);
		checked.setImpactScoreGuard(new ImpactScoreBatchGuard(new ImpactScoreGuardProperties(), null));

		OnDemandBatchStatus blocked = onDemand(checked, vertical);

		assertThat(blocked.state()).isEqualTo(OnDemandBatchStatus.State.NOT_INDEXED);
		assertThat(blocked.error()).isEqualTo("ImpactScore checks failed");
		assertThat(blocked.alerts()).anySatisfy(alert -> {
			assertThat(alert.severity()).isEqualTo(ImpactScoreBatchGuard.Severity.BLOCKING);
			assertThat(alert.rule()).isEqualTo("BOUNDS");
			assertThat(alert.message()).contains("42.0");
		});
		verify(repository, never()).addToFullindexationQueue(anyCollection());
	}

	/** GOU-5867: the state gives the line of batch-timings.log, unchanged, and the alerts of an indexed batch. */
	@Test
	void theStateOfAnIndexedBatchGivesItsEndLineAndItsAlerts() {
		VerticalConfig vertical = vertical();
		ImpactScoreBatchGuard guard = mock(ImpactScoreBatchGuard.class);
		when(guard.verify(eq(vertical), anyCollection())).thenThrow(new IllegalStateException("unreadable"));
		BatchService service = batchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class),
				repository(vertical, scoredProduct()));
		service.setImpactScoreGuard(guard);
		Logger timings = (Logger) LoggerFactory.getLogger(BatchService.TIMINGS_LOGGER);
		Level level = timings.getLevel();
		ListAppender<ILoggingEvent> lines = new ListAppender<>();
		lines.start();
		timings.setLevel(Level.INFO);
		timings.addAppender(lines);
		OnDemandBatchStatus indexed;
		try {
			indexed = onDemand(service, vertical);
		} finally {
			timings.detachAppender(lines);
			timings.setLevel(level);
		}

		assertThat(indexed.state()).isEqualTo(OnDemandBatchStatus.State.COMPLETED);
		assertThat(indexed.endLine()).matches("Batch of vertical tv : end in \\d+ s \\(1 products, 1 completed\\) ; "
				+ "load and classification \\d+ s, completion \\d+ s, aggregation \\d+ s, scoring \\d+ s, "
				+ "indexation queue \\d+ s, rejected=0");
		assertThat(lines.list).extracting(ILoggingEvent::getFormattedMessage).contains(indexed.endLine());
		assertThat(indexed.alerts()).as("checks that could not run are not silent").singleElement()
				.satisfies(alert -> assertThat(alert.rule()).isEqualTo("CHECKS_NOT_RUN"));
	}

	/**
	 * GOU-5867: a projection, or the batch of the vertical a product just left, ends with its products queued or not yet
	 * visible to the searches. The batch writes its products whole: it must not load their former version.
	 */
	@Test
	void aBatchOnDemandLoadsItsProductsOnceThoseQueuedBeforeItAreReadable() throws Exception {
		VerticalConfig vertical = vertical();
		vertical.setBatchUnclassifiedStock(true);
		ProductRepository repository = repository(vertical, scoredProduct());
		when(repository.getUnclassifiedProductsMatchingCategories(vertical)).thenReturn(Stream.empty());

		onDemand(batchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class), repository), vertical);

		InOrder order = inOrder(repository);
		order.verify(repository).awaitQueuedProductsWritten(any());
		order.verify(repository).refreshVertical("tv");
		order.verify(repository).countItemsByVertical("tv");
		order.verify(repository).getProductsMatchingVerticalId(vertical);
		order.verify(repository).getUnclassifiedProductsMatchingCategories(vertical);
		order.verify(repository).addToFullindexationQueue(anyCollection());
		order.verify(repository).awaitQueuedProductsWritten(any());
	}

	private static OnDemandBatchStatus onDemand(BatchService service, VerticalConfig vertical) {
		service.startBatch(vertical, false);
		return await().until(service::getOnDemandStatus, status -> status.state() != OnDemandBatchStatus.State.RUNNING);
	}

	private static ProductRepository repository(VerticalConfig vertical, Product... products) {
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.getProductsMatchingVerticalId(vertical)).thenReturn(Stream.of(products));
		return repository;
	}

	/** A batch whose ImpactScore checks are disabled: they are not the subject of these tests. */
	private static BatchService batchService(AggregationFacadeService aggregation, CompletionFacadeService completion,
			ProductRepository repository) {
		BatchService service = new BatchService(aggregation, completion, mock(VerticalsConfigService.class), repository,
				mock(FeedIndexingService.class), mock(FeedService.class), mock(SerialisationService.class),
				mock(ResourceService.class), mock(ApiProperties.class));
		ImpactScoreGuardProperties guard = new ImpactScoreGuardProperties();
		guard.setEnabled(false);
		service.setImpactScoreGuard(new ImpactScoreBatchGuard(guard, null));
		return service;
	}

	@SuppressWarnings("unchecked")
	private static Set<Product> captureCompleted(CompletionFacadeService completion, VerticalConfig vertical) {
		ArgumentCaptor<Set<Product>> completed = ArgumentCaptor.forClass(Set.class);
		verify(completion).processAll(completed.capture(), eq(vertical));
		return completed.getValue();
	}

	@SuppressWarnings("unchecked")
	private static Set<Product> captureScored(AggregationFacadeService aggregation, VerticalConfig vertical) {
		ArgumentCaptor<Set<Product>> scored = ArgumentCaptor.forClass(Set.class);
		verify(aggregation).score(eq(vertical), scored.capture(), anySet());
		return scored.getValue();
	}

	@SuppressWarnings("unchecked")
	private static List<Product> captureIndexed(ProductRepository repository) {
		ArgumentCaptor<Collection<Product>> pages = ArgumentCaptor.forClass(Collection.class);
		verify(repository, atLeastOnce()).addToFullindexationQueue(pages.capture());
		List<Product> indexed = new ArrayList<>();
		pages.getAllValues().forEach(indexed::addAll);
		return indexed;
	}

	private static Set<Long> ids(Collection<Product> products) {
		Set<Long> ids = new HashSet<>();
		products.forEach(product -> ids.add(product.getId()));
		return ids;
	}

	private static VerticalConfig vertical() {
		ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
		impactScoreConfig.setCriteriasPonderation(Map.of("WARRANTY", 1.0));
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("tv");
		vertical.setImpactScoreConfig(impactScoreConfig);
		return vertical;
	}

	private static SameProductSettings sameProduct(Set<String> joined, Set<String> scoredByModel) {
		return new SameProductSettings(joined, SameProductCorrections.NONE, Set.of(), scoredByModel);
	}

	/** Two offered pages of the same model. */
	private static Product[] twins() {
		return Stream.of(4_000_000_000_001L, 4_000_000_000_002L).map(id -> {
			Product page = scoredProduct(id);
			page.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "HISENSE");
			page.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "WFQP901418VM");
			page.setOfferNames(Set.of("Hisense WFQP901418VM"));
			AggregatedPrice offer = new AggregatedPrice();
			offer.setPrice(400.0);
			offer.setDatasourceName("shop");
			offer.setTimeStamp(System.currentTimeMillis());
			page.getPrice().getOffers().add(offer);
			return page;
		}).toArray(Product[]::new);
	}

	private static VerticalConfig v3Vertical() {
		VerticalConfig vertical = v2Vertical();
		ImpactScoreV3Config v3 = new ImpactScoreV3Config();
		v3.setCriteriasPonderation(Map.of("WARRANTY", 1.0));
		vertical.getImpactScoreConfig().setV3(v3);
		vertical.getImpactScoreConfig().setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V3);
		return vertical;
	}

	private static VerticalConfig v2Vertical() {
		VerticalConfig vertical = vertical();
		ImpactScoreV2Config v2 = new ImpactScoreV2Config();
		v2.setCriteriasPonderation(Map.of("WARRANTY", 1.0));
		v2.setMinRealWeightCoverage(0.5);
		vertical.getImpactScoreConfig().setV2(v2);
		vertical.getImpactScoreConfig().setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V2);
		return vertical;
	}

	private static Product scoredProduct() {
		return scoredProduct(1234567890123L);
	}

	private static Product scoredProduct(long gtin) {
		Product product = new Product(gtin);
		product.setVertical("tv");
		product.setOffersCount(1);
		product.getScores().put("ECOSCORE", new Score("ECOSCORE", 12.0));
		Score warranty = new Score("WARRANTY", 2.0);
		Cardinality relativ = new Cardinality();
		relativ.setValue(3.0);
		warranty.setRelativ(relativ);
		product.getScores().put("WARRANTY", warranty);
		EcoScoreRanking ranking = new EcoScoreRanking();
		ranking.setGlobalPosition(3);
		ranking.setGlobalCount(10);
		product.setRanking(ranking);
		ImpactScoreMeta meta = new ImpactScoreMeta();
		meta.setMethodologyVersion(1);
		meta.setStatus(ImpactScoreMeta.Status.RATED.name());
		product.setImpactScoreMeta(meta);
		return product;
	}
}
