package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.model.price.AggregatedPrice;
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
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-5705: the expired price sweep and the {@code expiresAt} of the offers, against a real Elasticsearch with the
 * production {@code product-mappings.json}. On, an offer seen 5 days ago whose {@code expiresAt} is in the future has
 * not expired: nothing is selected. Off (the current value, the way back), the 2 days apply to every offer: the
 * products kept alive by their {@code expiresAt} are selected and their old offers dropped, a product without
 * {@code expiresAt} and not written for 5 days stays dead and untouched. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl api -am -Dit.test=PriceExpirySweepExpiresAtIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class PriceExpirySweepExpiresAtIT {

    private static final long NOW = System.currentTimeMillis();
    private static final long FIVE_DAYS_AGO = NOW - Duration.ofDays(5).toMillis();
    private static final long IN_THREE_DAYS = NOW + Duration.ofDays(3).toMillis();

    /** Seen and written 5 days ago, expires in 3 days: alive by its expiresAt only. */
    private static final long SKIPPED = 3_000_000_000_101L;
    /** Written an hour ago, its offer seen 5 days ago and expiring in 3 days. */
    private static final long RECENT = 3_000_000_000_102L;
    /** Seen and written 5 days ago, no expiresAt: dead, never selected. */
    private static final long DEAD = 3_000_000_000_103L;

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
        operations.save(List.of(
                product(SKIPPED, FIVE_DAYS_AGO, IN_THREE_DAYS),
                product(RECENT, NOW - Duration.ofHours(1).toMillis(), IN_THREE_DAYS),
                product(DEAD, FIVE_DAYS_AGO, null)), IndexCoordinates.of(Product.INDEX_ALIAS));
        refresh();
    }

    private static Product product(long id, long lastChange, Long expiresAt) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName("darty.com");
        offer.setUrl("https://darty.com/offer");
        offer.setOfferName("ACME OLED55");
        offer.setPrice(599.0);
        offer.setCurrency(Currency.EUR);
        offer.setProductState(ProductCondition.NEW);
        offer.setTimeStamp(FIVE_DAYS_AGO);
        offer.setExpiresAt(expiresAt);
        Product product = new Product(id);
        product.setVertical("tv");
        product.setLastChange(lastChange);
        product.getGtinInfos().setNormalizedGtin14(String.format("%014d", id));
        product.getPrice().getOffers().add(offer);
        product.getPrice().setMinPrice(offer);
        product.getPrice().getConditions().add(ProductCondition.NEW);
        product.setOffersCount(1);
        return product;
    }

    @Test
    void onKeepsTheOffersOfAFutureExpiresAtAndOffDropsThem() {
        ProductRepository repository = new ProductRepository(operations);

        // The feed line registry skips lines (GOU-5708): it follows the offers, none of which it says gone
        OfferExpiryByFeedRead skipping = new OfferExpiryByFeedRead(Mode.OFF, 0, null);
        skipping.follow(mock(OfferExpiryByFeedRead.FollowedOffers.class));
        PriceExpirySweepService.SweepReport on = new PriceExpirySweepService(repository, client, Product.INDEX_ALIAS,
                10, 100, skipping).sweep(NOW);
        assertThat(on.selected()).isZero();
        assertThat(get(SKIPPED).getOffersCount()).isEqualTo(1);
        assertThat(get(RECENT).getOffersCount()).isEqualTo(1);

        // Without the registry skipping lines: the 2 days apply to every offer, whatever its expiresAt
        PriceExpirySweepService.SweepReport off = new PriceExpirySweepService(repository, client, Product.INDEX_ALIAS,
                10, 100).sweep(NOW);
        assertThat(off.selected()).isEqualTo(2);
        assertThat(off.updated()).isEqualTo(2);
        for (long id : List.of(SKIPPED, RECENT)) {
            Product swept = get(id);
            assertThat(swept.getOffersCount()).isZero();
            assertThat(swept.getPrice().getMinPrice()).isNull();
            assertThat(swept.getPrice().getOffers()).isEmpty();
        }
        assertThat(get(SKIPPED).getLastChange()).isEqualTo(FIVE_DAYS_AGO);
        Product dead = get(DEAD);
        assertThat(dead.getOffersCount()).isEqualTo(1);
        assertThat(dead.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");

        // Nothing left to sweep
        refresh();
        assertThat(new PriceExpirySweepService(repository, client, Product.INDEX_ALIAS, 10, 100).sweep(NOW).selected())
                .isZero();
    }

    private static void refresh() {
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    private static Product get(long id) {
        return operations.get(String.valueOf(id), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));
    }
}
