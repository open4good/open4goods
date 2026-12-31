package org.open4goods.api.services.brandsites;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.brandsites.config.yml.BrandSitesProperties;
import org.open4goods.services.brandsites.model.BrandSiteState;
import org.open4goods.services.brandsites.service.BrandHttpClient;
import org.open4goods.services.brandsites.service.BrandSiteCatalog;
import org.open4goods.services.brandsites.service.BrandSiteReader;
import org.open4goods.services.brandsites.service.BrandSiteStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;

/**
 * Runs the reading sessions of the brand sites (ADR 0028, GOU-5534) in the api, outside the batch. Sessions run one
 * by one on a single thread: one cron per enabled brand ({@code brand-sites.<brand>.cron}), plus a resume two minutes
 * after the start for a session that a stop of the api interrupted. A disabled brand is never read.
 */
@Service
public class BrandSiteSessionService implements SmartInitializingSingleton {

	private static final Logger LOGGER = LoggerFactory.getLogger(BrandSiteSessionService.class);

	/** Delay between the start of the api and the resume of an interrupted session. */
	static final Duration RESUME_DELAY = Duration.ofMinutes(2);

	/** Run state of a brand in this api. */
	public enum RunState {
		QUEUED, RUNNING
	}

	private final BrandSiteReader reader;
	private final BrandSiteStore store;
	private final BrandSiteCatalog catalog;
	private final BrandSitesProperties properties;
	private final TaskScheduler taskScheduler;
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "brand-sites");
		thread.setDaemon(true);
		return thread;
	});
	private final Map<String, RunState> states = new ConcurrentHashMap<>();

	public BrandSiteSessionService(BrandSiteCatalog catalog, BrandSitesProperties properties,
			BarcodeValidationService barcodeValidationService, TaskScheduler taskScheduler, ApiProperties apiProperties,
			BrandImageCache images) {
		this.catalog = catalog;
		this.properties = properties;
		this.taskScheduler = taskScheduler;
		this.store = new BrandSiteStore(storeFolder(apiProperties));
		// No priority reference (products with an offer) yet: the pages are read in the order of the sitemap.
		this.reader = new BrandSiteReader(catalog, store, barcodeValidationService, Clock.systemUTC(),
				BrandHttpClient.defaultHttpClient(), brand -> Set.of(), images);
	}

	/** @return the root of the store, also read by the projection ({@link BrandSiteReferenceProviders}) */
	static Path storeFolder(ApiProperties apiProperties) {
		return Path.of(apiProperties.getRootFolder(), "brand-sites");
	}

	@Override
	public void afterSingletonsInstantiated() {
		for (String brand : properties.enabledBrands()) {
			String cron = properties.brand(brand).getCron();
			taskScheduler.schedule(() -> submit(brand), new CronTrigger(cron));
			LOGGER.warn("Brand site reading of {} scheduled with cron {}", brand, cron);
			BrandSiteState state = store.state(brand);
			if (state.isInterrupted() && !state.isSuspended()) {
				taskScheduler.schedule(() -> submit(brand), Instant.now().plus(RESUME_DELAY));
				LOGGER.warn("Brand site reading of {} was interrupted: resumed in {}", brand, RESUME_DELAY);
			}
		}
	}

	/**
	 * @param brand a brand identifier
	 * @return {@code true} when the brand has a file and {@code brand-sites.<brand>.enabled} is true
	 */
	public boolean isEnabled(String brand) {
		return catalog.brands().contains(brand) && properties.brand(brand).isEnabled();
	}

	/**
	 * @param brand a brand identifier
	 * @return {@code true} when the brand has a file
	 */
	public boolean isKnown(String brand) {
		return catalog.brands().contains(brand);
	}

	/**
	 * Queues a session of an enabled brand.
	 *
	 * @param brand an enabled brand
	 * @return {@code false} when the brand is disabled, or a session of it is already queued or running
	 */
	public boolean submit(String brand) {
		if (!isEnabled(brand)) {
			LOGGER.warn("Brand site reading of {} is disabled: not queued", brand);
			return false;
		}
		if (states.putIfAbsent(brand, RunState.QUEUED) != null) {
			LOGGER.warn("Brand site reading of {} already queued or running: not queued again", brand);
			return false;
		}
		executor.submit(() -> {
			states.put(brand, RunState.RUNNING);
			try {
				reader.read(brand);
			} catch (InterruptedException e) {
				LOGGER.warn("Brand site reading of {} interrupted: the next session resumes it", brand);
				Thread.currentThread().interrupt();
			} catch (RuntimeException e) {
				LOGGER.error("Brand site reading of {} failed", brand, e);
			} finally {
				states.remove(brand);
			}
		});
		return true;
	}

	/**
	 * Enables a suspended brand again, after a person checked the site and the reader.
	 *
	 * @param brand a brand with a file
	 * @return the state after the change
	 */
	public BrandSiteState enableAgain(String brand) {
		return reader.enableAgain(brand);
	}

	/** @return every brand with a file: settings, run state, stored state and last report */
	public List<BrandStatus> statuses() {
		List<BrandStatus> statuses = new ArrayList<>();
		for (String brand : catalog.brands()) {
			statuses.add(new BrandStatus(brand, properties.brand(brand).isEnabled(), properties.brand(brand).getCron(),
					states.get(brand), store.state(brand), store.report(brand).orElse(null)));
		}
		return statuses;
	}

	/** Interrupts the running session: it stays open and the next start resumes it. */
	@PreDestroy
	void stop() {
		executor.shutdownNow();
	}

	/**
	 * Status of one brand.
	 *
	 * @param brand the brand identifier
	 * @param enabled {@code brand-sites.<brand>.enabled}
	 * @param cron {@code brand-sites.<brand>.cron}
	 * @param run QUEUED or RUNNING in this api, null when idle
	 * @param state the stored state (refusals, suspension, last session)
	 * @param lastReport the report of the last session, null before the first one
	 */
	public record BrandStatus(String brand, boolean enabled, String cron, RunState run, BrandSiteState state,
			JsonNode lastReport) {
	}
}
