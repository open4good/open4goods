
package org.open4goods.api.services;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.aggregation.services.batch.scores.AppliedScale;
import org.open4goods.api.services.aggregation.services.batch.scores.Attribute2ScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.BrandReliabilityAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.BrandScoresAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.CleanScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.DataCompletion2ScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.EcoScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreModels;
import org.open4goods.api.services.aggregation.services.batch.scores.ParticipatingScoresAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.IdentityAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.MediaAggregationService;
import org.open4goods.api.services.resource.SourceImageCap;
import org.open4goods.api.services.aggregation.services.realtime.NamesAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.TaxonomyRealTimeAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.UsageCostAggregationService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.commons.helper.GenericFileLogger;
import org.open4goods.commons.services.BarcodeForensicsService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.Gs1PrefixService;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.SourceClassResolver;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Central factory and orchestrator for the product aggregation pipeline.
 *
 * <p>Assembles and invokes two kinds of aggregators:
 * <ul>
 *   <li><strong>StandardAggregator</strong> — the full chain of the 7 realtime services, built once and shared
 *       ({@link #getStandardAggregator()}) by the realtime ingestion ({@link #updateOne(DataFragment, Product)}),
 *       the completion services (Icecat, EPREL, Wikidata), the batch
 *       ({@link #aggregateProducts(VerticalConfig, Set)}) and the on-demand sanitisation
 *       ({@link #sanitizeVertical(VerticalConfig)}). A second instance, also built once, runs the identity and
 *       taxonomy services only ({@link #classificationAggregator(VerticalConfig, Set)}).</li>
 *   <li><strong>ScoringBatchedAggregator</strong> — used by the batch for scoring
 *       ({@link #score(VerticalConfig, Set, Set)}), built again for each run because the scoring services hold
 *       run-scoped state.</li>
 * </ul>
 *
 * <p>The standard chain is shared between threads (the fragment worker, up to {@code api.completion-concurrency}
 * completion threads, the batch): it and its services hold no mutable state (GOU-2280). Its services write to the
 * {@code realtime} aggregation log, whatever the caller.
 */
public class AggregationFacadeService {

	protected static final Logger logger = LoggerFactory.getLogger(AggregationFacadeService.class);

	/** Aggregation log of the standard chain ({@code <logs>/aggregation/realtime.log}). */
	private static final String STANDARD_LOG = "realtime";

	/** Aggregation log of the classification-only chain. */
	private static final String CLASSIFICATION_LOG = "categores_classif";

	/** Aggregation log of the scoring chain, read by the release routine ({@code aggregation/score.log}). */
	private static final String SCORING_LOG = "score";

	private final ProductRepository dataRepository;
	private final ApiProperties apiProperties;
	private final VerticalsConfigService verticalConfigService;
	private final BrandService brandService;
	/** Verticals where the scoring chain sets {@code BRAND_RELIABILITY} (GOU-4405), none by default. */
	private final BrandReliabilityFlag brandReliabilityFlag;

	/** Attribute service of {@link #standardAggregator}, also the parser of the brand site values (ADR 0028). */
	private final AttributeRealtimeAggregationService attributeAggregation;

	/** The full chain of the 7 realtime services, shared by every caller (GOU-2280). */
	private final StandardAggregator standardAggregator;

	/** Identity and taxonomy services only, to (re-)classify products. */
	private final StandardAggregator classificationOnlyAggregator;
	/** Price service of {@link #standardAggregator}, also run alone on an unchanged fragment ({@link #updatePrices}). */
	private final PriceAggregationService priceAggregation;

	/** Expiry of offers by feed read applied by {@link #priceAggregation} (GOU-4803). */
	private final OfferExpiryByFeedRead offerExpiry;

	public AggregationFacadeService(final ProductRepository aggregatedDataRepository,
			final ApiProperties apiProperties,
			final Gs1PrefixService gs1prefixService,
			final VerticalsConfigService configService,
			final BarcodeValidationService barcodeValidationService,
			final BrandService brandService,
			final BlablaService blablaService,
			final IcecatFeatureResolver icecatFeatureResolver,
			final BarcodeForensicsService barcodeForensicsService,
			final SourceClassResolver sourceClassResolver) {
		this(aggregatedDataRepository, apiProperties, gs1prefixService, configService, barcodeValidationService,
				brandService, blablaService, icecatFeatureResolver, barcodeForensicsService, sourceClassResolver,
				BrandReliabilityFlag.DISABLED);
	}

	public AggregationFacadeService(final ProductRepository aggregatedDataRepository,
			final ApiProperties apiProperties,
			final Gs1PrefixService gs1prefixService,
			final VerticalsConfigService configService,
			final BarcodeValidationService barcodeValidationService,
			final BrandService brandService,
			final BlablaService blablaService,
			final IcecatFeatureResolver icecatFeatureResolver,
			final BarcodeForensicsService barcodeForensicsService,
			final SourceClassResolver sourceClassResolver,
			final BrandReliabilityFlag brandReliabilityFlag) {
		this(aggregatedDataRepository, apiProperties, gs1prefixService, configService, barcodeValidationService,
				brandService, blablaService, icecatFeatureResolver, barcodeForensicsService, sourceClassResolver,
				brandReliabilityFlag, OfferExpiryByFeedRead.OFF);
	}

	/**
	 * Builds the aggregation chains, whose price aggregation applies the expiry of offers by feed read (GOU-4803).
	 *
	 * @param offerExpiry expiry of offers by feed read, {@code null} read as {@link OfferExpiryByFeedRead#OFF}
	 */
	public AggregationFacadeService(final ProductRepository aggregatedDataRepository,
			final ApiProperties apiProperties,
			final Gs1PrefixService gs1prefixService,
			final VerticalsConfigService configService,
			final BarcodeValidationService barcodeValidationService,
			final BrandService brandService,
			final BlablaService blablaService,
			final IcecatFeatureResolver icecatFeatureResolver,
			final BarcodeForensicsService barcodeForensicsService,
			final SourceClassResolver sourceClassResolver,
			final BrandReliabilityFlag brandReliabilityFlag,
			final OfferExpiryByFeedRead offerExpiry) {
		this.offerExpiry = offerExpiry == null ? OfferExpiryByFeedRead.OFF : offerExpiry;
		this.brandReliabilityFlag = brandReliabilityFlag;
		this.dataRepository = aggregatedDataRepository;
		this.apiProperties = apiProperties;
		this.verticalConfigService = configService;
		this.brandService = brandService;

		Logger standardLog = aggregationLogger(STANDARD_LOG);
		this.attributeAggregation = new AttributeRealtimeAggregationService(
				brandService, standardLog, icecatFeatureResolver, sourceClassResolver);
		// Reads the offer titles as the attributes do, to drop an offer of another model (GOU-4045)
		this.priceAggregation = new PriceAggregationService(standardLog, attributeAggregation, this.offerExpiry);
		this.standardAggregator = new StandardAggregator(List.of(
				new IdentityAggregationService(standardLog, gs1prefixService, barcodeValidationService, barcodeForensicsService),
				new TaxonomyRealTimeAggregationService(standardLog, configService),
				attributeAggregation,
				new UsageCostAggregationService(standardLog),
				new NamesAggregationService(standardLog, blablaService),
				priceAggregation,
				new MediaAggregationService(standardLog, SourceImageCap.from(apiProperties))), configService);

		Logger classificationLog = aggregationLogger(CLASSIFICATION_LOG);
		this.classificationOnlyAggregator = new StandardAggregator(List.of(
				new IdentityAggregationService(classificationLog, gs1prefixService, barcodeValidationService, barcodeForensicsService),
				new TaxonomyRealTimeAggregationService(classificationLog, configService)), configService);
	}

	/**
	 * Scores a pre-filtered set of products within the given vertical, without
	 * persisting results. Called by {@link BatchService#batch(VerticalConfig)}, which
	 * applies the ImpactScore checks and persists the products.
	 *
	 * @param vertical      vertical configuration
	 * @param products      the cohort: products to score and rank; modified in-place
	 * @param outsideCohort products scored afterwards with the scales of the cohort, without entering it nor being
	 *                      ranked (rated products without offers, GOU-5912); modified in-place
	 * @return the normalization applied to each score, for the ImpactScore scale file (GOU-5818)
	 */
	public Map<String, AppliedScale> score(final VerticalConfig vertical, final Set<Product> products,
			final Set<Product> outsideCohort) {
		return score(vertical, products, outsideCohort, ImpactScoreModels.NONE);
	}

	/**
	 * {@link #score(VerticalConfig, Set, Set)}, the pages of one model sharing their values, their score and their rank
	 * (GOU-5878).
	 *
	 * @param models the models of the vertical, built from the proof of this batch
	 */
	public Map<String, AppliedScale> score(final VerticalConfig vertical, final Set<Product> products,
			final Set<Product> outsideCohort, final ImpactScoreModels models) {
		logger.info("Score batching for {} products in {}", products.size(), vertical.getId());

		ScoringBatchedAggregator batchAgg = getScoringAggregator(models);
		VerticalConfig config = verticalConfigService.getConfigByIdOrDefault(vertical.getId());
		Map<String, AppliedScale> scales = batchAgg.score(products, config);
		if (!outsideCohort.isEmpty()) {
			long start = System.nanoTime();
			batchAgg.scoreOutsideCohort(outsideCohort, config);
			logger.info("{} products without offers of {} rescored on the scales of the cohort in {} ms",
					outsideCohort.size(), vertical.getId(), (System.nanoTime() - start) / 1_000_000L);
		}
		return scales;
	}

	/**
	 * Re-sanitises all products in all enabled verticals, one vertical after the other. Delegates to
	 * {@link #sanitizeVertical(VerticalConfig)} per vertical. A vertical that fails is logged (ERROR) and the next
	 * ones still run, as in {@link BatchService#batch()} (GOU-2280).
	 */
	public void sanitizeAllVerticals() {
		List<String> failed = new ArrayList<>();
		for (VerticalConfig vertical : verticalConfigService.getConfigsWithoutDefault(true)) {
			try {
				sanitizeVertical(vertical);
			} catch (RuntimeException e) {
				failed.add(vertical.getId());
				logger.error("Sanitisation of vertical {} failed, moving on to the next vertical", vertical.getId(), e);
			}
		}
		if (!failed.isEmpty()) {
			logger.error("Sanitisation of all verticals done, {} failed: {}", failed.size(), failed);
		}
	}

	/**
	 * Re-sanitises all products matching the given vertical's categories, then
	 * queues them for full indexation. This relies on category matching rather than the
	 * pre-assigned vertical field, so products that have drifted from their vertical
	 * assignment are also corrected (runbook {@code docs/operations/product-recreation-recovery.md}).
	 *
	 * <p>Only the standard aggregation chain runs: no completion, no scoring. The products
	 * are streamed and written like the batch does (GOU-1709, GOU-2274): by pages of
	 * {@link BatchService#INDEXATION_PAGE_SIZE}, each page gets the newest realtime offers
	 * ({@link ProductRepository#applyNewerOfferStates}) just before being queued, so an offer
	 * indexed or queued since the product was read is never overwritten by the one it was
	 * read with. This holds because the standard chain never moves {@code lastChange} on
	 * {@link StandardAggregator#onProduct(Product)}: only a data fragment does.
	 *
	 * <p>Queueing a page blocks while the full indexation queue is full; the scroll is kept
	 * alive long enough between two requests ({@code ProductRepository.CATEGORY_MATCH_SCROLL_KEEP_ALIVE}).
	 * The method returns once the products are queued, not once they are indexed.
	 *
	 * @param vertical vertical configuration to process
	 */
	public void sanitizeVertical(final VerticalConfig vertical) {
		logger.info("started : Sanitisation batching for vertical : {}", vertical.getId());
		StandardAggregator batchAgg = getStandardAggregator();

		long queued = 0;
		long refreshed = 0;
		List<Product> page = new ArrayList<>(BatchService.INDEXATION_PAGE_SIZE);
		try (Stream<Product> products = dataRepository.getProductsMatchingCategoriesOrVerticalId(vertical)) {
			Iterator<Product> iterator = products.iterator();
			while (iterator.hasNext()) {
				Product p = iterator.next();
				if (aggregateOrSkip(batchAgg, p)) {
					page.add(p);
				}
				if (page.size() == BatchService.INDEXATION_PAGE_SIZE) {
					refreshed += queueWithNewestOffers(page);
					queued += page.size();
					page = new ArrayList<>(BatchService.INDEXATION_PAGE_SIZE);
				}
			}
		}
		if (!page.isEmpty()) {
			refreshed += queueWithNewestOffers(page);
			queued += page.size();
		}
		logger.info("done: Sanitisation batching for vertical {} : {} products queued, {} got offers updated in realtime during the run",
				vertical.getId(), queued, refreshed);
	}

	/**
	 * Re-aggregates the products without vertical that still hold an excluded brand (GOU-4179). The vertical batches
	 * never load them and an unchanged offer only gets a partial update ({@code DataFragmentStoreService}), which
	 * moves {@code lastChange} but never replays the brand election: a brand added to {@code brandsExclusion} stayed
	 * on them. The standard chain elects the brand again with the configuration of {@code _default.yml}, and the
	 * products are written like {@link #sanitizeVertical(VerticalConfig)} does, by pages with the newest realtime
	 * offers.
	 *
	 * <p>The brands holding the fewest products go first, so that a new exclusion is applied on the next run even
	 * when an older one still has millions of products waiting. At most {@code maxProducts} products are read by a
	 * run; a re-aggregated product no longer holds the brand, so the next run goes on with the others. A product the
	 * chain skips ({@link AggregationSkipException}) keeps its brand and is read again by the next runs: the products
	 * read and skipped are counted in the final log line, and a skip is logged in DEBUG only, without stack trace
	 * (thousands per night on {@code MANOMANO FR}).
	 *
	 * @param brands      excluded brands, raw or normalised
	 * @param maxProducts maximum number of products read by this run
	 * @return number of products queued for indexation
	 */
	public long sanitizeExcludedBrandsOutsideVerticals(final Collection<String> brands, final long maxProducts) {
		Map<String, Long> counts = new LinkedHashMap<>();
		brands.stream()
				.filter(StringUtils::isNotBlank)
				.map(Product::normalizeBrand)
				.distinct()
				.forEach(brand -> counts.put(brand, dataRepository.countWithoutVerticalByBrand(brand)));
		logger.info("started : Sanitisation of the products without vertical holding an excluded brand : {}", counts);

		StandardAggregator batchAgg = getStandardAggregator();
		long remaining = Math.max(0, maxProducts);
		long queued = 0;
		long totalRead = 0;
		long totalSkipped = 0;
		List<String> ordered = counts.entrySet().stream()
				.filter(e -> e.getValue() > 0)
				.sorted(Map.Entry.comparingByValue())
				.map(Map.Entry::getKey)
				.toList();
		for (String brand : ordered) {
			if (remaining == 0) {
				break;
			}
			long read = 0;
			long skipped = 0;
			List<Product> page = new ArrayList<>(BatchService.INDEXATION_PAGE_SIZE);
			try (Stream<Product> products = dataRepository.getProductsWithoutVerticalByBrand(brand).limit(remaining)) {
				Iterator<Product> iterator = products.iterator();
				while (iterator.hasNext()) {
					Product p = iterator.next();
					read++;
					try {
						batchAgg.onProduct(p);
						page.add(p);
					} catch (AggregationSkipException e) {
						skipped++;
						logger.debug("Skipping product {} holding excluded brand {} : {}", p.getId(), brand, e.getMessage());
					}
					if (page.size() == BatchService.INDEXATION_PAGE_SIZE) {
						queueWithNewestOffers(page);
						queued += page.size();
						page = new ArrayList<>(BatchService.INDEXATION_PAGE_SIZE);
					}
				}
			}
			if (!page.isEmpty()) {
				queueWithNewestOffers(page);
				queued += page.size();
			}
			remaining -= read;
			totalRead += read;
			totalSkipped += skipped;
			logger.info("Sanitisation of excluded brand {} : {} products read of {}, {} skipped", brand, read,
					counts.get(brand), skipped);
		}
		logger.info("done : Sanitisation of the products without vertical holding an excluded brand : {} products read, {} queued, {} skipped",
				totalRead, queued, totalSkipped);
		return queued;
	}

	/**
	 * Gives a page of products the newest realtime offers, then queues it for full indexation.
	 *
	 * @param page products about to be written
	 * @return number of products whose offers were replaced
	 */
	private int queueWithNewestOffers(final List<Product> page) {
		int refreshed = dataRepository.applyNewerOfferStates(page);
		dataRepository.addToFullindexationQueue(page);
		return refreshed;
	}

	/**
	 * Applies the standard aggregation pipeline to the given product set without
	 * persisting results. Called by the batch pipeline before scoring.
	 *
	 * @param vertical vertical configuration (used only for logging)
	 * @param products products to aggregate; modified in-place
	 */
	public void aggregateProducts(final VerticalConfig vertical, final Set<Product> products) {
		logger.info("started : Sanitisation batching for {} products in vertical : {}", products.size(), idOf(vertical));
		int skipped = aggregateAll(getStandardAggregator(), products);
		logger.info("done: Sanitisation batching for {} products in vertical {}, {} skipped", products.size(),
				idOf(vertical), skipped);
	}

	/**
	 * Runs only the identity and taxonomy services against the given product set to
	 * (re-)assign or remove vertical membership. Does not modify other product data.
	 *
	 * @param vertical vertical configuration (used only for logging)
	 * @param products products to classify; modified in-place
	 */
	public void classificationAggregator(final VerticalConfig vertical, final Set<Product> products) {
		logger.info("started : Classification batching for {} products in vertical : {}", products.size(), idOf(vertical));
		int skipped = aggregateAll(classificationOnlyAggregator, products);
		logger.info("done: Classification batching for {} products in vertical {}, {} skipped", products.size(),
				idOf(vertical), skipped);
	}

	/**
	 * Runs {@code aggregator} on every product.
	 *
	 * @return number of products a service asked to skip
	 */
	private static int aggregateAll(final StandardAggregator aggregator, final Collection<Product> products) {
		int skipped = 0;
		for (Product p : products) {
			if (!aggregateOrSkip(aggregator, p)) {
				skipped++;
			}
		}
		return skipped;
	}

	/**
	 * Runs {@code aggregator} on a product.
	 *
	 * @return false when a service asked to skip the product, which is then logged
	 */
	private static boolean aggregateOrSkip(final StandardAggregator aggregator, final Product product) {
		try {
			aggregator.onProduct(product);
			return true;
		} catch (AggregationSkipException e) {
			logger.error("Skipping product {} during batched sanitisation : ", product.getId(), e);
			return false;
		}
	}

	private static String idOf(final VerticalConfig vertical) {
		return vertical == null ? null : vertical.getId();
	}

	/**
	 * Aggregates a single product and force-indexes it immediately.
	 *
	 * <p>Convenience method for on-demand single-product refresh triggered via
	 * the admin API. For bulk operations prefer the batch methods above.
	 *
	 * @param product product to refresh
	 * @throws AggregationSkipException if the product fails validation
	 */
	public void sanitizeAndSave(final Product product) throws AggregationSkipException {
		aggregate(product);
		dataRepository.forceIndex(product);
		logger.info("done : Sanitisation batching for {}", product);
	}

	/**
	 * Applies the standard aggregation pipeline to a single product (no persistence).
	 *
	 * @param product product to aggregate; modified in-place
	 * @throws AggregationSkipException if the product fails validation
	 */
	public void aggregate(final Product product) throws AggregationSkipException {
		logger.info("started : Sanitisation batching for {}", product);
		getStandardAggregator().onProduct(product);
		logger.info("done : Sanitisation batching for {}", product);
	}

	/**
	 * Applies the realtime aggregation pipeline to update {@code data} with the
	 * content of the incoming {@code df} fragment.
	 *
	 * @param df   incoming data fragment
	 * @param data existing product to enrich; modified in-place
	 * @return the updated product
	 * @throws AggregationSkipException if the product fails validation
	 */
	public Product updateOne(final DataFragment df, final Product data) throws AggregationSkipException {
		return getStandardAggregator().onDatafragment(df, data);
	}

	/**
	 * @return the expiry of offers by feed read of the price aggregation (GOU-4803)
	 */
	public OfferExpiryByFeedRead getOfferExpiry() {
		return offerExpiry;
	}

	/**
	 * Adds the offer of an unchanged fragment to its product and recomputes its prices, without the other services:
	 * the partial update of {@code DataFragmentStoreService}. The price service is the one of the standard chain, with
	 * the configuration of the vertical of the product, so that an offer of another model is dropped there as well
	 * ({@code excludeMismatchedOffers}, GOU-4045).
	 *
	 * @param df   incoming data fragment, unchanged since the last full aggregation of its datasource
	 * @param data existing product; its {@code price} and {@code offersCount} are updated in place
	 * @throws AggregationSkipException never thrown by the price service, declared by its contract
	 */
	public void updatePrices(final DataFragment df, final Product data) throws AggregationSkipException {
		priceAggregation.onDataFragment(df, data, verticalConfigService.getConfigByIdOrDefault(data.getVertical()));
	}

	/**
	 * @return the attribute service of the standard chain, stateless for {@code parseValue}
	 */
	public AttributeRealtimeAggregationService getAttributeAggregation() {
		return attributeAggregation;
	}

	/**
	 * The full chain of the 7 realtime services (identity, taxonomy, attributes, usage cost, names, price, media),
	 * built once. It is shared by the realtime ingestion, the completion services, the batch and the on-demand
	 * sanitisation, from several threads: it holds no mutable state (GOU-2280).
	 *
	 * @return the shared standard aggregator
	 */
	public StandardAggregator getStandardAggregator() {
		return standardAggregator;
	}

	/**
	 * Builds a fresh {@link ScoringBatchedAggregator} for a scoring run.
	 * A new instance is created per invocation to guarantee isolated per-batch state
	 * in all score aggregation services.
	 *
	 * @return configured scoring aggregator
	 */
	public ScoringBatchedAggregator getScoringAggregator() {
		return getScoringAggregator(ImpactScoreModels.NONE);
	}

	/**
	 * {@link #getScoringAggregator()} for the pages of one model to share their values.
	 *
	 * @param models the models of the run
	 * @return configured scoring aggregator
	 */
	public ScoringBatchedAggregator getScoringAggregator(final ImpactScoreModels models) {
		Logger aggLogger = aggregationLogger(SCORING_LOG);

		final List<AbstractAggregationService> services = new ArrayList<>();
		services.add(new CleanScoreAggregationService(aggLogger));
		services.add(new Attribute2ScoreAggregationService(aggLogger, models));
		services.add(new BrandScoresAggregationService(aggLogger, brandService));
		services.add(new BrandReliabilityAggregationService(aggLogger, brandService, brandReliabilityFlag, models));
		services.add(new DataCompletion2ScoreAggregationService(aggLogger));
		services.add(new EcoScoreAggregationService(aggLogger));
		services.add(new ParticipatingScoresAggregationService(aggLogger));

		return new ScoringBatchedAggregator(services, models);
	}

	/**
	 * @param name log-channel name, also the file name in {@code <logs>/aggregation}
	 * @return the dedicated aggregation logger of that channel, created on first use
	 */
	private Logger aggregationLogger(final String name) {
		return GenericFileLogger.initLogger(name, apiProperties.aggLogLevel(), apiProperties.logsFolder() + "/aggregation");
	}

}
