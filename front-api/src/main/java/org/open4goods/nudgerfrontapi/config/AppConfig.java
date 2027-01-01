package org.open4goods.nudgerfrontapi.config;

import java.util.List;

import org.open4goods.brand.config.BrandServiceProperties;
import org.open4goods.brand.service.BrandRecallService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.config.yml.IcecatConfiguration;
import org.open4goods.icecat.repository.IcecatCategoryRepository;
import org.open4goods.icecat.repository.IcecatFeatureGroupRepository;
import org.open4goods.icecat.repository.IcecatFeatureRepository;
import org.open4goods.icecat.repository.IcecatSupplierRepository;
import org.open4goods.icecat.services.IcecatFileDownloadService;
import org.open4goods.icecat.services.IcecatIndexService;
import org.open4goods.icecat.services.IcecatService;
import org.open4goods.icecat.services.loader.CategoryLoader;
import org.open4goods.icecat.services.loader.FeatureLoader;
import org.open4goods.nudgerfrontapi.config.properties.CacheProperties;
import org.open4goods.nudgerfrontapi.config.properties.GoogleTaxonomyProperties;
import org.open4goods.services.productrepository.impactscore.ImpactScoreHistoryRepository;
import org.open4goods.services.productrepository.impactscore.ImpactScoreSnapshotRepository;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.ImpactScoreMethodology;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.open4goods.services.productrepository.question.QuestionRepository;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;

@Configuration
/**
 * Beans providing core infrastructure services for the frontend API.
 */
public class AppConfig {

    private static final Logger logger = LoggerFactory.getLogger(AppConfig.class);

    @Bean
    @Primary
    RemoteFileCachingService remoteFileCachingService(CacheProperties cacheProperties,
            RemoteFileCachingProperties props) {
        return new RemoteFileCachingService(cacheProperties.getPath(), props);
    }

    @Bean
    @Profile("!local")
    ProductRepository productRepository(ElasticsearchOperations elasticsearchOperations,
            @Value("${" + ProductIndexWriter.VERTICAL_INDEXES_PROPERTY + ":}") List<String> verticalIndexes) {
        // Category searches of these verticals read products-v-<id> (ADR 0026, lot 3); empty by default
        return new ProductRepository(elasticsearchOperations, verticalIndexes);
    }

    @Bean
    ImpactScoreSnapshotRepository impactScoreSnapshotRepository(ElasticsearchOperations elasticsearchOperations) {
        return new ImpactScoreSnapshotRepository(elasticsearchOperations);
    }

    @Bean
    ImpactScoreHistoryRepository impactScoreHistoryRepository(ElasticsearchOperations elasticsearchOperations) {
        return new ImpactScoreHistoryRepository(elasticsearchOperations);
    }

    @Bean
    QuestionRepository questionRepository(ElasticsearchOperations elasticsearchOperations) {
        return new QuestionRepository(elasticsearchOperations);
    }

    @Bean
    @Profile("!local")
    BrandService brandService(RemoteFileCachingService remoteFileCachingService,
            SerialisationService serialisationService) throws Exception {
        return new BrandService(remoteFileCachingService, serialisationService);
    }

    /**
     * Product recalls of a brand (RappelConso, Safety Gate) shown by {@code GET /brands/{slug}} (GOU-3732). Sources
     * are read with the default settings of {@link BrandServiceProperties}, from the startup on
     * ({@link org.open4goods.nudgerfrontapi.service.BrandRecallPreloadRunner}), on the service's own threads so that
     * neither the startup nor a request waits for a load (GOU-3740); its {@code close()} stops them when the context
     * closes.
     */
    @Bean
    BrandRecallService brandRecallService(RemoteFileCachingService remoteFileCachingService,
            SerialisationService serialisationService, BrandService brandService) {
        return new BrandRecallService(remoteFileCachingService, serialisationService, brandService,
                new BrandServiceProperties().getRecalls());
    }

    @Bean
    IcecatFileDownloadService icecatFileDownloadService(RemoteFileCachingService fileCachingService,
            @Autowired IcecatConfiguration icecatFeatureConfig, @Autowired CacheProperties cacheProperties) {
        return new IcecatFileDownloadService(fileCachingService, cacheProperties.getPath(), icecatFeatureConfig);
    }

    @Bean
    FeatureLoader featureLoader(IcecatFileDownloadService icecatFileDownloadService, BrandService brandService,
            @Autowired IcecatConfiguration icecatFeatureConfig) {
        return new FeatureLoader(icecatFeatureConfig, icecatFileDownloadService, brandService);
    }

    @Bean
    CategoryLoader categoryLoader(IcecatFileDownloadService icecatFileDownloadService,
            VerticalsConfigService verticalConfigService, FeatureLoader featureLoader,
            @Autowired IcecatConfiguration icecatFeatureConfig) {
        return new CategoryLoader(icecatFeatureConfig, icecatFileDownloadService,
                verticalConfigService, featureLoader);
    }

    @Bean
    @Lazy
    IcecatIndexService icecatIndexService(@Autowired IcecatConfiguration icecatFeatureConfig,
            @Autowired FeatureLoader featureLoader, @Autowired CategoryLoader categoryLoader,
            @Autowired IcecatFeatureRepository featureRepository, @Autowired IcecatCategoryRepository categoryRepository,
            @Autowired IcecatFeatureGroupRepository featureGroupRepository,
            @Autowired IcecatSupplierRepository supplierRepository,
            @Autowired ElasticsearchOperations elasticsearchOperations) {
        return new IcecatIndexService(icecatFeatureConfig, featureLoader, categoryLoader, featureRepository,
                categoryRepository, featureGroupRepository, supplierRepository, elasticsearchOperations);
    }

    @Bean
    IcecatService icecatFeatureService(IcecatFileDownloadService icecatFileDownloadService,
            @Autowired IcecatConfiguration icecatFeatureConfig, @Autowired FeatureLoader featureLoader,
            @Autowired CategoryLoader categoryLoader, @Autowired @Lazy IcecatIndexService icecatIndexService) {
        return new IcecatService(icecatFeatureConfig, icecatFileDownloadService,
                featureLoader, categoryLoader, icecatIndexService);
    }

    @Bean
    GoogleTaxonomyService googleTaxonomyService(@Autowired RemoteFileCachingService remoteFileCachingService,
            @Autowired GoogleTaxonomyProperties taxonomyProperties) {
        GoogleTaxonomyService gts = new GoogleTaxonomyService(remoteFileCachingService);

        try {
            gts.loadGoogleTaxonUrl(taxonomyProperties.getFrenchTaxonomyUrl(), "fr");
            gts.loadGoogleTaxonUrl(taxonomyProperties.getEnglishTaxonomyUrl(), "en");

            // Load additional taxonomy URLs if configured
            taxonomyProperties.getTaxonomyUrls().forEach((lang, url) -> {
                try {
                    gts.loadGoogleTaxonUrl(url, lang);
                } catch (Exception ex) {
                    logger.error("Failed to load Google taxonomy for language '{}' from URL: {}", lang, url, ex);
                }
            });

        } catch (Exception e) {
            logger.error("Failed to load Google taxonomy data", e);
        }

        return gts;
    }

    @Bean
    VerticalsConfigService verticalsConfigService(ResourcePatternResolver resourceResolver,
            SerialisationService serialisationService,
            GoogleTaxonomyService googleTaxonomyService,
            @Value("${" + VerticalsConfigService.METHODOLOGY_VERSION_OVERRIDES_PROPERTY + ":}") String methodologyVersionOverrides,
            @Value("${" + VerticalsConfigService.BRAND_CRITERIA_VERTICALS_PROPERTY + ":}") String brandCriteriaVerticals,
            @Value("${" + VerticalsConfigService.RESERVED_PLACES_VERTICALS_PROPERTY + ":}") String reservedPlacesVerticals,
            @Value("${" + VerticalsConfigService.SCORE_WITHOUT_OFFERS_VERTICALS_PROPERTY + ":}") String scoreWithoutOffersVerticals) {
        // Same flag as the api (GOU-4408): otherwise the exposed matrix and its revision differ from the stored score
        return new VerticalsConfigService(serialisationService, googleTaxonomyService, resourceResolver,
                methodologyVersionOverrides, ImpactScoreMethodology.parseBrandCriteriaVerticals(brandCriteriaVerticals),
                ImpactScoreMethodology.parseBrandCriteriaVerticals(reservedPlacesVerticals),
                ImpactScoreMethodology.parseBrandCriteriaVerticals(scoreWithoutOffersVerticals));
    }

}
