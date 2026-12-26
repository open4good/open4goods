package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * Unit tests for {@link ProductIndexability}: an active offer or a score of the current methodology makes a product
 * page indexable, nothing else does (GOU-2705).
 */
class ProductIndexabilityTest {

	private static final long NOW = 1_795_000_000_000L;
	private static final Duration MAX_AGE = Duration.ofDays(2);

	@Test
	void productWithAnActiveOfferIsIndexable() {
		Product product = new Product(1L);
		product.getPrice().getOffers().add(offer(NOW - Duration.ofHours(3).toMillis()));

		assertThat(ProductIndexability.hasActiveOffer(product, NOW, MAX_AGE)).isTrue();
		assertThat(ProductIndexability.isIndexable(product, v2Vertical(), NOW, MAX_AGE)).isTrue();
	}

	@Test
	void productWithOnlyStaleOrUndatedOffersAndNoScoreIsNotIndexable() {
		Product product = new Product(1L);
		product.getPrice().getOffers().add(offer(NOW - Duration.ofDays(3).toMillis()));
		product.getPrice().getOffers().add(offer(null));

		assertThat(ProductIndexability.hasActiveOffer(product, NOW, MAX_AGE)).isFalse();
		assertThat(ProductIndexability.isIndexable(product, v2Vertical(), NOW, MAX_AGE)).isFalse();
	}

	@Test
	void offerExactlyAtTheMaximumAgeIsStillActive() {
		assertThat(ProductIndexability.isActiveOffer(offer(NOW - MAX_AGE.toMillis()), NOW, MAX_AGE)).isTrue();
		assertThat(ProductIndexability.isActiveOffer(offer(NOW - MAX_AGE.toMillis() - 1), NOW, MAX_AGE)).isFalse();
		assertThat(ProductIndexability.isActiveOffer(null, NOW, MAX_AGE)).isFalse();
	}

	@Test
	void productWithoutOfferButWithAV2ScoreIsIndexableInAV2Vertical() {
		Product product = scored(2);

		assertThat(ProductIndexability.shownImpactScore(product, v2Vertical())).isNotNull();
		assertThat(ProductIndexability.isIndexable(product, v2Vertical(), NOW, MAX_AGE)).isTrue();
	}

	@Test
	void legacyOrV1ScoreDoesNotMakeAProductIndexableOnceTheVerticalIsInV2() {
		Product legacy = scored(null);
		Product v1 = scored(1);

		assertThat(ProductIndexability.isIndexable(legacy, v2Vertical(), NOW, MAX_AGE)).isFalse();
		assertThat(ProductIndexability.isIndexable(v1, v2Vertical(), NOW, MAX_AGE)).isFalse();
	}

	@Test
	void verticalStillInV1KeepsItsV1Scores() {
		VerticalConfig v1Vertical = vertical(null);
		Product legacyWithOffers = scored(null);
		legacyWithOffers.setOffersCount(1);

		assertThat(ProductIndexability.isIndexable(legacyWithOffers, v1Vertical, NOW, MAX_AGE)).isTrue();
		// GOU-4734: without offers, a legacy score (no revision) is outdated
		assertThat(ProductIndexability.isIndexable(scored(null), v1Vertical, NOW, MAX_AGE)).isFalse();
		assertThat(ProductIndexability.isIndexable(scored(1), v1Vertical, NOW, MAX_AGE)).isTrue();
		assertThat(ProductIndexability.isIndexable(scored(2), v1Vertical, NOW, MAX_AGE)).isFalse();
	}

	@Test
	void withoutOffersOnlyAScoreOfTheCurrentRevisionIsShown() {
		Product oldRevision = scored(2);
		oldRevision.getImpactScoreMeta().setMethodologyRevision("0123abcd");
		Product noRevision = scored(2);
		noRevision.getImpactScoreMeta().setMethodologyRevision(null);

		assertThat(ProductIndexability.shownImpactScore(oldRevision, v2Vertical())).isNull();
		assertThat(ProductIndexability.shownImpactScore(noRevision, v2Vertical())).isNull();
		assertThat(ProductIndexability.isIndexable(oldRevision, v2Vertical(), NOW, MAX_AGE)).isFalse();
		// with offers the next batch rescores it: shown meanwhile
		oldRevision.setOffersCount(2);
		assertThat(ProductIndexability.shownImpactScore(oldRevision, v2Vertical())).isNotNull();
	}

	@Test
	void theStrictRuleNeedsAnActiveOfferOfTheMarketAndAV2Score() {
		Product product = scored(2);
		assertThat(strict(product, v2Vertical())).as("ImpactScore V2 without offer").isFalse();

		product.getPrice().getOffers().add(offer(NOW));
		assertThat(strict(product, v2Vertical())).as("an offer without market is French").isFalse();

		AggregatedPrice austrian = offer(NOW - Duration.ofDays(3).toMillis());
		austrian.setMarket(Market.AT);
		product.getPrice().getOffers().add(austrian);
		assertThat(strict(product, v2Vertical())).as("stale Austrian offer").isFalse();

		austrian.setTimeStamp(NOW);
		assertThat(strict(product, v2Vertical())).isTrue();

		product.setScores(null);
		assertThat(strict(product, v2Vertical())).as("no score").isFalse();
	}

	@Test
	void theStrictRuleRefusesAVerticalStillInV1() {
		Product product = scored(1);
		AggregatedPrice austrian = offer(NOW);
		austrian.setMarket(Market.AT);
		product.getPrice().getOffers().add(austrian);

		assertThat(strict(product, vertical(null))).isFalse();
		assertThat(strict(product, null)).isFalse();
	}

	@Test
	void theDefaultRuleReadsTheOffersOfItsMarketOnly() {
		Product product = new Product(1L);
		AggregatedPrice austrian = offer(NOW);
		austrian.setMarket(Market.AT);
		product.getPrice().getOffers().add(austrian);

		assertThat(relaxed(product, Market.FR)).isFalse();
		assertThat(relaxed(product, Market.AT)).isTrue();
		assertThat(relaxed(scored(2), Market.FR)).as("a score is enough").isTrue();
		assertThat(ProductIndexRule.defaultFor(Edition.FR_FR)).isEqualTo(ProductIndexRule.OFFER_OR_SCORE);
		assertThat(ProductIndexRule.defaultFor(Edition.DE_AT)).isEqualTo(ProductIndexRule.OFFER_AND_SCORE);
		assertThat(ProductIndexRule.defaultFor(Edition.FR_BE)).isEqualTo(ProductIndexRule.OFFER_AND_SCORE);
	}

	private static boolean strict(Product product, VerticalConfig vertical) {
		return ProductIndexability.isIndexable(product, vertical, ProductIndexRule.OFFER_AND_SCORE, Market.AT, NOW,
				MAX_AGE);
	}

	private static boolean relaxed(Product product, Market market) {
		return ProductIndexability.isIndexable(product, v2Vertical(), ProductIndexRule.OFFER_OR_SCORE, market, NOW,
				MAX_AGE);
	}

	@Test
	void productWithNeitherOfferNorScoreIsNotIndexable() {
		Product product = new Product(1L);
		product.setScores(null);

		assertThat(ProductIndexability.isIndexable(product, v2Vertical(), NOW, MAX_AGE)).isFalse();
		assertThat(ProductIndexability.isIndexable(null, v2Vertical(), NOW, MAX_AGE)).isFalse();
	}

	private static AggregatedPrice offer(Long timeStamp) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setPrice(499.0);
		offer.setDatasourceName("shop-" + timeStamp);
		offer.setTimeStamp(timeStamp);
		return offer;
	}

	private static Product scored(Integer methodologyVersion) {
		Product product = new Product(1L);
		Map<String, Score> scores = new HashMap<>();
		scores.put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, 14.0));
		product.setScores(scores);
		if (methodologyVersion != null) {
			ImpactScoreMeta meta = new ImpactScoreMeta();
			meta.setMethodologyVersion(methodologyVersion);
			meta.setMethodologyRevision(vertical(methodologyVersion).getImpactScoreConfig().getMethodologyRevision());
			product.setImpactScoreMeta(meta);
		}
		return product;
	}

	private static VerticalConfig v2Vertical() {
		return vertical(ImpactScoreConfig.METHODOLOGY_V2);
	}

	private static VerticalConfig vertical(Integer methodologyVersionOverride) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("tv");
		ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
		impactScoreConfig.setMethodologyVersionOverride(methodologyVersionOverride);
		vertical.setImpactScoreConfig(impactScoreConfig);
		return vertical;
	}
}
