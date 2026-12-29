package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.services.ProductIndexMappingRunner.Action;
import org.open4goods.api.services.productindex.VerticalIndexManager;
import org.open4goods.api.services.productindex.VerticalIndexMappingFactory;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.mock.env.MockEnvironment;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.mapping.Property;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;

/**
 * ADR 0027, section 2 (GOU-5502): {@code modelGroup} against a real Elasticsearch, in the global products index and in
 * a vertical index. Indexes made before refuse it (strict root), the next api startup adds it without reindexing, then
 * the verdicts of the batch step are written, read back and found.
 * <p>
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl api -am -Dit.test=ProductIndexModelGroupIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ProductIndexModelGroupIT {

    private static final String VERTICAL = "it-washing-machine";

    static ElasticsearchClient client;
    static ElasticsearchOperations operations;

    @BeforeAll
    static void connect() {
        ClientConfiguration configuration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress()).build();
        client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(configuration), null,
                new Jackson3JsonpMapper());
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        mappingContext.setEnvironment(new MockEnvironment().withProperty(Product.INDEX_NAME_PROPERTY,
                Product.DEFAULT_REPO));
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
    }

    @AfterEach
    void deleteIndexes() throws IOException {
        List<String> indexes = new ArrayList<>(client.indices()
                .get(g -> g.index(Product.DEFAULT_REPO, VerticalIndexManager.ALIAS_PREFIX + "*")
                        .allowNoIndices(true).ignoreUnavailable(true))
                .indices().keySet());
        if (!indexes.isEmpty()) {
            client.indices().delete(d -> d.index(indexes));
        }
    }

    @Test
    void existingIndexesGetTheModelGroupAtStartupAndFindTheVerdictsOfTheBatch() throws IOException {
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutModelGroup(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutModelGroup(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        String verticalIndex = concreteIndex(VerticalIndexManager.alias(VERTICAL));

        Product head = page(6_901_101_826_053L, "WFQP901418VM 9 kg");
        Product joined = page(6_901_101_826_060L, "Hisense WFQP90141 9 kg");
        Product contradicted = page(6_901_101_826_077L, "WFQP901418VM 12 kg");
        Product unproven = page(6_901_101_826_084L, "Lave-linge hublot");
        List<Product> pages = List.of(head, joined, contradicted, unproven);
        BatchService.assignSameProductGroups(pages, vertical(), SameProductSettings.DEFAULT);

        // The strict root refuses the field until the api has put the mapping: deploy the api first
        assertThatThrownBy(() -> operations.save(head)).hasMessageContaining("dynamic introduction of [modelGroup]");

        // Next api startup: the field is added to both live indexes, no new vertical index
        assertThat(new ProductIndexMappingRunner(operations, client, Duration.ZERO).applyMapping())
                .contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);
        assertThat(concreteIndex(VerticalIndexManager.alias(VERTICAL))).isEqualTo(verticalIndex);

        new ProductRepository(operations, List.of(VERTICAL)).store(pages);
        client.indices().refresh(r -> r.index(Product.DEFAULT_REPO, verticalIndex));

        for (String index : List.of(Product.DEFAULT_REPO, verticalIndex)) {
            assertThat(idsWith(index, "modelGroup.confidence", "CERTAIN")).as(index)
                    .containsExactly("6901101826053", "6901101826060");
            assertThat(idsWith(index, "modelGroup.confidence", "CONTRADICTED")).as(index)
                    .containsExactly("6901101826077");
            assertThat(idsWith(index, "modelGroup.head", "false")).as(index).containsExactly("6901101826060");
            assertThat(idsWith(index, "modelGroup.headId", "6901101826053")).as(index)
                    .containsExactly("6901101826053", "6901101826060");
            Map<String, Property> fields = client.indices().getMapping(m -> m.index(index)).get(index).mappings()
                    .properties().get("modelGroup").object().properties();
            assertThat(fields.get("evidence").object().enabled()).as(index).isFalse();
            assertThat(fields.get("gtins").keyword().index()).as(index).isFalse();
        }
        ProductModelGroup read = operations.get("6901101826060", Product.class).getModelGroup();
        assertThat(read).usingRecursiveComparison().isEqualTo(joined.getModelGroup());
        assertThat(read.getRelation()).isEqualTo(Relation.SAME_PRODUCT);
        assertThat(read.getEvidence()).singleElement().satisfies(evidence -> {
            assertThat(evidence.kind()).isEqualTo(EvidenceKind.TITLE);
            assertThat(evidence.value()).isEqualTo("Hisense WFQP90141 9 kg");
        });
        ProductModelGroup other = operations.get("6901101826077", Product.class).getModelGroup();
        assertThat(other.getConfidence()).isEqualTo(Confidence.CONTRADICTED);
        assertThat(other.getEvidence()).usingRecursiveComparison()
                .isEqualTo(contradicted.getModelGroup().getEvidence());
    }

    private static VerticalIndexManager verticalManager(VerticalIndexMappingFactory factory) {
        return new VerticalIndexManager(operations, mock(VerticalsConfigService.class), factory,
                (vertical, index, since) -> {
                }, List.of(), Clock.systemUTC());
    }

    private static VerticalConfig vertical() {
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId(VERTICAL);
        return vertical;
    }

    /** The mapping without {@code modelGroup}, as before GOU-5502. */
    @SuppressWarnings("unchecked")
    private static Document withoutModelGroup(Document mapping) {
        assertThat(((Map<String, Object>) mapping.get("properties")).remove("modelGroup")).isNotNull();
        return mapping;
    }

    private static List<String> idsWith(String index, String field, String value) throws IOException {
        return client.search(s -> s.index(index).query(q -> q.term(t -> t.field(field).value(value))), Map.class)
                .hits().hits().stream().map(hit -> hit.id()).sorted().toList();
    }

    private static String concreteIndex(String alias) throws IOException {
        return client.indices().getAlias(a -> a.name(alias)).aliases().keySet().iterator().next();
    }

    private static Product page(long id, String title) {
        Product product = new Product(id);
        product.setVertical(VERTICAL);
        product.setLastChange(System.currentTimeMillis());
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "HISENSE");
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "WFQP901418VM");
        product.getOfferNames().add(title);
        ProductDuplicateGroup group = new ProductDuplicateGroup();
        group.setKey(VERTICAL + "|HISENSE|WFQP901418VM");
        group.setVertical(VERTICAL);
        group.setMasterId(6_901_101_826_053L);
        product.setDuplicateGroup(group);
        return product;
    }
}
