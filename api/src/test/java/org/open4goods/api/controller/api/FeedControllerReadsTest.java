package org.open4goods.api.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.FeedLineRegistryService;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Tests {@code GET /feeds/reads} (GOU-4801): the feed read journal, the gap between the two last OK reads of each
 * feed and its maximum, without any feed URL.
 */
@WebMvcTest(controllers = FeedController.class)
@ContextConfiguration(classes = { FeedController.class, FeedControllerReadsTest.JournalConfig.class })
@AutoConfigureMockMvc(addFilters = false)
class FeedControllerReadsTest {

	private static final String SECRET = "secret-key";

	private static final String URL = "https://api.effinity.fr/apiv3/" + SECRET + "/publisher/feed.csv";

	private static final long HOUR = 3_600_000L;

	private static final Instant NOW = Instant.parse("2026-12-21T08:00:00Z");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private FeedReadJournalService journal;

	@MockitoBean
	private FeedLineRegistryService feedLineRegistryService;

	@MockitoBean
	private BatchService batchService;

	@MockitoBean
	private FeedIndexingService feedIndexingService;

	@MockitoBean
	private FeedService feedService;

	@TestConfiguration
	static class JournalConfig {

		@Bean
		FeedReadJournalService feedReadJournalService() throws IOException {
			Path file = Files.createTempDirectory("feed-read-journal").resolve("journal.json");
			return new FeedReadJournalService(file, Clock.fixed(NOW, ZoneOffset.UTC));
		}
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	void servesTheJournalWithTheGapsBetweenOkReadsAndNoFeedUrl() throws Exception {
		String key = FeedKeys.of("boulanger.yml", URL);
		journal.readStarted(key, "boulanger.yml", 1 * HOUR, null, null);
		journal.readEnded(key, 1 * HOUR, FeedReadOutcome.OK, 12, 10, null);
		journal.readStarted(key, "boulanger.yml", 27 * HOUR, null, null);
		journal.readEnded(key, 27 * HOUR, FeedReadOutcome.OK, 12, 11, null);
		journal.readStarted(key, "boulanger.yml", 50 * HOUR, null, null);

		String body = mockMvc.perform(get("/feeds/reads"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.maxOkGapMs").value(26 * HOUR))
				.andExpect(jsonPath("$.maxOkGapFeedKey").value(key))
				.andExpect(jsonPath("$.feeds[0].feedKey").value(key))
				.andExpect(jsonPath("$.feeds[0].datasourceConfigName").value("boulanger.yml"))
				.andExpect(jsonPath("$.feeds[0].lastRead.startedAt").value(50 * HOUR))
				.andExpect(jsonPath("$.feeds[0].lastRead.outcome").doesNotExist())
				.andExpect(jsonPath("$.feeds[0].okReads.length()").value(2))
				.andExpect(jsonPath("$.feeds[0].okReads[0].outcome").value("OK"))
				.andExpect(jsonPath("$.feeds[0].okReads[0].offersIndexed").value(11))
				.andExpect(jsonPath("$.feeds[0].okGapMs").value(26 * HOUR))
				.andExpect(jsonPath("$.feeds[0].maxOkGapMs").value(26 * HOUR))
				.andExpect(jsonPath("$.feeds[0].lastOkAgeMs").value(NOW.toEpochMilli() - 27 * HOUR))
				.andExpect(jsonPath("$.maxLastOkAgeMs").value(NOW.toEpochMilli() - 27 * HOUR))
				.andExpect(jsonPath("$.maxLastOkAgeFeedKey").value(key))
				.andReturn().getResponse().getContentAsString();

		assertThat(body).contains("https://api.effinity.fr/<redacted> #").doesNotContain(SECRET).doesNotContain("apiv3");
	}

	/** GOU-4803: no sweep by feed read in off, the route answers an empty list. */
	@Test
	@WithMockUser(roles = "ADMIN")
	void servesNoSweepInOff() throws Exception {
		mockMvc.perform(get("/feeds/expiry")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
	}
}
