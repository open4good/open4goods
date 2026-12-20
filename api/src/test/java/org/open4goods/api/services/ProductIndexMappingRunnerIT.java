package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

import java.io.IOException;
import java.io.StringReader;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.api.services.ProductIndexMappingRunner.Action;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.mock.env.MockEnvironment;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Conflicts;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.HealthStatus;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch.indices.IndicesBlockOptions;

/**
 * GOU-1835 acceptance criteria against a real Elasticsearch:
 * <ul>
 * <li>C2: with {@code index.blocks.metadata=true} (or {@code read_only=true}) on {@code products-moustik}, so that
 * {@code PUT _mapping} fails, the api step logs three WARN lines with the full stack trace, then one ERROR, and
 * returns;</li>
 * <li>C3: on an empty Elasticsearch, the step creates {@code products-moustik} with the same mapping and settings as
 * the former repository constructor ({@code createWithMapping()} on {@link Product}).</li>
 * </ul>
 * C1 (the repository proxy ui built at startup) went with {@code ElasticProductRepository}, which had no caller
 * (GOU-4647).
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl api -Dit.test=ProductIndexMappingRunnerIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductIndexMappingRunnerIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    private static final String REFERENCE_INDEX = "products-reference";
    /** Settings Elasticsearch generates per index, which cannot match between two indices. */
    private static final List<String> PER_INDEX_SETTINGS = List.of("index.uuid", "index.creation_date",
            "index.provided_name", "index.version.created");
    private static final List<IndicesBlockOptions> BLOCKS = List.of(IndicesBlockOptions.Metadata,
            IndicesBlockOptions.ReadOnly);

    static ElasticsearchClient client;
    static ElasticsearchOperations operations;

    private final Logger logger = (Logger) LoggerFactory.getLogger(ProductIndexMappingRunner.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Level previousLevel;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        operations = operations(concreteEnvironment());
    }

    /** The template as Spring Boot builds it, its mapping context reading {@code environment}. */
    private static ElasticsearchOperations operations(Environment environment) {
        // The converter as Spring Boot builds it: BigDecimal and the other store types are simple types.
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        mappingContext.setEnvironment(environment);
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        return new ElasticsearchTemplate(client, converter);
    }

    @BeforeEach
    void captureLogs() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void cleanUp() throws IOException {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
        // The alias goes with products-moustik; an index named products would be deleted after it.
        for (String index : List.of(Product.DEFAULT_REPO, REFERENCE_INDEX, Product.INDEX_ALIAS)) {
            // The metadata block refuses HEAD, DELETE and even PUT _settings on the index: remove the blocks through
            // the dedicated block API first.
            for (IndicesBlockOptions block : BLOCKS) {
                try {
                    client.indices().removeBlock(r -> r.index(index).block(block));
                } catch (ElasticsearchException e) {
                    assertThat(e.status()).as("index absent").isEqualTo(404);
                }
            }
            client.indices().delete(r -> r.index(index).ignoreUnavailable(true));
        }
    }

    /**
     * {@code index.blocks.metadata=true} already refuses the {@code HEAD} of {@code exists()} (403);
     * {@code index.blocks.read_only=true} lets it through and refuses the {@code PUT _mapping} itself.
     */
    @ParameterizedTest
    @CsvSource({ "Metadata, status: 403", "ReadOnly, cluster_block_exception" })
    void c2_apiStepLogsThreeFullWarnsThenAnErrorAndReturns(IndicesBlockOptions block, String failure)
            throws IOException {
        blockedProductsIndex(block);
        ProductIndexMappingRunner runner = new ProductIndexMappingRunner(operations, client, Duration.ofMillis(100));

        assertThatCode(() -> assertThat(runner.applyMapping()).isEmpty()).doesNotThrowAnyException();

        List<ILoggingEvent> warns = events(Level.WARN);
        assertThat(warns).hasSize(ProductIndexMappingRunner.MAX_ATTEMPTS);
        assertThat(warns).allSatisfy(warn -> assertThat(ThrowableProxyUtil.asString(warn.getThrowableProxy()))
                .contains(failure).contains("Caused by: "));
        assertThat(events(Level.ERROR)).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("failed after 3 attempts").contains("the api keeps starting");
        assertThat(appender.list.getLast().getLevel()).isEqualTo(Level.ERROR);
    }

    @Test
    void c3_emptyElasticsearch_getsTheFormerSettingsAndMapping() {
        IndexOperations productOperations = operations.indexOps(Product.class);
        IndexOperations referenceOperations = operations.indexOps(IndexCoordinates.of(REFERENCE_INDEX));
        // What the former repository constructor did through createWithMapping(), under another index name.
        referenceOperations.create(productOperations.createSettings(), productOperations.createMapping());

        assertThat(new ProductIndexMappingRunner(operations, client, Duration.ZERO).applyMapping()).contains(Action.CREATED);

        Map<String, Object> mapping = productOperations.getMapping();
        assertThat(mapping).isEqualTo(referenceOperations.getMapping());
        assertThat(mapping).extractingByKey("properties").asInstanceOf(MAP).containsKeys("price", "vertical");
        assertThat(comparableSettings(productOperations)).isEqualTo(comparableSettings(referenceOperations))
                .containsEntry("index.number_of_shards", "10").containsEntry("index.refresh_interval", "80s")
                .containsEntry("index.analysis.analyzer.french.type", "custom");
        assertThat(events(Level.INFO)).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("index products-moustik, action CREATED, attempt 1/3");

        // Second startup: the index exists, its mapping is put again.
        assertThat(new ProductIndexMappingRunner(operations, client, Duration.ZERO).applyMapping())
                .contains(Action.MAPPING_UPDATED);
        assertThat(productOperations.getMapping()).isEqualTo(mapping);
    }

    /**
     * Elasticsearch 9.1+ drops {@code dense_vector} fields from the stored {@code _source} unless
     * {@code index.mapping.exclude_source_vectors} is false: without it a full rewrite would lose the embedding.
     */
    @Test
    void c4_embeddingSurvivesReadAndFullRewrite() {
        operations.indexOps(Product.class).createWithMapping();
        float[] vector = new float[512];
        for (int i = 0; i < vector.length; i++) {
            vector[i] = (i % 7) / 10f;
        }
        Product product = new Product(4965L);
        product.setEmbedding(vector);
        operations.save(product);

        Product read = operations.get("4965", Product.class);
        assertThat(read).isNotNull();
        assertThat(read.getEmbedding()).isNotNull().hasSize(512);

        operations.save(read);
        Product reread = operations.get("4965", Product.class);
        assertThat(reread.getEmbedding()).isEqualTo(vector);
    }

    /**
     * GOU-4461: the prod index had reached its {@code index.mapping.total_fields.limit}. A product whose indexed
     * attributes need a field never mapped before ({@code attributes.indexed.LOW_NOISE.provenance} for the 40
     * refrigerators with LOW_NOISE) was rejected at every full rewrite and kept its former attributes. On the next
     * startup the runner raises the limit of the existing index, and the same product is written.
     */
    @Test
    void c5_productNeedingANewFieldIsWrittenOnceTheLimitIsRaised() throws IOException {
        IndexOperations productOperations = operations.indexOps(Product.class);
        productOperations.createWithMapping();
        Product product = new Product(8422248097048L);
        product.getAttributes().getIndexed().put("COOLING_SYSTEM", indexedWithProvenance("COOLING_SYSTEM", "STATIC"));
        operations.save(product);
        // The index full, as in prod: no room left for a new field.
        long mappedFields = mappedFieldCount();
        client.indices().putSettings(r -> r.index(Product.DEFAULT_REPO)
                .settings(s -> s.mapping(m -> m.totalFields(t -> t.limit(String.valueOf(mappedFields))))));
        product.getAttributes().getIndexed().put("LOW_NOISE", indexedWithProvenance("LOW_NOISE", "TRUE"));
        product.getAttributes().getIndexed().put("COOLING_SYSTEM",
                indexedWithProvenance("COOLING_SYSTEM", "FAN_COOLED"));
        assertThatThrownBy(() -> operations.save(product)).hasMessageContaining("Limit of total fields");

        assertThat(new ProductIndexMappingRunner(operations, client, Duration.ZERO).applyMapping())
                .contains(Action.MAPPING_UPDATED);
        operations.save(product);

        assertThat(productOperations.getSettings(true).flatten())
                .containsEntry(ProductIndexMappingRunner.TOTAL_FIELDS_LIMIT,
                        String.valueOf(productOperations.createSettings().flatten()
                                .get(ProductIndexMappingRunner.TOTAL_FIELDS_LIMIT)));
        Product read = operations.get("8422248097048", Product.class);
        assertThat(read.getAttributes().getIndexed().get("COOLING_SYSTEM").getValue()).isEqualTo("FAN_COOLED");
        assertThat(read.getAttributes().getIndexed().get("LOW_NOISE").getProvenance()).isNotNull();
    }

    /**
     * GOU-4647, GOU-4677: without {@code product-index.name}, the default is the alias {@code products} over
     * {@code products-moustik}; the repository and the mapping step address the alias; the limit is read and raised through it, never lowered.
     */
    @Test
    void c7_aliasNamedByThePropertyIsReadAndWritten() throws Exception {
        operations.indexOps(Product.class).createWithMapping();
        client.indices().putAlias(a -> a.index(Product.DEFAULT_REPO).name(Product.INDEX_ALIAS));
        ElasticsearchOperations aliasOperations = operations(aliasEnvironment());
        ProductRepository repository = new ProductRepository(aliasOperations);

        assertThat(repository.mainIndexName()).isEqualTo(Product.INDEX_ALIAS);
        assertThat(new ProductRepository(operations).mainIndexName()).isEqualTo(Product.DEFAULT_REPO);

        long configured = Long.parseLong(String.valueOf(operations.indexOps(Product.class).createSettings().flatten()
                .get(ProductIndexMappingRunner.TOTAL_FIELDS_LIMIT)));
        setTotalFieldsLimit(configured - 100);
        ProductIndexMappingRunner runner = new ProductIndexMappingRunner(aliasOperations, client, Duration.ZERO);
        assertThat(runner.applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(totalFieldsLimit()).isEqualTo(configured);
        setTotalFieldsLimit(configured + 100);
        assertThat(runner.applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(totalFieldsLimit()).as("a limit raised by hand is kept").isEqualTo(configured + 100);
        assertThat(events(Level.INFO)).last().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("index products, action MAPPING_UPDATED");

        aliasOperations.save(new Product(8422248097048L));
        assertThat(operations.get("8422248097048", Product.class)).as("written to products-moustik").isNotNull();
        assertThat(repository.getById(8422248097048L)).isNotNull();
    }

    /** GOU-4647, GOU-4677: the default name before the alias exists never creates an empty index named products. */
    @Test
    void c8_absentAliasIsNotCreatedAsAnIndex() throws IOException {
        ProductIndexMappingRunner runner = new ProductIndexMappingRunner(operations(aliasEnvironment()), client,
                Duration.ZERO);

        assertThat(runner.applyMapping()).isEmpty();

        assertThat(client.indices().exists(e -> e.index(Product.INDEX_ALIAS)).value()).isFalse();
        assertThat(ThrowableProxyUtil.asString(events(Level.WARN).getFirst().getThrowableProxy()))
                .contains("alias products absent");
        assertThat(events(Level.ERROR)).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("index products, failed after 3 attempts");
    }

    /** No {@code product-index.name}: the default of {@link Product}, the alias (GOU-4677). */
    private static Environment aliasEnvironment() {
        return new StandardEnvironment();
    }

    /** {@code product-index.name: products-moustik}, the only name under which the step creates the index. */
    private static Environment concreteEnvironment() {
        return new MockEnvironment().withProperty(Product.INDEX_NAME_PROPERTY, Product.DEFAULT_REPO);
    }

    /**
     * ADR 0026, lot 5: once every vertical has its index, the runner creates the global index with {@code dynamic:
     * false} on {@code scores} and {@code attributes.indexed}: a key adds no field and stays in {@code _source}.
     */
    @Test
    @SuppressWarnings("unchecked")
    void c7_leanGlobalIndexIsCreatedWithoutDynamicScoresAndAttributes() throws IOException {
        assertThat(leanRunner(0).applyMapping()).contains(Action.CREATED);
        long fields = mappedFieldCount();

        operations.save(scored(1L, "ECOSCORE", "WEIGHT"));

        assertThat(dynamic("scores")).isEqualTo("false");
        assertThat(dynamic("attributes", "indexed")).isEqualTo("false");
        assertThat(mappedFieldCount()).isEqualTo(fields);
        Map<String, Object> source = client.get(g -> g.index(Product.DEFAULT_REPO).id("1"), Map.class).source();
        assertThat((Map<String, Object>) source.get("scores")).containsKey("ECOSCORE");
    }

    /**
     * ADR 0026, lot 5: on the existing global index the runner puts {@code dynamic: false} at each startup; the keys
     * mapped before stay, a new key adds no field. Above {@code max-fields}, an ERROR and the api stops starting.
     */
    @Test
    void c8_leanMappingStopsTheFieldGrowthOfTheExistingIndexAndChecksItsFieldCount() throws IOException {
        operations.indexOps(Product.class).createWithMapping();
        operations.save(scored(1L, "ECOSCORE", "WEIGHT"));
        long fields = mappedFieldCount();

        assertThat(leanRunner(fields).applyMapping()).contains(Action.MAPPING_UPDATED);
        operations.save(scored(2L, "NEW_SCORE", "NEW_ATTRIBUTE"));

        assertThat(dynamic("scores")).isEqualTo("false");
        assertThat(dynamic("attributes", "indexed")).isEqualTo("false");
        assertThat(mappedFieldCount()).as("no field added").isEqualTo(fields);
        assertThat(events(Level.INFO)).last().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("action MAPPING_UPDATED, attempt 1/3, " + fields + " fields, scores and attributes.indexed"
                        + " not dynamic");

        assertThatThrownBy(() -> leanRunner(fields - 1).applyMapping()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("holds " + fields + " fields, above api.product-index-mapping.max-fields "
                        + (fields - 1));
        assertThat(events(Level.ERROR)).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("the api stops starting");
    }

    private static ProductIndexMappingRunner leanRunner(long maxFields) {
        return new ProductIndexMappingRunner(operations, Duration.ZERO, delay -> { },
                ProductIndexMappingRunner.clientWriter(client), () -> true, maxFields);
    }

    private static Product scored(long id, String scoreKey, String attributeKey) {
        Product product = new Product(id);
        product.getScores().put(scoreKey, new Score(scoreKey, 4.5d));
        product.getAttributes().getIndexed().put(attributeKey, new IndexedAttribute(attributeKey, "12.5"));
        return product;
    }

    @SuppressWarnings("unchecked")
    private static String dynamic(String... path) {
        Map<String, Object> field = operations.indexOps(Product.class).getMapping();
        for (String name : path) {
            field = (Map<String, Object>) ((Map<String, Object>) field.get("properties")).get(name);
        }
        return String.valueOf(field.get("dynamic"));
    }

    private static void setTotalFieldsLimit(long limit) throws IOException {
        client.indices().putSettings(r -> r.index(Product.DEFAULT_REPO)
                .settings(s -> s.mapping(m -> m.totalFields(t -> t.limit(String.valueOf(limit))))));
    }

    private static long totalFieldsLimit() {
        return Long.parseLong(String.valueOf(operations.indexOps(Product.class).getSettings(true).flatten()
                .get(ProductIndexMappingRunner.TOTAL_FIELDS_LIMIT)));
    }

    private static IndexedAttribute indexedWithProvenance(String key, String value) {
        IndexedAttribute attribute = new IndexedAttribute(key, value);
        attribute.setProvenance(new ValueProvenance("EPREL", "eprel", key, null, 1L, null));
        return attribute;
    }

    /** Fields Elasticsearch counts against the limit: every mapped object and leaf, multi-fields included. */
    private static long mappedFieldCount() throws IOException {
        Map<String, Object> mapping = operations.indexOps(Product.class).getMapping();
        return countFields(mapping.get("properties"));
    }

    @SuppressWarnings("unchecked")
    private static long countFields(Object properties) {
        long count = 0;
        if (properties instanceof Map<?, ?> fields) {
            for (Object field : fields.values()) {
                Map<String, Object> definition = (Map<String, Object>) field;
                count += 1 + countFields(definition.get("properties")) + countFields(definition.get("fields"));
            }
        }
        return count;
    }

    /**
     * GOU-4403: the language sub-fields of {@code offerNames} need analyzers that an index created before them lacks.
     * There the put mapping fails until Ops adds the analysis of {@code product-settings.json} (close, settings,
     * open); the mapping is then put, and an update by query fills the sub-fields of the products already indexed
     * ({@code docs/operations/product-index-mapping.md}).
     */
    @Test
    void c6_languageSubFieldsReachAnIndexCreatedWithoutTheirAnalyzers() throws IOException {
        client.indices().create(c -> c.index(Product.DEFAULT_REPO).withJson(new StringReader("""
                {"settings": {"analysis": {"analyzer": {"french": {"type": "custom", "tokenizer": "standard",
                  "char_filter": ["html_strip"], "filter": ["lowercase", "asciifolding"]}}}},
                 "mappings": {"properties": {"offerNames": {"type": "text", "analyzer": "french"}}}}""")));
        client.index(i -> i.index(Product.DEFAULT_REPO).id("1")
                .document(Map.of("offerNames", List.of("Bosch Kühlschrank mit Gefrierfach"))).refresh(Refresh.True));
        ProductIndexMappingRunner runner = new ProductIndexMappingRunner(operations, client, Duration.ZERO);

        assertThat(runner.applyMapping()).isEmpty();
        assertThat(ThrowableProxyUtil.asString(events(Level.WARN).getFirst().getThrowableProxy()))
                .contains("german_unstemmed");

        Settings analysis = new Settings();
        analysis.put("analysis", operations.indexOps(Product.class).createSettings().get("analysis"));
        client.indices().close(c -> c.index(Product.DEFAULT_REPO));
        client.indices().putSettings(p -> p.index(Product.DEFAULT_REPO)
                .withJson(new StringReader(analysis.toJson())));
        client.indices().open(o -> o.index(Product.DEFAULT_REPO));
        client.cluster().health(h -> h.index(Product.DEFAULT_REPO).waitForStatus(HealthStatus.Yellow));

        assertThat(runner.applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(germanHits("Kühlschrank für Gefrierfach")).as("sub-field empty before the update by query")
                .isZero();
        client.updateByQuery(u -> u.index(Product.DEFAULT_REPO).conflicts(Conflicts.Proceed).refresh(true));
        assertThat(germanHits("Kühlschrank für Gefrierfach")).isEqualTo(1);
        assertThat(germanHits("Kuehlschrank Gefrierfach")).isEqualTo(1);
    }

    private static long germanHits(String query) throws IOException {
        return client.search(s -> s.index(Product.DEFAULT_REPO).query(q -> q.match(m -> m.field("offerNames.de")
                .query(query).operator(Operator.And))), Void.class).hits().total().value();
    }

    /** Creates {@code products-moustik} and sets {@code index.blocks.<block>=true} on it. */
    private static void blockedProductsIndex(IndicesBlockOptions block) throws IOException {
        operations.indexOps(Product.class).createWithMapping();
        client.indices().addBlock(r -> r.index(Product.DEFAULT_REPO).block(block));
    }

    private static Map<String, Object> comparableSettings(IndexOperations indexOperations) {
        Map<String, Object> settings = new TreeMap<>(indexOperations.getSettings(true).flatten());
        settings.keySet().removeIf(key -> PER_INDEX_SETTINGS.stream().anyMatch(key::startsWith));
        return settings;
    }

    private List<ILoggingEvent> events(Level level) {
        return appender.list.stream().filter(event -> event.getLevel() == level).toList();
    }
}
