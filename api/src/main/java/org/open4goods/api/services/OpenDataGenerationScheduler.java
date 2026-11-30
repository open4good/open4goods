package org.open4goods.api.services;

import java.io.File;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.open4goods.services.opendata.config.OpenDataConfig;
import org.open4goods.services.opendata.model.OpenDataManifest;
import org.open4goods.services.opendata.service.OpenDataManifestStore;
import org.open4goods.services.opendata.service.OpenDataService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Weekly open data generation, in the api only (GOU-2248): ui restarted at each release and shared its scheduler with
 * the sitemaps. The pass runs on its own thread; {@code open-data-config.generation-enabled} gates it.
 */
@Component
public class OpenDataGenerationScheduler {

	private static final Logger LOGGER = LoggerFactory.getLogger(OpenDataGenerationScheduler.class);

	private final OpenDataService openDataService;

	private final OpenDataConfig openDataConfig;

	private final OpenDataManifestStore manifestStore = new OpenDataManifestStore();

	public OpenDataGenerationScheduler(OpenDataService openDataService, OpenDataConfig openDataConfig) {
		this.openDataService = openDataService;
		this.openDataConfig = openDataConfig;
	}

	/**
	 * Schedules the startup catch-up check after {@code open-data-config.startup-catch-up-delay} (GOU-2929).
	 */
	@EventListener(ApplicationReadyEvent.class)
	public void onApplicationReady() {
		if (!openDataConfig.isStartupCatchUpEnabled() || !Boolean.TRUE.equals(openDataConfig.getGenerationEnabled())) {
			return;
		}
		ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread thread = new Thread(r, "opendata-catch-up");
			thread.setDaemon(true);
			return thread;
		});
		executor.schedule(() -> {
			try {
				catchUpIfStale(Instant.now());
			} finally {
				executor.shutdown();
			}
		}, openDataConfig.getStartupCatchUpDelay().toMillis(), TimeUnit.MILLISECONDS);
	}

	/**
	 * Launches a pass when the published manifest is older than {@code open-data-config.max-age}, or absent (first
	 * installation). An unreadable manifest leaves the cron as the only rule. A running pass is never doubled.
	 *
	 * @param now current instant
	 * @return true when a pass was launched
	 */
	public boolean catchUpIfStale(Instant now) {
		if (!openDataConfig.isStartupCatchUpEnabled() || !Boolean.TRUE.equals(openDataConfig.getGenerationEnabled())) {
			return false;
		}
		File manifestFile = openDataConfig.manifestFile();
		Duration maxAge = openDataConfig.getMaxAge();
		if (manifestFile.isFile()) {
			Optional<OpenDataManifest> manifest = manifestStore.readAll(manifestFile);
			Instant generatedAt;
			try {
				generatedAt = manifest.map(OpenDataManifest::generatedAt).map(Instant::parse).orElse(null);
			} catch (DateTimeParseException e) {
				generatedAt = null;
			}
			if (generatedAt == null) {
				LOGGER.warn("Open data startup catch-up skipped: manifest {} unreadable, the cron stays the rule", manifestFile);
				return false;
			}
			if (generatedAt.plus(maxAge).isAfter(now)) {
				LOGGER.info("Open data startup catch-up not needed: last manifest {}", generatedAt);
				return false;
			}
			LOGGER.info("Open data startup catch-up: last manifest {} is older than {}", generatedAt, maxAge);
		} else {
			LOGGER.info("Open data startup catch-up: no manifest published yet");
		}
		boolean launched = openDataService.launchGeneration();
		if (launched) {
			LOGGER.info("Open data generation started by the startup catch-up");
		} else {
			LOGGER.info("Open data startup catch-up: a pass already runs, nothing launched");
		}
		return launched;
	}

	/**
	 * Starts the weekly pass, by default Saturday 20:00 Europe/Paris ({@code open-data-config.generation-cron}).
	 */
	@Scheduled(cron = "${open-data-config.generation-cron:0 0 20 * * SAT}",
			zone = "${open-data-config.generation-zone:Europe/Paris}")
	public void generateWeekly() {
		if (openDataService.launchGeneration()) {
			LOGGER.info("Weekly open data generation started");
		}
	}
}
