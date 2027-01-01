package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.VariantAxis;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.brand.BrandTopProductDto;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.CacheKey;
import org.open4goods.nudgerfrontapi.service.BrandTopProductsService.TopProduct;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;

import com.github.benmanes.caffeine.cache.Ticker;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Choice of the product pages linked from a brand page (GOU-5589): order, products left out, one page per model and
 * cache. The real search, sort and projection are proved by {@code BrandScoreServiceIT}.
 */
@ExtendWith(OutputCaptureExtension.class)
class BrandTopProductsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");

    private VerticalConfig vertical;
    private ProductRepository repository;
    private BrandScoreService brandScoreService;
    private MasterCanonicalProperties masterCanonical;
    private VariantsProperties variants;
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
        variants = new VariantsProperties();
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties());
        EditionIndexingService indexing = new EditionIndexingService(new ApiProperties(), freshness,
                new ProductSeoMetaService(freshness, new ProductCommercialNameService(new CommercialNameProperties())),
                new ProductDuplicateGroupService(masterCanonical));
        service = new BrandTopProductsService(brandScoreService, repository, indexing, freshness, masterCanonical,
                verticals, variants, new BrandsProperties(), Ticker.systemTicker(), Clock.fixed(NOW, ZoneOffset.UTC),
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
    void startsWithTheReservedPlacesOfTheVertical() {
        Product promoted = ranked(product(30L, 11.0), 1);
        Product heldBack = ranked(product(20L, 14.5), 3);
        Product unranked = product(40L, 12.0);
        List<Product> products = List.of(heldBack, unranked, promoted);
        assertThat(service.select(products, vertical, Edition.FR_FR)).as("off").extracting(TopProduct::gtin)
                .containsExactly(20L, 40L, 30L);

        reservePlaces();

        assertThat(service.select(products, vertical, Edition.FR_FR)).extracting(TopProduct::gtin)
                .containsExactly(30L, 20L, 40L);
    }

    @Test
    void asksElasticsearchForTheReservedPlacesFirst() {
        reservePlaces();
        when(repository.firstReservedRanking(eq("dishwasher"), anyInt(), any(), any())).thenReturn(90L);
        searchReturns(List.of(product(10L, 9.0)));

        service.topProducts(vertical, "BOSCH", List.of("BOSCH"), Edition.FR_FR);

        assertThat(queries(1).getFirst().getSortOptions()).singleElement()
                .satisfies(sort -> assertThat(sort.isScript()).isTrue());
    }

    private void reservePlaces() {
        ImpactScoreReservedPlaces reserved = new ImpactScoreReservedPlaces();
        reserved.setPlaces(1);
        reserved.setMinRealWeightCoverage(0.8);
        vertical.getImpactScoreConfig().getV2().setReservedPlaces(reserved);
        vertical.getImpactScoreConfig().setReservedPlacesEnabled(true);
    }

    private static Product ranked(Product product, long position) {
        EcoScoreRanking ranking = new EcoScoreRanking();
        ranking.setGlobalPosition(position);
        ranking.setGlobalCount(100);
        ranking.setReservedCount(1L);
        product.setRanking(ranking);
        return product;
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

    /** ADR 0031 (GOU-5759): the exact duplicates of a variant line stay apart until a later lot reads the lines. */
    @Test
    void keepsThePagesOfAVariantLineApart() {
        Product head = joined(product(30L, 13.0), 30L);
        Product twin = joined(product(20L, 14.0), 30L);
        head.getModelGroup().setLineKey("dishwasher|VALBERG|975370|60");
        twin.getModelGroup().setLineKey("dishwasher|VALBERG|975370|60");

        List<TopProduct> kept = service.select(List.of(head, twin), vertical, Edition.FR_FR);

        assertThat(kept).extracting(TopProduct::gtin).containsExactly(20L, 30L);
    }

    /** GOU-5763: with the variants on, the capacities and colours of one proven model take one place. */
    @Test
    void keepsOnePagePerCommercialModelWhenTheVariantsAreOn() {
        vertical.setAttributesConfig(new AttributesConfig(List.of(storageAxis())));
        List<Product> pages = List.of(joined(product(30L, 13.0), 30L), joined(product(20L, 14.0), 20L),
                joined(product(10L, 12.0), 10L));
        pages.forEach(page -> {
            page.getModelGroup().setCandidateKey("dishwasher|VALBERG|975370");
            page.getModelGroup().setConfidence(Confidence.CERTAIN);
            page.getModelGroup().setLineKey("dishwasher|VALBERG|975370|" + page.getId());
        });
        pages.getLast().getModelGroup().setConfidence(Confidence.UNPROVEN);

        assertThat(service.select(pages, vertical, Edition.FR_FR)).extracting(TopProduct::gtin)
                .containsExactly(20L, 30L, 10L);
        variants.setEnabledVerticals(Set.of("dishwasher"));
        assertThat(service.select(pages, vertical, Edition.FR_FR)).extracting(TopProduct::gtin)
                .containsExactly(20L, 10L);
    }

    private static AttributeConfig storageAxis() {
        AttributeConfig storage = new AttributeConfig();
        storage.setKey("STORAGE_CAPACITY");
        AttributeGovernance governance = mock(AttributeGovernance.class);
        when(governance.variantAxis()).thenReturn(new VariantAxis(VariantAxis.Role.PRIMARY, 1, false, false));
        storage.setGovernance(governance);
        return storage;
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

    @Test
    void searchesNothingForAnEditionThatIsNotLive() {
        searchReturns(List.of(product(10L, 9.0)));

        assertThat(service.topProducts(vertical, "BOSCH", List.of("BOSCH"), Edition.FR_BE)).isEmpty();

        verify(repository, never()).searchVertical(any(NativeQuery.class), anyString());
    }

    @Test
    void readsTheNextPagesUntilEnoughDistinctModels(CapturedOutput output) {
        // GOU-5589: 45 variants of the best model fill the first page, then variants and products left out
        List<Product> products = new ArrayList<>();
        for (long gtin = 100; gtin < 145; gtin++) {
            products.add(model(product(gtin, 18.0), "APPLE", "A3523"));
        }
        for (long gtin = 200; gtin < 230; gtin++) {
            Product noOffer = model(product(gtin, 17.0), "APPLE", "N" + gtin);
            noOffer.getPrice().forMarketToUpdate(Market.FR).getOffers().clear();
            products.add(noOffer);
        }
        for (long gtin = 300; gtin < 400; gtin++) {
            // Models of 3 variants
            long rank = (gtin - 300) / 3;
            products.add(model(product(gtin, 16.0 - rank / 10.0), "APPLE", "M" + rank));
        }
        pagesOf(products);

        List<BrandTopProductDto> top = service.topProducts(vertical, "APPLE", List.of("APPLE"), Edition.FR_FR);

        assertThat(top).extracting(BrandTopProductDto::fullSlug).containsExactly("/lave-vaisselle/100-produit-100",
                "/lave-vaisselle/300-produit-300", "/lave-vaisselle/303-produit-303",
                "/lave-vaisselle/306-produit-306", "/lave-vaisselle/309-produit-309");
        // The second page ends on model M1 (3 models), the third gives the 10 models: the last products are not read
        List<NativeQuery> queries = queries(3);
        assertThat(queries).extracting(query -> query.getPageable().getPageNumber()).containsExactly(0, 1, 2);
        assertThat(queries).allSatisfy(query -> assertThat(query.getPageable().getSort().stream()
                .map(order -> order.getProperty() + " " + order.getDirection())).containsExactly(
                        BrandScoreService.SCORE_FIELD + " DESC",
                        ProductRepository.STABLE_SORT_TIE_BREAK_FIELD + " ASC"));
        assertThat(output).doesNotContain("is not read");
    }

    @Test
    void stopsAtTheEndOfTheProductsWithoutWarning(CapturedOutput output) {
        List<Product> products = variants(BrandTopProductsService.PAGE_SIZE);
        products.add(product(900L, 5.0));
        pagesOf(products);

        assertThat(service.topProducts(vertical, "APPLE", List.of("APPLE"), Edition.FR_FR))
                .extracting(BrandTopProductDto::name).containsExactly("Produit 1", "Produit 900");
        queries(2);
        assertThat(output).doesNotContain("is not read");
    }

    @Test
    void stopsAtTheLastPageAllowedAndWarnsOnce(CapturedOutput output) {
        pagesOf(variants(BrandTopProductsService.PAGE_SIZE * (BrandTopProductsService.MAX_PAGES + 2)));

        assertThat(service.topProducts(vertical, "APPLE", List.of("APPLE"), Edition.FR_FR)).hasSize(1);
        assertThat(service.topProducts(vertical, "APPLE", List.of("APPLE"), Edition.FR_FR)).hasSize(1);

        queries(BrandTopProductsService.MAX_PAGES);
        assertThat(output.getOut()).containsOnlyOnce("only 1 of 10 models after 400 products");
    }

    @Test
    void aFailedSearchGivesAnEmptyListLogsOnceAndIsNotCached(CapturedOutput output) {
        when(repository.searchVertical(any(NativeQuery.class), anyString()))
                .thenThrow(new IllegalStateException("Elasticsearch down"));

        assertThat(service.topProducts(vertical, "SMEG", List.of("SMEG"), Edition.FR_FR)).isEmpty();
        assertThat(output.getOut()).containsOnlyOnce("Best rated products of brand SMEG");

        searchReturns(List.of(product(10L, 9.0)));
        assertThat(service.topProducts(vertical, "SMEG", List.of("SMEG"), Edition.FR_FR)).hasSize(1);
        assertThat(output.getOut()).containsOnlyOnce("Best rated products of brand SMEG");
    }

    @Test
    void aFailureOnTheSecondPageCachesNoPartialList() {
        List<Product> products = variants(BrandTopProductsService.PAGE_SIZE);
        products.add(product(900L, 5.0));
        SearchHits<Product> first = hits(products.subList(0, BrandTopProductsService.PAGE_SIZE));
        when(repository.searchVertical(any(NativeQuery.class), anyString())).thenReturn(first)
                .thenThrow(new IllegalStateException("Elasticsearch down"));
        assertThat(service.topProducts(vertical, "SMEG", List.of("SMEG"), Edition.FR_FR)).isEmpty();

        pagesOf(products);
        assertThat(service.topProducts(vertical, "SMEG", List.of("SMEG"), Edition.FR_FR)).hasSize(2);
    }

    @Test
    void anUnreadableMethodologyNeverFailsThePage() {
        doThrow(new IllegalStateException("no methodology")).when(brandScoreService).cacheKey("dishwasher");

        assertThat(service.topProducts(vertical, "SMEG", List.of("SMEG"), Edition.FR_FR)).isEmpty();
    }

    /** Variants of one model, in the order of the search. */
    private static List<Product> variants(int count) {
        List<Product> products = new ArrayList<>();
        for (long gtin = 1; gtin <= count; gtin++) {
            products.add(model(product(gtin, 15.0), "APPLE", "A3523"));
        }
        return products;
    }

    /** Searches answered with the page each one asks. */
    private void pagesOf(List<Product> products) {
        doAnswer(call -> {
            Pageable page = call.<NativeQuery>getArgument(0).getPageable();
            int from = Math.min((int) page.getOffset(), products.size());
            return hits(products.subList(from, Math.min(from + page.getPageSize(), products.size())));
        }).when(repository).searchVertical(any(NativeQuery.class), anyString());
    }

    private List<NativeQuery> queries(int count) {
        ArgumentCaptor<NativeQuery> queries = ArgumentCaptor.forClass(NativeQuery.class);
        verify(repository, times(count)).searchVertical(queries.capture(), anyString());
        return queries.getAllValues();
    }

    private void searchReturns(List<Product> products) {
        SearchHits<Product> searchHits = hits(products);
        doReturn(searchHits).when(repository).searchVertical(any(NativeQuery.class), anyString());
    }

    @SuppressWarnings("unchecked")
    private static SearchHits<Product> hits(List<Product> products) {
        List<SearchHit<Product>> hits = new ArrayList<>();
        for (Product product : products) {
            SearchHit<Product> hit = mock(SearchHit.class);
            when(hit.getContent()).thenReturn(product);
            hits.add(hit);
        }
        SearchHits<Product> searchHits = mock(SearchHits.class);
        when(searchHits.getSearchHits()).thenReturn(hits);
        return searchHits;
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
