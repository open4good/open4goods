package org.open4goods.model.price;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Prices of a product by market (GOU-4375, ADR 0025 section 4): separation of the offers, stored shape, index paths and
 * their mapping.
 */
class MarketPricesTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Test
	void anOfferJoinsThePricesOfItsMarketAndTheFeedKeysCoverThemAll() {
		AggregatedPrices prices = new AggregatedPrices();
		prices.addOffer(offer("fnac.com", "fnac.yml|1", 499.0, Market.FR));
		// Put with the French ones: moved, never computed with them
		prices.getOffers().add(offer("shop.at", "shop-at.yml|1", 399.0, Market.AT));
		prices.getFeedOffers().add(offer("shop.at", "shop-at.yml|2", 398.0, Market.AT));

		prices.separateMarkets();
		prices.refreshDatasources();

		assertThat(prices.getOffers()).extracting(AggregatedPrice::getDatasourceName).containsExactly("fnac.com");
		assertThat(prices.getFeedOffers()).isEmpty();
		assertThat(prices.forMarket(Market.AT).getOffers()).extracting(AggregatedPrice::getPrice).containsExactly(399.0);
		assertThat(prices.forMarket(Market.AT).getFeedOffers()).extracting(AggregatedPrice::getPrice).containsExactly(398.0);
		assertThat(prices.knownMarkets()).containsExactly(Market.FR, Market.AT);
		assertThat(prices.getDatasources()).containsExactlyInAnyOrder("fnac.com", "shop.at");
		assertThat(prices.getOfferFeedKeys()).containsExactlyInAnyOrder("fnac.yml|1", "shop-at.yml|1", "shop-at.yml|2");
	}

	@Test
	void readingAMarketWithoutOfferCreatesNothing() {
		Product product = new Product(1L);

		assertThat(product.getPrice().forMarket(Market.BE).getOffers()).isEmpty();
		assertThat(product.offersCount(Market.BE)).isZero();
		assertThat(product.getPrice().getMarkets()).isNull();

		product.getPrice().forMarketToUpdate(Market.BE);
		product.getPrice().dropEmptyMarkets();
		assertThat(product.getPrice().getMarkets()).as("nothing to keep").isNull();

		product.getPrice().forMarketToUpdate(Market.BE).getLastOfferSeen().put(ProductCondition.NEW, 1L);
		product.getPrice().dropEmptyMarkets();
		assertThat(product.getPrice().getMarkets()).as("its past offers are kept").containsOnlyKeys(Market.BE);
	}

	@Test
	void theMarketsAreStoredUnderTheirCountryAndOnlyWhenTheyExist() {
		Product product = new Product(1L);
		product.getPrice().addOffer(offer("fnac.com", "fnac.yml|1", 499.0, Market.FR));
		product.setOffersCount(1);
		assertThat(written(product).containsKey("markets")).isFalse();
		assertThat(json(product).has("markets")).as("scripted updates of the sweeps").isFalse();

		AggregatedPrice austrian = offer("shop.at", "shop-at.yml|1", 399.0, Market.AT);
		product.getPrice().addOffer(austrian);
		MarketPrices market = product.getPrice().getMarkets().get(Market.AT);
		market.setOffersCount(1);
		market.setMinPrice(austrian);
		market.setNewPricehistory(List.of(new PriceHistory(1L, 399.0, "shop.at")));

		assertThat(json(product).at("/markets/AT/offersCount").asInt()).isEqualTo(1);
		assertThat(json(product).at("/markets/AT/minPrice/price").asDouble()).isEqualTo(399.0);

		Document document = Document.create();
		converter().write(product, document);
		assertThat(document.toJson()).doesNotContain("MarketPrices");
		Product read = converter().read(Product.class, Document.parse(document.toJson()));
		assertThat(read.offersCount(Market.AT)).isEqualTo(1);
		assertThat(read.offersCount(Market.FR)).isEqualTo(1);
		AggregatedPrices prices = read.getPrice().forMarket(Market.AT);
		assertThat(prices.getMinPrice().getPrice()).isEqualTo(399.0);
		assertThat(prices.getOffers()).extracting(AggregatedPrice::getMarket).containsExactly(Market.AT);
		assertThat(prices.getNewPricehistory()).containsExactly(new PriceHistory(1L, 399.0, "shop.at"));
	}

	@Test
	void theFrenchPathsStayWhereTheyAreAndTheOtherMarketsAreUnderTheirCountry() {
		assertThat(MarketPriceFields.path(Market.FR, "offersCount")).isEqualTo("offersCount");
		assertThat(MarketPriceFields.path(null, "price.minPrice.price")).isEqualTo("price.minPrice.price");
		assertThat(MarketPriceFields.path(Market.AT, "offersCount")).isEqualTo("price.markets.AT.offersCount");
		assertThat(MarketPriceFields.path(Market.AT, "price.minPrice.price"))
				.isEqualTo("price.markets.AT.minPrice.price");
		assertThat(MarketPriceFields.path(Market.AT, "price.offerFeedKeys")).isEqualTo("price.offerFeedKeys");
		assertThat(MarketPriceFields.path(Market.AT, "price.datasources")).isEqualTo("price.datasources");
		assertThat(MarketPriceFields.path(Market.AT, "scores.ECOSCORE.value")).isEqualTo("scores.ECOSCORE.value");
	}

	/** Adding a market to the enum without its mapping would leave its prices out of every filter and sort. */
	@ParameterizedTest
	@EnumSource(Market.class)
	void everyMarketIsMappedAsFrance(Market market) throws IOException {
		try (InputStream mapping = Product.class.getResourceAsStream("/product-mappings.json")) {
			JsonNode properties = JSON.readTree(mapping).get("properties");
			assertThat(properties.at("/price/properties/markets/properties").has("FR")).isFalse();
			for (String field : List.of(MarketPriceFields.OFFERS_COUNT, MarketPriceFields.CONDITIONS,
					MarketPriceFields.MIN_PRICE, MarketPriceFields.MIN_PRICE_TIMESTAMP,
					MarketPriceFields.MIN_PRICE_EXPIRES_AT, MarketPriceFields.MIN_PRICE_CONDITION)) {
				JsonNode french = mapping(properties, field);
				assertThat(french.isMissingNode()).isFalse();
				assertThat(mapping(properties, MarketPriceFields.path(market, field)))
						.as("mapping of %s on %s", field, market).isEqualTo(french);
			}
		}
	}

	private static JsonNode mapping(JsonNode properties, String path) {
		return properties.at("/" + path.replace(".", "/properties/"));
	}

	private static Document written(Product product) {
		Document document = Document.create();
		converter().write(product, document);
		return Document.parse(document.toJson()).get("price") instanceof java.util.Map<?, ?> price
				? Document.from(price.entrySet().stream()
						.filter(e -> e.getValue() != null)
						.collect(java.util.stream.Collectors.toMap(e -> String.valueOf(e.getKey()), e -> (Object) e.getValue())))
				: Document.create();
	}

	private static JsonNode json(Product product) {
		return JSON.valueToTree(product.getPrice());
	}

	private static MappingElasticsearchConverter converter() {
		SimpleElasticsearchMappingContext context = new SimpleElasticsearchMappingContext();
		context.setSimpleTypeHolder(new ElasticsearchCustomConversions(List.of()).getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(context);
		converter.afterPropertiesSet();
		return converter;
	}

	private static AggregatedPrice offer(String datasource, String feedKey, double price, Market market) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setDatasourceName(datasource);
		offer.setFeedKey(feedKey);
		offer.setPrice(price);
		offer.setMarket(market);
		offer.setTimeStamp(1L);
		offer.setProductState(ProductCondition.NEW);
		return offer;
	}
}
