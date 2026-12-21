package org.open4goods.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;

/**
 * GOU-4811: the container shared by the JVM and the emptying of the cluster between test classes, on a real
 * Elasticsearch. Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl test-support -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false}.
 */
@SharedElasticsearch
class SharedElasticsearchIT {

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	@Test
	void theContainerIsStartedOnceWithTheProductionImage() {
		ElasticsearchContainer container = SharedElasticsearchContainer.container();

		assertThat(container.isRunning()).isTrue();
		assertThat(SharedElasticsearchContainer.container()).isSameAs(container);
		assertThat(container.getDockerImageName()).isEqualTo("docker.elastic.co/elasticsearch/elasticsearch:9.5.1");
		assertThat(container.getEnvMap()).containsEntry("xpack.security.enabled", "false")
				.containsEntry("discovery.type", "single-node");
	}

	@Test
	void deleteIndicesRemovesOpenClosedAndHiddenIndicesWithTheirAliases() throws Exception {
		send("PUT", "/products-it", "{\"aliases\":{\"products-verticals-it\":{}}}");
		send("PUT", "/closed-it", "{}");
		send("POST", "/closed-it/_close", "");
		send("PUT", "/hidden-it", "{\"settings\":{\"index.hidden\":true}}");
		assertThat(SharedElasticsearchContainer.userIndices()).contains("products-it", "closed-it", "hidden-it");

		SharedElasticsearchContainer.deleteIndices();

		assertThat(SharedElasticsearchContainer.userIndices()).isEmpty();
		assertThat(status("GET", "/_alias/products-verticals-it")).isEqualTo(404);
	}

	/** Elasticsearch answers 400 to a request line over 4 KB ({@code http.max_initial_line_length}) */
	@Test
	void deleteIndicesRemovesMoreIndicesThanOneRequestLineCanName() throws Exception {
		List<String> names = IntStream.range(0, 25).mapToObj(i -> "products-v-" + "x".repeat(200) + "-" + i).toList();
		assertThat(String.join(",", names).length()).isGreaterThan(4096);
		for (String name : names) {
			send("PUT", "/" + name, "{\"settings\":{\"index.number_of_replicas\":0}}");
		}
		assertThat(SharedElasticsearchContainer.userIndices()).containsAll(names);

		SharedElasticsearchContainer.deleteIndices();

		assertThat(SharedElasticsearchContainer.userIndices()).isEmpty();
	}

	@Test
	void deleteIndicesKeepsTheIndicesWhoseNameStartsWithADot() throws Exception {
		send("PUT", "/.open4goods-kept-it", "{\"settings\":{\"index.hidden\":true}}");
		try {
			SharedElasticsearchContainer.deleteIndices();

			assertThat(status("HEAD", "/.open4goods-kept-it")).isEqualTo(200);
		} finally {
			send("DELETE", "/.open4goods-kept-it", "");
		}
	}

	@Test
	void theExtensionEmptiesTheClusterBeforeATopLevelClassOnly() throws Exception {
		send("PUT", "/left-by-a-previous-class-it", "{}");

		new SharedElasticsearchExtension().beforeAll(context(NestedClass.class));
		assertThat(SharedElasticsearchContainer.userIndices()).contains("left-by-a-previous-class-it");

		new SharedElasticsearchExtension().beforeAll(context(SharedElasticsearchIT.class));
		assertThat(SharedElasticsearchContainer.userIndices()).isEmpty();
	}

	/** A nested class shares the data of its enclosing class: the cluster is not emptied before it */
	@Nested
	class NestedClass {
	}

	private static ExtensionContext context(Class<?> testClass) {
		ExtensionContext context = mock(ExtensionContext.class);
		when(context.getRequiredTestClass()).thenAnswer(invocation -> testClass);
		return context;
	}

	private static void send(String method, String path, String json) throws IOException, InterruptedException {
		HttpResponse<String> response = HTTP.send(request(method, path, json), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).as(method + " " + path + ": " + response.body()).isEqualTo(200);
	}

	private static int status(String method, String path) throws IOException, InterruptedException {
		return HTTP.send(request(method, path, ""), HttpResponse.BodyHandlers.discarding()).statusCode();
	}

	private static HttpRequest request(String method, String path, String json) {
		return HttpRequest.newBuilder(URI.create("http://" + SharedElasticsearchContainer.httpHostAddress() + path))
				.header("Content-Type", "application/json")
				.method(method, json.isEmpty() ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json))
				.build();
	}
}
