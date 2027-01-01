package org.open4goods.api.controller.api;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.dto.GroupExpiryReport;
import org.open4goods.api.dto.LineRegistryPassReport;
import org.open4goods.api.dto.LineRegistryPassReport.ColumnChange;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.FeedLineRegistryService;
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
 * Tests {@code GET /feeds/expiry} (GOU-4803): the last sweep of each merchant by the expiry of offers by feed read; and
 * the measures of the feed line registry (GOU-5704), {@code GET} and {@code DELETE /feeds/line-registry}.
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
	private FeedLineRegistryService feedLineRegistryService;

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

	@Test
	@WithMockUser(roles = "ADMIN")
	void servesTheLastRunsOfTheLineRegistry() throws Exception {
		when(feedLineRegistryService.reports()).thenReturn(Map.of("darty.com.yml", List.of(new LineRegistryPassReport(
				"darty.com.yml", "darty.com", 1_000L, "PASS_COMPLETE", 2_000L, false, null, 7, 2, 3, 1, 90, 80, 70, 15,
				5, 4, 4, 0, 81, 60L, 55L, 6, 13, 2, 3, 6, 1, 40, 9, List.of(new ColumnChange("price", 8)), 4L, 5, 2L, 1,
				0L, 14, 3L, 1, 0L, 0.5, 0.4286, 12, 3, 40, 1_968L, null, null, null))));

		mockMvc.perform(get("/feeds/line-registry"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$['darty.com.yml'][0].kind").value("PASS_COMPLETE"))
				.andExpect(jsonPath("$['darty.com.yml'][0].identical").value(70))
				.andExpect(jsonPath("$['darty.com.yml'][0].changed").value(15))
				.andExpect(jsonPath("$['darty.com.yml'][0].filesNotReimported").value(2))
				.andExpect(jsonPath("$['darty.com.yml'][0].identicalInCategory").value(55))
				.andExpect(jsonPath("$['darty.com.yml'][0].multiLinePartlyChanged").value(2))
				.andExpect(jsonPath("$['darty.com.yml'][0].changedColumns[0].column").value("price"))
				.andExpect(jsonPath("$['darty.com.yml'][0].volatileOnly").value(5))
				.andExpect(jsonPath("$['darty.com.yml'][0].awinImageFeedIdOnly").value(1))
				.andExpect(jsonPath("$['darty.com.yml'][0].multiLineChangedLines").value(1))
				.andExpect(jsonPath("$['darty.com.yml'][0].volatileShareInCategory").value(0.5))
				.andExpect(jsonPath("$['darty.com.yml'][0].volatileShareOutOfCategory").value(0.4286))
				.andExpect(jsonPath("$['darty.com.yml'][0].stateBytes").value(1_968));
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	void resetsTheLineRegistryOfOneGroup() throws Exception {
		when(feedLineRegistryService.reset("darty.com.yml")).thenReturn(true);

		mockMvc.perform(delete("/feeds/line-registry/darty.com.yml"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$").value(true));
		mockMvc.perform(delete("/feeds/line-registry/other.yml"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$").value(false));
	}
}
