package org.open4goods.testsupport;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One Elasticsearch container for every integration test class of a JVM (GOU-4811), started on first use and never
 * stopped by the tests: the Testcontainers Ryuk container removes it when the JVM ends. Failsafe runs the {@code *IT}
 * classes of a module in one JVM ({@code forkCount=1}, {@code reuseForks=true}): one container per module, and one per
 * fork if a module forks several JVMs.
 * <p>
 * Same image and settings as the former per-class containers. Test classes use it through {@link SharedElasticsearch},
 * which empties the cluster before each class with {@link #deleteIndices()}.
 */
public final class SharedElasticsearchContainer {

	/** The Elasticsearch image of production, as in the former per-class containers */
	public static final DockerImageName IMAGE = DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1");

	/** The longest startup timeout of the former per-class containers */
	static final Duration STARTUP_TIMEOUT = Duration.ofMinutes(4);

	/**
	 * Longest list of index names in one DELETE: Elasticsearch refuses a request line over 4 KB
	 * ({@code http.max_initial_line_length}).
	 */
	private static final int MAX_NAMES_LENGTH = 3_000;

	private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(1);

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();

	private static ElasticsearchContainer container;

	private SharedElasticsearchContainer() {
	}

	/**
	 * @return the container, started on the first call; a failed start is tried again on the next call
	 */
	public static synchronized ElasticsearchContainer container() {
		if (container == null) {
			ElasticsearchContainer started = new ElasticsearchContainer(IMAGE)
					.withEnv("xpack.security.enabled", "false")
					.withEnv("discovery.type", "single-node")
					.withStartupTimeout(STARTUP_TIMEOUT);
			started.start();
			container = started;
		}
		return container;
	}

	/**
	 * @return {@code host:port} of the HTTP endpoint, for {@code ClientConfiguration.connectedTo}
	 */
	public static String httpHostAddress() {
		return container().getHttpHostAddress();
	}

	/**
	 * Deletes every index except those whose name starts with a dot (system and internal indices); their aliases go
	 * with them. A test class then finds the cluster as a fresh container left it. Index templates, data streams and
	 * cluster settings are kept: a class that creates any removes it in {@code @AfterAll}.
	 */
	public static void deleteIndices() {
		// Explicit names: a wildcard delete is refused by default (action.destructive_requires_name)
		StringBuilder names = new StringBuilder();
		for (String index : userIndices()) {
			String name = URLEncoder.encode(index, StandardCharsets.UTF_8);
			if (!names.isEmpty() && names.length() + 1 + name.length() > MAX_NAMES_LENGTH) {
				send(HttpRequest.newBuilder(uri("/" + names)).DELETE());
				names.setLength(0);
			}
			names.append(names.isEmpty() ? "" : ",").append(name);
		}
		if (!names.isEmpty()) {
			send(HttpRequest.newBuilder(uri("/" + names)).DELETE());
		}
	}

	/**
	 * @return the indices a test can have created: open, closed or hidden, except names starting with a dot
	 */
	static List<String> userIndices() {
		String body = send(HttpRequest.newBuilder(uri("/_cat/indices?h=index&expand_wildcards=all")).GET());
		return body.lines().map(String::strip).filter(name -> !name.isEmpty() && !name.startsWith(".")).toList();
	}

	private static URI uri(String pathAndQuery) {
		return URI.create("http://" + httpHostAddress() + pathAndQuery);
	}

	private static String send(HttpRequest.Builder request) {
		HttpRequest built = request.timeout(REQUEST_TIMEOUT).build();
		try {
			HttpResponse<String> response = HTTP.send(built, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new IllegalStateException(built.method() + " " + built.uri().getPath() + " answered "
						+ response.statusCode() + ": " + response.body());
			}
			return response.body();
		} catch (IOException e) {
			throw new IllegalStateException(built.method() + " " + built.uri().getPath() + " failed", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(built.method() + " " + built.uri().getPath() + " interrupted", e);
		}
	}
}
