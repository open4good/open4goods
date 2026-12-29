package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.brand.BrandTopProductDto;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.CacheKey;
import org.open4goods.nudgerfrontapi.service.BrandTopProductsService.TopProduct;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;

import com.github.benmanes.caffeine.cache.Ticker;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Choice of the product pages linked from a brand page (GOU-5589): order, products left out, one page per model and
 * cache. The real search, sort and projection are proved by {@code BrandScoreServiceIT}.
 */
class BrandTopProductsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");

    private VerticalConfig vertical;
    private ProductRepository repository;
    private BrandScoreService brandScoreService;
    private MasterCanonicalProperties masterCanonical;
    private BrandTopProductsService service;

    @BeforeEach
    void setUp() {
        vertical = vertical();
        repository = mock(ProductRepository.class);
        brandScoreService = mock(BrandScoreService.class);
        doReturn(new CacheKey("dishwasher", ImpactScoreConfig.METHODOLOGY_V2, null, Set.of(Market.FR)))
                .when(brandScoreService).cacheKey("dishwasher");
        doReturn(Query.of(q -> q.matchAll(m -> m))).when(brandScoreService).ratedProductsQuery(any());
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigById("dishwasher")).thenReturn(vertical);
        masterCanonical = new MasterCanonicalProperties();
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties());
        EditionIndexingService indexing = new EditionIndexingService(new ApiProperties(), freshness,
                new ProductSeoMetaService(freshness, new ProductCommercialNameService(new CommercialNameProperties())),
                new ProductDuplicateGroupService(masterCanonical));
        service = new BrandTopProductsService(brandScoreService, repository, indexing, freshness, masterCanonical,
                verticals, new BrandsProperties(), Ticker.systemTicker(), Clock.fixed(NOW, ZoneOffset.UTC),
                Runnable::run);
    }

    @Test
    void ordersByDecreasingImpactScoreThenGtin() {
        List<TopProduct> kept = service.select(List.of(product(30L, 11.0), product(20L, 14.5), product(40L, 14.5),
                product(10L, 9.0)), vertical, Edition.FR_FR);

        assertThat(kept).extracting(TopProduct::gtin).containsExactly(20L, 40L, 30L, 10L);
        assertThat(kept.get(0).fullSlug()).isEqualTo("/lave-vaisselle/20-produit-20");
        assertThat(kept.get(0).name()).isEqualTo("Produit 20");
        assertThat(kept.get(0).impactScore()).isEqualTo(14.5);
    }

    @Test
    void leavesOutAProductWithoutActiveOffer() {
        Product stale = product(20L, 15.0);
        stale.getPrice().forMarketToUpdate(Market.FR).getOffers()
                .forEach(offer -> offer.setTimeStamp(NOW.minus(Duration.ofDays(10)).toEpochMilli()));
        Product abroad = product(30L, 14.0);
        abroad.getPrice().forMarketToUpdate(Market.FR).getOffers().clear();
        abroad.getPrice().addOffer(offer(Market.BE, NOW));

        List<TopProduct> kept = service.select(List.of(stale, abroad, product(10L, 9.0)), vertical, Edition.FR_FR);

        assertThat(kept).extracting(TopProduct::gtin).containsExactly(10L);
    }

    @Test
    void leavesOutAPageWithoutSlugOrNotIndexable() {
        Product noSlug = product(20L, 15.0);
        noSlug.getNames().getUrl().clear();
        Product oldMethod = product(30L, 14.0);
        oldMethod.getImpactScoreMeta().setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V1);

        List<TopProduct> kept = service.select(List.of(noSlug, oldMethod, product(10L, 9.0)), vertical,
                Edition.FR_FR);

        assertThat(kept).extracting(TopProduct::gtin).containsExactly(10L);
    }

    @Test
    void leavesOutADuplicateCanonicalisedToItsMaster() {
        vertical.getMasterCanonical().setEnabled(true);
        Product master = grouped(product(30L, 12.0), "dw-a", 30L, 20L, 30L);
        Product duplicate = grouped(product(20L, 15.0), "dw-a", 30L, 20L, 30L);

        List<TopProduct> kept = service.select(List.of(duplicate, master, product(10L, 9.0)), vertical,
                Edition.FR_FR);

        assertThat(kept).extracting(TopProduct::gtin).containsExactly(30L, 10L);
    }

    @Test
    void anEnvironmentEnabledVerticalLeavesOutItsDuplicatesToo() {
        masterCanonical.setEnabledVerticals(Set.of("dishwasher"));
        Product duplicate = grouped(product(20L, 15.0), "dw-a", 30L, 20L, 30L);

        assertThat(service.select(List.of(duplicate), vertical, Edition.FR_FR)).isEmpty();
    }

    @Test
    void mergesTheVariantsOfAModelIntoTheirBestPage() {
        // The canonical to the master is off: every variant has its page, the brand page links the best one only
        Product best = grouped(product(40L, 15.0), "dw-a", 30L, 20L, 30L, 40L);
        Product variant = grouped(product(20L, 15.0), "dw-a", 30L, 20L, 30L, 40L);
        Product master = grouped(product(30L, 11.0), "dw-a", 30L, 20L, 30L, 40L);
        Product otherModel = grouped(product(50L, 12.0), null, 50L, 50L, 51L);

        List<TopProduct> kept = service.select(List.of(master, best, variant, otherModel, product(10L, 9.0)),
                vertical, Edition.FR_FR);

        assertThat(kept).extracting(TopProduct::gtin).containsExactly(20L, 50L, 10L);
    }

    @Test
    void mergesTheColoursOfOneBrandAndModelLikeTheHubTop5() {
        Product black = model(product(20L, 15.0), "Bosch", "SMS4HVI33E");
        Product white = model(product(30L, 14.0), "BOSCH", "sms-4hvi33e ");
        Product noModel = model(product(40L, 13.0), "BOSCH", " - ");
        Product otherNoModel = model(product(50L, 12.0), "BOSCH", null);

        List<TopProduct> kept = service.select(List.of(white, black, noModel, otherNoModel), vertical, Edition.FR_FR);

        assertThat(kept).extracting(TopProduct::gtin).containsExactly(20L, 40L, 50L);
        assertThat(BrandTopProductsService.normalizedModelPart("Séríe 4 / Ø60")).isEqualTo("SERIE4Ø60");
    }

    @Test
    void mergesThePagesJoinedIntoOneModel() {
        Product head = joined(product(30L, 13.0), 30L);
        Product twin = joined(product(20L, 14.0), 30L);
        Product movedSinceTheBatch = joined(product(60L, 12.0), 30L);
        movedSinceTheBatch.getModelGroup().setVertical("oven");

        List<TopProduct> kept = service.select(List.of(head, twin, movedSinceTheBatch, product(10L, 9.0)), vertical,
                Edition.FR_FR);

        assertThat(kept).extracting(TopProduct::gtin).containsExactly(20L, 60L, 10L);
    }

    @Test
    void keepsAtMostTwiceTheShownProducts() {
        List<Product> products = new ArrayList<>();
        for (long gtin = 1; gtin <= 15; gtin++) {
            products.add(product(gtin, 20.0 - gtin));
        }

        assertThat(service.select(products, vertical, Edition.FR_FR)).hasSize(BrandTopProductsService.KEPT_PRODUCTS);
    }

    @Test
    void givesFiveProductsAtMostAndReadsTheCacheWithoutSearchOnceWarm() {
        List<Product> products = new ArrayList<>();
        for (long gtin = 1; gtin <= 7; gtin++) {
            products.add(product(gtin, 20.0 - gtin));
        }
        searchReturns(products);

        List<BrandTopProductDto> first = service.topProducts(vertical, "BOSCH", List.of("BOSCH", "Bosch"),
                Edition.FR_FR);
        List<BrandTopProductDto> second = service.topProducts(vertical, "BOSCH", List.of("BOSCH", "Bosch"),
                Edition.FR_FR);

        assertThat(first).extracting(BrandTopProductDto::fullSlug).containsExactly("/lave-vaisselle/1-produit-1",
                "/lave-vaisselle/2-produit-2", "/lave-vaisselle/3-produit-3", "/lave-vaisselle/4-produit-4",
                "/lave-vaisselle/5-produit-5");
        assertThat(second).isEqualTo(first);
        verify(repository, times(1)).searchVertical(any(NativeQuery.class), anyString());
    }

    @Test
    void givesAnEmptyListWhenNoProductQualifiesOrTheSearchFails() {
        searchReturns(List.of());
        assertThat(service.topProducts(vertical, "BOSCH", List.of("BOSCH"), Edition.FR_FR)).isEmpty();

        when(repository.searchVertical(any(NativeQuery.class), anyString())).thenThrow(new IllegalStateException("down"));
        assertThat(service.topProducts(vertical, "SMEG", List.of("SMEG"), Edition.FR_FR)).isEmpty();
        assertThat(service.topProducts(vertical, "SMEG", List.of(), Edition.FR_FR)).isEmpty();
        assertThat(service.topProducts(null, "SMEG", List.of("SMEG"), Edition.FR_FR)).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private void searchReturns(List<Product> products) {
        List<SearchHit<Product>> hits = new ArrayList<>();
        for (Product product : products) {
            SearchHit<Product> hit = mock(SearchHit.class);
            when(hit.getContent()).thenReturn(product);
            hits.add(hit);
        }
        SearchHits<Product> searchHits = mock(SearchHits.class);
        when(searchHits.getSearchHits()).thenReturn(hits);
        when(repository.searchVertical(any(NativeQuery.class), anyString())).thenReturn(searchHits);
    }

    private static Product grouped(Product product, String key, long masterId, long... gtins) {
        ProductDuplicateGroup group = new ProductDuplicateGroup();
        group.setKey(key);
        group.setVertical("dishwasher");
        group.setMasterId(masterId);
        group.setMasterGtin(String.valueOf(masterId));
        List<String> values = new ArrayList<>();
        for (long gtin : gtins) {
            values.add(String.valueOf(gtin));
        }
        group.setGtins(values);
        product.setDuplicateGroup(group);
        return product;
    }

    private static Product model(Product product, String brand, String model) {
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
        if (model != null) {
            product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
        }
        return product;
    }

    private static Product joined(Product product, long headId) {
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("dishwasher");
        group.setHeadId(headId);
        group.setHead(product.getId() == headId);
        product.setModelGroup(group);
        return product;
    }

    private static Product product(long gtin, double score) {
        Product product = new Product(gtin);
        product.setVertical("dishwasher");
        product.getNames().getUrl().put("fr", gtin + "-produit-" + gtin);
        product.getNames().getPageTitle().put("fr", "Produit " + gtin);
        product.getNames().getMetaDescription().put("fr", "Lave-vaisselle " + gtin);
        product.getPrice().addOffer(offer(Market.FR, NOW.minus(Duration.ofHours(3))));
        product.setOffersCount(1);
        product.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, score));
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V2);
        product.setImpactScoreMeta(meta);
        return product;
    }

    private static AggregatedPrice offer(Market market, Instant at) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setPrice(499.0);
        offer.setDatasourceName("shop-" + market);
        offer.setMarket(market);
        offer.setTimeStamp(at.toEpochMilli());
        return offer;
    }

    private static VerticalConfig vertical() {
        ImpactScoreConfig impactScore = new ImpactScoreConfig();
        impactScore.setV2(new ImpactScoreV2Config());
        impactScore.setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V2);
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("dishwasher");
        vertical.setEnabled(true);
        vertical.setImpactScoreConfig(impactScore);
        ProductI18nElements texts = new ProductI18nElements();
        texts.setVerticalHomeUrl("lave-vaisselle");
        texts.setVerticalHomeTitle("Lave-vaisselle");
        vertical.getI18n().put("fr", texts);
        return vertical;
    }
}
