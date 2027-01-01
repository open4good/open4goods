package org.open4goods.api.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.FeedLineRegistryService;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.service.DataFragmentCompletionService;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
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
 * Tests {@code GET /feed/queue} (GOU-4819) on a real feed queue: the queued datasources are served by configuration
 * name, feed keys and queue date, never by their URLs, which carry API keys in their path or query (Awin, Effinity).
 */
@WebMvcTest(controllers = FeedController.class)
@ContextConfiguration(classes = { FeedController.class, FeedControllerQueueTest.QueueConfig.class })
@AutoConfigureMockMvc(addFilters = false)
class FeedControllerQueueTest {

	private static final String SECRET = "secret-key";

	/** The worker started to download the first datasource. */
	private static final CountDownLatch DOWNLOAD_STARTED = new CountDownLatch(1);

	/** Lets the download of the first datasource end. */
	private static final CountDownLatch DOWNLOAD_RELEASED = new CountDownLatch(1);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private FeedIndexingService feedIndexingService;

	@MockitoBean
	private FeedLineRegistryService feedLineRegistryService;

	@MockitoBean
	private BatchService batchService;

	@MockitoBean
	private FeedService feedService;

	@MockitoBean
	private FeedReadJournalService feedReadJournalService;

	@TestConfiguration
	static class QueueConfig {

		/**
		 * A real feed queue with one worker, whose downloads wait until the test releases them.
		 */
		@Bean
		FeedIndexingService feedIndexingService() throws IOException {
			RemoteFileCachingService downloads = mock(RemoteFileCachingService.class);
			when(downloads.downloadToTmpFile(anyString(), anyString(), any())).thenAnswer(invocation -> {
				DOWNLOAD_STARTED.countDown();
				DOWNLOAD_RELEASED.await(10, TimeUnit.SECONDS);
				return null;
			});
			FeedIndexingProperties properties = new FeedIndexingProperties();
			// One worker: the second datasource stays in the queue while the first one is read
			properties.setConcurrentFetcherTask(1);
			properties.setWorkerPauseDurationMs(10);
			return new FeedIndexingService(properties, new DataFragmentCompletionService(), (fragment, datasource) -> {
			}, downloads, Files.createTempDirectory("feed-queue-logs").toString());
		}
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	void servesTheQueuedDatasourcesByFeedKeyWithoutTheirUrls() throws Exception {
		String beingRead = "https://productdata.awin.com/datafeed/download/apikey/" + SECRET + "/fid/1/feed.csv";
		String queued = "https://api.effinity.fr/apiv3/" + SECRET + "/publisher/feed.csv?key=" + SECRET;
		try {
			feedIndexingService.start(datasource("Darty", beingRead), "Darty");
			// The worker reads the first datasource: the second one, of the same name, waits in the queue
			assertThat(DOWNLOAD_STARTED.await(10, TimeUnit.SECONDS)).isTrue();
			long before = System.currentTimeMillis();
			assertThat(feedIndexingService.start(datasource("Darty", queued), "Darty")).isTrue();

			String body = mockMvc.perform(get("/feed/queue"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.length()").value(1))
					.andExpect(jsonPath("$[0].datasourceConfigName").value("Darty"))
					.andExpect(jsonPath("$[0].feedKeys.length()").value(1))
					.andExpect(jsonPath("$[0].feedKeys[0]").value(FeedKeys.of("Darty", queued)))
					.andExpect(jsonPath("$[0].queuedAt").value(greaterThanOrEqualTo(before)))
					.andReturn().getResponse().getContentAsString();

			assertThat(body).contains("Darty | https://api.effinity.fr/<redacted> #")
					.doesNotContain(SECRET)
					.doesNotContain("apiv3")
					.doesNotContain("publisher")
					.doesNotContain("feed.csv")
					.doesNotContain("key=");
		} finally {
			feedIndexingService.destroy();
			DOWNLOAD_RELEASED.countDown();
		}
	}

	private static DataSourceProperties datasource(String configName, String url) {
		DataSourceProperties ds = new DataSourceProperties();
		ds.setName(configName);
		ds.setDatasourceConfigName(configName);
		CsvDataSourceProperties csv = new CsvDataSourceProperties();
		csv.getDatasourceUrls().add(url);
		ds.setCsvDatasource(csv);
		return ds;
	}
}
