package org.open4goods.api.config;

import org.open4goods.api.services.BatchService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Writes the batch timings logger to {@code batch-timings.log} (GOU-2174), so that the {@code Start of batch} /
 * {@code End of batch in ... s} lines survive api restarts. File: {@code api.batch.timings-log-file}, else the
 * {@link DedicatedLogFile} default.
 */
@Component
public class BatchTimingsLogFile extends DedicatedLogFile {

	public BatchTimingsLogFile(@Value("${api.batch.timings-log-file:}") String configuredFile,
			@Value("${logging.file.path:}") String loggingPath, @Value("${logging.file.name:}") String loggingFileName) {
		super(BatchService.TIMINGS_LOGGER, "BATCH_TIMINGS_FILE", "batch-timings.log", configuredFile, loggingPath,
				loggingFileName);
	}
}
