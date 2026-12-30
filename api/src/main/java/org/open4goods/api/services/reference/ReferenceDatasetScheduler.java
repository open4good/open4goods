package org.open4goods.api.services.reference;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

/**
 * Schedules one projection pass per enabled reference source with a {@code cron} (GOU-3308). Each trigger queues the
 * pass on the single projection thread of {@link ReferenceProjectionService}: sources never run in parallel.
 */
@Component
public class ReferenceDatasetScheduler implements SmartInitializingSingleton {

	private static final Logger LOGGER = LoggerFactory.getLogger(ReferenceDatasetScheduler.class);

	private final ReferenceProjectionService projectionService;
	private final ReferenceDatasetsProperties properties;
	private final TaskScheduler taskScheduler;

	public ReferenceDatasetScheduler(ReferenceProjectionService projectionService,
			ReferenceDatasetsProperties properties, TaskScheduler taskScheduler) {
		this.projectionService = projectionService;
		this.properties = properties;
		this.taskScheduler = taskScheduler;
	}

	@Override
	public void afterSingletonsInstantiated() {
		for (String sourceId : properties.enabledSources()) {
			String cron = properties.source(sourceId).getCron();
			if (!projectionService.hasProvider(sourceId)) {
				LOGGER.error("Reference source {} is enabled but no provider reads it: not scheduled", sourceId);
			} else if (StringUtils.isBlank(cron)) {
				LOGGER.warn("Reference source {} is enabled without cron: manual runs only", sourceId);
			} else {
				taskScheduler.schedule(() -> projectionService.submit(sourceId, false), new CronTrigger(cron));
				LOGGER.warn("Reference source {} scheduled with cron {}", sourceId, cron);
			}
		}
		// A brand site turned off (ADR 0028, section 5): its pass, at its usual time, removes the values it had projected
		for (String sourceId : projectionService.sourcesToRetract()) {
			String cron = properties.source(sourceId).getCron();
			if (StringUtils.isBlank(cron)) {
				LOGGER.warn("Reference source {} is disabled with values to remove but no cron: manual run only", sourceId);
			} else {
				taskScheduler.schedule(() -> projectionService.submit(sourceId, false), new CronTrigger(cron));
				LOGGER.warn("Reference source {} is disabled: its values are removed with cron {}", sourceId, cron);
			}
		}
	}
}
