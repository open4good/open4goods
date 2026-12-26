package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.data.elasticsearch.core.query.Query;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-3099: the expired price sweep against a real Elasticsearch with the production {@code product-mappings.json}:
 * the painless update replaces {@code price} and {@code offersCount} and keeps {@code lastChange}, its guard leaves a
 * product changed between the read and the write as it is, and the selection skips healthy and dead products. Run by
 * failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl api -am -Dit.test=PriceExpirySweepServiceIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class PriceExpirySweepServiceIT {

    /** Best offer expired, a fresh more expensive offer of another merchant. */
    private static final long EXPIRED_BEST = 3_000_000_000_021L;
    /** All offers expired, the product still alive. */
    private static final long ALL_EXPIRED = 3_000_000_000_022L;
    /** Best offer expired, but the ingestion aggregates the product between the read and the write. */
    private static final long CHANGED_MEANWHILE = 3_000_000_000_023L;
    /** Fresh best offer: not selected. */
    private static final long HEALTHY = 3_000_000_000_024L;
    /** Best offer expired, no data for a week (dead product): not selected. */
    private static final long DEAD = 3_000_000_000_025L;

    /** Healthy in France, its Austrian offer expired. */
    private static final long EXPIRED_IN_AUSTRIA = 3_000_000_000_026L;
    /** Offered in Austria only, its best offer expired there: no French date to sort on. */
    private static final long AUSTRIAN_A = 3_000_000_000_027L;
    private static final long AUSTRIAN_B = 3_000_000_000_028L;
    /** Offered in Austria only, by a fresh offer: not selected. */
    private static final long AUSTRIAN_HEALTHY = 3_000_000_000_029L;

    /** Healthy in France, the offer of a second market of a French source expired in Belgium (GOU-5237). */
    private static final long EXPIRED_IN_BELGIUM = 3_000_000_000_030L;

    private static final long NOW = System.currentTimeMillis();
    private static final long FRESH = NOW - Duration.ofHours(1).toMillis();
    private static final long EXPIRED = NOW - Duration.ofDays(3).toMillis();
    private static final long LAST_CHANGE = NOW - Duration.ofHours(2).toMillis();
    private static final long CONCURRENT_LAST_CHANGE = NOW - Duration.ofMinutes(1).toMillis();

    static ElasticsearchClient client;
    static ElasticsearchOperations operations;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress())
                .build();
        client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(Product.class).createWithMapping();

        // Same expiry and lastChange for the three selected products: pages of 2 split them on the tie-break only
        Product expiredBest = product(EXPIRED_BEST, LAST_CHANGE, offer("darty.com", 599.0, EXPIRED),
                offer("fnac.com", 649.0, FRESH));
        Product allExpired = product(ALL_EXPIRED, LAST_CHANGE, offer("darty.com", 599.0, EXPIRED),
                offer("fnac.com", 649.0, EXPIRED));
        Product changedMeanwhile = product(CHANGED_MEANWHILE, LAST_CHANGE, offer("darty.com", 599.0, EXPIRED),
                offer("fnac.com", 649.0, FRESH));
        Product healthy = product(HEALTHY, LAST_CHANGE, offer("darty.com", 599.0, FRESH),
                offer("fnac.com", 649.0, EXPIRED));
        Product dead = product(DEAD, NOW - Duration.ofDays(7).toMillis(), offer("darty.com", 599.0, EXPIRED),
                offer("fnac.com", 649.0, FRESH));
        Product expiredInAustria = austrian(product(EXPIRED_IN_AUSTRIA, LAST_CHANGE, offer("darty.com", 599.0, FRESH),
                offer("fnac.com", 649.0, FRESH)), offer("mediamarkt.at", 499.0, EXPIRED));
        Product austrianHealthy = austrian(new Product(AUSTRIAN_HEALTHY), offer("mediamarkt.at", 499.0, FRESH));
        Product expiredInBelgium = product(EXPIRED_IN_BELGIUM, LAST_CHANGE, offer("darty.com", 599.0, FRESH),
                offer("fnac.com", 649.0, FRESH));
        SecondMarket belgium = new SecondMarket(Market.BE, Set.of("tv"));
        AggregatedPrice expiredCopy = offer("cdiscount.com", 499.0, EXPIRED).forSecondMarket(belgium);
        expiredInBelgium.getPrice().addOffer(expiredCopy);
        expiredInBelgium.getPrice().addOffer(offer("darty.com", 599.0, FRESH).forSecondMarket(belgium));
        expiredInBelgium.getPrice().forMarketToUpdate(Market.BE).setMinPrice(expiredCopy);
        expiredInBelgium.setOffersCount(Market.BE, 2);
        operations.save(List.of(expiredBest, allExpired, changedMeanwhile, healthy, dead, expiredInAustria,
                expiredInBelgium, austrian(new Product(AUSTRIAN_A), offer("mediamarkt.at", 499.0, EXPIRED)),
                austrian(new Product(AUSTRIAN_B), offer("mediamarkt.at", 499.0, EXPIRED),
                        offer("cyberport.at", 549.0, FRESH)), austrianHealthy),
                IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    /** A product as the last aggregation left it: the cheapest offer is the best one, two offers counted. */
    private static Product product(long id, long lastChange, AggregatedPrice cheapest, AggregatedPrice other) {
        Product product = new Product(id);
        product.setVertical("tv");
        product.getOfferNames().add("Téléviseur OLED 55 pouces " + id);
        product.setLastChange(lastChange);
        product.getGtinInfos().setNormalizedGtin14(String.format("%014d", id));
        product.getPrice().getOffers().add(cheapest);
        product.getPrice().getOffers().add(other);
        product.getPrice().setMinPrice(cheapest);
        product.getPrice().getConditions().add(ProductCondition.NEW);
        product.setOffersCount(2);
        return product;
    }

    /** The product with offers in Austria too, the first one the best. */
    private static Product austrian(Product product, AggregatedPrice... offers) {
        product.setVertical("tv");
        product.setLastChange(LAST_CHANGE);
        // Last sort key of the pages: without it, two products without French offer are a tie
        product.getGtinInfos().setNormalizedGtin14(String.format("%014d", product.getId()));
        AggregatedPrices prices = product.getPrice().forMarketToUpdate(Market.AT);
        for (AggregatedPrice offer : offers) {
            offer.setMarket(Market.AT);
            prices.getOffers().add(offer);
        }
        prices.setMinPrice(offers[0]);
        prices.getConditions().add(ProductCondition.NEW);
        product.setOffersCount(Market.AT, offers.length);
        return product;
    }

    private static AggregatedPrice offer(String datasource, double price, long seenAt) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName(datasource);
        offer.setUrl("https://" + datasource + "/offer");
        offer.setOfferName("ACME OLED55");
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setProductState(ProductCondition.NEW);
        offer.setTimeStamp(seenAt);
        return offer;
    }

    @Test
    void correctsExpiredBestOffersAndKeepsConcurrentChanges() {
        // Reads like the production repository, then lets the ingestion aggregate one product before the bulk
        ProductRepository repository = new ProductRepository(operations) {
            @Override
            public SearchHits<Product> search(Query query, String indexName) {
                SearchHits<Product> hits = super.search(query, indexName);
                try {
                    client.update(u -> u.index(indexName).id(String.valueOf(CHANGED_MEANWHILE))
                            .doc(Map.of("lastChange", CONCURRENT_LAST_CHANGE, "offersCount", 7)), Map.class);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return hits;
            }
        };
        PriceExpirySweepService sweep = new PriceExpirySweepService(repository, client,
                Product.INDEX_ALIAS, 2, 100);

        PriceExpirySweepService.SweepReport report = sweep.sweep(NOW);

        // Pages of 2: the last ones start after products without any French best offer
        assertThat(report.selected()).isEqualTo(7);
        assertThat(report.updated()).isEqualTo(6);
        assertThat(report.noop()).isEqualTo(1);
        assertThat(report.failed()).isZero();

        Product expiredBest = get(EXPIRED_BEST);
        assertThat(expiredBest.getLastChange()).isEqualTo(LAST_CHANGE);
        assertThat(expiredBest.getOffersCount()).isEqualTo(1);
        assertThat(expiredBest.getPrice().getMinPrice().getDatasourceName()).isEqualTo("fnac.com");
        assertThat(expiredBest.getPrice().getMinPrice().getPrice()).isEqualTo(649.0);
        assertThat(expiredBest.getPrice().getMinPrice().getTimeStamp()).isEqualTo(FRESH);
        assertThat(expiredBest.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
                .containsExactly("fnac.com");
        assertThat(expiredBest.getPrice().getConditions()).containsExactly(ProductCondition.NEW);
        // The other fields are not rewritten
        assertThat(expiredBest.getVertical()).isEqualTo("tv");
        assertThat(expiredBest.getOfferNames()).containsExactly("Téléviseur OLED 55 pouces " + EXPIRED_BEST);

        Product allExpired = get(ALL_EXPIRED);
        assertThat(allExpired.getLastChange()).isEqualTo(LAST_CHANGE);
        assertThat(allExpired.getOffersCount()).isZero();
        assertThat(allExpired.getPrice().getMinPrice()).isNull();
        assertThat(allExpired.getPrice().getOffers()).isEmpty();
        assertThat(allExpired.getPrice().getConditions()).isEmpty();

        // The guard saw the new lastChange: the concurrent write is kept, prices untouched
        Product changedMeanwhile = get(CHANGED_MEANWHILE);
        assertThat(changedMeanwhile.getLastChange()).isEqualTo(CONCURRENT_LAST_CHANGE);
        assertThat(changedMeanwhile.getOffersCount()).isEqualTo(7);
        assertThat(changedMeanwhile.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");
        assertThat(changedMeanwhile.getPrice().getOffers()).hasSize(2);

        Product healthy = get(HEALTHY);
        assertThat(healthy.getOffersCount()).isEqualTo(2);
        assertThat(healthy.getPrice().getOffers()).hasSize(2);
        assertThat(healthy.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");

        Product dead = get(DEAD);
        assertThat(dead.getOffersCount()).isEqualTo(2);
        assertThat(dead.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");

        // GOU-4375: the Austrian prices are corrected, the French ones stay as they were
        Product expiredInAustria = get(EXPIRED_IN_AUSTRIA);
        assertThat(expiredInAustria.getOffersCount()).isEqualTo(2);
        assertThat(expiredInAustria.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");
        assertThat(expiredInAustria.offersCount(Market.AT)).isZero();
        assertThat(expiredInAustria.getPrice().forMarket(Market.AT).getMinPrice()).isNull();
        assertThat(get(AUSTRIAN_A).offersCount(Market.AT)).isZero();
        Product austrianB = get(AUSTRIAN_B);
        assertThat(austrianB.offersCount(Market.AT)).isEqualTo(1);
        assertThat(austrianB.getPrice().forMarket(Market.AT).getMinPrice().getDatasourceName()).isEqualTo("cyberport.at");
        assertThat(austrianB.getPrice().getOffers()).isEmpty();
        assertThat(get(AUSTRIAN_HEALTHY).offersCount(Market.AT)).isEqualTo(1);

        // GOU-5237: the offer still read stays, its vertical being read with the prices
        Product expiredInBelgium = get(EXPIRED_IN_BELGIUM);
        assertThat(expiredInBelgium.getOffersCount()).isEqualTo(2);
        assertThat(expiredInBelgium.offersCount(Market.BE)).isEqualTo(1);
        assertThat(expiredInBelgium.getPrice().forMarket(Market.BE).getMinPrice().getDatasourceName())
                .isEqualTo("darty.com");
        assertThat(expiredInBelgium.getPrice().forMarket(Market.BE).getMinPrice().getHomeMarket()).isEqualTo(Market.FR);

        // The next pass corrects the product the guard left as it was, and only it
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
        PriceExpirySweepService.SweepReport second = new PriceExpirySweepService(new ProductRepository(operations),
                client, Product.INDEX_ALIAS, 2, 100).sweep(NOW);
        assertThat(second.selected()).isEqualTo(1);
        assertThat(second.updated()).isEqualTo(1);
        assertThat(get(CHANGED_MEANWHILE).getPrice().getMinPrice().getDatasourceName()).isEqualTo("fnac.com");
    }

    private static Product get(long id) {
        return operations.get(String.valueOf(id), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));
    }
}
