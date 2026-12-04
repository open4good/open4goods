package org.open4goods.api.config;

import org.open4goods.api.services.EprelMatchMetrics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Writes the {@code eprel_match vertical=...} lines of {@link EprelMatchMetrics} (one per vertical at the end of the
 * batch) to {@code eprel-match.log} (GOU-3418): Ops reads byGtin and byModel on the beta without the actuator. File:
 * {@code api.batch.eprel-match-log-file}, else the {@link DedicatedLogFile} default.
 */
@Component
public class EprelMatchLogFile extends DedicatedLogFile {

	public EprelMatchLogFile(@Value("${api.batch.eprel-match-log-file:}") String configuredFile,
			@Value("${logging.file.path:}") String loggingPath, @Value("${logging.file.name:}") String loggingFileName) {
		super(EprelMatchMetrics.class.getName(), "EPREL_MATCH_FILE", "eprel-match.log", configuredFile, loggingPath,
				loggingFileName);
	}
}
