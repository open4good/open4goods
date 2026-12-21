package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductNature;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4682: on a product of a vertical, the price aggregation keeps no offer from a row whose own category is a spare
 * part or accessory category, and purges its history entries. Read with the shipped {@code _default.yml} and
 * {@code smartphones.yml}.
 */
class OfferCategoryExclusionTest {

	private static final String CERTIDEAL = "certideal.com";

	/** The Certideal row of the iPhone 15 128 Go 0195949036781 (prod, connector, 2026-12-20). */
	private static final String BATTERY_CATEGORY = "APPAREILS ELECTRONIQUES | TELEPHONIE | BATTERIES NEUVES";

	private static final String BATTERY_URL = "https://track.effiliation.com/servlet/effi.redir?id_compteur=23240971"
			+ "&url=https%3A%2F%2Fcertideal.com%2Fbatteries-neuves%2Fbatterie-macbook-air-11p-2011-2012-12320";

	private static VerticalConfig smartphones;

	private final PriceAggregationService prices = new PriceAggregationService(
			LoggerFactory.getLogger(OfferCategoryExclusionTest.class));

	@BeforeAll
	static void loadRealVerticals() {
		smartphones = new VerticalsConfigService(new SerialisationService(), Mockito.mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver()).getConfigById("smartphones");
	}

	/**
	 * Criterion 1: the battery is no longer an offer of the iPhone 15, the offer stored by an earlier aggregation goes
	 * with it, and its entries of 07/12 and 16/12 leave the best price and merchant histories. Cdiscount's 389 EUR
	 * becomes the best occasion price.
	 */
	@Test
	void theCertidealBatteryIsDroppedFromTheIphone15WithItsHistory() throws Exception {
		long now = System.currentTimeMillis();
		long dec7 = now - Duration.ofDays(13).toMillis();
		long dec16 = now - Duration.ofDays(4).toMillis();
		Product iphone15 = new Product(195949036781L);
		iphone15.setVertical("smartphones");
		AggregatedPrice storedBattery = new AggregatedPrice(
				fragment(CERTIDEAL, BATTERY_URL, "Batterie neuve", BATTERY_CATEGORY, 44.99));
		storedBattery.setTimeStamp(now - Duration.ofHours(20).toMillis());
		iphone15.getPrice().getOffers().add(storedBattery);
		PriceHistory cdiscount = new PriceHistory(dec7 - Duration.ofDays(1).toMillis(), 399.0, "cdiscount.com");
		iphone15.getPrice().setOccasionPricehistory(new ArrayList<>(List.of(cdiscount,
				new PriceHistory(dec7, 44.99, CERTIDEAL), new PriceHistory(dec16, 44.99, CERTIDEAL))));
		iphone15.getPrice().setOccasionMerchantPricehistory(new ArrayList<>(List.of(cdiscount,
				new PriceHistory(dec7, 44.99, CERTIDEAL), new PriceHistory(dec16, 44.99, CERTIDEAL))));

		prices.onDataFragment(fragment("cdiscount.com", "https://example.com/cdiscount",
				"APPLE iPhone 15 128GB Green (2023) - Reconditionné - Excellent état",
				"TELEPHONIE - GPS | TELEPHONIE - GPS > SMARTPHONE - MOBILE > SMARTPHONE | SMARTPHONE - MOBILE | SMARTPHONE",
				389.0), iphone15, smartphones);
		prices.onDataFragment(fragment(CERTIDEAL, BATTERY_URL, "Batterie neuve", BATTERY_CATEGORY, 44.99), iphone15,
				smartphones);

		assertThat(iphone15.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("cdiscount.com");
		assertThat(iphone15.getOffersCount()).isEqualTo(1);
		assertThat(iphone15.getPrice().getMinPrice().getPrice()).isEqualTo(389.0);
		assertThat(iphone15.getPrice().getOccasionPricehistory()).extracting(PriceHistory::getPrice)
				.doesNotContain(44.99).contains(399.0, 389.0);
		assertThat(iphone15.getPrice().getOccasionMerchantPricehistory()).extracting(PriceHistory::getPrice)
				.doesNotContain(44.99).contains(399.0, 389.0);
	}

	/**
	 * GOU-4803: the copy of the row kept for another feed of Certideal ({@code price.feedOffers}) goes too, or the dry
	 * run and the mode on would keep it.
	 */
	@Test
	void theCopyOfTheRowKeptForAnotherFeedIsDroppedToo(@TempDir Path folder) throws Exception {
		PriceAggregationService dryRun = new PriceAggregationService(LoggerFactory.getLogger(OfferCategoryExclusionTest.class),
				null, new OfferExpiryByFeedRead(Mode.DRY_RUN, 0.7,
						new FeedReadJournalService(folder.resolve("journal.json"), Clock.systemUTC())));
		Product iphone15 = new Product(195949036781L);
		iphone15.setVertical("smartphones");
		AggregatedPrice keptCopy = new AggregatedPrice(
				fragment(CERTIDEAL, BATTERY_URL, "Batterie neuve", BATTERY_CATEGORY, 44.99));
		keptCopy.setTimeStamp(System.currentTimeMillis() - Duration.ofHours(20).toMillis());
		keptCopy.setFeedKey("certideal-awin.yml | https://productdata.awin.com #0123456789ab");
		iphone15.getPrice().getFeedOffers().add(keptCopy);

		dryRun.onDataFragment(fragment(CERTIDEAL, BATTERY_URL, "Batterie neuve", BATTERY_CATEGORY, 44.99), iphone15,
				smartphones);

		assertThat(iphone15.getPrice().getFeedOffers()).isEmpty();
		assertThat(iphone15.getPrice().getOffers()).isEmpty();
	}

	/** Criterion 2: a phone sold with a new battery, in a phone category, stays an offer. */
	@Test
	void anIphoneWithANewBatteryInAPhoneCategoryStays() throws Exception {
		Product iphone12 = new Product(194252030578L);
		iphone12.setVertical("smartphones");

		prices.onDataFragment(fragment(CERTIDEAL, "https://example.com/iphone12",
				"iPhone 12 64 Go Noir - Reconditionné - avec BATTERIE NEUVE",
				"APPAREILS ELECTRONIQUES | TELEPHONIE | IPHONE", 229.0), iphone12, smartphones);

		assertThat(iphone12.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly(CERTIDEAL);
	}

	/**
	 * Real smartphones filed by JPG under a parent node that names accessories (130 of 13,255 smartphones with offers,
	 * prod, connector, 2026-12-20): {@code & ACCESSOIRES} is an {@code offerNeutralCategoryFragments}, the offers stay.
	 */
	@Test
	void aPhoneUnderAPhonesAndAccessoriesNodeStays() throws Exception {
		Product phone = new Product(7322460087203L);
		phone.setVertical("smartphones");

		prices.onDataFragment(fragment("JPG - Cashback & Reward", "https://example.com/jpg", "Smartphone 128 Go",
				"SMARTPHONES | TELEPHONES PORTABLES & ACCESSOIRES", 299.0), phone, smartphones);

		assertThat(phone.getOffersCount()).isEqualTo(1);
		assertThat(smartphones.categoryNature("SMARTPHONES | TELEPHONES PORTABLES & ACCESSOIRES"))
				.as("the nature still reads the accessory marker").isEqualTo(ProductNature.ACCESSORY);
	}

	/** Criterion 3: a product without vertical keeps the offer, whatever its category. */
	@Test
	void aProductWithoutVerticalKeepsTheOffer() throws Exception {
		Product battery = new Product(3700000000017L);

		prices.onDataFragment(fragment(CERTIDEAL, BATTERY_URL, "Batterie neuve", BATTERY_CATEGORY, 44.99), battery,
				smartphones);

		assertThat(battery.getOffersCount()).isEqualTo(1);
		assertThat(battery.getPrice().getMinPrice().getPrice()).isEqualTo(44.99);
	}

	/** The PC component markers stay neutral for the offers too: a graphics card of a laptop row is not dropped. */
	@Test
	void theNatureNeutralFragmentsAreRespected() {
		assertThat(smartphones.offerCategoryNature(BATTERY_CATEGORY)).isEqualTo(ProductNature.SPARE_PART);
		assertThat(smartphones.offerCategoryNature("INFORMATIQUE | COMPOSANTS | CARTE GRAPHIQUE")).isNull();
		assertThat(smartphones.offerCategoryNature("PACK TV LED ET ACCESSOIRES")).isNull();
		assertThat(smartphones.offerCategoryNature(
				"TELEPHONIE - GPS | TELEPHONIE - GPS > ACCESSOIRE TELEPHONE > COQUE TELEPHONE - BUMPER TELEPHONE"))
				.isEqualTo(ProductNature.ACCESSORY);
		assertThat(smartphones.offerCategoryNature(null)).isNull();
	}

	/** The offers dropped for their title lose their history entries as well, and only theirs. */
	@Test
	void purgeHistoryRemovesTheEntriesOfTheDroppedOffersOnly() {
		long now = System.currentTimeMillis();
		Product product = new Product(195949821967L);
		PriceHistory certidealOther = new PriceHistory(now - 2_000, 649.0, CERTIDEAL);
		PriceHistory sameMerchantOtherPrice = new PriceHistory(now - 1_000, 899.0, CERTIDEAL);
		PriceHistory otherMerchantSamePrice = new PriceHistory(now - 1_000, 649.0, "fnac.com");
		PriceHistory legacy = new PriceHistory(now - 3_000, 649.0, null);
		product.getPrice().setNewPricehistory(List.of(legacy, certidealOther, otherMerchantSamePrice));
		product.getPrice().setNewMerchantPricehistory(
				new ArrayList<>(List.of(certidealOther, sameMerchantOtherPrice, otherMerchantSamePrice)));
		AggregatedPrice dropped = new AggregatedPrice(649.0, Currency.EUR);
		dropped.setDatasourceName(CERTIDEAL);

		PriceAggregationService.purgeHistory(product.getPrice(), List.of(dropped));

		assertThat(product.getPrice().getNewPricehistory()).containsExactly(legacy, otherMerchantSamePrice);
		assertThat(product.getPrice().getNewMerchantPricehistory()).containsExactly(sameMerchantOtherPrice,
				otherMerchantSamePrice);
	}

	private static DataFragment fragment(String datasource, String url, String name, String category, double price) {
		DataFragment fragment = DataFragment.newOffer(url, datasource);
		fragment.addName(name);
		fragment.setCategory(category);
		fragment.setProductState(ProductCondition.OCCASION);
		fragment.setInStock(InStock.INSTOCK);
		Price value = new Price();
		value.setCurrency(Currency.EUR);
		value.setPrice(price);
		value.setTimeStamp(System.currentTimeMillis());
		fragment.setPrice(value);
		return fragment;
	}
}
