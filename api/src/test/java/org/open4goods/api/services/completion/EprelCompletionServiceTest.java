package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelModelAlias;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import ch.qos.logback.classic.Level;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class EprelCompletionServiceTest {

    /** Batch of 2026-12-02 at 13:00, Europe/Paris. */
    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final long BATCH_DAY = LocalDate.of(2026, 12, 2).toEpochDay();
    private static final long HOUR_MS = 3600L * 1000;
    private static final long MINUTE_MS = 60L * 1000;

    private EprelCompletionService service;
    private EprelSearchService eprelSearchService;
    private StandardAggregator aggregator;
    private ApiProperties apiProperties;
    private VerticalConfig vertical;
    private Product product;

    private final EprelMatchingProperties matchingProperties = new EprelMatchingProperties();

    @BeforeEach
    void setUp() {
        VerticalsConfigService verticalConfigService = Mockito.mock(VerticalsConfigService.class);
        ProductRepository productRepository = Mockito.mock(ProductRepository.class);
        apiProperties = Mockito.mock(ApiProperties.class);
        eprelSearchService = Mockito.mock(EprelSearchService.class);
        AggregationFacadeService aggregationFacadeService = Mockito.mock(AggregationFacadeService.class);
        aggregator = Mockito.mock(StandardAggregator.class);

        when(apiProperties.logsFolder()).thenReturn("/tmp/logs");
        when(apiProperties.aggLogLevel()).thenReturn(Level.INFO);
        when(apiProperties.getEprelRefreshDays()).thenReturn(1);
        when(apiProperties.getEprelMissRefreshDays()).thenReturn(7);
        when(apiProperties.getEprelRefreshMarginHours()).thenReturn(2);
        when(apiProperties.getEprelMatching()).thenReturn(matchingProperties);
        when(aggregationFacadeService.getStandardAggregator()).thenReturn(aggregator);

        service = new EprelCompletionService(verticalConfigService, productRepository, apiProperties,
                eprelSearchService, aggregationFacadeService, Clock.fixed(NOW, ZoneId.of("Europe/Paris")));
        vertical = new VerticalConfig();
        vertical.setEprelGroupNames(List.of("TELEVISION"));
        product = new Product(123L);
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "MODEL-A1");
    }

    @Test
    void processProductUsesLatestEprelVersionWhenAvailable() {
        EprelProduct current = new EprelProduct();
        current.setEprelRegistrationNumber("old");
        current.setModelIdentifier("MODEL-A1");
        current.setLastVersion(false);
        current.setProductModelCoreId(10L);
        current.setVersionId(1L);

        EprelProduct latest = new EprelProduct();
        latest.setEprelRegistrationNumber("new");
        latest.setModelIdentifier("MODEL-A1");
        latest.setLastVersion(true);
        latest.setProductModelCoreId(10L);
        latest.setVersionId(2L);

        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(List.of(current));
        when(eprelSearchService.searchByProductModelCoreId(Mockito.eq(10L), anyCollection()))
                .thenReturn(List.of(current, latest));

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isEqualTo(latest);
        assertThat(product.getExternalIds().getEprel()).isEqualTo("new");
    }

    @Test
    void processProductPromotesEprelModelOnGtinMatch() {
        product = new Product(123L);
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "WEAK123");

        EprelProduct eprelMatch = new EprelProduct();
        eprelMatch.setEprelRegistrationNumber("gtin-match");
        eprelMatch.setModelIdentifier("EPREL-MODEL-123");
        eprelMatch.setNumericGtin(123L);
        eprelMatch.setLastVersion(true);

        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(List.of(eprelMatch));

        service.processProduct(vertical, product);

        assertThat(product.getExternalIds().getEprel()).isEqualTo("gtin-match");
        assertThat(product.model()).isEqualTo("EPREL-MODEL-123");
    }

    @Test
    void processProductUsesBrandFilterWhenSearchReturnsTooManyResults() {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Candy");

        EprelProduct candyProduct = new EprelProduct();
        candyProduct.setEprelRegistrationNumber("candy-oven");
        candyProduct.setLastVersion(true);
        candyProduct.setSupplierOrTrademark("Candy");

        EprelProduct otherProduct = new EprelProduct();
        otherProduct.setEprelRegistrationNumber("other-oven");
        otherProduct.setSupplierOrTrademark("Bosch");

        List<EprelProduct> multipleResults = List.of(candyProduct, otherProduct);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(multipleResults);
        when(eprelSearchService.filterByBrand(multipleResults, "Candy"))
                .thenReturn(List.of(candyProduct));

        service.processProduct(vertical, product);

        verify(eprelSearchService).filterByBrand(multipleResults, "Candy");
        assertThat(product.getEprelDatas()).isEqualTo(candyProduct);
        assertThat(product.getExternalIds().getEprel()).isEqualTo("candy-oven");
    }

    @Test
    void processProductUsesModelLabelFilterWhenBrandStillMatchesMultipleResults() {
        matchingProperties.setShortWordEvidenceGuard(false);
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Indesit");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "IM 760");
        product.getAkaModels().add("IM 760 MY TIME IT machine a laver charge avant");

        EprelProduct italy = new EprelProduct();
        italy.setEprelRegistrationNumber("it");
        italy.setModelIdentifier("IM 760 MY TIME IT");
        italy.setLastVersion(true);
        italy.setSupplierOrTrademark("INDESIT");

        EprelProduct france = new EprelProduct();
        france.setEprelRegistrationNumber("fr");
        france.setModelIdentifier("IM 760 MY TIME FR");
        france.setLastVersion(true);
        france.setSupplierOrTrademark("INDESIT");

        List<EprelProduct> multipleResults = List.of(italy, france);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(multipleResults);
        when(eprelSearchService.filterByBrand(multipleResults, "Indesit"))
                .thenReturn(multipleResults);

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isEqualTo(italy);
        assertThat(product.getExternalIds().getEprel()).isEqualTo("it");
    }

    @Test
    void processProductDeterministicallyResolvesEquivalentModelMatches() {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Toshiba");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "32WA3B63DG");
        vertical.setEprelGroupNames(List.of("televisions", "electronicdisplays"));

        EprelProduct staleDisplay = new EprelProduct();
        staleDisplay.setEprelRegistrationNumber("old");
        staleDisplay.setModelIdentifier("32WA3B63DG");
        staleDisplay.setSupplierOrTrademark("TOSHIBA");
        staleDisplay.setProductGroup("televisions");
        staleDisplay.setLastVersion(false);
        staleDisplay.setProductModelCoreId(309853L);
        staleDisplay.setVersionNumber(BigDecimal.ONE);
        staleDisplay.setPublishedOnDateTs(1_700_000_000_000L);

        EprelProduct newerDisplay = new EprelProduct();
        newerDisplay.setEprelRegistrationNumber("new");
        newerDisplay.setModelIdentifier("32WA3B63DG");
        newerDisplay.setSupplierOrTrademark("TOSHIBA");
        newerDisplay.setProductGroup("electronicdisplays");
        newerDisplay.setLastVersion(false);
        newerDisplay.setProductModelCoreId(366760L);
        newerDisplay.setVersionNumber(BigDecimal.TEN);
        newerDisplay.setPublishedOnDateTs(1_800_000_000_000L);

        List<EprelProduct> multipleResults = List.of(staleDisplay, newerDisplay);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(multipleResults);
        when(eprelSearchService.filterByBrand(multipleResults, "Toshiba"))
                .thenReturn(multipleResults);

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isEqualTo(newerDisplay);
        assertThat(product.getExternalIds().getEprel()).isEqualTo("new");
    }

    /** Several records share the product GTIN: the latest version wins (non-regression, GOU-3303). */
    @Test
    void processProductPicksTheLatestOfSeveralGtinMatches()
    {
        EprelProduct older = gtinRecord("older", false, 1L);
        EprelProduct latest = gtinRecord("latest", true, 2L);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(older, latest));

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isEqualTo(latest);
    }

    /** Two sibling variants named equally by the catalogue are rejected (non-regression, GOU-3303). */
    @Test
    void processProductRejectsSiblingVariantsWithoutGtin()
    {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Bosch");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "WAN");
        EprelProduct first = brandModelRecord("280", "BOSCH", "WAN 280");
        EprelProduct second = brandModelRecord("281", "BOSCH", "WAN 281");
        List<EprelProduct> results = List.of(first, second);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(results);
        when(eprelSearchService.filterByBrand(results, "Bosch")).thenReturn(results);

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isNull();
    }

    /** The exact model label beats a record that only contains it (non-regression, GOU-3303). */
    @Test
    void processProductPrefersTheExactModelOverALongerRecord()
    {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Indesit");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "IM 760");
        EprelProduct longer = brandModelRecord("longer", "INDESIT", "IM 760 MY TIME IT");
        EprelProduct exact = brandModelRecord("exact", "INDESIT", "IM 760");
        List<EprelProduct> results = List.of(longer, exact);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(results);
        when(eprelSearchService.filterByBrand(results, "Indesit")).thenReturn(results);

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isEqualTo(exact);
    }

    /** A brand that names no record keeps them all; none carries model evidence, so nothing is attached. */
    @Test
    void processProductRejectsSeveralRecordsWithoutModelEvidence()
    {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Indesit");
        EprelProduct first = brandModelRecord("first", "INDESIT", "XWE 81483");
        EprelProduct second = brandModelRecord("second", "INDESIT", "BWE 71253");
        List<EprelProduct> results = List.of(first, second);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(results);
        when(eprelSearchService.filterByBrand(results, "Indesit")).thenReturn(results);

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isNull();
    }

    private static EprelProduct gtinRecord(String registration, boolean lastVersion, Long versionId)
    {
        EprelProduct record = new EprelProduct();
        record.setEprelRegistrationNumber(registration);
        record.setModelIdentifier("MODEL-A1");
        record.setNumericGtin(123L);
        record.setLastVersion(lastVersion);
        record.setVersionId(versionId);
        return record;
    }

    private static EprelProduct brandModelRecord(String registration, String supplier, String model)
    {
        EprelProduct record = new EprelProduct();
        record.setEprelRegistrationNumber(registration);
        record.setSupplierOrTrademark(supplier);
        record.setModelIdentifier(model);
        record.setLastVersion(true);
        return record;
    }

    @Test
    void shouldProcessReturnsTrueWhenNeverProcessed()
    {
        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    @Test
    void processProductRecordsNegativeLookupAttemptWithinRefreshWindow()
    {
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of());

        service.processProduct(vertical, product);

        assertThat(product.getDatasourceCodes()).containsKey(EprelCompletionService.EPREL_DS_NAME);
        assertThat(service.shouldProcess(vertical, product)).isFalse();
    }

    @Test
    void shouldProcessReturnsFalseWhenCompletedWithinRefreshWindow()
    {
        product.setEprelDatas(new EprelProduct());
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, NOW.toEpochMilli());
        assertThat(service.shouldProcess(vertical, product)).isFalse();
    }

    @Test
    void shouldProcessReturnsTrueWhenCompletionIsStale()
    {
        product.setEprelDatas(new EprelProduct());
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, daysAgo(2));
        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    /**
     * GOU-2099: a product left without EPREL association is not searched again on the next daily batch, its
     * search would run every model strategy for the same result.
     */
    @Test
    void shouldProcessSkipsUnmatchedProductWithinMissWindow()
    {
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, daysAgo(2));
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_SEARCH_SIGNATURE_CODE,
                service.searchSignature(vertical, product));

        assertThat(service.shouldProcess(vertical, product)).isFalse();
    }

    @Test
    void shouldProcessSearchesUnmatchedProductAgainAfterMissWindow()
    {
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, daysAgo(8));
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_SEARCH_SIGNATURE_CODE,
                service.searchSignature(vertical, product));

        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    /** A product searched before the signature existed keeps the miss window: its inputs are deemed unchanged. */
    @Test
    void shouldProcessSkipsUnmatchedProductWithoutSignatureWithinMissWindow()
    {
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, daysAgo(2));

        assertThat(service.shouldProcess(vertical, product)).isFalse();
    }

    /** The exclusion does not change the rule: an excluded product is searched again like the others. */
    @Test
    void shouldProcessAppliesTheSameRuleToExcludedProducts()
    {
        product.setExcluded(true);
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, daysAgo(2));

        assertThat(service.shouldProcess(vertical, product)).isFalse();

        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, daysAgo(8));

        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    /**
     * GOU-2099: the miss window must not delay a match. A product whose model candidates changed since its last
     * unsuccessful search (new offer, new model name) is searched again at once.
     */
    @Test
    void unmatchedProductIsSearchedAgainAsSoonAsItsModelCandidatesChange()
    {
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of());
        service.processProduct(vertical, product);

        assertThat(product.getDatasourceCodes()).containsKey(EprelCompletionService.EPREL_SEARCH_SIGNATURE_CODE);
        assertThat(service.shouldProcess(vertical, product)).isFalse();

        product.getAkaModels().add("MODEL-A1-NEW");

        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    @Test
    void unmatchedProductIsSearchedAgainWhenTheVerticalEprelGroupsChange()
    {
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of());
        service.processProduct(vertical, product);

        vertical.setEprelGroupNames(List.of("TELEVISION", "ELECTRONIC_DISPLAYS"));

        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    /** The miss window does not apply to a matched product, refreshed after the shorter refresh window. */
    @Test
    void matchedProductKeepsTheRefreshWindow()
    {
        EprelProduct match = new EprelProduct();
        match.setEprelRegistrationNumber("match");
        match.setModelIdentifier("MODEL-A1");
        match.setLastVersion(true);
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Candy");
        match.setSupplierOrTrademark("Candy");
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(match));
        service.processProduct(vertical, product);
        assertThat(product.getEprelDatas()).isNotNull();

        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, daysAgo(2));

        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    /**
     * GOU-3421: a product searched by yesterday's batch at 13:05 is 23 h 55 old at today's batch; without the margin
     * it waited one more day.
     */
    @Test
    void matchedProductIsRefreshedEveryDayWithTheMarginWhenRefreshDaysIsOne()
    {
        matched(product, hoursAgo(23, 55));

        assertThat(service.shouldProcess(vertical, product)).isTrue();

        matched(product, hoursAgo(21, 55));

        assertThat(service.shouldProcess(vertical, product)).isFalse();
    }

    /** GOU-3421: with a 2-day refresh, a matched product 23 h 55 old is searched again on its own day only. */
    @Test
    void matchedProductIsRefreshedOnItsOwnDayWhenRefreshDaysIsTwo()
    {
        when(apiProperties.getEprelRefreshDays()).thenReturn(2);
        long ofTheDay = 3_000_000_000_000L;
        while (Math.floorMod(BATCH_DAY + Math.floorMod(Long.hashCode(ofTheDay), 2), 2) != 0) {
            ofTheDay++;
        }

        Product dueToday = matched(new Product(ofTheDay), hoursAgo(23, 55));
        Product dueTomorrow = matched(new Product(ofTheDay + 1), hoursAgo(23, 55));

        assertThat(service.shouldProcess(vertical, dueToday)).isTrue();
        assertThat(service.shouldProcess(vertical, dueTomorrow)).isFalse();

        // Below (N - 1) days less the margin, not even on its own day.
        matched(dueToday, hoursAgo(21, 55));
        assertThat(service.shouldProcess(vertical, dueToday)).isFalse();
    }

    /** GOU-3421: after N days less the margin, a matched product is searched again whatever its day. */
    @Test
    void matchedProductIsRefreshedAfterTheFullWindowWhateverItsDay()
    {
        when(apiProperties.getEprelRefreshDays()).thenReturn(2);

        for (long id = 3_000_000_000_000L; id < 3_000_000_000_010L; id++) {
            Product matchedProduct = matched(new Product(id), hoursAgo(47, 55));
            assertThat(service.shouldProcess(vertical, matchedProduct)).as("product %s", id).isTrue();
        }
    }

    /** GOU-3421: with a 2-day refresh, the matched products are spread about evenly over the two days. */
    @Test
    void matchedProductsAreSpreadOverTheRefreshDays()
    {
        when(apiProperties.getEprelRefreshDays()).thenReturn(2);
        Random random = new Random(3421);

        int refreshed = 0;
        for (int i = 0; i < 1_000; i++) {
            long gtin = 1_000_000_000_000L + (long) (random.nextDouble() * 9_000_000_000_000L);
            if (service.shouldProcess(vertical, matched(new Product(gtin), hoursAgo(23, 55)))) {
                refreshed++;
            }
        }

        assertThat(refreshed).isBetween(430, 570);
    }

    /** GOU-3421: the margin applies to the miss window too, a weekly search no longer waits 8 days. */
    @Test
    void unmatchedProductIsSearchedAgainWithTheMarginAfterMissWindow()
    {
        long age = NOW.toEpochMilli() - (6 * 24 + 23) * HOUR_MS;
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, age);
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_SEARCH_SIGNATURE_CODE,
                service.searchSignature(vertical, product));

        assertThat(service.shouldProcess(vertical, product)).isTrue();

        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, hoursAgo(23, 55));
        assertThat(service.shouldProcess(vertical, product)).isFalse();

        product.getAkaModels().add("MODEL-A1-NEW");
        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    private static Product matched(Product matchedProduct, long lastSearch)
    {
        matchedProduct.setEprelDatas(new EprelProduct());
        matchedProduct.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, lastSearch);
        return matchedProduct;
    }

    private static long hoursAgo(int hours, int minutes)
    {
        return NOW.toEpochMilli() - hours * HOUR_MS - minutes * MINUTE_MS;
    }

    private static long daysAgo(int days)
    {
        return NOW.toEpochMilli() - days * 24L * HOUR_MS;
    }

    /**
     * GOU-2042: an iPhone sold under its commercial name and part number reaches the EPREL record registered
     * under Apple's regulatory number, through the vertical's model alias table.
     */
    @Test
    void processProductMatchesAppleRegulatoryModelThroughAliasTable()
    {
        Product iphone = appleIphone15Plus();
        vertical.setEprelModelAliases(List.of(appleTable()));
        EprelProduct a3094 = appleEprelRecord();
        when(eprelSearchService.search(anyString(), argThat((List<String> models) -> models.contains("A3094")),
                anyCollection())).thenReturn(List.of(a3094));

        service.processProduct(vertical, iphone);

        assertThat(iphone.getEprelDatas()).isEqualTo(a3094);
        assertThat(iphone.getExternalIds().getEprel()).isEqualTo("2251145");
        // The alias proves the record, not a product reference: the catalogue model stays (GOU-4692).
        assertThat(iphone.model()).isEqualTo("MU163ZD/A");
    }

    @Test
    void processProductLeavesAppleUnmatchedWithoutAliasTable()
    {
        Product iphone = appleIphone15Plus();
        when(eprelSearchService.search(anyString(), argThat((List<String> models) -> models.contains("A3094")),
                anyCollection())).thenReturn(List.of(appleEprelRecord()));

        service.processProduct(vertical, iphone);

        assertThat(iphone.getEprelDatas()).isNull();
    }

    /**
     * GOU-4694: an edge 60 fusion sold under its name reaches the record Motorola registered under the name and code
     * ("edge 60 fusion (XT2503-4)"), through the alias table; the selection keeps it.
     */
    @Test
    void processProductMatchesMotorolaNamedModelThroughAliasTable()
    {
        Product edge = new Product(840023295843L);
        edge.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "MOTOROLA");
        edge.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "MOTOEDGE60FUS8256B");
        edge.setOfferNames(new HashSet<>(Set.of("Motorola edge 60 fusion", "edge 60 fusion",
                "Smartphone Motorola Edge 60 fusion 8 256 Amazonite")));
        EprelModelAliasTable table = new EprelModelAliasTable();
        table.setBrand("MOTOROLA");
        table.setModels(List.of(new EprelModelAlias("edge 60 (XT2505-1)", null, List.of("edge 60"), null),
                new EprelModelAlias("edge 60 fusion (XT2503-4)", null, List.of("edge 60 fusion"), null)));
        vertical.setEprelModelAliases(List.of(table));
        EprelProduct record = new EprelProduct();
        record.setEprelRegistrationNumber("2264664");
        record.setModelIdentifier("edge 60 fusion (XT2503-4)");
        record.setSupplierOrTrademark("motorola");
        record.setLastVersion(true);
        when(eprelSearchService.search(anyString(),
                argThat((List<String> models) -> models.contains("edge 60 fusion (XT2503-4)")), anyCollection()))
                .thenReturn(List.of(record));

        service.processProduct(vertical, edge);

        assertThat(edge.getEprelDatas()).isEqualTo(record);
        assertThat(edge.getExternalIds().getEprel()).isEqualTo("2264664");
    }

    private static Product appleIphone15Plus()
    {
        Product iphone = new Product(195949041273L);
        iphone.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "APPLE");
        iphone.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "MU163ZD/A");
        iphone.setOfferNames(new HashSet<>(Set.of("Apple iPhone 15 Plus 128 Go Bleu", "iPhone 15 Plus 128Go Bleu 5G")));
        return iphone;
    }

    private static EprelModelAliasTable appleTable()
    {
        EprelModelAliasTable table = new EprelModelAliasTable();
        table.setBrand("APPLE");
        table.setModels(List.of(new EprelModelAlias("A3090", null, List.of("iPhone 15"), null),
                new EprelModelAlias("A3094", null, List.of("iPhone 15 Plus"), List.of("MU163"))));
        return table;
    }

    private static EprelProduct appleEprelRecord()
    {
        EprelProduct a3094 = new EprelProduct();
        a3094.setEprelRegistrationNumber("2251145");
        a3094.setModelIdentifier("A3094");
        a3094.setSupplierOrTrademark("APPLE");
        a3094.setLastVersion(true);
        return a3094;
    }

    /**
     * GOU-3106: "iPhone 15 128 GB" is also registered by a reseller (Telcos s. r. o., 2704402) under its own GTIN.
     * Without a catalogue brand, a record naming another GTIN is rejected.
     */
    @Test
    void processProductRejectsResellerRecordWithoutBrandOrSharedGtin()
    {
        Product iphone = unbrandedIphone15();
        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(List.of(telcosIphone15Record("8588009843207")));

        service.processProduct(vertical, iphone);

        assertThat(iphone.getEprelDatas()).isNull();
        assertThat(iphone.getExternalIds().getEprel()).isNull();
    }

    @Test
    void processProductAcceptsRecordWithoutBrandWhenGtinIsShared()
    {
        Product iphone = unbrandedIphone15();
        EprelProduct record = telcosIphone15Record("0190198746078");
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(record));

        service.processProduct(vertical, iphone);

        assertThat(iphone.getEprelDatas()).isEqualTo(record);
        assertThat(iphone.getExternalIds().getEprel()).isEqualTo("2704402");
    }

    /** Most EPREL records publish no GTIN: without one, the model label still attaches the record. */
    @Test
    void processProductAcceptsRecordWithoutBrandWhenEprelPublishesNoGtin()
    {
        Product iphone = unbrandedIphone15();
        EprelProduct record = telcosIphone15Record(null);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(record));

        service.processProduct(vertical, iphone);

        assertThat(iphone.getEprelDatas()).isEqualTo(record);
    }

    /**
     * GOU-3106: the brand copied from the reseller record by an earlier run is not catalogue evidence; the
     * rejected match takes the EPREL data and that brand away.
     */
    @Test
    void processProductDropsResellerMatchAndTheBrandItLent()
    {
        Product iphone = unbrandedIphone15();
        EprelProduct record = telcosIphone15Record("8588009843207");
        iphone.setEprelDatas(record);
        iphone.getExternalIds().setEprel("2704402");
        iphone.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "TELCOS S. R. O.");
        iphone.getAkaBrands().put(EprelCompletionService.EPREL_DS_NAME, "TELCOS S. R. O.");
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(record));

        service.processProduct(vertical, iphone);

        assertThat(iphone.getEprelDatas()).isNull();
        assertThat(iphone.getExternalIds().getEprel()).isNull();
        assertThat(iphone.brand()).isNull();
        assertThat(iphone.getAkaBrands()).isEmpty();
    }

    @Test
    void processProductKeepsModelMatchWhenAnotherSourceVouchesForTheEprelBrand()
    {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "CANDY");
        product.getAkaBrands().put(EprelCompletionService.EPREL_DS_NAME, "CANDY");
        product.getAkaBrands().put("merchant.com", "CANDY");
        EprelProduct match = new EprelProduct();
        match.setEprelRegistrationNumber("candy");
        match.setModelIdentifier("MODEL-A1");
        match.setSupplierOrTrademark("Candy");
        match.setLastVersion(true);
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(match));

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isEqualTo(match);
    }

    private static Product unbrandedIphone15()
    {
        Product iphone = new Product(190198746078L);
        iphone.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "IPHONE15128GB");
        return iphone;
    }

    private static EprelProduct telcosIphone15Record(String gtin)
    {
        EprelProduct record = new EprelProduct();
        record.setEprelRegistrationNumber("2704402");
        record.setModelIdentifier("iPhone 15 128 GB");
        record.setSupplierOrTrademark("Telcos s. r. o.");
        record.setGtinIdentifier(gtin);
        record.setLastVersion(true);
        return record;
    }

    @Test
    void processProductRejectsSingleResultWithoutModelEvidence()
    {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Indesit");

        EprelProduct unrelated = new EprelProduct();
        unrelated.setEprelRegistrationNumber("unrelated");
        unrelated.setModelIdentifier("IM 760 MY TIME IT");
        unrelated.setLastVersion(true);
        unrelated.setSupplierOrTrademark("INDESIT");

        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(List.of(unrelated));

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isNull();
        assertThat(product.getExternalIds().getEprel()).isNull();
    }

    @Test
    void processProductMatchesSingleResultWithShorterCandidateModel()
    {
        matchingProperties.setShortWordEvidenceGuard(false);
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Indesit");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "IM 760");

        EprelProduct matching = new EprelProduct();
        matching.setEprelRegistrationNumber("matching-shorter");
        matching.setModelIdentifier("IM 760 MY TIME IT");
        matching.setLastVersion(true);
        matching.setSupplierOrTrademark("INDESIT");

        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(List.of(matching));

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isEqualTo(matching);
        assertThat(product.getExternalIds().getEprel()).isEqualTo("matching-shorter");
    }

    @Test
    void processProductRejectsShortModelOnlyContainedAsWholeWord()
    {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Indesit");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "IM 760");

        EprelProduct matching = new EprelProduct();
        matching.setEprelRegistrationNumber("matching-shorter");
        matching.setModelIdentifier("IM 760 MY TIME IT");
        matching.setLastVersion(true);
        matching.setSupplierOrTrademark("INDESIT");

        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(List.of(matching));

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isNull();
        assertThat(product.getExternalIds().getEprel()).isNull();
        assertThat(product.model()).isEqualTo("IM 760");
    }

    @Test
    void processProductMatchesSingleResultWithCompactContainment()
    {
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Mitsubishi Electric");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "PUZ-SM100YKA");

        EprelProduct matching = new EprelProduct();
        matching.setEprelRegistrationNumber("matching-compact");
        matching.setModelIdentifier("PEAD-SM100JA / PUZ-SM100YKA");
        matching.setLastVersion(true);
        matching.setSupplierOrTrademark("Mitsubishi Electric");

        when(eprelSearchService.search(anyString(), anyList(), anyCollection()))
                .thenReturn(List.of(matching));

        service.processProduct(vertical, product);

        assertThat(product.getEprelDatas()).isEqualTo(matching);
        assertThat(product.getExternalIds().getEprel()).isEqualTo("matching-compact");
    }

    @Test
    void processProductRejectsTiedSplitSystemsWithoutAnEqualPart()
    {
        vertical.setEprelGroupNames(List.of("airconditioners"));
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Daikin");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "FTXF25E5V");
        EprelProduct first = airConditioner("first", "Daikin", "FTXF25E5V1B / RXF25E5V1B");
        EprelProduct second = airConditioner("second", "Daikin", "FTXF25E5V1B9 / RXF25E5V1B9");
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(first, second));
        when(eprelSearchService.filterByBrand(anyList(), anyString())).thenAnswer(invocation -> invocation.getArgument(0));

        service.processProduct(vertical, product);

        assertThat(product.getExternalIds().getEprel()).isNull();

        matchingProperties.setSplitSystemReferences(false);
        service.processProduct(vertical, product);

        assertThat(product.getExternalIds().getEprel()).isNotNull();
    }

    @Test
    void processProductMatchesMonoblockWithoutOutdoorUnit()
    {
        vertical.setEprelGroupNames(List.of("airconditioners"));
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Olimpia Splendid");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "UNICO PRO 12 HP");
        product.getOfferNames().add("Olimpia Splendid Unico Pro 12 HP climatiseur sans unité extérieure");
        EprelProduct monoblock = airConditioner("monoblock", "Olimpia Splendid", "UNICO PRO 12 HP");
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(monoblock));

        service.processProduct(vertical, product);

        assertThat(product.getExternalIds().getEprel()).isEqualTo("monoblock");
    }

    @Test
    void processProductLeavesSystemRecordOfAnOutdoorUnitSoldAlone()
    {
        vertical.setEprelGroupNames(List.of("airconditioners"));
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Mitsubishi Electric");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "PUZ-SM100YKA");
        product.getOfferNames().add("Mitsubishi Electric unité extérieure PUZ-SM100YKA");
        EprelProduct system = airConditioner("system", "Mitsubishi Electric", "PEAD-SM100JA / PUZ-SM100YKA");
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(system));

        service.processProduct(vertical, product);

        assertThat(product.getExternalIds().getEprel()).isNull();
    }

    /*
     * Offer titles frozen from products-moustik, air-conditioner, 01/12/2026 (GOU-3279 review): only a unit named in
     * the singular is the product; plural units belong to a kit or give the capacity of an outdoor unit.
     */

    @Test
    void daikinTriSplitWithThreeIndoorUnitsIsAKit()
    {
        // 761062322546
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Daikin - Climatisation tri split bluevolution 3MXM68 + trois unités intérieures 2000W Perfera R32",
                "Daikin – Climatisation Tri Split Réversible 3mxm68 – 3 Unités Intérieures Perfera 2000w – Efficacité Énergétique A+++ – Wifi Intégré",
                "Daikin - Climatisation Tri Split Bluevolution 3mxm68 + Trois Unités Intérieures 2000w Perfera R32")))
                .isFalse();
    }

    @Test
    void boschQuadriSplitWithFourIndoorUnitsIsAKit()
    {
        // 761062321075
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Bosch - Climatisation quadri split 8200W réversible + 4 unités intérieures 2000W R32",
                "Bosch - Climatisation Quadri Split 8200w Réversible + 4 Unités Intérieures 2000w R32",
                "Bosch – Climatiseur Réversible Quadri Split 8200w – 4 Unités Intérieures 2000w – Gaz R32 Écologique – Refroidissement A++ – Chauffage A+")))
                .isFalse();
    }

    @Test
    void daikinBiSplitWithTwoIndoorUnitsIsAKit()
    {
        // 761062322591
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Daikin – Climatisation Bi Split Réversible 2mxm50 – 2 Unités Intérieures Perfera 3500w Et 1500w – Efficacité Énergétique A+++ – Wifi Intégré",
                "Daikin - Climatisation Bi Split Bluevolution 2mxm50 + 2 Unités Intérieures Perfera 3500w Et 1500w R32",
                "Daikin - Climatisation Bi split bluevolution 2MXM50 + 2 unités intérieures Perfera 3500w et 1500W R32")))
                .isFalse();
    }

    @Test
    void mitsubishiDualSplitOutdoorUnitMxz2f53vfIsSoldAlone()
    {
        // 8851492932124, EPREL 88200
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Climatiseur Mitsubishi Electric Mxz-2f53vf R-32 Inverter Silencieux",
                "MITSUBISHI MITSUBISHI Unité Extérieure Climatiseur Moteur Multisplit Dual Split 2 Unités Intérieures",
                "Mitsubishi Mitsubishi Unité Extérieure Climatiseur Moteur Multisplit Dual Split 2 Unités Intérieures")))
                .isTrue();
    }

    @Test
    void mitsubishiDualSplitOutdoorUnitMxz2f42vfIsSoldAlone()
    {
        // 8851492359129, EPREL 88198
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Mitsubishi Electric MXZ2F42VF climatiseur blanc Inverter",
                "Mitsubishi MXZ2F42VF",
                "MITSUBISHI MITSUBISHI Unité Extérieure Climatiseur Moteur Multisplit Dual Split 2 Unités Intérieures",
                "Mitsubishi Electric Mitkit2-42efs912wf Climatiseur Split-système Système De Partage Argent, Blanc",
                "Unité Externe pour Air Conditionné Mitsubishi Electric MXZ2F42VF Blanc")))
                .isTrue();
    }

    @Test
    void atlanticOutdoorUnitWithIndoorUnitNotIncludedIsSoldAlone()
    {
        // 3416088926144
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Groupe Extérieur Mural De Climatisation 2.6kw R32 Réversible Monosplit (unité Intérieure Non Incl) Mono 230v Kazendo Atlantic",
                "Groupe extérieur mural de climatisation 2.6kW R32 réversible monosplit (unité intérieure non incl) mono 230V Kazendo ATLANTIC")))
                .isTrue();
    }

    @Test
    void toshibaOutdoorUnitForAnIndoorUnitIsSoldAlone()
    {
        // 8855169034517
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Toshiba - Unité extérieure de climatisation 12KW Inverter di R410A mono 230V pour unité intérieure (non incl)",
                "Toshiba - Unité Extérieure De Climatisation 12kw Inverter Di R410a Mono 230v Pour Unité Intérieure (non Incl)")))
                .isTrue();
    }

    /** GOU-5430, prod 28/12/2026: the second unit is elided ("et extérieure"). */
    @Test
    void unitsNamedTogetherWithAnElidedNounAreASet()
    {
        // 761062321211, EPREL 1685827
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Daikin - Climatiseur réversible Mono-split FTXF20E + RXF20E + kit de pose 3 mètres bluevolution a++",
                "Daikin – Climatiseur Réversible Mono-split 2000w A++ – Unité Intérieure Ftxf20e Et Extérieure Rxf20e – Kit De Pose 3 Mètres Inclus – Niveau Sonore 20db")))
                .isFalse();
        // 8033408153216
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Set Climatiseur Astra Mono-split R32 Unité Intérieure Et Extérieure Puissance : 9000 Btu"))).isFalse();
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Climatiseur unité extérieure RXF20E et intérieure FTXF20E"))).isFalse();
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Unité intérieure murale FTXF20E pour climatisation, unité extérieure non incluse"))).isTrue();
    }

    /** A title calling one reference a unit sells that unit, even when it quotes the other one of the system. */
    @Test
    void processProductLeavesSystemRecordOfAUnitQuotingItsCounterpart()
    {
        vertical.setEprelGroupNames(List.of("airconditioners"));
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Mitsubishi Electric");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "MSZ-HR25VF");
        product.getOfferNames().add("Mitsubishi Electric unité intérieure MSZ-HR25VF compatible MUZ-HR25VF");
        EprelProduct system = airConditioner("system", "Mitsubishi Electric", "MSZ-HR25VF / MUZ-HR25VF");
        when(eprelSearchService.search(anyString(), anyList(), anyCollection())).thenReturn(List.of(system));

        service.processProduct(vertical, product);

        assertThat(product.getExternalIds().getEprel()).isNull();

        product.getOfferNames().add("Climatiseur Mitsubishi Electric MSZ-HR25VF + MUZ-HR25VF");
        service.processProduct(vertical, product);

        assertThat(product.getExternalIds().getEprel()).isEqualTo("system");
    }

    @Test
    void indoorAndOutdoorUnitsNamedTogetherAreASet()
    {
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Climatiseur split unité intérieure + unité extérieure 2,5 kW"))).isFalse();
        assertThat(EprelCompletionService.isUnitSoldAlone(List.of(
                "Climatiseur mobile sans unité extérieure"))).isFalse();
        assertThat(EprelCompletionService.isUnitSoldAlone(null)).isFalse();
    }

    private static EprelProduct airConditioner(String number, String supplier, String model)
    {
        EprelProduct record = new EprelProduct();
        record.setEprelRegistrationNumber(number);
        record.setModelIdentifier(model);
        record.setSupplierOrTrademark(supplier);
        record.setProductGroup("airconditioners");
        record.setLastVersion(true);
        return record;
    }

    @Test
    void eprelAttributesAreLanguageNeutralAndCarryNoIcecatIdentifier() throws Exception {
        EprelProduct eprelProduct = new EprelProduct();
        eprelProduct.setCategorySpecificAttributes(new java.util.LinkedHashMap<>(
                java.util.Map.of("screenDiagonalCm", "139", "energyClassImage", "A")));
        eprelProduct.setEnergyClass("A");
        Product data = new Product(1234567890123L);
        data.setEprelDatas(eprelProduct);

        java.lang.reflect.Method method = EprelCompletionService.class
                .getDeclaredMethod("getEprelAttributesFragments", Product.class, VerticalConfig.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Set<org.open4goods.model.datafragment.DataFragment> fragments =
                (java.util.Set<org.open4goods.model.datafragment.DataFragment>) method.invoke(service, data, vertical);

        assertThat(fragments).hasSize(1);
        org.open4goods.model.datafragment.DataFragment fragment = fragments.iterator().next();
        assertThat(fragment.getAttributes()).isNotEmpty();
        assertThat(fragment.getAttributes())
                .allSatisfy(attribute -> {
                    // EPREL parameter values are language-neutral; stamping them "fr" made
                    // them unusable for any other locale.
                    assertThat(attribute.getLanguage()).isEqualTo(SourcedAttribute.UNDETERMINED_LANGUAGE);
                    // An EPREL parameter identifier is not an Icecat feature identifier.
                    assertThat(attribute.getIcecatFeatureId()).isNull();
                });
    }

    /**
     * GOU-1891: real shape of a smartphone EPREL document (Samsung SM-S936B/DS, 2339793). Cycles are published
     * in hundreds and converted; the minutes key stays raw; a missing value is not turned into zero.
     */
    @Test
    void smartphoneBatteryEnduranceIsConvertedFromHundredsOfCycles() throws Exception {
        EprelProduct eprelProduct = new EprelProduct();
        eprelProduct.setCategorySpecificAttributes(new java.util.LinkedHashMap<>(java.util.Map.of(
                "repairabilityClass", "C", "repairabilityIndex", 3.23, "batteryEnduranceInCycles", 20,
                "batteryEndurancePerCycleInHours", 43.63, "minYearsSoftwareUpdates", 5)));
        Product data = new Product(1234567890123L);
        data.setEprelDatas(eprelProduct);

        java.lang.reflect.Method method = EprelCompletionService.class
                .getDeclaredMethod("getEprelAttributesFragments", Product.class, VerticalConfig.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Set<org.open4goods.model.datafragment.DataFragment> fragments =
                (java.util.Set<org.open4goods.model.datafragment.DataFragment>) method.invoke(service, data, vertical);
        org.open4goods.model.datafragment.DataFragment fragment = fragments.iterator().next();

        assertThat(valueOf(fragment, "batteryEnduranceCycles")).isEqualTo("2000");
        assertThat(valueOf(fragment, "repairabilityClass")).isEqualTo("C");
        assertThat(valueOf(fragment, "repairabilityIndex")).isEqualTo("3.23");

        java.util.Map<String, Object> missing = new java.util.HashMap<>();
        missing.put("batteryEnduranceInCycles", null);
        eprelProduct.setCategorySpecificAttributes(missing);
        fragments = (java.util.Set<org.open4goods.model.datafragment.DataFragment>) method.invoke(service, data, vertical);
        assertThat(valueOf(fragments.iterator().next(), "batteryEnduranceCycles")).isNull();
    }

    /**
     * GOU-4622: real EPREL oven cavities. The kept consumption is the lower of the two modes when it agrees with the
     * efficiency index within 15 % (EEI x SEC / 100, SEC of the heat source), whatever the order of the fields; an
     * inconsistent lower mode gives no consumption, the other mode is not taken instead.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            "INDESIT IO 278P X and HOTPOINT HAO3 K78PSU1Z B (2298100, 2336187)|ELECTRIC|71|61|0.52|0.73|0.52",
            "FALCON CLAS90FXEI (1441878), EEI of the conventional mode, fan-forced 11 % lower|ELECTRIC|114|112.8|1.16|1.03|1.03",
            "GLEM A855GI (103684), gas|GAS|95|94.1|2.01|-|2.01",
            "KAISER EG 9346 (2910017), gas, conventional MJ figure in the kWh field|GAS|124|63.5|5.65|1.58|1.58",
            "NIKKEI SN554WE (2758893), fan-forced 0.01|ELECTRIC|48|94.7|0.71|0.01|-",
            "ORBEGOZO HO 985 (1941378), EEI 0.8 and 10 L|ELECTRIC|10|0.8|0.8|0.8|-",
            "KAISER EG 6374, gas figures declared electric|ELECTRIC|68|105|-|1.48|-" })
    void ovenConsumptionIsTheLowerModeConsistentWithTheEfficiencyIndex(String record, String heatSource, double volume,
            double eei, Double conventional, Double fanForced, String kept) throws Exception {
        for (boolean fanForcedFirst : new boolean[] { true, false }) {
            Product data = new Product(1234567890123L);
            data.setEprelDatas(ovenRecord(heatSource, volume, eei, conventional, fanForced, fanForcedFirst));

            assertThat(valueOf(eprelFragment(data), EprelCompletionService.OVEN_CONSUMPTION_ATTRIBUTE))
                    .as("%s, fan-forced first: %s", record, fanForcedFirst).isEqualTo(kept);
        }
    }

    /**
     * GOU-4622: a product that is not due for a new EPREL search gets its oven consumption derived again from its
     * stored record, without searching; an inconsistent record removes the value an earlier rule left. The fragments go
     * through the real attribute aggregation and the shipped oven vertical, which store the attribute under its
     * normalized name and index it.
     */
    @Test
    void processDerivesTheOvenConsumptionAgainFromTheStoredRecord() throws Exception {
        VerticalConfig oven = new VerticalsConfigService(new SerialisationService(),
                Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver())
                .getConfigById("oven");
        AttributeRealtimeAggregationService attributes = new AttributeRealtimeAggregationService(
                Mockito.mock(BrandService.class), LoggerFactory.getLogger(EprelCompletionServiceTest.class),
                Mockito.mock(IcecatFeatureResolver.class), ShippedSourceClasses.RESOLVER, new SimpleMeterRegistry());
        when(aggregator.onDatafragment(any(), eq(product))).thenAnswer(call -> {
            attributes.onDataFragment(call.getArgument(0), product, oven);
            return product;
        });
        String stored = IdHelper.normalizeAttributeName(EprelCompletionService.OVEN_CONSUMPTION_ATTRIBUTE);
        product.setEprelDatas(ovenRecord("ELECTRIC", 71, 61, 0.52, 0.73, true));
        product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, NOW.toEpochMilli());

        assertThat(service.process(vertical, product)).isFalse();

        Mockito.verifyNoInteractions(eprelSearchService);
        assertThat(product.getAttributes().getAll()).containsKey(stored);
        assertThat(product.getAttributes().getIndexed().get("OVEN_ENERGY_CONSUMPTION_CYCLE").getNumericValue())
                .isEqualTo(0.52);

        product.setEprelDatas(ovenRecord("ELECTRIC", 48, 94.7, 0.71, 0.01, true));
        service.process(vertical, product);

        assertThat(product.getAttributes().getAll()).doesNotContainKey(stored);
        assertThat(product.getAttributes().getIndexed()).doesNotContainKey("OVEN_ENERGY_CONSUMPTION_CYCLE");
    }

    /** An EPREL oven record of one cavity, in the shape of {@code categorySpecificAttributes}. */
    private static EprelProduct ovenRecord(String heatSource, double volume, double eei, Double conventional,
            Double fanForced, boolean fanForcedFirst) {
        Map<String, Object> cavity = new LinkedHashMap<>();
        cavity.put("volume", volume);
        cavity.put("heatSourceType", heatSource);
        cavity.put("energyEfficiencyIndex", eei);
        if (fanForcedFirst) {
            cavity.put("energyConsumptionCycleFanForced", fanForced);
        }
        cavity.put("energyConsumptionCycle", conventional);
        if (!fanForcedFirst) {
            cavity.put("energyConsumptionCycleFanForced", fanForced);
        }
        EprelProduct eprelProduct = new EprelProduct();
        eprelProduct.setCategorySpecificAttributes(new LinkedHashMap<>(Map.of("numberCavities", 1, "cavities",
                List.of(cavity))));
        return eprelProduct;
    }

    @SuppressWarnings("unchecked")
    private org.open4goods.model.datafragment.DataFragment eprelFragment(Product data) throws Exception {
        java.lang.reflect.Method method = EprelCompletionService.class
                .getDeclaredMethod("getEprelAttributesFragments", Product.class, VerticalConfig.class);
        method.setAccessible(true);
        return ((java.util.Set<org.open4goods.model.datafragment.DataFragment>) method.invoke(service, data, vertical))
                .iterator().next();
    }

    private static String valueOf(org.open4goods.model.datafragment.DataFragment fragment, String name) {
        return fragment.getAttributes().stream().filter(a -> name.equalsIgnoreCase(a.getName()))
                .map(org.open4goods.model.attribute.Attribute::getValue).findFirst().orElse(null);
    }
}
