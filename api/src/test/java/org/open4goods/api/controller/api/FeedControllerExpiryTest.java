package org.open4goods.api.controller.api;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.FeedReadSweepService;
import org.open4goods.api.services.FeedReadSweepService.FeedSweep;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Tests {@code GET /feeds/expiry} (GOU-4803): the last sweep of each feed by the expiry of offers by feed read.
 */
@WebMvcTest(controllers = FeedController.class)
@ContextConfiguration(classes = FeedController.class)
@AutoConfigureMockMvc(addFilters = false)
class FeedControllerExpiryTest {

	private static final String KEY = FeedKeys.of("darty.yml", "https://feeds.example.org/darty.csv?key=secret");

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private FeedReadSweepService sweepService;

	@MockitoBean
	private FeedReadJournalService journal;

	@MockitoBean
	private BatchService batchService;

	@MockitoBean
	private FeedIndexingService feedIndexingService;

	@MockitoBean
	private FeedService feedService;

	@Test
	@WithMockUser(roles = "ADMIN")
	void servesTheLastSweepOfEachFeed() throws Exception {
		when(sweepService.lastSweeps()).thenReturn(
				List.of(new FeedSweep(KEY, 1_000L, Mode.DRY_RUN, 40, 38, 30, 5, 3, 0, 0, 0, 6, 2, 9_000L, 120L)));

		mockMvc.perform(get("/feeds/expiry"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].feedKey").value(KEY))
				.andExpect(jsonPath("$[0].readStartedAt").value(1_000L))
				.andExpect(jsonPath("$[0].mode").value("DRY_RUN"))
				.andExpect(jsonPath("$[0].offers").value(38))
				.andExpect(jsonPath("$[0].offersShown").value(30))
				.andExpect(jsonPath("$[0].expired").value(5))
				.andExpect(jsonPath("$[0].expiredShown").value(3))
				.andExpect(jsonPath("$[0].cameBack").value(2));
	}
}
