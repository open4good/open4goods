package org.open4goods.api.config;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.BatchRunningMarker;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.metriks.GoogleSearchConsoleService;
import org.open4goods.api.services.metriks.ProductPageClicks;
import org.open4goods.api.services.EprelMatchMetrics;
import org.open4goods.api.services.ImpactScoreBatchGuard;
import org.open4goods.api.services.ImpactScoreHistoryIndexer;
import org.open4goods.api.services.ImpactScoreHistoryWriter;
import org.open4goods.api.services.CompletionFacadeService;
import org.open4goods.api.services.DatasourceOfferActivityService;
import org.open4goods.api.services.FeedPassResumeService;
import org.open4goods.api.services.FeedLineAbsentOffers;
import org.open4goods.api.services.FeedLineRegistryService;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.FeedRereadService;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.api.services.DatasourcePurgeService;
import org.open4goods.api.services.backfill.BackfillEngine;
import org.open4goods.api.services.backfill.BackfillService;
import org.open4goods.api.services.VerticalsGenerationService;
import org.open4goods.api.services.impactscore.HttpEvidence;
import org.open4goods.api.services.impactscore.ProposalChecker;
import org.open4goods.api.services.impactscore.WeightsProposalService;
import org.open4goods.api.services.completion.EprelCompletionService;
import org.open4goods.api.services.completion.IcecatCompletionService;
import org.open4goods.api.services.completion.ResourceCompletionService;
import org.open4goods.api.services.completion.SameProductCorrectionTable;
import org.open4goods.api.services.completion.WikidataCompletionService;
import org.open4goods.api.services.imagetext.AddedTextDetector;
import org.open4goods.api.services.store.DataFragmentStoreService;
import org.open4goods.api.services.store.IndexationShutdown;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.helper.DevModeService;
import org.open4goods.commons.services.BarcodeForensicsService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.commons.services.Gs1PrefixService;
import org.open4goods.commons.services.ProductNameSelectionService;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.embedding.service.image.DjlImageEmbeddingService;
import org.open4goods.icecat.repository.IcecatCategoryRepository;
import org.open4goods.icecat.repository.IcecatFeatureGroupRepository;
import org.open4goods.icecat.repository.IcecatFeatureRepository;
import org.open4goods.icecat.repository.IcecatSupplierRepository;
import org.open4goods.icecat.services.IcecatFileDownloadService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.icecat.services.IcecatIndexService;
import org.open4goods.icecat.services.IcecatService;
import org.open4goods.icecat.services.loader.CategoryLoader;
import org.open4goods.icecat.services.loader.FeatureLoader;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.constants.CacheConstants;
import org.open4goods.model.constants.UrlConstants;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.exceptions.TechnicalException;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.vertical.LegacyPromptConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.contribution.service.AffiliationClickStatsService;
import org.open4goods.services.eprelservice.client.EprelApiClient;
import org.open4goods.services.wikidataservice.client.RestWikidataApiClient;
import org.open4goods.services.wikidataservice.client.WikidataApiClient;
import org.open4goods.services.wikidataservice.repository.WikidataEntityRepository;
import org.open4goods.services.wikidataservice.service.WikidataLookupService;
import org.open4goods.services.wikidataservice.service.WikidataParser;
import org.open4goods.services.wikidataservice.service.WikidataSearchService;
import org.open4goods.services.eprelservice.client.RestEprelApiClient;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.open4goods.services.eprelservice.service.EprelCatalogueService;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.eprelservice.service.JsonZipEprelCatalogueParser;
import org.open4goods.services.evaluation.config.EvaluationConfig;
import org.open4goods.services.evaluation.service.EvaluationService;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.service.DataFragmentCompletionService;
import org.open4goods.services.feedservice.service.DataFragmentIndexer;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.AbstractFeedService;
import org.open4goods.services.feedservice.service.AwinFeedService;
import org.open4goods.services.feedservice.service.EffiliationFeedService;
import org.open4goods.services.feedservice.service.TradeTrackerFeedService;
import org.open4goods.services.feedservice.service.CjFeedService;
import org.open4goods.services.feedservice.service.KwankoFeedService;
import org.open4goods.services.feedservice.service.WebgainsFeedService;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.imageprocessing.service.ImageMagickService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.prompt.service.PromptService;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.ImpactScoreMethodology;
import org.open4goods.verticals.SourceClassResolver;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.open4goods.services.productrepository.impactscore.ImpactScoreHistoryRepository;
import org.open4goods.services.productrepository.impactscore.ImpactScoreSnapshotRepository;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.xml.sax.SAXException;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;

import io.micrometer.core.aop.TimedAspect;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.GitProperties;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import co.elastic.clients.elasticsearch.ElasticsearchClient;

@Configuration
public class ApiConfig {

	private final ApiProperties apiProperties;
	private static final Logger logger = LoggerFactory.getLogger(ApiConfig.class);

	/** How long the point in time of a backfill stays open after each page, and so after a stop (GOU-2266). */
	static final Duration BACKFILL_KEEP_ALIVE = Duration.ofMinutes(30);

	public ApiConfig(ApiProperties apiProperties) {
		this.apiProperties = apiProperties;
	}




	@Bean EprelApiClient apiClient(@Autowired  EprelServiceProperties properties) {
		return new RestEprelApiClient(properties);
	}
	/**
	 * Reader of the outbound affiliation clicks written by front-api, used by the Metriks affiliation endpoint.
	 */
	@Bean
	AffiliationClickStatsService affiliationClickStatsService(@Autowired ElasticsearchOperations elasticsearchOperations) {
		return new AffiliationClickStatsService(elasticsearchOperations);
	}

	@Bean
	EprelSearchService eprelSearchService(@Autowired ElasticsearchOperations elasticsearchOperations, @Autowired  EprelServiceProperties properties) {
		return new EprelSearchService(elasticsearchOperations, properties);
	}
	@Bean
	EprelCatalogueService eprelCatalogueService(@Autowired EprelApiClient apiClient,
			@Autowired ElasticsearchOperations elasticsearchOperations, @Autowired EprelServiceProperties properties,
			MeterRegistry meterRegistry) {
		return new EprelCatalogueService(apiClient, new JsonZipEprelCatalogueParser(), elasticsearchOperations, properties,
				meterRegistry);
	}

	@Bean
	SerialisationService serialisationService() {
		return new SerialisationService();
	}

	@Bean
	VerticalsGenerationService verticalsGenerationService(ProductRepository pRepo, SerialisationService serialisationService, GoogleTaxonomyService gTaxoService, VerticalsConfigService verticalsConfigService, ResourcePatternResolver resourceResolver,
			EvaluationService evaluationService, IcecatFeatureResolver icecatFeatureResolver) throws SAXException {
		return new VerticalsGenerationService(apiProperties.getVerticalsGenerationConfig(), pRepo, serialisationService, gTaxoService, verticalsConfigService, resourceResolver, evaluationService, icecatFeatureResolver);
	}

	@Bean
	WeightsProposalService weightsProposalService(PromptService genAiService,
			VerticalsConfigService verticalsConfigService) {
		return new WeightsProposalService(apiProperties.getVerticalsGenerationConfig(), genAiService,
				() -> new ProposalChecker(new HttpEvidence()), verticalsConfigService);
	}

	@Bean
	ProductNameSelectionService productNameSelectionService() {
		return new ProductNameSelectionService();
	}


    @Bean
    IcecatFileDownloadService icecatFileDownloadService(RemoteFileCachingService fileCachingService) {
        return new IcecatFileDownloadService(fileCachingService, apiProperties.remoteCachingFolder(), apiProperties.getIcecatFeatureConfig());
    }

    @Bean
    FeatureLoader featureLoader(IcecatFileDownloadService icecatFileDownloadService, BrandService brandService) {
        return new FeatureLoader(apiProperties.getIcecatFeatureConfig(), icecatFileDownloadService, brandService);
    }

    @Bean
    CategoryLoader categoryLoader(IcecatFileDownloadService icecatFileDownloadService, VerticalsConfigService verticalConfigService, FeatureLoader featureLoader) {
        return new CategoryLoader(apiProperties.getIcecatFeatureConfig(), icecatFileDownloadService, verticalConfigService, featureLoader);
    }

    @Bean
    IcecatService icecatFeatureService(IcecatFileDownloadService icecatFileDownloadService, FeatureLoader featureLoader, CategoryLoader categoryLoader, IcecatIndexService icecatIndexService) {
        return new IcecatService(apiProperties.getIcecatFeatureConfig(), icecatFileDownloadService, featureLoader, categoryLoader, icecatIndexService);
    }

	@Bean
	IcecatIndexService icecatIndexService(FeatureLoader featureLoader, CategoryLoader categoryLoader,
			IcecatFeatureRepository featureRepository, IcecatCategoryRepository categoryRepository,
			IcecatFeatureGroupRepository featureGroupRepository, IcecatSupplierRepository supplierRepository,
			ElasticsearchOperations elasticsearchOperations) {
		return new IcecatIndexService(apiProperties.getIcecatFeatureConfig(), featureLoader, categoryLoader,
				featureRepository, categoryRepository, featureGroupRepository, supplierRepository,
				elasticsearchOperations);
	}

	@Bean
	IcecatFeatureResolver icecatFeatureResolver(IcecatIndexService icecatIndexService) {
		return new IcecatFeatureResolver(icecatIndexService);
	}

	@Bean
	IcecatCompletionService icecatCompletionService(ProductRepository productRepository, VerticalsConfigService verticalConfigService, DataSourceConfigService dataSourceConfigService, AggregationFacadeService aggregationFacade) throws TechnicalException {
		return new IcecatCompletionService(productRepository, verticalConfigService, apiProperties, dataSourceConfigService, aggregationFacade);
	}

	@Bean
	EprelCompletionService eprelCompletionService(ProductRepository productRepository, VerticalsConfigService verticalConfigService, DataSourceConfigService dataSourceConfigService, AggregationFacadeService aggregationFacade, EprelSearchService eprelSearchService) throws TechnicalException {
		return new EprelCompletionService(verticalConfigService, productRepository, apiProperties, eprelSearchService,aggregationFacade );
	}

	/** Storage of the monthly ImpactScore snapshots written by the batch (GOU-1896). */
	@Bean
	ImpactScoreSnapshotRepository impactScoreSnapshotRepository(ElasticsearchOperations elasticsearchOperations) {
		return new ImpactScoreSnapshotRepository(elasticsearchOperations);
	}

	/**
	 * Single marker shared by all its holders (GOU-2298), listed in {@link BatchRunningMarker}: it counts its holders, two instances on
	 * the same file would delete each other's marker.
	 */
	@Bean
	BatchRunningMarker batchRunningMarker() {
		return new BatchRunningMarker(apiProperties.getBatchRunningMarker());
	}

	/** Holds the shared marker during each open data pass so a beta deployment defers the api restart. */
	@Bean
	org.springframework.beans.factory.InitializingBean openDataRunningMarkerBinding(
			org.open4goods.services.opendata.service.OpenDataService openDataService, BatchRunningMarker batchRunningMarker) {
		return () -> openDataService.setPassHooks(batchRunningMarker::begin, batchRunningMarker::end);
	}

	/**
	 * ImpactScore history (GOU-5818): score and scale files of each batch, in {@code impactScoreHistoryFolder}
	 * (default {@code <rootFolder>/impactscore-history}), never purged. The tag and the commit come from the
	 * {@code git.properties} of the build, absent when it was built without git.
	 */
	@Bean
	ImpactScoreHistoryWriter impactScoreHistoryWriter(ObjectProvider<GitProperties> gitProperties) {
		GitProperties git = gitProperties.getIfAvailable();
		return new ImpactScoreHistoryWriter(java.nio.file.Path.of(apiProperties.getImpactScoreHistoryFolder()),
				git == null ? null : git.get("closest.tag.name"), git == null ? null : git.getShortCommitId(),
				java.time.Clock.systemUTC());
	}

	/** Index of the weekly ImpactScore points of each product, built from the files of the history (GOU-5827). */
	@Bean
	ImpactScoreHistoryIndexer impactScoreHistoryIndexer(ElasticsearchOperations elasticsearchOperations) {
		return new ImpactScoreHistoryIndexer(java.nio.file.Path.of(apiProperties.getImpactScoreHistoryFolder()),
				new ImpactScoreHistoryRepository(elasticsearchOperations));
	}

	/**
	 * Dated copy of the ImpactScore open data after each pass that published its files (GOU-5818).
	 */
	@Bean
	org.springframework.beans.factory.InitializingBean openDataHistoryBinding(
			org.open4goods.services.opendata.service.OpenDataService openDataService,
			org.open4goods.services.opendata.config.OpenDataConfig openDataConfig,
			ImpactScoreHistoryWriter impactScoreHistoryWriter) {
		return () -> openDataService.setPublishedHook(
				() -> impactScoreHistoryWriter.copyOpenData(openDataConfig.openDataDirectory()));
	}

	@Bean
	BatchService batchService(BatchRunningMarker batchRunningMarker, ImpactScoreBatchGuard impactScoreBatchGuard, EprelMatchMetrics eprelMatchMetrics, AggregationFacadeService aggregationFacadeService, CompletionFacadeService completionFacadeService, VerticalsConfigService verticalsConfigService, ProductRepository productRepository, FeedIndexingService feedIndexingService, FeedService feedService, SerialisationService serialisationService, ResourceService resourceService, ImpactScoreSnapshotRepository impactScoreSnapshotRepository, ImpactScoreHistoryWriter impactScoreHistoryWriter, ImpactScoreHistoryIndexer impactScoreHistoryIndexer,
			@Value("${" + ProductIndexWriter.REINDEX_TARGET_PROPERTY + ":}") String reindexTarget, FeedReadJournalService feedReadJournalService,
			SameProductSettings sameProductSettings, GoogleSearchConsoleService googleSearchConsoleService) {
		BatchService batchService = new BatchService(aggregationFacadeService, completionFacadeService, verticalsConfigService, productRepository,  feedIndexingService, feedService, serialisationService, resourceService, apiProperties);
		batchService.setBatchRunningMarker(batchRunningMarker);
		batchService.setFeedReadJournal(feedReadJournalService);
		batchService.setImpactScoreGuard(impactScoreBatchGuard);
		batchService.setEprelMatchMetrics(eprelMatchMetrics);
		batchService.setImpactScoreSnapshotRepository(impactScoreSnapshotRepository);
		batchService.setImpactScoreHistoryWriter(impactScoreHistoryWriter);
		batchService.setImpactScoreHistoryIndexer(impactScoreHistoryIndexer);
		batchService.setFrozenForReindex(!reindexTarget.isBlank());
		batchService.setSameProduct(sameProductSettings);
		batchService.setPageClicks(new ProductPageClicks(googleSearchConsoleService));
		return batchService;
	}

	/**
	 * Post-batch ImpactScore checks, also exposed as the {@code impactScoreGuard} health component (GOU-1895).
	 */
	@Bean
	ImpactScoreBatchGuard impactScoreGuard(MeterRegistry meterRegistry, SourceClassResolver sourceClassResolver) {
		return new ImpactScoreBatchGuard(apiProperties.getImpactScoreGuard(), meterRegistry,
				java.nio.file.Path.of(apiProperties.getRootFolder(), "impactscore-guard"), sourceClassResolver);
	}

	/**
	 * EPREL match rate per vertical after each batch, exposed as {@code eprel.match.*} gauges (GOU-1893).
	 */
	@Bean
	EprelMatchMetrics eprelMatchMetrics(MeterRegistry meterRegistry) {
		return new EprelMatchMetrics(meterRegistry);
	}

	/**
	 * Batched, resumable updates of a few fields of many products (GOU-2266). The point in time of a stopped run
	 * stays open for {@link #BACKFILL_KEEP_ALIVE}, so it can be resumed within that time.
	 */
	@Bean
	BackfillService backfillService(ElasticsearchClient elasticsearchClient,
			@Value(Product.INDEX_NAME) String productIndex, ProductRepository productRepository) {
		return new BackfillService(new BackfillEngine(elasticsearchClient, productIndex, BACKFILL_KEEP_ALIVE,
				productRepository.getIndexWriter()),
				Path.of(apiProperties.getBackfillStatusFile()), Path.of(apiProperties.getBackfillBackupFolder()));
	}

	@Bean
	DatasourcePurgeService datasourcePurgeService(ProductRepository productRepository,
			FeedLineRegistryService feedLineRegistryService) {
		DatasourcePurgeService purge = new DatasourcePurgeService(productRepository,
				Path.of(apiProperties.getDatasourcePurgeStatusFile()), apiProperties.getDatasourcePurgeProgressInterval());
		// A purged datasource is read again from nothing (GOU-5704)
		purge.setLineRegistry(feedLineRegistryService);
		return purge;
	}

	@Bean
	WikidataApiClient wikidataApiClient() {
		return new RestWikidataApiClient(apiProperties.getWikidata());
	}

	@Bean
	WikidataParser wikidataParser() {
		return new WikidataParser(apiProperties.getWikidata().getLanguages());
	}

	@Bean
	WikidataLookupService wikidataLookupService(WikidataApiClient wikidataApiClient,
			WikidataEntityRepository wikidataEntityRepository, WikidataParser wikidataParser) {
		return new WikidataLookupService(wikidataApiClient, wikidataEntityRepository, wikidataParser,
				apiProperties.getWikidata());
	}

	@Bean
	WikidataSearchService wikidataSearchService(WikidataApiClient wikidataApiClient,
			WikidataEntityRepository wikidataEntityRepository, WikidataLookupService wikidataLookupService) {
		return new WikidataSearchService(wikidataApiClient, wikidataEntityRepository, wikidataLookupService,
				apiProperties.getWikidata());
	}

	@Bean
	WikidataCompletionService wikidataCompletionService(ProductRepository productRepository,
			VerticalsConfigService verticalConfigService, DataSourceConfigService dataSourceConfigService,
			AggregationFacadeService aggregationFacade, WikidataSearchService wikidataSearchService,
			WikidataLookupService wikidataLookupService) {
		return new WikidataCompletionService(productRepository, verticalConfigService, apiProperties,
				dataSourceConfigService, aggregationFacade, wikidataSearchService, wikidataLookupService,
				apiProperties.getWikidata());
	}

	@Bean
	CompletionFacadeService completionFacadeService(ResourceCompletionService resourceCompletionService,
			IcecatCompletionService icecatCompletionService, EprelCompletionService eprelCompletionService,
			WikidataCompletionService wikidataCompletionService) {
		return new CompletionFacadeService(resourceCompletionService, icecatCompletionService, eprelCompletionService,
				wikidataCompletionService, apiProperties);
	}

	@Bean
	BlablaService blablaService(@Autowired EvaluationService evaluationService) {
		return new BlablaService(evaluationService);
	}

	@Bean
	DevModeService devModeService(ProductRepository repository, SerialisationService serialisationService, VerticalsConfigService verticalsConfigService) {
		return new DevModeService(repository, serialisationService, verticalsConfigService);
	}


    @Bean
    public AwinFeedService awinFeedService(FeedConfiguration feedConfiguration,
                                           RemoteFileCachingService remoteFileCachingService,
                                           DataSourceConfigService dataSourceConfigService,
                                           SerialisationService serialisationService,
                                           ApiProperties props

    		) {
        // Retrieve Awin-specific feed configuration from the fetcher properties
        FeedConfiguration awinConfig = feedConfiguration.provider("awin");
        return new AwinFeedService(awinConfig, remoteFileCachingService, dataSourceConfigService, serialisationService, props.getAffiliationConfig().getAwinAdvertiserId(), props.getAffiliationConfig().getAwinAccessToken());
    }

    @Bean
    public EffiliationFeedService effiliationFeedService(FeedConfiguration feedConfiguration,
                                                         RemoteFileCachingService remoteFileCachingService,
                                                         DataSourceConfigService dataSourceConfigService,
                                                         SerialisationService serialisationService,
                                                         ApiProperties props) {
        // Retrieve Effiliation-specific feed configuration from the fetcher properties
        FeedConfiguration effiliationConfig = feedConfiguration.provider("effiliation");
        return new EffiliationFeedService(effiliationConfig, remoteFileCachingService, dataSourceConfigService, serialisationService, props.getAffiliationConfig().getEffiliationApiKey());
    }

    @Bean
    public TradeTrackerFeedService tradetrackerFeedService(FeedConfiguration feedConfiguration,
                                                           RemoteFileCachingService remoteFileCachingService,
                                                           DataSourceConfigService dataSourceConfigService,
                                                           SerialisationService serialisationService,
                                                           ApiProperties props) {
        FeedConfiguration config = feedConfiguration.provider("tradetracker");
        return new TradeTrackerFeedService(config, remoteFileCachingService, dataSourceConfigService, serialisationService, props.getAffiliationConfig().getTradetrackerCustomerId(), props.getAffiliationConfig().getTradetrackerApiKey());
    }

    @Bean
    public KwankoFeedService kwankoFeedService(FeedConfiguration feedConfiguration,
                                               RemoteFileCachingService remoteFileCachingService,
                                               DataSourceConfigService dataSourceConfigService,
                                               SerialisationService serialisationService,
                                               ApiProperties props) {
        FeedConfiguration config = feedConfiguration.provider("kwanko");
        return new KwankoFeedService(config, remoteFileCachingService, dataSourceConfigService, serialisationService, props.getAffiliationConfig().getKwankoToken());
    }

    @Bean
    public WebgainsFeedService webgainsFeedService(FeedConfiguration feedConfiguration,
                                                   RemoteFileCachingService remoteFileCachingService,
                                                   DataSourceConfigService dataSourceConfigService,
                                                   SerialisationService serialisationService,
                                                   ApiProperties props) {
        FeedConfiguration config = feedConfiguration.provider("webgains");
        return new WebgainsFeedService(config, remoteFileCachingService, dataSourceConfigService, serialisationService, props.getAffiliationConfig().getWebgainsApiKey());
    }

    @Bean
    public CjFeedService cjFeedService(FeedConfiguration feedConfiguration,
                                       RemoteFileCachingService remoteFileCachingService,
                                       DataSourceConfigService dataSourceConfigService,
                                       SerialisationService serialisationService,
                                       ApiProperties props)
    {
        FeedConfiguration config = feedConfiguration.provider("cj");
        return new CjFeedService(config, remoteFileCachingService, dataSourceConfigService, serialisationService,
                props.getAffiliationConfig().getCjApiToken(),
                props.getAffiliationConfig().getCjPublisherId(),
                props.getAffiliationConfig().getCjWebsiteId());
    }

    @Bean
    public FeedService feedService(List<AbstractFeedService> feedServices,
                                   DataSourceConfigService dataSourceConfigService) {
        // The FeedService aggregates all concrete feed implementations.
        return new FeedService(feedServices, dataSourceConfigService);
    }

	@Bean
	VerticalsConfigService verticalConfigsService(ResourcePatternResolver resolver, SerialisationService serialisationService, GoogleTaxonomyService googleTaxonomyService,
			@Value("${" + VerticalsConfigService.METHODOLOGY_VERSION_OVERRIDES_PROPERTY + ":}") String methodologyVersionOverrides,
			@Value("${" + BrandReliabilityFlag.VERTICALS_PROPERTY + ":}") String brandReliabilityVerticals,
			@Value("${" + VerticalsConfigService.RESERVED_PLACES_VERTICALS_PROPERTY + ":}") String reservedPlacesVerticals,
			@Value("${" + VerticalsConfigService.SCORE_WITHOUT_OFFERS_VERTICALS_PROPERTY + ":}") String scoreWithoutOffersVerticals) throws IOException {
		// The V2 matrix takes BRAND_RELIABILITY in the verticals where the batch sets it (GOU-4406)
		return new VerticalsConfigService(serialisationService, googleTaxonomyService, resolver, methodologyVersionOverrides,
				ImpactScoreMethodology.parseBrandCriteriaVerticals(brandReliabilityVerticals),
				ImpactScoreMethodology.parseBrandCriteriaVerticals(reservedPlacesVerticals),
				ImpactScoreMethodology.parseBrandCriteriaVerticals(scoreWithoutOffersVerticals));
	}




	@Bean
        BrandService brandService(@Autowired RemoteFileCachingService rfc, @Autowired SerialisationService serialisationService) throws Exception {
                return new BrandService(rfc, serialisationService);
        }


	@Bean
	LegacyPromptConfig aiConfig() {
		return new LegacyPromptConfig();
	}


	@Bean
	ResourceCompletionService resourceCompletionService(ImageMagickService imageService, VerticalsConfigService verticalConfigService, ResourceService resourceService, ProductRepository dataRepository, ApiProperties apiProperties, ObjectProvider<DjlImageEmbeddingService> imageEmbeddingServiceProvider, AddedTextDetector addedTextDetector) {
		return new ResourceCompletionService(imageService, verticalConfigService, resourceService, dataRepository, apiProperties, imageEmbeddingServiceProvider.getIfAvailable(), addedTextDetector);

	}

	@Bean
        GoogleTaxonomyService googleTaxonomyService( RemoteFileCachingService remoteFileCachingService,
                        ApiProperties apiProperties) {
                GoogleTaxonomyService gts = new GoogleTaxonomyService(remoteFileCachingService);

                try {
                        for (var entry : apiProperties.getGoogleTaxonomy().entrySet()) {
                                gts.loadGoogleTaxonUrl(entry.getValue(), entry.getKey());
                        }
                } catch (Exception e) {
                        logger.error("Error loading google taxonomy", e);
                }

                return gts;
	}

	@Bean
	AggregationFacadeService realtimeAggregationService(ProductRepository aggregatedDataRepository, ApiProperties apiProperties,
			Gs1PrefixService gs1prefixService, VerticalsConfigService configService, BarcodeValidationService barcodeValidationService,
			BrandService brandservice, BlablaService blablaService, IcecatFeatureResolver icecatFeatureResolver,
			BarcodeForensicsService barcodeForensicsService, SourceClassResolver sourceClassResolver,
			BrandReliabilityFlag brandReliabilityFlag, OfferExpiryByFeedRead offerExpiryByFeedRead) {
		return new AggregationFacadeService(aggregatedDataRepository, apiProperties, gs1prefixService, configService,
				barcodeValidationService, brandservice, blablaService, icecatFeatureResolver, barcodeForensicsService,
				sourceClassResolver, brandReliabilityFlag, offerExpiryByFeedRead);
	}

	/**
	 * Environment list and corrections table of the same product rule (ADR 0027). An unknown vertical stops the start;
	 * a refused correction is logged and leaves the others in place.
	 */
	@Bean
	SameProductSettings sameProductSettings(VerticalsConfigService configService,
			@Value("${" + SameProductGroups.ENABLED_VERTICALS_PROPERTY + ":}") Set<String> enabledVerticals,
			@Value("${" + SameProductSettings.CORRECTIONS_LOCATION_PROPERTY + ":"
					+ SameProductCorrectionTable.DEFAULT_LOCATION + "}") String correctionsLocation,
			@Value("${" + VariantLines.ENABLED_VERTICALS_PROPERTY + ":}") Set<String> variantVerticals,
			@Value("${" + SameProductSettings.MODEL_SCORE_VERTICALS_PROPERTY + ":}") Set<String> modelScoreVerticals) {
		return SameProductSettings.of(enabledVerticals,
				SameProductCorrectionTable.load(correctionsLocation,
						id -> VariantLines.isConcerned(configService.getConfigById(id))),
				variantVerticals, id -> configService.getConfigById(id) != null)
				.withModelScores(modelScoreVerticals, configService::getConfigById);
	}

	/**
	 * Verticals where the batch sets {@code BRAND_RELIABILITY} (GOU-4405), none by default. An unknown vertical stops
	 * the start.
	 */
	@Bean
	BrandReliabilityFlag brandReliabilityFlag(VerticalsConfigService configService,
			@Value("${" + BrandReliabilityFlag.VERTICALS_PROPERTY + ":}") String verticals,
			@Value("${" + BrandReliabilityFlag.EXCLUDED_BRANDS_PROPERTY + ":}") String excludedBrands) {
		return BrandReliabilityFlag.parse(verticals, excludedBrands, id -> configService.getConfigById(id) != null);
	}

	/**
	 * Source classes of the datasources (ADR 0024), the reference datasets being those declared under
	 * {@code reference-datasets}. A matrix listing a {@code REGISTRY:<id>} source not declared there stops the start.
	 */
	@Bean
	SourceClassResolver sourceClassResolver(ReferenceDatasetsProperties referenceDatasetsProperties,
			VerticalsConfigService configService) {
		return sourceClassResolver(referenceDatasetsProperties.getSources().keySet(), configService);
	}

	static SourceClassResolver sourceClassResolver(Collection<String> registryDatasets,
			VerticalsConfigService configService) {
		SourceClassResolver resolver = new SourceClassResolver(registryDatasets);
		List<VerticalConfig> configs = new ArrayList<>(configService.getConfigs().values());
		configs.add(configService.getDefaultConfig());
		Set<String> undeclared = resolver.undeclaredRegistries(configs);
		if (!undeclared.isEmpty()) {
			throw new IllegalStateException("Matrix sources of a reference dataset not declared under reference-datasets "
					+ resolver.registryDatasets() + ": " + undeclared);
		}
		return resolver;
	}

	//////////////////////////////////////////////////////////
	// SwaggerConfig
	//////////////////////////////////////////////////////////

	@Bean
	GroupedOpenApi adminApi() {
		return GroupedOpenApi.builder()

				.group("api")
				// .pathsToMatch("/admin/**")
				.packagesToScan("org.open4goods.api").addOpenApiCustomizer(apiSecurizer())

				.build();
	}

	@Bean
	OpenApiCustomizer apiSecurizer() {
		return openApi -> openApi.addSecurityItem(new SecurityRequirement().addList("Authorization")).components(new Components().addSecuritySchemes(UrlConstants.APIKEY_PARAMETER, new SecurityScheme().in(SecurityScheme.In.HEADER).type(SecurityScheme.Type.APIKEY).name(UrlConstants.APIKEY_PARAMETER))

		);

	}

	//////////////////////////////////////////////////////////
	// The scheduling thread pool executor
	//////////////////////////////////////////////////////////


	@Bean
	TaskScheduler threadPoolTaskScheduler() {
		final ThreadPoolTaskScheduler threadPoolTaskScheduler = new ThreadPoolTaskScheduler();
		threadPoolTaskScheduler.setPoolSize(5);
		threadPoolTaskScheduler.setThreadNamePrefix("ThreadPoolTaskScheduler");
		return threadPoolTaskScheduler;
	}

	//////////////////////////////////////////////
	// The uidMap managers
	//////////////////////////////////////////////

	@Bean
	CacheManager cacheManager(@Autowired final Ticker ticker) {
		final CaffeineCache fCache = buildExpiryCache(CacheConstants.FOREVER_LOCAL_CACHE_NAME, ticker, 30000000);
		final CaffeineCache hCache = buildExpiryCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME, ticker, 60);
		final CaffeineCache mCache = buildExpiryCache(CacheConstants.ONE_MINUTE_LOCAL_CACHE_NAME, ticker, 1);
		final CaffeineCache dCache = buildExpiryCache(CacheConstants.ONE_DAY_LOCAL_CACHE_NAME, ticker, 60 * 24);
		final SimpleCacheManager manager = new SimpleCacheManager();
		manager.setCaches(Arrays.asList(fCache, dCache, hCache, mCache));
		return manager;
	}

	private CaffeineCache buildExpiryCache(final String name, final Ticker ticker, final int minutesToExpire) {
		return new CaffeineCache(name, Caffeine.newBuilder().recordStats().expireAfterWrite(minutesToExpire, TimeUnit.MINUTES).ticker(ticker).build());
	}

	@Bean
	Ticker ticker() {
		return Ticker.systemTicker();
	}

	///////////////////////////
	// Metrics
	//////////////////////////



	//////////////////////////////////////////////////////////
	// API services
	//////////////////////////////////////////////////////////

	/** The bean providing datasource configurations **/
	@Bean
	DataSourceConfigService datasourceConfigService(final ApiProperties config, final SerialisationService serialisationService) {
		return new DataSourceConfigService(config.getDatasourcesfolder(), serialisationService);
	}

	@Bean
	ResourceService resourceService() {
		return new ResourceService(apiProperties.remoteCachingFolder());
	}

	@Bean
	String logsFolder(@Autowired final ApiProperties config) {
		return config.logsFolder();
	}

	@Bean
	ImageMagickService imageService() {
		return new ImageMagickService();
	}

        @Bean
        RemoteFileCachingService remoteFileCachingService(@Autowired final ApiProperties config,
                        RemoteFileCachingProperties remoteFileCachingProperties) {
                return new RemoteFileCachingService(config.remoteCachingFolder(), remoteFileCachingProperties);
        }

	@Bean
	DatasourceOfferActivityService datasourceOfferActivityService() {
		return new DatasourceOfferActivityService(Path.of(apiProperties.getDatasourceOfferActivityFile()), Clock.systemUTC());
	}

	@Bean
	FeedReadJournalService feedReadJournalService() {
		return new FeedReadJournalService(Path.of(apiProperties.getFeedReadJournalFile()), Clock.systemUTC());
	}

	/**
	 * Registry of the feed lines read (GOU-5704, ADR 0030). Always present, for its reports and its resets; told the
	 * lines in {@code feed.indexation.line-registry: measure} and {@code on}. In {@code on} (GOU-5707, GOU-5708) it skips
	 * the unchanged lines and decides for the offers of these lines: {@link OfferExpiryByFeedRead#follow} is called here
	 * and nowhere else, so that the {@code expiresAt} of an offer counts exactly when lines are skipped.
	 *
	 * <p>The batch service, built from the feed reads that hold this registry, is asked for at the check of each minute
	 * only, in {@code on} only (GOU-5871): no cycle, and nothing asked for in the other modes.
	 */
	@Bean
	FeedLineRegistryService feedLineRegistryService(FeedIndexingProperties feedIndexingProperties,
			FeedReadJournalService feedReadJournalService, BarcodeValidationService barcodeValidationService,
			ProductRepository productRepository, VerticalsConfigService verticalsConfigService,
			DataFragmentStoreService dataFragmentStoreService, DatasourceOfferActivityService datasourceOfferActivityService,
			OfferExpiryByFeedRead offerExpiryByFeedRead, ObjectProvider<ElasticsearchClient> elasticsearchClient,
			@Value(Product.INDEX_NAME) String productIndex, ObjectProvider<BatchService> batchService) {
		Path folder = Path.of(apiProperties.getFeedLineRegistryFolder());
		boolean skips = feedIndexingProperties.getLineRegistry() == FeedIndexingProperties.LineRegistry.ON;
		FeedLineRegistryService registry = new FeedLineRegistryService(folder, feedReadJournalService,
				barcodeValidationService, () -> categoryProductIds(productRepository, verticalsConfigService),
				Clock.systemUTC(), skips ? new FeedLineRegistryService.Skipping(dataFragmentStoreService,
						datasourceOfferActivityService, offerExpiryByFeedRead::verdict, new FeedLineAbsentOffers(folder,
								productRepository, elasticsearchClient.getObject(), productIndex, offerExpiryByFeedRead,
								() -> batchService.getObject().runningBatch()))
						: null);
		if (skips) {
			offerExpiryByFeedRead.follow(registry);
		}
		return registry;
	}

	/** Sorted ids of the products in one of our categories, enabled or not: those the registry never skips. */
	private static long[] categoryProductIds(ProductRepository productRepository,
			VerticalsConfigService verticalsConfigService) {
		List<String> verticals = verticalsConfigService.getConfigsWithoutDefault().stream().map(VerticalConfig::getId)
				.toList();
		try (Stream<Product> products = productRepository.exportAllInVerticals(verticals, new String[] { "id" }, 1000)) {
			return products.map(Product::getId).filter(Objects::nonNull).mapToLong(Long::longValue).sorted().distinct()
					.toArray();
		}
	}

	@Bean
	DataFragmentStoreService dataFragmentStoreService(final ApiProperties config, @Autowired StandardiserService standardiserService, @Autowired AggregationFacadeService generationService, @Autowired ProductRepository aggregatedDataRepository, @Autowired BarcodeValidationService barcodeValidationService, DatasourceOfferActivityService datasourceOfferActivityService,
			FeedReadJournalService feedReadJournalService) {
		DataFragmentStoreService store = new DataFragmentStoreService(standardiserService, generationService, aggregatedDataRepository, barcodeValidationService, config.getIndexationConfig(), datasourceOfferActivityService);
		// A feed read is settled once its queued fragments are aggregated (GOU-4803)
		feedReadJournalService.setFragmentProgress(store);
		return store;
	}

	/** Empties the fragment queue, then the product queues, before the context destroys its beans (GOU-5092). */
	@Bean
	IndexationShutdown indexationShutdown(DataFragmentStoreService dataFragmentStoreService, ProductRepository productRepository,
			ApiProperties config, FeedIndexingProperties feedIndexingProperties, FeedReadJournalService feedReadJournalService,
			OfferExpiryByFeedRead offerExpiryByFeedRead) {
		Duration timeout = config.getIndexationConfig().getShutdownTimeout();
		if (!feedIndexingProperties.getResumePass().isEnabled()) {
			return new IndexationShutdown(dataFragmentStoreService, productRepository, timeout);
		}
		// The resumed pass then trusts the reads ended before the stop (GOU-5539)
		return new IndexationShutdown(dataFragmentStoreService, productRepository, timeout,
				() -> feedReadJournalService.stoppedWithoutLoss(offerExpiryByFeedRead.storesOfferPerFeed()));
	}

	/**
	 * The service that hot evaluates thymeleaf / spel expressions
	 *
	 * @return
	 */
	@Bean
	EvaluationService evaluationService(@Autowired EvaluationConfig evalConfig) {
		return new EvaluationService(evalConfig);
	}

	@Bean
	@org.springframework.context.annotation.Profile("!local")
	ProductRepository aggregatedDatasRepository(@Autowired final ApiProperties config, ElasticsearchOperations elasticsearchOperations,
			@Value("${" + ProductIndexWriter.VERTICAL_INDEXES_PROPERTY + ":}") List<String> verticalIndexes,
			@Value("${" + ProductIndexWriter.REINDEX_TARGET_PROPERTY + ":}") String reindexTarget) {
		// Only the api writes products: the double write of a clean reindex is configured here (ADR 0026, section 6)
		return new ProductRepository(config.getIndexationConfig(), elasticsearchOperations, verticalIndexes,
				!reindexTarget.isBlank());
	}

	@Bean
	StandardiserService standardiserService() {
		return new StandardiserService() {

			@Override
			public void standarise(final Price price, final Currency currency) {
				// Nothing to convert: each market shows its own currency only (ADR 0025, D16), and every market of the
				// enum is in euros. The prices of two markets are never compared nor mixed (GOU-4375)
			}
		};
	}

	@Bean
	BarcodeValidationService barcodeValidationService() {
		return new BarcodeValidationService();
	}


	@Bean
	Gs1PrefixService gs1prefixService(@Autowired ResourcePatternResolver resourceResolver) throws IOException {
		return new Gs1PrefixService("classpath:/gs1-prefix.csv", resourceResolver);

	}

	@Bean
	BarcodeForensicsService barcodeForensicsService(BarcodeValidationService barcodeValidationService, Gs1PrefixService gs1PrefixService) {
		return new BarcodeForensicsService(barcodeValidationService, gs1PrefixService);
	}

	//////////////////////////////////////////////
	// Feed indexing configuration
	//////////////////////////////////////////////

	@Bean
	FeedIndexingProperties feedIndexingProperties() {
		return new FeedIndexingProperties();
	}

	@Bean
	DataFragmentIndexer dataFragmentIndexer(@Autowired final DataFragmentStoreService dataFragmentStoreService) {
		return (dataFragment, datasourceConfigName) -> dataFragmentStoreService.queueDataFragment(dataFragment);
	}

	@Bean
	DataFragmentCompletionService feedDataFragmentCompletionService() {
		return new DataFragmentCompletionService();
	}

	@Bean
	FeedIndexingService feedIndexingService(FeedIndexingProperties feedIndexingProperties,
			DataFragmentCompletionService completionService, DataFragmentIndexer dataFragmentIndexer,
			RemoteFileCachingService remoteFileCachingService, BatchRunningMarker batchRunningMarker,
			FeedReadJournalService feedReadJournalService, FeedLineRegistryService feedLineRegistryService) {
		FeedIndexingService feedIndexingService = new FeedIndexingService(feedIndexingProperties, completionService,
				dataFragmentIndexer, remoteFileCachingService, apiProperties.logsFolder());
		// A deployment defers the api restart while feeds are queued or imported (GOU-3118)
		feedIndexingService.setActivityListener(batchRunningMarker.feedIndexingActivity());
		// Journal of the reads per feed URL (GOU-4801). As a dependency of this bean, it is destroyed after it, so the
		// reads cut by the shutdown are written as INTERRUPTED
		feedIndexingService.setReadListener(feedReadJournalService);
		// Registry of the feed lines (GOU-5704): off writes nothing and computes no fingerprint
		if (feedIndexingProperties.getLineRegistry() != FeedIndexingProperties.LineRegistry.OFF) {
			feedIndexingService.setLineRegistry(feedLineRegistryService);
		}
		return feedIndexingService;
	}

	@Bean
	FeedRereadService feedRereadService(FeedIndexingProperties feedIndexingProperties, AwinFeedService awinFeedService,
			FeedService feedService, FeedIndexingService feedIndexingService, FeedReadJournalService feedReadJournalService,
			OfferExpiryByFeedRead offerExpiryByFeedRead,
			@Value("${" + ProductIndexWriter.REINDEX_TARGET_PROPERTY + ":}") String reindexTarget) {
		return new FeedRereadService(feedIndexingProperties.getReread(), awinFeedService, feedService, feedIndexingService,
				feedReadJournalService, offerExpiryByFeedRead, !reindexTarget.isBlank());
	}

	/** Resumes at startup the full feed pass cut by the stop of the api (GOU-5539). */
	@Bean
	FeedPassResumeService feedPassResumeService(FeedIndexingProperties feedIndexingProperties, FeedService feedService,
			FeedIndexingService feedIndexingService, FeedReadJournalService feedReadJournalService,
			OfferExpiryByFeedRead offerExpiryByFeedRead,
			@Value("${" + ProductIndexWriter.REINDEX_TARGET_PROPERTY + ":}") String reindexTarget) {
		return new FeedPassResumeService(feedIndexingProperties.getResumePass(), feedService, feedIndexingService,
				feedReadJournalService, offerExpiryByFeedRead.storesOfferPerFeed(), !reindexTarget.isBlank());
	}

	@Bean
	TimedAspect timedAspect(MeterRegistry registry) {
		return new TimedAspect(registry);
	}

}
