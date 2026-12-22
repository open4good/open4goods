package org.open4goods.api.services.completion;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.commons.services.AbstractCompletionService;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.ResourceTag;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.wikidataservice.client.WikidataUnavailableException;
import org.open4goods.services.wikidataservice.config.WikidataServiceProperties;
import org.open4goods.services.wikidataservice.model.WikidataEntity;
import org.open4goods.services.wikidataservice.service.WikidataLookupService;
import org.open4goods.services.wikidataservice.service.WikidataSearchService;
import org.open4goods.services.wikidataservice.util.WikidataConstants;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;

import com.google.common.collect.Sets;

/**
 * Completion service that enriches products with data from Wikidata.
 *
 * <p>Lookup strategy (first match wins):
 * <ol>
 *   <li>If {@code ExternalIds.wikidata} is already set, refresh by Q-id.</li>
 *   <li>GTIN search in the table of every Wikidata GTIN (P3962), loaded once a day (GOU-4862).</li>
 *   <li>Brand + model SPARQL fallback (off by default).</li>
 * </ol>
 *
 * <p>On success, converts the {@link WikidataEntity} to a {@link DataFragment} and runs it
 * through the standard aggregator pipeline, so all existing normalisation and merging logic
 * applies without special-casing.
 *
 * <p>A product found is refreshed after {@code wikidata.refresh-in-days}; a product not found is
 * searched again after {@code wikidata.miss-refresh-in-days} ({@link #MISS_CODE}, GOU-2099). Each window is lengthened
 * by a stable per-product offset, lower than the period, so that a vertical is not searched again in one batch
 * (GOU-3238).
 *
 * <p>When Wikidata cannot answer, the product is left untouched and searched again at the next batch. After
 * {@code wikidata.circuit-breaker-failure-threshold} consecutive failures, products are skipped without any HTTP
 * call for {@code wikidata.circuit-breaker-open-duration-ms}; the first product after that delay probes Wikidata
 * again, and a new failure reopens the breaker (GOU-3232). Any answer resets the count, "not found" included: a slow
 * Wikidata that still answers now and then never opens it (GOU-4862).
 *
 * <p>Each processed product counts in one {@link Outcomes} counter, by the way it was resolved; the completion
 * line of the batch timings shows them per vertical, to measure the yield of the brand+model fallback (GOU-3242).
 */
public class WikidataCompletionService extends AbstractCompletionService {

    public static final String DATASOURCE_NAME = "wikidata.org";

    /** Key of {@code datasourceCodes} dating the last search that found no entity (negative cache, GOU-2099). */
    public static final String MISS_CODE = Product.WIKIDATA_MISS_CODE;

    private final Logger LOGGER = logger;

    private final WikidataSearchService searchService;
    private final WikidataLookupService lookupService;
    private final WikidataServiceProperties wikidataProperties;
    private final StandardAggregator aggregator;

    private final AtomicInteger consecutiveFailures = new AtomicInteger();
    /** End of the open period of the circuit breaker, in epoch milliseconds; 0 when closed. */
    private final AtomicLong circuitOpenUntil = new AtomicLong();

    private final LongAdder refreshedByQid = new LongAdder();
    private final LongAdder foundByGtin = new LongAdder();
    private final LongAdder foundByBrandModel = new LongAdder();
    private final LongAdder notFound = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder failedInBrandModel = new LongAdder();
    private final LongAdder skippedCircuitOpen = new LongAdder();

    /**
     * Counts of processed products by outcome, since the service started (GOU-3242).
     *
     * @param refreshedByQid     products already linked to a Q-id, refreshed
     * @param foundByGtin        products found by GTIN
     * @param foundByBrandModel  products found by the brand+model fallback
     * @param notFound           products found by none of them
     * @param failed             products for which Wikidata could not answer
     * @param failedInBrandModel of {@code failed}, those that failed in the brand+model fallback
     * @param skippedCircuitOpen products skipped because the circuit breaker was open
     */
    public record Outcomes(long refreshedByQid, long foundByGtin, long foundByBrandModel, long notFound, long failed,
            long failedInBrandModel, long skippedCircuitOpen) {

        /**
         * @param before counts taken earlier
         * @return the counts added since {@code before}
         */
        public Outcomes minus(Outcomes before) {
            return new Outcomes(refreshedByQid - before.refreshedByQid, foundByGtin - before.foundByGtin,
                    foundByBrandModel - before.foundByBrandModel, notFound - before.notFound,
                    failed - before.failed, failedInBrandModel - before.failedInBrandModel,
                    skippedCircuitOpen - before.skippedCircuitOpen);
        }

        /**
         * @return e.g. {@code refreshed by Q-id 12, found by GTIN 3, found by brand+model 1, not found 840, failed 7
         *         (5 in brand+model), skipped circuit open 0}
         */
        public String summary() {
            return "refreshed by Q-id %d, found by GTIN %d, found by brand+model %d, not found %d, failed %d (%d in "
                    .formatted(refreshedByQid, foundByGtin, foundByBrandModel, notFound, failed, failedInBrandModel)
                    + "brand+model), skipped circuit open %d".formatted(skippedCircuitOpen);
        }
    }

    /** Stage of the search, to tell which one found the entity or failed. */
    private enum Stage { QID, GTIN, BRAND_MODEL }

    public WikidataCompletionService(
            ProductRepository dataRepository,
            VerticalsConfigService verticalConfigService,
            ApiProperties apiProperties,
            DataSourceConfigService dataSourceConfigService,
            AggregationFacadeService aggregationFacadeService,
            WikidataSearchService searchService,
            WikidataLookupService lookupService,
            WikidataServiceProperties wikidataProperties) {
        super(dataRepository, verticalConfigService, apiProperties.logsFolder(), apiProperties.aggLogLevel());
        this.searchService = searchService;
        this.lookupService = lookupService;
        this.wikidataProperties = wikidataProperties;
        this.aggregator = aggregationFacadeService.getStandardAggregator();
    }

    /**
     * @return the outcome counts since the service started; subtract an earlier snapshot to get those of a pass
     */
    public Outcomes outcomes() {
        return new Outcomes(refreshedByQid.sum(), foundByGtin.sum(), foundByBrandModel.sum(), notFound.sum(),
                failed.sum(), failedInBrandModel.sum(), skippedCircuitOpen.sum());
    }

    @Override
    public String getDatasourceName() {
        return DATASOURCE_NAME;
    }

    /**
     * A product is due when it was never searched, or when its last search is older than its refresh window: the
     * configured period plus a per-product offset ({@link #spreadWindowMs}).
     */
    @Override
    public boolean shouldProcess(VerticalConfig vertical, Product data) {
        long now = System.currentTimeMillis();
        Long lastMiss = data.getDatasourceCodes().get(MISS_CODE);
        if (lastMiss != null && now - lastMiss < spreadWindowMs(wikidataProperties.getMissRefreshInDays(), data)) {
            return false;
        }
        Long lastProcessed = data.getDatasourceCodes().get(getDatasourceName());
        if (lastProcessed == null) {
            return true;
        }
        return now - lastProcessed >= spreadWindowMs(wikidataProperties.getRefreshInDays(), data);
    }

    /**
     * Refresh window of a product: {@code days}, plus a stable offset in {@code [0, days)} drawn from its GTIN.
     *
     * <p>Without the offset, every product of a vertical searched in the same batch came due again in the same
     * batch: on the beta, smartphones searched 13 084 products on 20/11 and 11 018 on 28/11, for a completion of
     * 26 123 s and 21 395 s instead of a few hundred (GOU-3238). The offset spreads them over the next
     * {@code days} batches, and keeps them apart afterwards since each product keeps its own window.
     *
     * @param days configured period, in days
     * @param data the product
     * @return the window, in milliseconds
     */
    static long spreadWindowMs(int days, Product data) {
        long periodMs = Duration.ofDays(Math.max(0, days)).toMillis();
        if (periodMs == 0 || data.getId() == null) {
            return periodMs;
        }
        return periodMs + Math.floorMod(mix(data.getId()), periodMs);
    }

    /**
     * Finaliser of MurmurHash3 (fmix64): consecutive GTINs of a brand get unrelated offsets.
     */
    private static long mix(long value) {
        long h = value;
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return h;
    }

    @Override
    public void processProduct(VerticalConfig vertical, Product data) {
        if (isCircuitOpen()) {
            LOGGER.debug("Wikidata circuit breaker open, skipping {}", data.getId());
            skippedCircuitOpen.increment();
            return;
        }
        LOGGER.info("Wikidata completion for {}", data.getId());

        Stage[] stage = { Stage.QID };
        Optional<WikidataEntity> entityOpt;
        try {
            entityOpt = resolve(data, stage);
        } catch (WikidataUnavailableException e) {
            LOGGER.info("Wikidata unavailable for {}, searched again at the next batch: {}", data.getId(),
                    e.getMessage());
            failed.increment();
            if (stage[0] == Stage.BRAND_MODEL) {
                failedInBrandModel.increment();
            }
            recordFailure();
            return;
        }
        consecutiveFailures.set(0);

        if (entityOpt.isEmpty()) {
            LOGGER.info("No Wikidata entity found for {}", data.getId());
            notFound.increment();
            data.getDatasourceCodes().put(MISS_CODE, System.currentTimeMillis());
            return;
        }
        switch (stage[0]) {
            case QID -> refreshedByQid.increment();
            case GTIN -> foundByGtin.increment();
            case BRAND_MODEL -> foundByBrandModel.increment();
        }
        data.getDatasourceCodes().remove(MISS_CODE);

        WikidataEntity entity = entityOpt.get();
        data.getExternalIds().setWikidata(entity.getQId());

        DataFragment df = convert(entity, data);
        try {
            aggregator.onDatafragment(df, data);
        } catch (AggregationSkipException e) {
            LOGGER.error("Wikidata aggregation skipped for {}", data.getId(), e);
        }

        data.getDatasourceCodes().put(getDatasourceName(), System.currentTimeMillis());

        politeSleep();
    }

    private boolean isCircuitOpen() {
        long openUntil = circuitOpenUntil.get();
        if (openUntil == 0) {
            return false;
        }
        if (System.currentTimeMillis() < openUntil) {
            return true;
        }
        if (circuitOpenUntil.compareAndSet(openUntil, 0)) {
            // Half-open: a single new failure reopens the breaker.
            consecutiveFailures.set(Math.max(0, wikidataProperties.getCircuitBreakerFailureThreshold() - 1));
            LOGGER.warn("Wikidata circuit breaker closed, completion resumes");
        }
        return false;
    }

    private void recordFailure() {
        int threshold = wikidataProperties.getCircuitBreakerFailureThreshold();
        if (threshold <= 0) {
            return;
        }
        int failures = consecutiveFailures.incrementAndGet();
        long openDurationMs = wikidataProperties.getCircuitBreakerOpenDurationMs();
        if (failures >= threshold
                && circuitOpenUntil.compareAndSet(0, System.currentTimeMillis() + openDurationMs)) {
            LOGGER.warn("Wikidata circuit breaker opened after {} consecutive failures, products skipped for {} ms",
                    failures, openDurationMs);
        }
    }

    /**
     * @param stage set to the stage running, so that the caller knows which one found the entity or failed
     */
    private Optional<WikidataEntity> resolve(Product data, Stage[] stage) {
        String knownQid = data.getExternalIds().getWikidata();
        if (!StringUtils.isBlank(knownQid)) {
            LOGGER.debug("Refreshing Wikidata Q-id {} for product {}", knownQid, data.getId());
            stage[0] = Stage.QID;
            return lookupService.fetchByQid(knownQid);
        }

        LOGGER.debug("Searching Wikidata by GTIN {} for product {}", data.gtin(), data.getId());
        stage[0] = Stage.GTIN;
        Optional<WikidataEntity> byGtin = searchService.searchByGtin(data.gtin());
        if (byGtin.isPresent()) {
            return byGtin;
        }

        if (wikidataProperties.isBrandModelFallbackEnabled()) {
            List<String> candidates = modelCandidates(data);
            if (!candidates.isEmpty()) {
                LOGGER.debug("Searching Wikidata by brand+model for product {}", data.getId());
                stage[0] = Stage.BRAND_MODEL;
                return searchService.searchByBrandModel(data.brand(), candidates);
            }
        }

        return Optional.empty();
    }

    private DataFragment convert(WikidataEntity entity, Product data) {
        DataFragment df = initDataFragment(data);

        completeNames(entity, df);
        completeReferentielAttributes(entity, df);
        completeResources(entity, df, data);
        completeAttributes(entity, df);

        return df;
    }

    private void completeNames(WikidataEntity entity, DataFragment df) {
        for (String langValue : entity.getLabels()) {
            String value = extractValue(langValue);
            if (value != null) {
                df.addName(value);
            }
        }
        for (String langValue : entity.getAliases()) {
            String value = extractValue(langValue);
            if (value != null) {
                df.addName(value);
            }
        }
    }

    private void completeReferentielAttributes(WikidataEntity entity, DataFragment df) {
        for (String brandLabel : entity.getBrandLabels()) {
            if (!StringUtils.isBlank(brandLabel)) {
                df.addReferentielAttribute(ReferentielKey.BRAND, brandLabel);
            }
        }
        if (!StringUtils.isBlank(entity.getReleaseYear())) {
            df.addAttribute("YEAR", entity.getReleaseYear(), WikidataConstants.LANG_DEFAULT, null);
        }
    }

    private void completeResources(WikidataEntity entity, DataFragment df, Product data) {
        for (String imageName : entity.getImages()) {
            if (!StringUtils.isBlank(imageName)) {
                String imageUrl = WikidataConstants.COMMONS_FILE_URL + imageName.replace(" ", "_");
                addResourceSafely(df, data, imageUrl, ResourceTag.PRIMARY.toString());
            }
        }

        for (String videoName : entity.getVideos()) {
            if (!StringUtils.isBlank(videoName)) {
                String videoUrl = WikidataConstants.COMMONS_FILE_URL + videoName.replace(" ", "_");
                addResourceSafely(df, data, videoUrl, "video");
            }
        }

        if (!StringUtils.isBlank(entity.getWebsite())) {
            addResourceSafely(df, data, entity.getWebsite(), ResourceTag.PRODUCT_SHEET.toString());
        }

        for (String langUrl : entity.getWikipediaUrls()) {
            String url = extractValue(langUrl);
            String lang = extractLang(langUrl);
            if (!StringUtils.isBlank(url)) {
                addResourceSafely(df, data, url, "wikipedia-" + lang);
            }
        }
    }

    private void completeAttributes(WikidataEntity entity, DataFragment df) {
        for (java.util.Map.Entry<String, String> claim : entity.getNumericClaims().entrySet()) {
            if (!StringUtils.isBlank(claim.getValue())) {
                // Numeric claims are language-neutral, and a Wikidata property id is not an
                // Icecat feature id: neither slot is filled with a fabricated value.
                df.addAttribute(claim.getKey(), claim.getValue(), SourcedAttribute.UNDETERMINED_LANGUAGE, null);
            }
        }
    }

    private void addResourceSafely(DataFragment df, Product data, String url, String tag) {
        try {
            df.addResource(url, Sets.newHashSet(tag, "wikidata"));
        } catch (ValidationException e) {
            LOGGER.warn("Cannot add Wikidata resource {} for {}: {}", url, data.getId(), e.getMessage());
        }
    }

    private DataFragment initDataFragment(Product data) {
        DataFragment df = new DataFragment();
        df.setDatasourceName(DATASOURCE_NAME);
        df.setDatasourceConfigName(DATASOURCE_NAME);
        df.setLastIndexationDate(System.currentTimeMillis());
        df.setCreationDate(System.currentTimeMillis());
        df.addReferentielAttribute(ReferentielKey.GTIN, String.valueOf(data.getId()));
        return df;
    }

    /**
     * Builds an ordered list of model identifier candidates for the brand+model fallback.
     * Mirrors the logic in {@link EprelCompletionService} to produce consistent candidates.
     */
    private List<String> modelCandidates(Product product) {
        return ProductModelCandidateHelper.expandedCandidates(product);
    }

    private String extractValue(String langColonValue) {
        if (langColonValue == null) {
            return null;
        }
        int colon = langColonValue.indexOf(':');
        if (colon < 0 || colon == langColonValue.length() - 1) {
            return null;
        }
        return langColonValue.substring(colon + 1);
    }

    private String extractLang(String langColonValue) {
        if (langColonValue == null) {
            return WikidataConstants.LANG_DEFAULT;
        }
        int colon = langColonValue.indexOf(':');
        if (colon <= 0) {
            return WikidataConstants.LANG_DEFAULT;
        }
        return langColonValue.substring(0, colon);
    }

    private void politeSleep() {
        int delay = wikidataProperties.getPolitenessDelayMs();
        if (delay <= 0) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn("Wikidata politeness sleep interrupted");
        }
    }
}
