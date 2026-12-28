package org.open4goods.api.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.CompletionFacadeService;
import org.open4goods.api.services.DatasourcePurgeService;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.prompt.service.BatchPromptService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * {@code POST /batch/{vertical}}: runs the batch of a known vertical, and answers 404 for an unknown one instead of
 * failing with a 500 on a null configuration (GOU-2280). With {@code POST /batch}, a single batch runs at a time: the
 * second one gets a 409 (GOU-5091).
 */
@ExtendWith(MockitoExtension.class)
class BatchControllerBatchVerticalTest {

	@Mock
	private BatchService batchService;

	@Mock
	private AggregationFacadeService aggregationFacadeService;

	@Mock
	private VerticalsConfigService verticalsConfigService;

	@Mock
	private BatchPromptService batchPromptService;

	@Mock
	private DatasourcePurgeService datasourcePurgeService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = mockMvc(batchService);
	}

	private MockMvc mockMvc(BatchService service) {
		BatchController controller = new BatchController(service, aggregationFacadeService,
				verticalsConfigService, batchPromptService, datasourcePurgeService);
		return MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ApiExceptionHandler()).build();
	}

	@Test
	void knownVerticalIsBatched() throws Exception {
		VerticalConfig washingMachine = new VerticalConfig();
		washingMachine.setId("washing-machine");
		when(verticalsConfigService.getConfigById("washing-machine")).thenReturn(washingMachine);

		mockMvc.perform(post("/batch/washing-machine")).andExpect(status().isOk());

		verify(batchService).batch(washingMachine);
	}

	@Test
	void unknownVerticalIsNotFound() throws Exception {
		mockMvc.perform(post("/batch/unknown-vertical")).andExpect(status().isNotFound());

		verifyNoInteractions(batchService);
	}

	@ParameterizedTest
	@CsvSource({
			"/batch, /batch, full batch",
			"/batch, /batch/tv, full batch",
			"/batch/tv, /batch, batch of vertical tv",
			"/batch/tv, /batch/oven, batch of vertical tv" })
	void aSecondBatchIsRefusedWhileTheFirstRuns(String first, String second, String running) throws Exception {
		VerticalConfig tv = vertical("tv");
		VerticalConfig oven = vertical("oven");
		lenient().when(verticalsConfigService.getConfigById("tv")).thenReturn(tv);
		lenient().when(verticalsConfigService.getConfigById("oven")).thenReturn(oven);
		lenient().when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(tv));
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch end = new CountDownLatch(1);
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.countItemsByVertical("tv")).thenAnswer(call -> {
			started.countDown();
			assertThat(end.await(30, TimeUnit.SECONDS)).isTrue();
			return 0L;
		});
		MockMvc api = mockMvc(new BatchService(aggregationFacadeService, mock(CompletionFacadeService.class),
				verticalsConfigService, repository, null, null, null, null, new ApiProperties()));

		try (ExecutorService request = Executors.newSingleThreadExecutor()) {
			try {
				Future<Integer> firstStatus = request
						.submit(() -> api.perform(post(first)).andReturn().getResponse().getStatus());
				assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();

				api.perform(post(second)).andExpect(status().isConflict())
						.andExpect(jsonPath("$.detail").value("A batch is already running: " + running));

				end.countDown();
				assertThat(firstStatus.get(30, TimeUnit.SECONDS)).isEqualTo(200);
			} finally {
				end.countDown();
			}
		}
		// The first one went to its last step, once; the place is free again
		verify(repository).reconcileVerticalIndex("tv");
		api.perform(post(first)).andExpect(status().isOk());
		verify(repository, times(2)).reconcileVerticalIndex("tv");
	}

	private static VerticalConfig vertical(String id) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(id);
		return vertical;
	}
}
