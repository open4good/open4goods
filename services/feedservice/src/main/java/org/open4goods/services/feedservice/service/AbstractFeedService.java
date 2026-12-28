package org.open4goods.services.feedservice.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.affiliation.AffiliationCapability;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.model.affiliation.AffiliationTransaction;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.feedservice.provider.AffiliationProvider;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Abstract base class for feed services. Provides lazy loading and caching of datasource properties,
 * and defines an abstract method to load datasource properties from an external feed source.
 */
public abstract class AbstractFeedService implements AffiliationProvider {

    /** Logger of this class alone, kept at INFO in beta and prod (application.yml of the api) to show the excluded feeds. */
    static final Logger EXCLUSION_LOGGER = LoggerFactory.getLogger(AbstractFeedService.class);

    protected final Logger logger = LoggerFactory.getLogger(getClass());

    // Cached datasource properties loaded from the external feed.
    // TODO (P2, design) : No scheduled reloading of feeds url
    protected Set<DataSourceProperties> datasourceCache;

    // Names of the exclusion list that excluded a feed of the list in memory
    private Set<String> matchedExclusions = Set.of();

    // Cached programs and promotions
    protected Collection<AffiliationProgram> programsCache;
    protected Collection<AffiliationPromotion> promotionsCache;

    // Feed configuration (catalog URL, CSV mapping, filters, etc.)
    protected final FeedConfiguration feedConfig;

    // Service to download and cache remote files.
    protected final RemoteFileCachingService remoteFileCachingService;

    // Service to retrieve an existing datasource configuration.
    protected final DataSourceConfigService dataSourceConfigService;

    // Service to perform deep copy via JSON serialization.
    protected final SerialisationService serialisationService;

    /**
     * Constructor.
     *
     * @param feedConfig feed configuration
     * @param remoteFileCachingService service for caching remote files
     * @param dataSourceConfigService service to retrieve existing datasource configurations
     * @param serialisationService service to deep copy datasource properties
     */
    public AbstractFeedService(FeedConfiguration feedConfig, RemoteFileCachingService remoteFileCachingService,
                               DataSourceConfigService dataSourceConfigService, SerialisationService serialisationService) {
        this.feedConfig = feedConfig;
        this.remoteFileCachingService = remoteFileCachingService;
        this.dataSourceConfigService = dataSourceConfigService;
        this.serialisationService = serialisationService;
    }

    /**
     * Loads (or refreshes) the datasource cache by invoking the concrete implementation. A failed load, or an empty
     * list from a provider that should give one ({@link #expectsDatasources()}), is an ERROR and keeps the feeds
     * already known.
     */
    public synchronized void load() {
        try {
            // The catalog URL can carry the API key (Awin): only its scheme and host are logged
            logger.info("Loading datasource properties for provider {} from catalog: {}", getProviderName(),
                    RemoteFileCachingService.loggableUrl(feedConfig.getCatalogUrl()));
            Set<DataSourceProperties> loaded = loadDatasources();
            boolean unexpectedlyEmpty = loaded.isEmpty() && expectsDatasources();
            if (unexpectedlyEmpty && datasourceCache != null && !datasourceCache.isEmpty()) {
                logger.error("Feed list of provider {} is empty, former one kept ({} feeds)", getProviderName(),
                        datasourceCache.size());
            } else {
                datasourceCache = withoutExclusions(loaded);
                if (unexpectedlyEmpty) {
                    logger.error("Feed list of provider {} is empty and no former one is known: none of its feeds is read",
                            getProviderName());
                }
            }
        } catch (Exception e) {
            logger.error("Feed list of provider {} not loaded, former one kept ({} feeds)", getProviderName(),
                    datasourceCache == null ? 0 : datasourceCache.size(), e);
        }

        if (getCapabilities().contains(AffiliationCapability.PROGRAMS)) {
            loadPrograms();
        }
        if (getCapabilities().contains(AffiliationCapability.PROMOTIONS)) {
            loadPromotions();
        }
    }

    /**
     * Leaves out the datasources excluded by configuration, and keeps the names that excluded one.
     */
    private Set<DataSourceProperties> withoutExclusions(Set<DataSourceProperties> sources) {
        Set<String> excludedKeys = feedConfig.getExcludeFeedKeyContains();
        matchedExclusions = sources.stream().map(DataSourceProperties::getFeedKey)
                .filter(excludedKeys::contains).collect(Collectors.toSet());
        // The feed name only: the feed URL can carry an API key
        matchedExclusions.forEach(key -> EXCLUSION_LOGGER.info("Feed '{}' of provider {} excluded by configuration",
                key, getProviderName()));
        return sources.stream().filter(e -> !excludedKeys.contains(e.getFeedKey())).collect(Collectors.toSet());
    }

    /**
     * Downloads the feed list again, whatever the age of the one in memory (GOU-5439). Unlike {@link #load()}, the
     * programs and promotions are not loaded, and a failure or an empty list keeps the feeds already known.
     *
     * @return true when the feeds in memory come from the list downloaded now
     */
    public synchronized boolean reloadDatasources() {
        try {
            Set<String> formerMatchedExclusions = matchedExclusions;
            Set<DataSourceProperties> reloaded = withoutExclusions(loadDatasources());
            if (reloaded.isEmpty()) {
                matchedExclusions = formerMatchedExclusions;
                logger.warn("Feed list of provider {} empty at its reload, former one kept", getProviderName());
                return false;
            }
            datasourceCache = reloaded;
            return true;
        } catch (Exception e) {
            // The class only: a message can quote the URL of the list, which carries the API key (Awin)
            logger.warn("Feed list of provider {} not reloaded, former one kept ({})", getProviderName(),
                    e.getClass().getSimpleName());
            return false;
        }
    }

    public synchronized void loadPrograms()
    {
        try
        {
            if (getCapabilities().contains(AffiliationCapability.PROGRAMS))
            {
                logger.info("Loading programs for provider: {}", getProviderName());
                programsCache = loadProgramsInternal();
            }
        }
        catch (Exception e)
        {
            logger.error("Error loading programs for " + getProviderName(), e);
        }
    }

    public synchronized void loadPromotions()
    {
        try
        {
            if (getCapabilities().contains(AffiliationCapability.PROMOTIONS))
            {
                logger.info("Loading promotions for provider: {}", getProviderName());
                promotionsCache = loadPromotionsInternal();
            }
        }
        catch (Exception e)
        {
            logger.error("Error loading promotions for " + getProviderName(), e);
        }
    }

    protected Collection<AffiliationProgram> loadProgramsInternal() throws Exception
    {
        return Collections.emptyList();
    }

    protected Collection<AffiliationPromotion> loadPromotionsInternal() throws Exception
    {
        return Collections.emptyList();
    }

    @Override
    public Collection<AffiliationProgram> getPrograms()
    {
        if (!getCapabilities().contains(AffiliationCapability.PROGRAMS))
        {
            return Collections.emptyList();
        }
        if (programsCache == null)
        {
            loadPrograms();
        }
        return programsCache != null ? programsCache : Collections.emptyList();
    }

    @Override
    public Collection<AffiliationPromotion> getPromotions()
    {
        if (!getCapabilities().contains(AffiliationCapability.PROMOTIONS))
        {
            return Collections.emptyList();
        }
        if (promotionsCache == null)
        {
            loadPromotions();
        }
        return promotionsCache != null ? promotionsCache : Collections.emptyList();
    }

    /**
     * Returns the cached datasource properties, loading them if necessary.
     *
     * @return set of DataSourceProperties
     */
    public Set<DataSourceProperties> getDatasources() {
        if (datasourceCache == null) {
            load();
        }
        return datasourceCache;
    }

    /**
     * Returns the cached datasource properties without loading them.
     *
     * @return set of DataSourceProperties, {@code null} while not loaded (or after a failed load)
     */
    public Set<DataSourceProperties> getLoadedDatasources() {
        return datasourceCache;
    }

    /**
     * @return the feed names this network has to exclude
     */
    Set<String> getConfiguredExclusions() {
        return feedConfig.getExcludeFeedKeyContains();
    }

    /**
     * @return the configured names that excluded a feed of the list in memory
     */
    synchronized Set<String> getMatchedExclusions() {
        return matchedExclusions;
    }

    /**
     * Loads datasource properties from an external feed source.
     *
     * @return set of DataSourceProperties
     * @throws Exception if an error occurs during loading
     */
    protected abstract Set<DataSourceProperties> loadDatasources() throws Exception;

    /**
     * Tells whether an empty result of {@link #loadDatasources()} is a failure.
     *
     * @return false when the provider is disabled by configuration, or never gives a feed list
     */
    protected abstract boolean expectsDatasources();

    /**
     * Instantiates a volatile datasource based on the given feed key and feed URL.
     * <p>
     * If an existing datasource configuration is found for the feed key, it is deep-copied to avoid side effects.
     * Otherwise, a new datasource is created with default CSV properties from the feed configuration.
     * In both cases, the CSV datasource URLs are cleared and the provided feed URL is added.
     * </p>
     *
     * @param feedKey the unique key identifying the datasource
     * @param feedConfig the feed configuration with default CSV options
     * @param feedUrl the URL from the feed entry
     * @return a volatile DataSourceProperties instance
     * @throws Exception if cloning or instantiation fails
     */
    protected DataSourceProperties getVolatileDatasource(String feedKey, FeedConfiguration feedConfig, String feedUrl) throws Exception {
        // Retrieve any existing datasource configuration for the given feed key.
        DataSourceProperties existing = dataSourceConfigService.getDatasourcePropertiesForFeed(feedKey);
        DataSourceProperties ds;
        if (existing == null) {
            logger.info("No existing datasource found for feed key '{}'. Using default configuration.", feedKey);
            ds = new DataSourceProperties();
            ds.setCsvDatasource(feedConfig.getDefaultCsvProperties());
            ds.setDatasourceConfigName(feedKey);
        } else {
            logger.info("Existing datasource found for feed key '{}'.", feedKey);
            ds = existing;
        }

        // Create a deep copy to avoid side effects.
        DataSourceProperties volatileDs = serialisationService.fromJson(serialisationService.toJson(ds), DataSourceProperties.class);

        // Set identification details.
        if (existing == null) {
            String name = IdHelper.azCharAndDigitsPointsDash(feedKey.toLowerCase());
            volatileDs.setName(name);
        } else {
            volatileDs.setDatasourceConfigName(ds.getName());
        }

        // Clear existing CSV datasource URLs and add the provided feed URL.
        if (volatileDs.getCsvDatasource() == null) {
            volatileDs.setCsvDatasource(new org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties());
        }
        volatileDs.setFeedKey(feedKey);
        volatileDs.getCsvDatasource().getDatasourceUrls().clear();
        volatileDs.getCsvDatasource().getDatasourceUrls().add(feedUrl);

        logger.debug("Volatile datasource for key '{}' created with feed URL '{}'.", feedKey,
                RemoteFileCachingService.loggableUrl(feedUrl));
        return volatileDs;
    }

    public  String extractNameAndTld(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            if (host == null) {
                // Handle cases like "example.com" without scheme
                uri = new URI("http://" + url);
                host = uri.getHost();
            }

            if (host == null) return null;

            String[] parts = host.split("\\.");
            int len = parts.length;
            if (len >= 2) {
                return parts[len - 2] + "." + parts[len - 1];
            } else {
                return host;
            }

        } catch (URISyntaxException e) {
            return null;
        }
    }
}
