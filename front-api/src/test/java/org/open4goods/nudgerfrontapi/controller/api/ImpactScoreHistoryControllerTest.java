package org.open4goods.nudgerfrontapi.controller.api;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.open4goods.model.impactscore.ImpactScoreHistory;
import org.open4goods.model.impactscore.ImpactScoreHistory.Cause;
import org.open4goods.model.impactscore.ImpactScoreHistory.Change;
import org.open4goods.model.impactscore.ImpactScoreHistory.Point;
import org.open4goods.services.productrepository.impactscore.ImpactScoreHistoryRepository;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * JSON of {@link ImpactScoreHistoryController}; the stored documents are checked on a real Elasticsearch by
 * {@code ImpactScoreHistoryIndexerIT} (module api).
 */
class ImpactScoreHistoryControllerTest {

    private final ImpactScoreHistoryRepository repository = mock(ImpactScoreHistoryRepository.class);
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ImpactScoreHistoryController(repository))
            .setMessageConverters(new MappingJackson2HttpMessageConverter()).build();

    @Test
    void givesThePointsWithTheirShareAndTheLastChange() throws Exception {
        when(repository.findByGtin(8806091548818L)).thenReturn(Optional.of(new ImpactScoreHistory("8806091548818", "tv",
                List.of(new Point("2026-12-30", 12.4, 71L, 100L, 2, "3f9a1c2e"),
                        new Point("2027-01-05", 11.8, null, null, 3, null)),
                "2027-01-05", new Change("2027-01-05", 12.4, 11.8, Cause.NEW_VERSION, 3))));

        mockMvc.perform(get("/products/8806091548818/impact-score-history")).andExpect(status().isOk())
                .andExpect(content().json("""
                        {"points":[
                          {"date":"2026-12-30","score":12.4,"betterThanPercent":71,"methodologyVersion":2,"scaleId":"3f9a1c2e"},
                          {"date":"2027-01-05","score":11.8,"betterThanPercent":null,"methodologyVersion":3,"scaleId":null}],
                         "noteSince":"2027-01-05",
                         "lastChange":{"date":"2027-01-05","previousScore":12.4,"score":11.8,"cause":"NEW_VERSION","methodologyVersion":3}}
                        """));
    }

    @Test
    void aProductWithoutHistoryGetsAnEmptyList() throws Exception {
        when(repository.findByGtin(1L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/products/1/impact-score-history")).andExpect(status().isOk())
                .andExpect(content().json("{\"points\":[],\"noteSince\":null,\"lastChange\":null}"));
    }
}
