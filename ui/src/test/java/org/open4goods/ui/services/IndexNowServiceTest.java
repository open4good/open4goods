package org.open4goods.ui.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.ui.config.properties.IndexNowProperties;
import org.open4goods.ui.config.yml.UiConfig;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.JsonNode;

/**
 * The protocol and the pending file of {@link IndexNowService}, against a local HTTP server.
 * {@link SitemapGenerationServiceTest} covers its use by the generation: disabled, other sites, restart.
 */
@ExtendWith(OutputCaptureExtension.class)
class IndexNowServiceTest {

	private static final String SITE = "https://nudger.fr/";

	@TempDir
	Path rootFolder;

	private final IndexNowProperties properties = new IndexNowProperties();
	private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
	private UiConfig uiConfig;
	private Path pendingFile;
	private StubIndexNow indexNow;
	private IndexNowService service;

	@BeforeEach
	void setUp() throws IOException {
		uiConfig = new UiConfig();
		uiConfig.setRootFolder(rootFolder.toString());
		pendingFile = Files.createDirectories(uiConfig.sitemapStateFolder().toPath()).resolve("indexnow-pending.txt");
		properties.setEnabled(true);
		indexNow = new StubIndexNow();
		service = indexNow.service(properties, uiConfig, meterRegistry, Duration.ofSeconds(20));
	}

	@AfterEach
	void tearDown() {
		indexNow.close();
	}

	@Test
	void sendsTheProtocolOfTheReleaseScript() throws Exception {
		for (int status : List.of(200, 202)) {
			indexNow.answer(status);
			enqueue(urls(status, 2));
			service.send(SITE);
			assertThat(pendingFile).doesNotExist();
			assertThat(requests("urls", status)).isEqualTo(1);
		}

		assertThat(indexNow.requests()).containsExactly("key", "urls POST application/json; charset=utf-8", "key",
				"urls POST application/json; charset=utf-8");
		JsonNode body = indexNow.bodies().getFirst();
		assertThat(body.propertyNames()).containsExactlyInAnyOrder("host", "key", "keyLocation", "urlList");
		assertThat(body.get("host").asString()).isEqualTo("nudger.fr");
		// The key of the release script, whose public file is in the frontend
		String key = body.get("key").asString();
		assertThat(Path.of("../frontend/app/public", key + ".txt")).hasContent(key);
		assertThat(Files.readString(Path.of("../frontend/scripts/indexnow.mjs")))
				.contains("INDEXNOW_KEY = '" + key + "'", "ENDPOINT = '" + IndexNowService.ENDPOINT + "'");
		assertThat(body.get("keyLocation").asString()).isEqualTo("https://nudger.fr/" + key + ".txt");
		assertThat(meterRegistry.get("indexnow.urls.sent").counter().count()).isEqualTo(4);
		assertThat(pending()).isZero();
	}

	@Test
	void nothingPendingCallsNobody() {
		enqueue(List.of());
		service.send(SITE);

		assertThat(indexNow.requests()).isEmpty();
		assertThat(pendingFile).doesNotExist();
	}

	@Test
	void sendsBatchesAndKeepsTheRefusedOnesOnly() throws Exception {
		properties.setMaxUrls(30_000);
		List<String> urls = urls(0, 20_001);
		enqueue(urls);
		indexNow.answer(200, 429);

		service.send(SITE);
		// The third batch is not tried after a refusal
		assertThat(indexNow.sent()).containsExactly(urls.subList(0, 10_000), urls.subList(10_000, 20_000));
		assertThat(Files.readAllLines(pendingFile)).isEqualTo(urls.subList(10_000, 20_001));
		assertThat(pending()).isEqualTo(10_001);
		assertThat(meterRegistry.get("indexnow.urls.sent").counter().count()).isEqualTo(10_000);

		indexNow.answer(200);
		service.send(SITE);
		assertThat(indexNow.accepted()).containsExactly(urls.subList(0, 10_000), urls.subList(10_000, 20_000),
				urls.subList(20_000, 20_001));
		assertThat(pendingFile).doesNotExist();
	}

	@Test
	void aRefusalKeepsTheUrlsPending() {
		for (int status : List.of(429, 500, 503, 403)) {
			indexNow.answer(status);
			enqueue(urls(0, 2));
			service.send(SITE);
			assertThat(pendingFile).hasContent(String.join("\n", urls(0, 2)));
			assertThat(requests("urls", status)).isEqualTo(1);
		}
		assertThat(meterRegistry.get("indexnow.urls.sent").counter().count()).isZero();

		// The next generation adds a URL and finds another one again
		indexNow.answer(200);
		enqueue(urls(1, 2));
		service.send(SITE);
		assertThat(indexNow.accepted()).containsExactly(urls(0, 3));
		assertThat(pendingFile).doesNotExist();
	}

	@Test
	void sendsNothingWithoutTheKeyFile() {
		enqueue(urls(0, 2));
		indexNow.answerKey(404, "Not found");
		service.send(SITE);
		indexNow.answerKey(200, "<html>an error page</html>");
		service.send(SITE);

		assertThat(indexNow.requests()).containsExactly("key", "key");
		assertThat(requests("key", 404)).isEqualTo(1);
		assertThat(pending()).isEqualTo(2);

		indexNow.answerKey(200, IndexNowService.KEY);
		service.send(SITE);
		assertThat(indexNow.accepted()).containsExactly(urls(0, 2));
	}

	@Test
	void theLimitCountsThePendingUrlsAndSendsNothingAboveIt(CapturedOutput output) throws Exception {
		assertThat(new IndexNowProperties().getMaxUrls()).isEqualTo(5000);
		properties.setMaxUrls(3);
		indexNow.answer(503);
		enqueue(urls(0, 3));
		service.send(SITE);
		assertThat(indexNow.requests()).containsExactly("key", "urls POST application/json; charset=utf-8");
		assertThat(output).doesNotContain("ERROR");

		enqueue(urls(3, 1));
		indexNow.answer(200);
		service.send(SITE);
		assertThat(indexNow.requests()).hasSize(2);
		assertThat(Files.readAllLines(pendingFile)).isEqualTo(urls(0, 4));
		assertThat(output).contains("ERROR").contains("4 product URLs pending, more than indexnow.max-urls (3)");

		// Way out 1: raise the limit
		properties.setMaxUrls(4);
		service.send(SITE);
		assertThat(indexNow.accepted()).containsExactly(urls(0, 4));

		// Way out 2: delete the file, without a restart
		enqueue(urls(0, 5));
		service.send(SITE);
		Files.delete(pendingFile);
		enqueue(urls(9, 1));
		service.send(SITE);
		assertThat(indexNow.accepted()).containsExactly(urls(0, 4), urls(9, 1));
	}

	@Test
	void aStalledOrUnreachableServerIsAFailureLikeAnyOther() {
		service = indexNow.service(properties, uiConfig, meterRegistry, Duration.ofSeconds(2));
		enqueue(urls(0, 1));
		indexNow.stall();
		service.send(SITE);
		assertThat(indexNow.sent()).hasSize(1);
		assertThat(meterRegistry.get("indexnow.requests").tags("target", "urls", "status", "none").counter().count())
				.isEqualTo(1);

		indexNow.close();
		service.send(SITE);
		assertThat(meterRegistry.get("indexnow.requests").tags("target", "key", "status", "none").counter().count())
				.isEqualTo(1);
		assertThat(pendingFile).hasContent(urls(0, 1).getFirst());
	}

	@Test
	void anUnreadablePendingFileBreaksNothing(CapturedOutput output) throws Exception {
		Files.createDirectory(pendingFile);

		enqueue(urls(0, 1));
		service.send(SITE);

		assertThat(indexNow.requests()).isEmpty();
		assertThat(output).contains("ERROR").contains("could not be written");
	}

	@Test
	void isDisabledByDefaultAndBoundByName() {
		assertThat(new IndexNowProperties().isEnabled()).isFalse();

		IndexNowProperties bound = new Binder(new MapConfigurationPropertySource(
				Map.of("indexnow.enabled", "true", "indexnow.max-urls", "12000")))
						.bind("indexnow", Bindable.ofInstance(new IndexNowProperties())).get();
		assertThat(bound.isEnabled()).isTrue();
		assertThat(bound.getMaxUrls()).isEqualTo(12_000);
	}

	private void enqueue(List<String> urls) {
		service.enqueue(SITE, new SitemapGenerationChanges("fr", urls, List.of(), List.of()));
	}

	private static List<String> urls(int from, int count) {
		return IntStream.range(from, from + count).mapToObj(i -> SITE + "televiseurs/" + i + "-tv").toList();
	}

	private double pending() {
		return meterRegistry.get("indexnow.urls.pending").gauge().value();
	}

	private double requests(String target, int status) {
		return meterRegistry.get("indexnow.requests").tags("target", target, "status", String.valueOf(status)).counter()
				.count();
	}
}
