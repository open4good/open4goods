package org.open4goods.api.controller.api;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.dto.GroupExpiryReport;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.FeedReadSweepService;
import org.open4goods.api.services.FeedReadSweepService.GroupSweep;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Tests {@code GET /feeds/expiry} (GOU-4803): the last sweep of each merchant by the expiry of offers by feed read.
 */
@WebMvcTest(controllers = FeedController.class)
@ContextConfiguration(classes = FeedController.class)
@AutoConfigureMockMvc(addFilters = false)
class FeedControllerExpiryTest {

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
	void servesTheLastSweepOfEachGroup() throws Exception {
		when(sweepService.report()).thenReturn(List.of(new GroupExpiryReport("manomano.fr",
				Map.of(PassIncompleteCause.RESTART, 2L),
				new GroupSweep("manomano.fr", 1_000L, Mode.DRY_RUN, 40, 38, 30, 5, 3, 4, 0, 0, 0, 6, 2, 9_000L, 120L)),
				new GroupExpiryReport("neverswept.fr", Map.of(PassIncompleteCause.NO_REFERENCE, 1L), null)));

		mockMvc.perform(get("/feeds/expiry"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].datasourceConfigName").value("manomano.fr"))
				.andExpect(jsonPath("$[0].expiredBefore").value(1_000L))
				.andExpect(jsonPath("$[0].mode").value("DRY_RUN"))
				.andExpect(jsonPath("$[0].offers").value(38))
				.andExpect(jsonPath("$[0].offersShown").value(30))
				.andExpect(jsonPath("$[0].expired").value(5))
				.andExpect(jsonPath("$[0].expiredShown").value(3))
				.andExpect(jsonPath("$[0].movedShown").value(4))
				.andExpect(jsonPath("$[0].cameBack").value(2))
				.andExpect(jsonPath("$[0].incompletePasses.RESTART").value(2))
				.andExpect(jsonPath("$[0].lastSweep").doesNotExist())
				.andExpect(jsonPath("$[1].datasourceConfigName").value("neverswept.fr"))
				.andExpect(jsonPath("$[1].incompletePasses.NO_REFERENCE").value(1))
				.andExpect(jsonPath("$[1].sweptAt").doesNotExist());
	}
}
