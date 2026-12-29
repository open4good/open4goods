package org.open4goods.ui.services;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import org.open4goods.ui.config.properties.IndexNowProperties;
import org.open4goods.ui.config.yml.UiConfig;

import com.sun.net.httpserver.HttpServer;

import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** IndexNow and the key file of the site, served on the loopback interface: the real service is never called. */
final class StubIndexNow implements AutoCloseable {

	private final HttpServer server;
	private final CountDownLatch closed = new CountDownLatch(1);
	private final List<String> requests = new CopyOnWriteArrayList<>();
	private final List<JsonNode> bodies = new CopyOnWriteArrayList<>();
	private final List<JsonNode> accepted = new CopyOnWriteArrayList<>();
	private final Deque<Integer> statuses = new ArrayDeque<>(List.of(200));
	private volatile int keyStatus = 200;
	private volatile String keyBody = IndexNowService.KEY + "\n";
	private volatile boolean stalled;
	private volatile Runnable onUrls = () -> { };

	StubIndexNow() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/key.txt", exchange -> {
			requests.add("key");
			byte[] body = keyBody.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(keyStatus, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.createContext("/indexnow", exchange -> {
			requests.add("urls " + exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("Content-Type"));
			JsonNode body = JsonMapper.shared().readTree(exchange.getRequestBody().readAllBytes());
			bodies.add(body);
			onUrls.run();
			int status = statuses.size() > 1 ? statuses.poll() : statuses.peek();
			if (stalled) {
				// Headers, then a body that never comes
				exchange.sendResponseHeaders(status, 10);
				exchange.getResponseBody().flush();
				await();
			} else {
				if (status < 300) {
					accepted.add(body);
				}
				exchange.sendResponseHeaders(status, -1);
			}
			exchange.close();
		});
		server.start();
	}

	private void await() {
		try {
			closed.await();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	IndexNowService service(boolean enabled, UiConfig uiConfig, MeterRegistry meterRegistry) {
		IndexNowProperties properties = new IndexNowProperties();
		properties.setEnabled(enabled);
		return service(properties, uiConfig, meterRegistry, Duration.ofSeconds(20));
	}

	IndexNowService service(IndexNowProperties properties, UiConfig uiConfig, MeterRegistry meterRegistry,
			Duration timeout) {
		String origin = "http://127.0.0.1:" + server.getAddress().getPort();
		return new IndexNowService(properties, uiConfig, meterRegistry, URI.create(origin + "/indexnow"),
				URI.create(origin + "/key.txt"), timeout);
	}

	/** Statuses of the next URL requests, the last one repeated. */
	void answer(Integer... next) {
		statuses.clear();
		statuses.addAll(Arrays.asList(next));
	}

	void answerKey(int status, String body) {
		keyStatus = status;
		keyBody = body;
	}

	void stall() {
		stalled = true;
	}

	void onUrls(Runnable action) {
		onUrls = action;
	}

	/** Every request received, in order. */
	List<String> requests() {
		return requests;
	}

	List<JsonNode> bodies() {
		return bodies;
	}

	/** URL lists received, accepted or not. */
	List<List<String>> sent() {
		return urlLists(bodies);
	}

	/** URL lists answered by a success. */
	List<List<String>> accepted() {
		return urlLists(accepted);
	}

	private static List<List<String>> urlLists(List<JsonNode> bodies) {
		List<List<String>> lists = new ArrayList<>();
		for (JsonNode body : bodies) {
			List<String> urls = new ArrayList<>();
			body.get("urlList").forEach(url -> urls.add(url.asString()));
			lists.add(urls);
		}
		return lists;
	}

	@Override
	public void close() {
		closed.countDown();
		server.stop(0);
	}
}
