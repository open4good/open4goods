package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.backfill.BackfillEngine;
import org.open4goods.api.services.backfill.BackfillOptions;
import org.open4goods.api.services.backfill.BackfillReport;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.Resource;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-4567 against a real Elasticsearch, on the real products mapping: the backfill writes the verdict of each image and
 * nothing else, the reader gets it back, and a second run writes nothing.
 *
 * <p>Run by failsafe (profile {@code it}): {@code mvn -Pit verify -pl api -Dit.test=AddedTextBackfillIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (Docker required).
 */
@Testcontainers
class AddedTextBackfillIT {

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	private static final String INDEX = Product.DEFAULT_REPO;

	static ElasticsearchClient client;
	static ElasticsearchOperations operations;

	@TempDir
	Path tmp;

	private ResourceService resources;

	@BeforeAll
	static void connect() {
		ClientConfiguration clientConfiguration = ClientConfiguration.builder()
				.connectedTo(ELASTICSEARCH.getHttpHostAddress())
				.build();
		client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		operations = new ElasticsearchTemplate(client, converter);
	}

	@BeforeEach
	void createIndex() throws IOException {
		resources = new ResourceService(tmp.toString());
		IndexOperations productOperations = operations.indexOps(Product.class);
		productOperations.create(productOperations.createSettings(), productOperations.createMapping());
		index("1", "tv", 2, List.of(image("banner", 1), image("clean", 2)));
		index("2", "oven", 2, List.of(image("banner", 1)));
		index("3", "tv", 0, List.of(image("banner", 1)));
		client.indices().refresh(r -> r.index(INDEX));
	}

	@AfterEach
	void deleteIndex() throws IOException {
		client.indices().delete(r -> r.index(INDEX).ignoreUnavailable(true));
	}

	@Test
	void writesTheVerdictsAndNothingElseThenNothingMore() throws Exception {
		Map<String, Object> before = source("1");

		BackfillReport dryRun = run(true);
		assertThat(dryRun.scannedProducts()).as("tv products with offers").isEqualTo(1);
		assertThat(dryRun.labelCounts()).isEqualTo(Map.of("toAnalyse", 2L));
		assertThat(source("1")).isEqualTo(before);

		BackfillReport report = run(false);
		assertThat(report.writtenProducts()).isEqualTo(1);
		assertThat(report.labelCounts()).isEqualTo(Map.of("addedText=true", 1L, "addedText=false", 1L));
		assertThat(verdict("1", "banner")).isEqualTo(true);
		assertThat(verdict("1", "clean")).isEqualTo(false);
		assertThat(withoutVerdicts(source("1"))).isEqualTo(before);
		assertThat(source("2").toString() + source("3")).doesNotContain("addedText");

		Product read = operations.get("1", Product.class);
		assertThat(read.getResources()).extracting(Resource::getCacheKey, r -> r.getImageInfo().getAddedText())
				.containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("banner", true),
						org.assertj.core.groups.Tuple.tuple("clean", false));

		client.indices().refresh(r -> r.index(INDEX));
		assertThat(run(false).matchedProducts()).isZero();
	}

	private BackfillReport run(boolean dryRun) throws Exception {
		AddedTextDetector detector = mock(AddedTextDetector.class);
		when(detector.isEnabled()).thenReturn(true);
		when(detector.detect(any(), any())).thenAnswer(i -> i.<File>getArgument(0).getName().equals("banner"));
		return new BackfillEngine(client, INDEX, Duration.ofMinutes(1)).run(
				new AddedTextBackfillOperation(detector, resources, List.of("tv"), dryRun, 2),
				new BackfillOptions(dryRun, 10, 0, false), null, null, () -> false, r -> { });
	}

	private Map<String, Object> image(String cacheKey, int group) throws IOException {
		Resource resource = new Resource();
		resource.setCacheKey(cacheKey);
		Files.writeString(resources.getCacheFile(resource).toPath(), cacheKey);
		return Map.of("cacheKey", cacheKey, "url", "https://example.test/" + cacheKey, "resourceType", "IMAGE",
				"processed", true, "evicted", false, "group", group, "imageInfo", Map.of("width", 800, "height", 600));
	}

	private static void index(String id, String vertical, int offersCount, List<Map<String, Object>> images)
			throws IOException {
		client.index(r -> r.index(INDEX).id(id).document(Map.of("id", Long.valueOf(id), "vertical", vertical,
				"offersCount", offersCount, "coverImagePath", "/images/cover.webp", "resources", images)));
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static Map<String, Object> source(String id) throws IOException {
		Map source = client.get(r -> r.index(INDEX).id(id), Map.class).source();
		return (Map<String, Object>) source;
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> images(Map<String, Object> source) {
		return (List<Map<String, Object>>) source.get("resources");
	}

	private static Object verdict(String id, String cacheKey) throws IOException {
		return images(source(id)).stream().filter(r -> cacheKey.equals(r.get("cacheKey"))).findFirst()
				.map(r -> ((Map<?, ?>) r.get("imageInfo")).get("addedText")).orElseThrow();
	}

	private static Map<String, Object> withoutVerdicts(Map<String, Object> source) {
		images(source).forEach(r -> ((Map<?, ?>) r.get("imageInfo")).remove("addedText"));
		return source;
	}
}
