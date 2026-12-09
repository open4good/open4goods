package org.open4goods.api.controller.api;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.api.services.reference.LaptopCoverageService;
import org.open4goods.api.services.reference.ReferenceProjectionService;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contract of {@code /reference-datasets/laptop-coverage} (GOU-3861): 202 when a run starts, 409 while one is going on,
 * and the state with the last report on GET.
 */
@ExtendWith(MockitoExtension.class)
class ReferenceDatasetControllerLaptopCoverageTest {

	@Mock
	private ReferenceProjectionService projectionService;

	@Mock
	private LaptopCoverageService laptopCoverageService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ReferenceDatasetController(projectionService,
				new ReferenceDatasetsProperties(Map.of()), laptopCoverageService)).build();
	}

	@Test
	void aRunStarts() throws Exception {
		when(laptopCoverageService.submit()).thenReturn(true);

		mockMvc.perform(post("/reference-datasets/laptop-coverage")).andExpect(status().isAccepted());
	}

	@Test
	void aSecondRunIsRefused() throws Exception {
		when(laptopCoverageService.submit()).thenReturn(false);

		mockMvc.perform(post("/reference-datasets/laptop-coverage")).andExpect(status().isConflict());
	}

	@Test
	void theStateIsRead() throws Exception {
		when(laptopCoverageService.status()).thenReturn(new LaptopCoverageService.Status(true, null));

		mockMvc.perform(get("/reference-datasets/laptop-coverage")).andExpect(status().isOk())
				.andExpect(jsonPath("$.running").value(true));
	}
}
