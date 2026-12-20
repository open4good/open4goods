package org.open4goods.api.services.productindex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.StringReader;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.productindex.VerticalIndexManager.Action;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch._types.mapping.Property;

/**
 * Vertical index manager against a real Elasticsearch (ADR 0026, lots 2a and 3): creation with both aliases, filled
 * from the global index before its alias exists, additive mapping, idempotent restart, rebuild with atomic alias
 * switch, and nothing created for an empty list.
 * Run by failsafe: {@code mvn -Pit verify -pl api -Dit.test=VerticalIndexManagerIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class VerticalIndexManagerIT {

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	static ElasticsearchClient client;
	static ElasticsearchOperations operations;

	private final VerticalIndexMappingFactory factory = new VerticalIndexMappingFactory();
	private final List<String> copies = new ArrayList<>();
	private final VerticalIndexCopier copier = (vertical, index, since) -> copies
			.add(vertical + ">" + index + ">" + (since == null ? "all" : "since"));

	@BeforeAll
	static void connect() {
		ClientConfiguration configuration = ClientConfiguration.builder()
				.connectedTo(ELASTICSEARCH.getHttpHostAddress()).build();
		client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(configuration));
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		operations = new ElasticsearchTemplate(client, converter);
	}

	@AfterEach
	void deleteIndexes() throws IOException {
		// Wildcard deletes are refused (action.destructive_requires_name): delete by name.
		List<String> indexes = List.copyOf(verticalIndexes());
		if (!indexes.isEmpty()) {
			client.indices().delete(d -> d.index(indexes));
		}
	}

	@Test
	void emptyListCreatesNoIndex() throws IOException {
		Map<String, Action> actions = manager(List.of(), mock(VerticalsConfigService.class)).applyAll();

		assertThat(actions).isEmpty();
		assertThat(verticalIndexes()).isEmpty();
	}

	@Test
	void realTvAndLaptopIndexesAreCreatedBehindBothAliases() throws IOException {
		VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());

		Map<String, Action> actions = manager(List.of("tv", "laptop"), verticals).applyAll();

		assertThat(actions).containsExactly(Map.entry("tv", Action.CREATED), Map.entry("laptop", Action.CREATED));
		String tv = single(aliasIndexes("products-v-tv"));
		String laptop = single(aliasIndexes("products-v-laptop"));
		assertThat(tv).matches("products-v-tv-\\d+");
		assertThat(aliasIndexes(VerticalIndexManager.COMMON_ALIAS)).containsExactlyInAnyOrder(tv, laptop);
		assertThat(client.indices().getSettings(s -> s.index(tv)).get(tv).settings().index().numberOfShards())
				.isEqualTo("1");
		assertThat(scoreProperty(tv, "ECOSCORE", "value").isDouble()).isTrue();
		assertThat(scoreProperty(tv, "ECOSCORE", "ranking").isInteger()).isTrue();

		// Restart: the live mapping, as Elasticsearch returns it, equals the generated one: no rebuild.
		assertThat(manager(List.of("tv", "laptop"), verticals).applyAll())
				.containsExactly(Map.entry("tv", Action.MAPPING_UPDATED), Map.entry("laptop", Action.MAPPING_UPDATED));
		assertThat(aliasIndexes("products-v-tv")).containsExactly(tv);
	}

	@Test
	void undeclaredKeysAreKeptInSourceWithoutField() throws IOException {
		VerticalIndexManager manager = manager(List.of(), mock(VerticalsConfigService.class));
		manager.apply(vertical("it-a", attribute("WEIGHT", AttributeType.NUMERIC)));

		client.index(i -> i.index("products-v-it-a").id("1").refresh(Refresh.True).withJson(new StringReader("""
				{"id": 1, "vertical": "it-a",
				 "scores": {"ECOSCORE": {"value": 3.5, "ranking": 2, "absolute": {"count": 4}},
				            "BRAND_UNDECLARED_SCORING": {"value": 1.0}},
				 "attributes": {"indexed": {"WEIGHT": {"value": "12", "numericValue": 12.0, "name": "w"},
				                            "UNDECLARED": {"value": "x"}}}}""")));

		assertThat(client.count(c -> c.index("products-v-it-a")
				.query(q -> q.range(r -> r.number(n -> n.field("scores.ECOSCORE.value").gte(3.0))))).count())
				.isEqualTo(1);
		assertThat(client.count(c -> c.index("products-v-it-a")
				.query(q -> q.range(r -> r.number(n -> n.field("attributes.indexed.WEIGHT.numericValue").gte(10.0)))))
				.count()).isEqualTo(1);
		String index = single(aliasIndexes("products-v-it-a"));
		assertThat(scores(index)).doesNotContainKey("BRAND_UNDECLARED_SCORING");
		assertThat(indexed(index)).containsOnlyKeys("WEIGHT");
	}

	@Test
	void addedKeyIsPutOnTheLiveIndex() throws IOException {
		VerticalIndexManager manager = manager(List.of(), mock(VerticalsConfigService.class));
		assertThat(manager.apply(vertical("it-b", attribute("WEIGHT", AttributeType.TEXT)))).isEqualTo(Action.CREATED);
		String index = single(aliasIndexes("products-v-it-b"));

		AttributeConfig score = attribute("REPAIRABILITY", AttributeType.NUMERIC);
		score.setAsScore(true);
		// TEXT to NUMERIC only adds numericValue: additive too.
		Action action = manager.apply(vertical("it-b", attribute("WEIGHT", AttributeType.NUMERIC), score));

		assertThat(action).isEqualTo(Action.MAPPING_UPDATED);
		assertThat(aliasIndexes("products-v-it-b")).containsExactly(index);
		assertThat(indexed(index)).containsKeys("WEIGHT", "REPAIRABILITY");
		assertThat(indexed(index).get("WEIGHT").object().properties()).containsKey("numericValue");
		assertThat(scores(index)).containsKey("REPAIRABILITY");
		// Copied once, at creation; an additive mapping copies nothing
		assertThat(copies).containsExactly("it-b>" + index + ">all", "it-b>" + index + ">since");
	}

	@Test
	void removedKeyRebuildsTheIndexAndKeepsThePreviousOne() throws IOException {
		VerticalIndexManager manager = manager(List.of(), mock(VerticalsConfigService.class));
		manager.apply(vertical("it-c", attribute("WEIGHT", AttributeType.NUMERIC)));
		manager.apply(vertical("it-d", attribute("WEIGHT", AttributeType.NUMERIC)));
		String previous = single(aliasIndexes("products-v-it-c"));
		String other = single(aliasIndexes("products-v-it-d"));
		copies.clear();

		// NUMERIC to TEXT drops numericValue: not additive.
		Action action = manager.apply(vertical("it-c", attribute("WEIGHT", AttributeType.TEXT)));

		assertThat(action).isEqualTo(Action.REBUILT);
		String rebuilt = single(aliasIndexes("products-v-it-c"));
		assertThat(rebuilt).isNotEqualTo(previous).matches("products-v-it-c-\\d+");
		assertThat(aliasIndexes(VerticalIndexManager.COMMON_ALIAS)).containsExactlyInAnyOrder(rebuilt, other);
		assertThat(client.indices().exists(e -> e.index(previous)).value()).isTrue();
		assertThat(indexed(rebuilt).get("WEIGHT").object().properties()).doesNotContainKey("numericValue");
		assertThat(copies).containsExactly("it-c>" + rebuilt + ">all", "it-c>" + rebuilt + ">since");
	}

	@Test
	void createdIndexHoldsTheWholeVerticalBeforeItsAliasExists() throws IOException {
		IndexCoordinates global = IndexCoordinates.of(Product.DEFAULT_REPO);
		operations.indexOps(Product.class).createWithMapping();
		operations.save(List.of(product(1, "it-e", false), product(2, "it-e", true), product(3, "laptop", false)),
				global);
		operations.indexOps(global).refresh();
		VerticalIndexCopier real = new GlobalVerticalIndexCopier(new ProductRepository(operations));
		List<Boolean> aliasDuringCopy = new ArrayList<>();
		VerticalIndexCopier copier = (vertical, index, since) -> {
			aliasDuringCopy.add(operations.indexOps(IndexCoordinates.of("products-v-it-e")).exists());
			real.copy(vertical, index, since);
		};

		Action action = new VerticalIndexManager(operations, mock(VerticalsConfigService.class), factory, copier,
				List.of(), new TickingClock()).apply(vertical("it-e", attribute("WEIGHT", AttributeType.NUMERIC)));

		assertThat(action).isEqualTo(Action.CREATED);
		assertThat(aliasDuringCopy).containsExactly(false, true);
		// Every product of the vertical, the excluded one included
		assertThat(client.count(c -> c.index("products-v-it-e")).count()).isEqualTo(2);
	}

	private static Product product(long id, String vertical, boolean excluded) {
		Product product = new Product(id);
		product.setVertical(vertical);
		product.setExcluded(excluded);
		product.setLastChange(System.currentTimeMillis());
		return product;
	}

	private VerticalIndexManager manager(List<String> ids, VerticalsConfigService verticals) {
		return new VerticalIndexManager(operations, verticals, factory, copier, ids, new TickingClock());
	}

	private static VerticalConfig vertical(String id, AttributeConfig... attributes) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(id);
		vertical.setAttributesConfig(new AttributesConfig(List.of(attributes)));
		return vertical;
	}

	private static AttributeConfig attribute(String key, AttributeType type) {
		AttributeConfig config = new AttributeConfig();
		config.setKey(key);
		config.setFilteringType(type);
		return config;
	}

	private static Set<String> verticalIndexes() throws IOException {
		return client.indices().get(g -> g.index("products-v-*").allowNoIndices(true)).indices().keySet();
	}

	private static Set<String> aliasIndexes(String alias) throws IOException {
		return client.indices().getAlias(a -> a.name(alias)).aliases().keySet();
	}

	private static Map<String, Property> scores(String index) throws IOException {
		return root(index).get("scores").object().properties();
	}

	private static Map<String, Property> indexed(String index) throws IOException {
		return root(index).get("attributes").object().properties().get("indexed").object().properties();
	}

	private static Property scoreProperty(String index, String key, String field) throws IOException {
		return scores(index).get(key).object().properties().get(field);
	}

	private static Map<String, Property> root(String index) throws IOException {
		return client.indices().getMapping(m -> m.index(index)).get(index).mappings().properties();
	}

	private static String single(Set<String> indexes) {
		assertThat(indexes).hasSize(1);
		return indexes.iterator().next();
	}

	/** One millisecond further at every read: two indexes created in a row get distinct names. */
	private static final class TickingClock extends Clock {
		private final AtomicLong millis = new AtomicLong(Instant.parse("2026-12-20T00:00:00Z").toEpochMilli());

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return Instant.ofEpochMilli(millis.incrementAndGet());
		}
	}
}
