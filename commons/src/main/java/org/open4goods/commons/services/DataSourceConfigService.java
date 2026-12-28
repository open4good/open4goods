package org.open4goods.commons.services;

import java.io.File;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Datasource configurations: the YAML files of one folder, read once when the service is created. A changed file
 * needs a restart.
 *
 * @author goulven
 */
public class DataSourceConfigService {

	private static final Logger logger = LoggerFactory.getLogger(DataSourceConfigService.class);

	private final Map<String, DataSourceProperties> datasourcesByFileName;
	private final Map<String, DataSourceProperties> datasourcesByFeedKey;

	/**
	 * Reads every configuration of the folder. An unreadable file or folder is logged and left out.
	 *
	 * @param datasourceConfigFolder folder of the datasource YAML files
	 * @param serialisationService   YAML reader
	 */
	public DataSourceConfigService(final String datasourceConfigFolder, final SerialisationService serialisationService) {
		Map<String, DataSourceProperties> byFileName = load("file:" + datasourceConfigFolder + File.separator + "**",
				serialisationService);
		Map<String, DataSourceProperties> byFeedKey = new HashMap<>();
		for (DataSourceProperties conf : byFileName.values()) {
			if (StringUtils.isNotBlank(conf.getFeedKey())) {
				byFeedKey.put(conf.getFeedKey(), conf);
			}
		}
		this.datasourcesByFileName = Collections.unmodifiableMap(byFileName);
		this.datasourcesByFeedKey = Collections.unmodifiableMap(byFeedKey);
	}

	/**
	 * @param datasourceName file name of the configuration, for example {@code amazon.fr.yml}
	 * @return the datasource, or {@code null} when no file has this name
	 */
	public DataSourceProperties getDatasourceConfig(final String datasourceName) {
		return datasourcesByFileName.get(datasourceName);
	}

	/**
	 * @return every datasource by file name, read-only
	 */
	public Map<String, DataSourceProperties> datasourceConfigs() {
		return datasourcesByFileName;
	}

	/**
	 * @param feedKey key of an affiliation feed
	 * @return the datasource that declares this feed key, or {@code null}
	 */
	public DataSourceProperties getDatasourcePropertiesForFeed(String feedKey) {
		return datasourcesByFeedKey.get(feedKey);
	}

	private static Map<String, DataSourceProperties> load(final String path, final SerialisationService serialisationService) {
		final Map<String, DataSourceProperties> ret = new HashMap<>();
		logger.info("Reading datasources ByFileName from: {}", path);
		try {
			for (final Resource resource : new PathMatchingResourcePatternResolver().getResources(path)) {
				logger.info("found provider config : {}", resource.getFilename());
				try (InputStream stream = resource.getInputStream()) {
					final DataSourceProperties provider = serialisationService.fromYaml(stream, DataSourceProperties.class);
					provider.setDatasourceConfigName(resource.getFilename());
					ret.put(resource.getFilename(), provider);
				} catch (final Exception e) {
					logger.error("Error while loading provider '{}': {}", resource, e.getMessage());
				}
			}
		} catch (final Exception e) {
			logger.error("Error while loading datasourcesByFileName definitions from {}", path, e);
		}
		return ret;
	}
}
