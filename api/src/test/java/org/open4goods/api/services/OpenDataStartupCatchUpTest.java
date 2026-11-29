package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.services.opendata.config.OpenDataConfig;
import org.open4goods.services.opendata.service.OpenDataService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Startup catch-up of a weekly open data pass lost to a restart (GOU-2929).
 */
class OpenDataStartupCatchUpTest {

	private static final Instant NOW = Instant.parse("2026-11-29T00:43:00Z");

	@TempDir
	Path root;

	private final OpenDataService service = mock(OpenDataService.class);
	private OpenDataConfig config;
	private OpenDataGenerationScheduler scheduler;
	private ListAppender<ILoggingEvent> logs;

	@BeforeEach
	void setUp() throws Exception {
		config = new OpenDataConfig();
		config.setGenerationEnabled(true);
		config.setRootFolder(root.toString());
		Files.createDirectories(config.openDataDirectory());
		scheduler = new OpenDataGenerationScheduler(service, config);
		logs = new ListAppender<>();
		logs.start();
		Logger logger = (Logger) LoggerFactory.getLogger(OpenDataGenerationScheduler.class);
		logger.setLevel(Level.INFO);
		logger.addAppender(logs);
	}

	@AfterEach
	void tearDown() {
		((Logger) LoggerFactory.getLogger(OpenDataGenerationScheduler.class)).detachAppender(logs);
	}

	private void manifest(String content) throws Exception {
		Files.writeString(config.manifestFile().toPath(), content);
	}

	private static String manifestAt(Instant at) {
		return "{\"schemaVersion\":1,\"generatedAt\":\"" + at + "\",\"license\":\"ODbL-1.0\",\"datasets\":[]}";
	}

	@Test
	void recentManifestLaunchesNothing() throws Exception {
		manifest(manifestAt(NOW.minus(Duration.ofDays(2))));

		assertThat(scheduler.catchUpIfStale(NOW)).isFalse();
		verify(service, never()).launchGeneration();
	}

	@Test
	void eightDayOldManifestLaunchesAPass() throws Exception {
		manifest(manifestAt(NOW.minus(Duration.ofDays(8))));
		when(service.launchGeneration()).thenReturn(true);

		assertThat(scheduler.catchUpIfStale(NOW)).isTrue();
		verify(service).launchGeneration();
		assertThat(logs.list).anyMatch(e -> e.getLevel() == Level.INFO && e.getFormattedMessage().contains("startup catch-up"));
	}

	@Test
	void missingManifestLaunchesAPass() {
		when(service.launchGeneration()).thenReturn(true);

		assertThat(scheduler.catchUpIfStale(NOW)).isTrue();
	}

	@Test
	void runningPassIsNotDoubled() throws Exception {
		manifest(manifestAt(NOW.minus(Duration.ofDays(8))));
		when(service.launchGeneration()).thenReturn(false);

		assertThat(scheduler.catchUpIfStale(NOW)).isFalse();
	}

	@Test
	void disabledOptionDoesNothing() throws Exception {
		manifest(manifestAt(NOW.minus(Duration.ofDays(8))));
		config.setStartupCatchUpEnabled(false);

		assertThat(scheduler.catchUpIfStale(NOW)).isFalse();
		verify(service, never()).launchGeneration();
	}

	@Test
	void unreadableManifestWarnsAndLaunchesNothing() throws Exception {
		manifest("{not json");

		assertThat(scheduler.catchUpIfStale(NOW)).isFalse();
		verify(service, never()).launchGeneration();
		assertThat(logs.list).anyMatch(e -> e.getLevel() == Level.WARN);
	}
}
