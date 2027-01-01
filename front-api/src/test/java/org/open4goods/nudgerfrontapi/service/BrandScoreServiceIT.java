package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.vertical.MasterCanonicalConfig;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.SameProductConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.brand.BrandTopProductDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.BrandScore;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.VerticalBrandScores;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import com.github.benmanes.caffeine.cache.Ticker;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-3473: the brand score aggregation of {@link BrandScoreService} against a real Elasticsearch with the production
 * product mapping. Only the rated products of the vertical's category page count (no excluded product, no product
 * without a fresh offer, no product without ImpactScore, no product of another vertical); case variants of a brand
 * merge; the threshold, the rank and the mean of the vertical come out of the aggregated sums. The raw values merged
 * into a brand find, through the category page filter, exactly its rated products (GOU-3501). Only a score of the
 * vertical's current methodology counts: a product shown as {@code OUTDATED_METHOD} is left out (GOU-3556). Run by failsafe
 * (profile {@code it}):
 * {@code mvn -Pit verify -pl front-api -am -Dit.test=BrandScoreServiceIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class BrandScoreServiceIT {

    static ElasticsearchOperations operations;

    private static final long HOB_BEST = 3_000_000_200_001L;
    private static final long HOB_TIE_FIRST = 3_000_000_200_002L;
    private static final long HOB_TIE_SECOND = 3_000_000_200_003L;
    private static final long HOB_RAW_VALUE = 3_000_000_200_004L;
    private static final long HOB_FIFTH = 3_000_000_200_005L;
    private static final long HOB_SIXTH = 3_000_000_200_006L;
    private static final long HOB_VARIANT = 3_000_000_300_000L;
    private static final int HOB_VARIANTS = 2 * BrandTopProductsService.PAGE_SIZE + 5;
    private static final long HOB_OTHER_MODEL = 3_000_000_400_000L;

    private BrandScoreService brandScoreService;
    private BrandTopProductsService brandTopProductsService;
    private SearchService searchService;
    private VerticalConfig hob;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(Product.class).createWithMapping();

        long now = System.currentTimeMillis();
        List<Product> products = new ArrayList<>();
        long id = 3_000_000_100_000L;
        // Miele: 3 "Miele" + 2 "MIELE", mean (3 * 16 + 2 * 11) / 5 = 14, ranked only once merged
        for (double score : new double[] { 16, 16, 16 }) {
            products.add(product(id++, "dishwasher", "Miele", score, now));
        }
        for (double score : new double[] { 11, 11 }) {
            products.add(product(id++, "dishwasher", "MIELE", score, now));
        }
        // Bosch: 5 products, mean 12
        for (double score : new double[] { 10, 11, 12, 13, 14 }) {
            products.add(product(id++, "dishwasher", "BOSCH", score, now));
        }
        // Beko: 5 products, mean 12 as well, sharing the 2nd rank
        for (double score : new double[] { 12, 12, 12, 12, 12 }) {
            products.add(product(id++, "dishwasher", "BEKO", score, now));
        }
        // Candy: 4 products only, below the threshold, but counted in the mean of the vertical
        for (double score : new double[] { 4, 4, 4, 4 }) {
            products.add(product(id++, "dishwasher", "CANDY", score, now));
        }
        // Left out: not rated, excluded, without a fresh offer, another vertical
        Product notRated = product(id++, "dishwasher", "CANDY", 0, now);
        notRated.getScores().clear();
        products.add(notRated);
        Product excluded = product(id++, "dishwasher", "CANDY", 20, now);
        excluded.setExcluded(true);
        products.add(excluded);
        products.add(staleOffer(product(id++, "dishwasher", "CANDY", 20, now), now));
        products.add(product(id++, "oven", "CANDY", 20, now));
        // Hotpoint in the ovens: a synonym of the referential and a case variant of the canonical name, merged
        products.add(product(id++, "oven", "HOTPOINT/ARISTON", 12, now));
        products.add(product(id++, "oven", "HOTPOINT/ARISTON", 12, now));
        products.add(product(id++, "oven", "Hotpoint", 15, now));
        // Washing machines in V2: only the V2 scores count, a V1 or legacy score is shown as OUTDATED_METHOD
        for (double score : new double[] { 10, 12, 14, 16, 18 }) {
            products.add(methodology(product(id++, "washing-machine", "SAMSUNG", score, now), 2));
        }
        products.add(methodology(product(id++, "washing-machine", "SAMSUNG", 1, now), 1));
        products.add(product(id++, "washing-machine", "SAMSUNG", 1, now));
        // Fridges in V1: a legacy score (no version) and a V1 score count, a V2 score does not
        products.add(product(id++, "fridge", "LIEBHERR", 10, now));
        products.add(methodology(product(id++, "fridge", "LIEBHERR", 14, now), 1));
        products.add(methodology(product(id++, "fridge", "LIEBHERR", 20, now), 2));
        // Hoods, joined view on (ADR 0027): a master page, its twin, a duplicate without proof, a head without own offer
        products.add(joined(product(id++, "hood", "ELICA", 10, now), true, false));
        products.add(joined(product(id++, "hood", "ELICA", 20, now), false, true));
        products.add(joined(product(id++, "hood", "ELICA", 20, now), true, true));
        Product withoutOwnOffer = joined(staleOffer(product(id++, "hood", "ELICA", 20, now), now), true, false);
        withoutOwnOffer.getModelGroup().setTwins(TwinOffers.of(withoutOwnOffer,
                List.of(withoutOwnOffer, product(id++, "hood", "ELICA", 20, now)), now,
                new OfferFreshnessProperties().getMaxAge()));
        products.add(withoutOwnOffer);

        // Hobs (GOU-5589): the product pages a brand page links, read from the index with their projection
        products.add(page(product(HOB_BEST, "hob", "SMEG", 18, now)));
        products.add(page(product(HOB_TIE_SECOND, "hob", "SMEG", 15, now)));
        products.add(page(product(HOB_TIE_FIRST, "hob", "SMEG", 15, now)));
        products.add(page(product(HOB_RAW_VALUE, "hob", "Smeg", 12, now)));
        products.add(page(product(HOB_FIFTH, "hob", "SMEG", 11, now)));
        products.add(page(product(HOB_SIXTH, "hob", "SMEG", 10, now)));
        products.add(page(staleOffer(product(id++, "hob", "SMEG", 19.5, now), now)));
        products.add(product(id++, "hob", "SMEG", 19, now));
        Product duplicate = page(product(id++, "hob", "SMEG", 20, now));
        ProductDuplicateGroup group = new ProductDuplicateGroup();
        group.setVertical("hob");
        group.setKey("smeg-hob");
        group.setMasterId(HOB_BEST);
        group.setMasterGtin(String.valueOf(HOB_BEST));
        group.setGtins(List.of(String.valueOf(HOB_BEST), String.valueOf(duplicate.getId())));
        group.setCanonicalised(true);
        duplicate.setDuplicateGroup(group);
        products.add(duplicate);
        products.add(page(product(id++, "hob", "BOSCH", 19, now)));
        products.add(page(methodology(product(id++, "hob", "SMEG", 19, now), 1)));
        // More variants of the best model than a page of the search, saved from the last, then five other models
        for (int i = HOB_VARIANTS - 1; i >= 0; i--) {
            products.add(model(page(product(HOB_VARIANT + i, "hob", "NEFF", 17, now)), "T58"));
        }
        for (int i = 0; i < 5; i++) {
            products.add(model(page(product(HOB_OTHER_MODEL + i, "hob", "NEFF", 16 - i, now)), "N" + i));
        }

        operations.save(products, IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    @BeforeEach
    void setUp() throws Exception {
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        VerticalConfig dishwasher = vertical("dishwasher");
        VerticalConfig oven = vertical("oven");
        VerticalConfig airConditioner = vertical("air-conditioner");
        VerticalConfig washingMachine = vertical("washing-machine");
        washingMachine.getImpactScoreConfig().setMethodologyVersionOverride(2);
        VerticalConfig fridge = vertical("fridge");
        VerticalConfig hood = vertical("hood");
        MasterCanonicalConfig masterCanonical = new MasterCanonicalConfig();
        masterCanonical.setEnabled(true);
        hood.setMasterCanonical(masterCanonical);
        SameProductConfig sameProduct = new SameProductConfig();
        sameProduct.setEnabled(true);
        hood.setSameProduct(sameProduct);
        when(verticalsConfigService.getConfigById("hood")).thenReturn(hood);
        when(verticalsConfigService.getConfigsWithoutDefault())
                .thenReturn(List.of(dishwasher, oven, airConditioner, washingMachine, fridge, hood));
        when(verticalsConfigService.getConfigById("dishwasher")).thenReturn(dishwasher);
        when(verticalsConfigService.getConfigById("oven")).thenReturn(oven);
        when(verticalsConfigService.getConfigById("air-conditioner")).thenReturn(airConditioner);
        when(verticalsConfigService.getConfigById("washing-machine")).thenReturn(washingMachine);
        when(verticalsConfigService.getConfigById("fridge")).thenReturn(fridge);
        hob = vertical("hob");
        hob.getImpactScoreConfig().setMethodologyVersionOverride(2);
        hob.setMasterCanonical(masterCanonical);
        ProductI18nElements hobTexts = new ProductI18nElements();
        hobTexts.setVerticalHomeUrl("tables-de-cuisson");
        hobTexts.setVerticalHomeTitle("Tables de cuisson");
        hob.getI18n().put("fr", hobTexts);
        when(verticalsConfigService.getConfigById("hob")).thenReturn(hob);
        ProductRepository repository = new ProductRepository(operations);
        searchService = new SearchService(repository, verticalsConfigService,
                mock(ProductMappingService.class), mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
        brandScoreService = new BrandScoreService(searchService, repository, BrandScoreServiceTest.brandService(),
                verticalsConfigService, new BrandsProperties(), Ticker.systemTicker());
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties());
        EditionIndexingService indexing = new EditionIndexingService(new ApiProperties(), freshness,
                new ProductSeoMetaService(freshness, new ProductCommercialNameService(new CommercialNameProperties())),
                new ProductDuplicateGroupService(new MasterCanonicalProperties()));
        brandTopProductsService = new BrandTopProductsService(brandScoreService, repository, indexing, freshness,
                new MasterCanonicalProperties(), verticalsConfigService, new VariantsProperties(), new BrandsProperties(),
                Ticker.systemTicker());
    }

    /**
     * GOU-5589: the product pages a brand page links come from the index with what the choice reads (score, offers,
     * names, duplicate group), on every raw value of the brand, by decreasing ImpactScore then GTIN; a product
     * without fresh offer, without page, of an old methodology, of another brand or canonicalised to its master is
     * left out.
     */
    @Test
    void theBrandPageLinksTheBestRatedProductPagesOfTheBrand() {
        BrandScore smeg = brandScoreService.brandScore("hob", "SMEG").orElseThrow();
        assertThat(smeg.brandValues()).containsExactly("SMEG", "Smeg");

        List<BrandTopProductDto> top = brandTopProductsService.topProducts(hob, smeg.brandName(), smeg.brandValues(),
                Edition.FR_FR);

        assertThat(top).extracting(BrandTopProductDto::fullSlug).containsExactly(
                "/tables-de-cuisson/" + HOB_BEST + "-table-" + HOB_BEST,
                "/tables-de-cuisson/" + HOB_TIE_FIRST + "-table-" + HOB_TIE_FIRST,
                "/tables-de-cuisson/" + HOB_TIE_SECOND + "-table-" + HOB_TIE_SECOND,
                "/tables-de-cuisson/" + HOB_RAW_VALUE + "-table-" + HOB_RAW_VALUE,
                "/tables-de-cuisson/" + HOB_FIFTH + "-table-" + HOB_FIFTH);
        assertThat(top).extracting(BrandTopProductDto::impactScore).containsExactly(18.0, 15.0, 15.0, 12.0, 11.0);
        assertThat(top.get(0).name()).isEqualTo("Table " + HOB_BEST);
        assertThat(brandTopProductsService.topProducts(hob, "BEKO", List.of("BEKO"), Edition.FR_FR)).isEmpty();
    }

    /**
     * GOU-5589: a model with more GTINs than two pages of the search does not hide the next ones, and the first GTIN of
     * the model stands for it: the pages follow each other in the order of the ImpactScore then of the GTIN.
     */
    @Test
    void theVariantsOfAModelDoNotHideTheNextModelsOfTheBrand() {
        List<BrandTopProductDto> top = brandTopProductsService.topProducts(hob, "NEFF", List.of("NEFF"),
                Edition.FR_FR);

        assertThat(top).extracting(BrandTopProductDto::name).containsExactly("Table " + HOB_VARIANT,
                "Table " + HOB_OTHER_MODEL, "Table " + (HOB_OTHER_MODEL + 1), "Table " + (HOB_OTHER_MODEL + 2),
                "Table " + (HOB_OTHER_MODEL + 3));
    }

    @Test
    void ranksTheBrandsOfTheVerticalFromItsRatedListedProducts() {
        VerticalBrandScores scores = brandScoreService.scores("dishwasher").orElseThrow();

        assertThat(scores.brands()).containsExactly(
                new BrandScore("MIELE", 5, 14.0, 1, List.of("MIELE", "Miele")),
                new BrandScore("BEKO", 5, 12.0, 2, List.of("BEKO")),
                new BrandScore("BOSCH", 5, 12.0, 2, List.of("BOSCH")),
                new BrandScore("CANDY", 4, null, null, List.of("CANDY")));
        assertThat(scores.rankedBrandCount()).isEqualTo(3);
        assertThat(scores.ratedProductCount()).isEqualTo(19);
        // (70 + 60 + 60 + 16) / 19
        assertThat(scores.verticalAverage()).isEqualTo(10.84);
    }

    @Test
    void findsABrandByAnyOfItsRawValues() {
        assertThat(brandScoreService.brandScore("dishwasher", "miele"))
                .contains(new BrandScore("MIELE", 5, 14.0, 1, List.of("MIELE", "Miele")));
        assertThat(brandScoreService.brandScore("oven", "Candy"))
                .contains(new BrandScore("CANDY", 1, null, null, List.of("CANDY")));
        assertThat(brandScoreService.brandScore("oven", "MIELE")).isEmpty();
    }

    @Test
    void theCategoryFilteredOnTheBrandValuesShowsTheProductCount() {
        BrandScore hotpoint = brandScoreService.brandScore("oven", "HOTPOINT").orElseThrow();
        BrandScore miele = brandScoreService.brandScore("dishwasher", "MIELE").orElseThrow();

        assertThat(hotpoint.brandValues()).containsExactly("HOTPOINT/ARISTON", "Hotpoint");
        assertThat(ratedProductsShownByTheCategory("oven", hotpoint.brandValues())).isEqualTo(3)
                .isEqualTo(hotpoint.productCount());
        assertThat(ratedProductsShownByTheCategory("dishwasher", miele.brandValues())).isEqualTo(5)
                .isEqualTo(miele.productCount());
        // The canonical name alone, the link of GOU-3475, misses the raw values that differ from it.
        assertThat(ratedProductsShownByTheCategory("oven", List.of("HOTPOINT"))).isZero();
        assertThat(ratedProductsShownByTheCategory("dishwasher", List.of("MIELE"))).isEqualTo(2);
    }

    @Test
    void onlyScoresOfTheCurrentMethodologyCount() {
        VerticalBrandScores v2 = brandScoreService.scores("washing-machine").orElseThrow();
        VerticalBrandScores v1 = brandScoreService.scores("fridge").orElseThrow();

        // The V1 and legacy scores (1 each) would give 7 products and a mean of 10.29.
        assertThat(v2.brands()).containsExactly(new BrandScore("SAMSUNG", 5, 14.0, 1, List.of("SAMSUNG")));
        assertThat(v2.ratedProductCount()).isEqualTo(5);
        assertThat(v2.verticalAverage()).isEqualTo(14.0);
        // The V2 score (20) is not shown in a V1 vertical.
        assertThat(v1.brands()).containsExactly(new BrandScore("LIEBHERR", 2, null, null, List.of("LIEBHERR")));
        assertThat(v1.ratedProductCount()).isEqualTo(2);
        assertThat(v1.verticalAverage()).isEqualTo(12.0);
    }

    /**
     * GOU-5504: the joined view does not change the products counted for a brand. The duplicates stay left out, a
     * duplicate without proof included, and so does a head listed for the offers of its twins only: in a joined category
     * page, the count of products can differ from this one.
     */
    @Test
    void theJoinedViewDoesNotChangeTheProductsOfABrand() {
        assertThat(brandScoreService.scores("hood").orElseThrow().brands())
                .containsExactly(new BrandScore("ELICA", 1, null, null, List.of("ELICA")));
    }

    @Test
    void verticalWithoutProductHasNoBrandAndNoMean() {
        VerticalBrandScores scores = brandScoreService.scores("air-conditioner").orElseThrow();

        assertThat(scores.brands()).isEmpty();
        assertThat(scores.ratedProductCount()).isZero();
        assertThat(scores.verticalAverage()).isNull();
    }

    /**
     * Rated products listed by the category page of a vertical filtered on brand values, as the brand page link asks.
     */
    private long ratedProductsShownByTheCategory(String verticalId, List<String> brandValues) {
        FilterRequestDto filters = new FilterRequestDto(List.of(new FilterRequestDto.Filter(
                BrandScoreService.BRAND_FIELD, FilterOperator.term, brandValues, null, null, null, null)), List.of());
        SearchHits<Product> hits = searchService.search(PageRequest.of(0, 50), verticalId, null, null, filters, Market.FR)
                .hits();
        return hits.getSearchHits().stream()
                .filter(hit -> hit.getContent().getScores().containsKey(Product.ECOSCORE_NAME))
                .count();
    }

    private static VerticalConfig vertical(String id) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setEnabled(true);
        return config;
    }

    private static Product joined(Product product, boolean head, boolean canonicalised) {
        ProductModelGroup modelGroup = new ProductModelGroup();
        modelGroup.setHead(head);
        product.setModelGroup(modelGroup);
        ProductDuplicateGroup duplicateGroup = new ProductDuplicateGroup();
        duplicateGroup.setVertical(product.getVertical());
        duplicateGroup.setCanonicalised(canonicalised);
        product.setDuplicateGroup(duplicateGroup);
        return product;
    }

    /** Gives a product the names of a product page in French. */
    private static Product page(Product product) {
        if (product.getImpactScoreMeta() == null) {
            methodology(product, 2);
        }
        product.getNames().getUrl().put("fr", product.getId() + "-table-" + product.getId());
        product.getNames().getPageTitle().put("fr", "Table " + product.getId());
        product.getNames().getMetaDescription().put("fr", "Table de cuisson " + product.getId());
        return product;
    }

    private static Product model(Product product, String model) {
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
        product.getGtinInfos().setNormalizedGtin14(String.format("%014d", product.getId()));
        return product;
    }

    private static Product methodology(Product product, int methodologyVersion) {
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(methodologyVersion);
        product.setImpactScoreMeta(meta);
        return product;
    }

    private static Product staleOffer(Product product, long now) {
        long stale = now - Duration.ofDays(60).toMillis();
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, stale));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, stale));
        product.setPrice(prices);
        product.setOffersCount(1);
        return product;
    }

    private static Product product(long id, String vertical, String brand, double impactScore, long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = new Product(id);
        product.setVertical(vertical);
        product.setExcluded(false);
        product.setLastChange(now);
        product.setOfferNames(Set.of(brand + " " + id));
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, String.valueOf(id));
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
        product.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, impactScore));
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        prices.getOffers().add(OfferFreshnessServiceTest.offer("darty", 529.0, ProductCondition.NEW, fresh));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        product.setPrice(prices);
        product.setOffersCount(2);
        return product;
    }
}
