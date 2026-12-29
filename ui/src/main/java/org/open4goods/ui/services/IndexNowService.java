package org.open4goods.ui.services;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.ui.config.properties.IndexNowProperties;
import org.open4goods.ui.config.yml.UiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tells IndexNow (Bing and the other engines of the protocol, not Google) which product pages changed, entered or left
 * the sitemap (GOU-5591). Same protocol, address and key as {@code frontend/scripts/indexnow.mjs}, which sends the
 * editorial pages of a release.
 *
 * <p>The URLs go through a file, outside the folder served to the public: {@link #enqueue} adds them, {@link #send}
 * removes a batch once IndexNow accepted it. What is not accepted leaves after the next generation, once.</p>
 *
 * <p>Nothing happens, on disk or on the network, unless {@code indexnow.enabled} is true and the base URL of the
 * edition is {@value #SITE}. No failure reaches the caller.</p>
 */
public class IndexNowService {

	private static final Logger LOGGER = LoggerFactory.getLogger(IndexNowService.class);

	/** The only site whose URLs are sent. */
	static final String SITE = "https://nudger.fr";
	static final URI ENDPOINT = URI.create("https://api.indexnow.org/indexnow");
	/** Public by design: {@code frontend/app/public/<key>.txt}. Same value as in {@code indexnow.mjs}. */
	static final String KEY = "e005456ba69edaadfa3539d6b31dc10f";
	static final String KEY_LOCATION = SITE + "/" + KEY + ".txt";
	/** Most URLs the protocol accepts in a request. */
	static final int BATCH_SIZE = 10_000;
	static final String PENDING_FILE = "indexnow-pending.txt";

	/** Counter of the URLs IndexNow accepted. */
	static final String METRIC_SENT = "indexnow.urls.sent";
	/** Number of URLs waiting to be sent. */
	static final String METRIC_PENDING = "indexnow.urls.pending";
	/** Counter of the requests, tagged {@code target=key|urls} and {@code status}, {@code none} without a response. */
	static final String METRIC_REQUESTS = "indexnow.requests";

	private final IndexNowProperties properties;
	private final Path pendingFile;
	private final MeterRegistry meterRegistry;
	private final URI endpoint;
	private final URI keyFile;
	private final Duration timeout;
	private final HttpClient http;
	private final Counter sentCounter;
	private final AtomicInteger pendingCount = new AtomicInteger();
	/** Held while the pending file is read and written, never during a request. */
	private final Object fileLock = new Object();

	public IndexNowService(IndexNowProperties properties, UiConfig uiConfig, MeterRegistry meterRegistry) {
		this(properties, uiConfig, meterRegistry, ENDPOINT, URI.create(KEY_LOCATION), Duration.ofSeconds(30));
	}

	/** Build the service with the addresses it calls and the longest duration of a request (tests). */
	IndexNowService(IndexNowProperties properties, UiConfig uiConfig, MeterRegistry meterRegistry, URI endpoint,
			URI keyFile, Duration timeout) {
		this.properties = properties;
		this.pendingFile = uiConfig.sitemapStateFolder().toPath().resolve(PENDING_FILE);
		this.meterRegistry = meterRegistry;
		this.endpoint = endpoint;
		this.keyFile = keyFile;
		this.timeout = timeout;
		this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
		this.sentCounter = Counter.builder(METRIC_SENT).description("Product URLs accepted by IndexNow")
				.register(meterRegistry);
		Gauge.builder(METRIC_PENDING, pendingCount, AtomicInteger::get)
				.description("Product URLs waiting to be sent to IndexNow").register(meterRegistry);
	}

	/**
	 * Adds the URLs of a generation to the pending file. Called before the sitemap state is written: were the ui to
	 * stop in between, the next generation finds the same changes again, and a URL is pending only once.
	 *
	 * @param baseUrl base URL of the edition
	 * @param changes result of the generation of this edition
	 */
	void enqueue(String baseUrl, SitemapGenerationChanges changes) {
		if (!appliesTo(baseUrl)) {
			return;
		}
		try {
			updatePending(pending -> {
				pending.addAll(changes.changedUrls());
				pending.addAll(changes.enteredUrls());
				pending.addAll(changes.exitedUrls());
			});
		} catch (IOException | RuntimeException e) {
			LOGGER.error("IndexNow: the product URLs of this generation could not be written in {}, they will not be sent",
					pendingFile, e);
		}
	}

	/**
	 * Sends the pending URLs, batch after batch, and stops at the first refusal. Two calls never overlap.
	 *
	 * @param baseUrl base URL of an edition whose generation succeeded
	 */
	synchronized void send(String baseUrl) {
		if (!appliesTo(baseUrl)) {
			return;
		}
		try {
			List<String> urls = new ArrayList<>(updatePending(pending -> { }));
			if (urls.isEmpty()) {
				LOGGER.info("IndexNow: no product URL to send");
				return;
			}
			if (urls.size() > properties.getMaxUrls()) {
				LOGGER.error("IndexNow: {} product URLs pending, more than indexnow.max-urls ({}): nothing sent. Check why "
						+ "so many pages changed, then raise the limit or delete {}", urls.size(), properties.getMaxUrls(),
						pendingFile);
				return;
			}
			checkKeyFile();
			for (int start = 0; start < urls.size(); start += BATCH_SIZE) {
				List<String> batch = urls.subList(start, Math.min(start + BATCH_SIZE, urls.size()));
				int status = submit(batch);
				sentCounter.increment(batch.size());
				int left = updatePending(pending -> batch.forEach(pending::remove)).size();
				LOGGER.info("IndexNow: {} product URLs sent, HTTP {}, {} pending", batch.size(), status, left);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			LOGGER.warn("IndexNow: interrupted, {} product URLs pending", pendingCount.get());
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("IndexNow: {}, {} product URLs pending until the next generation", e.getMessage(),
					pendingCount.get(), e);
		}
	}

	private boolean appliesTo(String baseUrl) {
		return properties.isEnabled() && SITE.equals(StringUtils.removeEnd(baseUrl, "/"));
	}

	/** IndexNow answers 403 when it cannot read the key file: it is read first, past the caches. */
	private void checkKeyFile() throws IOException, InterruptedException {
		HttpResponse<String> response = exchange("key",
				HttpRequest.newBuilder(URI.create(keyFile + "?t=" + System.currentTimeMillis())), BodyHandlers.ofString());
		if (response.statusCode() != 200 || !KEY.equals(response.body().trim())) {
			throw new IOException("key file not served (HTTP " + response.statusCode() + ")");
		}
	}

	/** @return 200, or 202 while IndexNow validates the key: both are a success */
	private int submit(List<String> urls) throws IOException, InterruptedException {
		String body = JsonMapper.shared().writeValueAsString(Map.of("host", URI.create(SITE).getHost(), "key", KEY,
				"keyLocation", KEY_LOCATION, "urlList", urls));
		int status = exchange("urls", HttpRequest.newBuilder(endpoint)
				.header("Content-Type", "application/json; charset=utf-8").POST(BodyPublishers.ofString(body)),
				BodyHandlers.discarding()).statusCode();
		if (status != 200 && status != 202) {
			throw new IOException("URLs refused (HTTP " + status + ")");
		}
		return status;
	}

	/** Bounds the whole exchange: {@link HttpRequest#timeout()} stops at the headers, a stalled body would hang. */
	private <T> HttpResponse<T> exchange(String target, HttpRequest.Builder request, BodyHandler<T> bodyHandler)
			throws IOException, InterruptedException {
		CompletableFuture<HttpResponse<T>> exchange = http.sendAsync(request.build(), bodyHandler);
		String status = "none";
		try {
			HttpResponse<T> response = exchange.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
			status = String.valueOf(response.statusCode());
			return response;
		} catch (ExecutionException e) {
			throw new IOException("request failed (" + e.getCause() + ")", e);
		} catch (TimeoutException e) {
			throw new IOException("no complete response within " + timeout, e);
		} finally {
			exchange.cancel(true);
			meterRegistry.counter(METRIC_REQUESTS, "target", target, "status", status).increment();
		}
	}

	/**
	 * Reads the pending file, applies a change and writes the result when it differs. No file without a pending URL.
	 *
	 * @return the pending URLs after the change
	 */
	private Set<String> updatePending(Consumer<Set<String>> change) throws IOException {
		synchronized (fileLock) {
			List<String> lines = Files.exists(pendingFile) ? Files.readAllLines(pendingFile) : List.of();
			Set<String> pending = new LinkedHashSet<>(lines);
			change.accept(pending);
			if (pending.isEmpty()) {
				Files.deleteIfExists(pendingFile);
			} else if (!pending.equals(new LinkedHashSet<>(lines))) {
				SitemapGenerationService.writeAtomically(pendingFile, String.join("\n", pending) + "\n");
			}
			pendingCount.set(pending.size());
			return pending;
		}
	}
}
