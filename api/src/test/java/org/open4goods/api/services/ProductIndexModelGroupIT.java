package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.services.ProductIndexMappingRunner.Action;
import org.open4goods.api.services.productindex.VerticalIndexManager;
import org.open4goods.api.services.productindex.VerticalIndexMappingFactory;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.LineSummary;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.TwinAttribute;
import org.open4goods.model.product.TwinPrices;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantPrices;
import org.open4goods.model.product.VariantSummaries;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.AttributeScope;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceConfidence;
import org.open4goods.model.vertical.matrix.VariantAxis;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.data.elasticsearch.core.query.Query;
import org.springframework.mock.env.MockEnvironment;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.mapping.Property;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;

/**
 * ADR 0027, section 2 (GOU-5502): {@code modelGroup} against a real Elasticsearch, in the global products index and in
 * a vertical index. Indexes made before refuse it (strict root), the next api startup adds it without reindexing, then
 * the verdicts of the batch step are written, read back and found. Then the offers that joined pages carry for each other
 * (section 3, GOU-5504): written by the batch step, refreshed by {@link TwinOffersSweepService} in both indexes.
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

    /**
     * ADR 0031 (GOU-5759): the name, proof and line of a variant, added under {@code modelGroup} to the live indexes at
     * the next api startup, without a new index. The line and its head are searchable, the rest is only stored.
     */
    @Test
    void existingIndexesGetTheLinesAtStartupAndFindThem() throws IOException {
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutLines(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutLines(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        String verticalIndex = concreteIndex(VerticalIndexManager.alias(VERTICAL));
        Product night = lined(page(8_806_095_852_393L, "Samsung Galaxy S25 128 Go Bleu nuit",
                offer("darty.com", 779, 1)), "BLEU NUIT", true);
        Product light = lined(page(8_806_095_851_143L, "Samsung Galaxy S25 128 Go Bleu clair"), "BLEU CLAIR", false);
        // GOU-5760: the summary of the line on its head, the variants on every page
        night.getModelGroup().setLine(new LineSummary(Map.of(Market.FR, new VariantPrices(
                new VariantPrices.BestPrice(779.0, 3, NOW, null), null)), List.of("Bleu clair", "Bleu nuit")));
        VariantList variants = new VariantList(2, List.of(
                new VariantList.Variant(night.gtin(), 128.0, 12.0, "Bleu nuit", "BLEU NUIT",
                        Map.of("fr", "galaxy-s25-bleu-nuit"), null),
                new VariantList.Variant(light.gtin(), 128.0, 12.0, "Bleu clair", "BLEU CLAIR", null, null)));
        night.getModelGroup().setVariants(variants);
        // GOU-5978: a cut list, next to one stored before linesOnly
        light.getModelGroup().setVariants(new VariantList(94, variants.pages(), false));
        assertThatThrownBy(() -> operations.save(night)).hasMessageContaining("dynamic introduction of [");

        assertThat(new ProductIndexMappingRunner(operations, client, Duration.ZERO).applyMapping())
                .contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);
        assertThat(concreteIndex(VerticalIndexManager.alias(VERTICAL))).isEqualTo(verticalIndex);

        store(night, light);
        // GOU-5765: the front-api reads the line of the other variants of a page in one projection
        Product projected = new ProductRepository(operations, List.of(VERTICAL))
                .multiGetFields(List.of(light.getId()), "id", "vertical", "modelGroup.lineKey").get(light.getId());
        assertThat(projected.getVertical()).isEqualTo(VERTICAL);
        assertThat(projected.getModelGroup().getLineKey()).isEqualTo("smartphones|SAMSUNG|S25|128");
        assertThat(projected.getModelGroup().getVariants()).as("projected out").isNull();
        // GOU-5783: the name of the line, and the offers of the exact duplicates of a head, read by the front-api
        ProductRepository reader = new ProductRepository(operations, List.of(VERTICAL));
        Product named = reader.multiGetFields(List.of(night.getId()), VariantLines.LINE_NAME_FIELDS)
                .get(night.getId());
        assertThat(named.getModelGroup().getLineKey()).isEqualTo("smartphones|SAMSUNG|S25|128");
        assertThat(named.getModelGroup().getName()).isEqualTo("Galaxy S25");
        Product duplicate = reader.multiGetFields(List.of(night.getId()), VariantLines.DUPLICATE_OFFER_FIELDS)
                .get(night.getId());
        assertThat(duplicate.getVertical()).isEqualTo(VERTICAL);
        assertThat(duplicate.gtin()).isEqualTo(night.gtin());
        assertThat(duplicate.getModelGroup().getVertical()).isEqualTo("smartphones");
        assertThat(duplicate.getModelGroup().getRelation()).isEqualTo(Relation.VARIANT);
        assertThat(duplicate.getModelGroup().getHeadId()).isEqualTo(night.getId());
        assertThat(duplicate.getModelGroup().getGtins()).containsExactly(night.gtin());
        assertThat(duplicate.getModelGroup().getVariants()).isEqualTo(variants);
        assertThat(duplicate.getPrice().getOffers()).extracting(AggregatedPrice::getPrice).containsExactly(779.0);
        assertThat(duplicate.getModelGroup().getTwins()).as("projected out").isNull();
        for (String index : indexes()) {
            assertThat(idsWith(index, "modelGroup.lineKey", "smartphones|SAMSUNG|S25|128")).as(index)
                    .containsExactly(id(light.getId()), id(night.getId()));
            assertThat(idsWith(index, "modelGroup.lineHead", "true")).as(index).containsExactly(id(night.getId()));
            Map<String, Property> fields = client.indices().getMapping(m -> m.index(index)).mappings().values()
                    .iterator().next().mappings().properties().get("modelGroup").object().properties();
            for (String stored : List.of("name", "shade")) {
                assertThat(fields.get(stored).keyword().index()).as("%s %s", index, stored).isFalse();
            }
            for (String stored : List.of("challengerId", "lineHeadId", "lineChallengerId", "clicks")) {
                assertThat(fields.get(stored).long_().index()).as("%s %s", index, stored).isFalse();
            }
            ProductModelGroup read = operations.get(id(light.getId()), Product.class, IndexCoordinates.of(index))
                    .getModelGroup();
            assertThat(read).usingRecursiveComparison().isEqualTo(light.getModelGroup());
            ProductModelGroup head = operations.get(id(night.getId()), Product.class, IndexCoordinates.of(index))
                    .getModelGroup();
            assertThat(head).usingRecursiveComparison().isEqualTo(night.getModelGroup());
            assertThat(idsWith(index, "modelGroup.line.prices.FR.newPrice.price", "779")).as(index)
                    .containsExactly(id(night.getId()));
            assertThat(idsWith(index, "modelGroup.line.prices.FR.newPrice.offersCount", "3")).as(index)
                    .containsExactly(id(night.getId()));
            assertThat(idsWith(index, "modelGroup.line.colors", "Bleu clair")).as(index)
                    .containsExactly(id(night.getId()));
            assertThat(read.getVariants().linesOnly()).as(index).isFalse();
            assertThat(head.getVariants().linesOnly()).as(index).isNull();
            // Stored, never indexed
            assertThat(fields.get("variants").object().enabled()).as(index).isFalse();
            assertThat(idsWith(index, "modelGroup.variants.color", "Bleu nuit")).as(index).isEmpty();
        }
    }

    // Summary of the lines and variants refreshed by the pass (GOU-5760)

    @Test
    void thePassRefreshesTheVariantsAndWritesOnlyWhatChanged() throws IOException {
        Product black = variant(8_806_095_800_101L, "Noir", offer("darty.com", 799, 1));
        Product blue = variant(8_806_095_800_102L, "Bleu", offer("fnac.com", 789, 1));
        Product green = variant(8_806_095_800_103L, "Vert");
        black.getModelGroup().setLineHead(true);
        List<Product> pages = List.of(black, blue, green);
        operations.indexOps(Product.class).createWithMapping();
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(phones()))
                .isEqualTo(VerticalIndexManager.Action.CREATED);
        VariantSummaries.assign(pages, phones(), NOW, Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION));
        store(black, blue, green);
        Map<?, ?> before = source(Product.DEFAULT_REPO, blue.getId());

        TwinOffersSweepService.SweepReport idle = variantPass(NOW);
        assertThat(idle.read).isEqualTo(3);
        assertThat(idle.variantPages).isEqualTo(3);
        assertThat(idle.variantWrites + idle.updated + idle.noop + idle.failed).as("nothing changed").isZero();
        assertThat(source(Product.DEFAULT_REPO, blue.getId())).isEqualTo(before);

        // A cheaper offer written by the ingestion, which leaves modelGroup as the batch wrote it
        blue.getPrice().setOffers(new HashSet<>(List.of(offer("fnac.com", 749, 0))));
        store(blue);
        TwinOffersSweepService.SweepReport changed = variantPass(NOW);
        assertThat(changed.variantWrites).as("the list of every page, the line of its head").isEqualTo(3);
        assertThat(changed.updated).isEqualTo(3);
        for (String index : indexes()) {
            assertThat(idsWith(index, "modelGroup.line.prices.FR.newPrice.price", "749")).as(index)
                    .containsExactly(id(black.getId()));
            ProductModelGroup read = operations.get(id(green.getId()), Product.class, IndexCoordinates.of(index))
                    .getModelGroup();
            assertThat(read.getVariants().pages()).extracting(VariantList.Variant::gtin)
                    .containsExactly(blue.gtin(), black.gtin(), green.gtin());
            assertThat(read.getVariants().pages().getFirst().prices().get(Market.FR).newPrice().price())
                    .isEqualTo(749.0);
            assertThat(read.getVariants().pages().get(2).hasOffer()).isFalse();
            // Nothing else is rewritten
            assertThat(source(index, blue.getId()).get("lastChange")).isEqualTo(before.get("lastChange"));
        }
        assertThat(variantPass(NOW).variantWrites).as("written once").isZero();

        // The page leaves the index of the vertical: it leaves the lists of the others at the next pass
        client.delete(d -> d.index(VerticalIndexManager.alias(VERTICAL)).id(id(green.getId())));
        client.indices().refresh(r -> r.index(indexes()));
        TwinOffersSweepService.SweepReport gone = variantPass(NOW);
        assertThat(gone.variantPages).isEqualTo(2);
        ProductModelGroup read = operations.get(id(black.getId()), Product.class,
                IndexCoordinates.of(Product.DEFAULT_REPO)).getModelGroup();
        assertThat(read.getVariants().count()).isEqualTo(2);
        assertThat(read.getLine().colors()).containsExactly("Bleu", "Noir");
    }

    /** A page linked as the batch does: its own product, on the 128 GB line. */
    private static Product variant(long id, String colour, AggregatedPrice... offers) {
        Product page = page(id, "Samsung Galaxy S25 128 Go " + colour, offers);
        page.getAttributes().getIndexed().put("STORAGE_CAPACITY", new IndexedAttribute("STORAGE_CAPACITY", "128"));
        page.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", colour));
        page.getNames().getUrl().put("fr", id + "-galaxy-s25");
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical(VERTICAL);
        group.setCandidateKey(VERTICAL + "|SAMSUNG|S25");
        group.setRelation(Relation.VARIANT);
        group.setConfidence(Confidence.CERTAIN);
        group.setGtins(List.of(page.gtin()));
        group.setHeadId(id);
        group.setHead(true);
        group.setName("Galaxy S25");
        group.setLineKey(VERTICAL + "|SAMSUNG|S25|128");
        group.setLineHead(false);
        page.setModelGroup(group);
        return page;
    }

    /** The vertical of the tests with the axes of smartphones. */
    private static VerticalConfig phones() {
        VerticalConfig vertical = vertical();
        List<AttributeConfig> configs = new ArrayList<>(vertical.getAttributesConfig().getConfigs());
        configs.add(axis("STORAGE_CAPACITY", VariantAxis.of(VariantAxis.Role.PRIMARY, 1, null, null)));
        configs.add(axis("COLOR", VariantAxis.of(VariantAxis.Role.SECONDARY, null, null, true)));
        vertical.setAttributesConfig(new AttributesConfig(configs));
        return vertical;
    }

    private static AttributeConfig axis(String key, VariantAxis axis) {
        AttributeConfig config = new AttributeConfig();
        config.setKey(key);
        config.setGovernance(new AttributeGovernance(MatrixStatus.LEGACY, List.of(), null, null, Set.of(), List.of(),
                null, List.of(), AttributeScope.VARIANT, axis));
        return config;
    }

    private static TwinOffersSweepService.SweepReport variantPass(long now) throws IOException {
        VerticalConfig phones = phones();
        TwinOffersSweepService.SweepReport report = new TwinOffersSweepService(
                new ProductRepository(operations, List.of(VERTICAL)), client, Product.DEFAULT_REPO,
                () -> List.of(VERTICAL), vertical -> VERTICAL.equals(vertical) ? phones : null, 500, 100).sweep(now);
        client.indices().refresh(r -> r.index(indexes()));
        return report;
    }

    private static Product lined(Product page, String shade, boolean lineHead) {
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("smartphones");
        group.setCandidateKey("smartphones|SAMSUNG|S25");
        group.setRelation(Relation.VARIANT);
        group.setConfidence(Confidence.CERTAIN);
        group.setGtins(List.of(page.gtin()));
        group.setHeadId(page.getId());
        group.setHead(true);
        group.setName("Galaxy S25");
        group.setLineKey("smartphones|SAMSUNG|S25|128");
        group.setLineHeadId(8_806_095_852_393L);
        group.setLineChallengerId(lineHead ? 8_806_095_851_143L : null);
        group.setLineHead(lineHead);
        group.setShade(shade);
        group.setClicks(lineHead ? 40L : 0L);
        page.setModelGroup(group);
        return page;
    }

    // Offers of the twins (GOU-5504)

    private static final long HEAD = 6_901_101_826_053L;
    private static final long TWIN = 6_901_101_826_060L;
    private static final long NOW = System.currentTimeMillis();
    private static final SameProductSettings ENABLED = new SameProductSettings(Set.of(VERTICAL),
            SameProductCorrections.NONE);

    @Test
    void theTwinsOfTheBatchAreReadBackAndTheirSummaryIsSearchable() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 2));
        AggregatedPrice belgian = offer("krefel.be", 450, 3);
        belgian.setMarket(Market.BE);
        twin.getPrice().addOffer(belgian);
        weighing(twin, "72.5");
        indexed(ENABLED, head, twin);

        for (String index : indexes()) {
            // By the client of the products (Spring Data), as the readers and the pass do
            ProductModelGroup read = operations.get(String.valueOf(HEAD), Product.class, IndexCoordinates.of(index))
                    .getModelGroup();
            assertThat(read).usingRecursiveComparison().isEqualTo(head.getModelGroup());
            assertThat(read.getTwins()).containsOnlyKeys(Market.FR, Market.BE);
            // GOU-5506: the weight the head lacks, stored apart from its own attributes and not searchable
            assertThat(read.getTwinAttributes()).containsOnly(Map.entry("WEIGHT", new TwinAttribute(twin.gtin(), "72.5",
                    72.5, new ValueProvenance("ICECAT", "icecat.biz", "Weight", 94, NOW, SourceConfidence.HIGH))));
            assertThat(idsWith(index, "attributes.indexed.WEIGHT.value", "72.5")).containsExactly(id(TWIN));
            assertThat(idsWith(index, "modelGroup.twinAttributes.WEIGHT.value", "72.5")).isEmpty();
            assertThat(read.getTwins().get(Market.FR).offers()).singleElement().satisfies(offer -> {
                assertThat(offer.getGtin()).isEqualTo(twin.gtin());
                assertThat(offer.getUrl()).isEqualTo("https://fnac.com/offer");
            });
            assertThat(idsWith(index, "modelGroup.twins.FR.minPrice.price", "479")).containsExactly(id(HEAD));
            assertThat(idsWith(index, "modelGroup.twins.FR.minPrice.productState", "NEW"))
                    .containsExactly(id(HEAD), id(TWIN));
            assertThat(idsWith(index, "modelGroup.twins.BE.offersCount", "1")).containsExactly(id(HEAD));
            assertThat(idsWith(index, "modelGroup.twins.FR.conditions", "NEW")).containsExactly(id(HEAD), id(TWIN));
            Map<String, Property> twins = client.indices().getMapping(m -> m.index(index)).mappings().values()
                    .iterator().next().mappings().properties().get("modelGroup").object().properties().get("twins")
                    .object().properties();
            assertThat(twins).containsOnlyKeys("FR", "BE", "AT");
            assertThat(twins.values()).allSatisfy(market -> assertThat(
                    market.object().properties().get("offers").object().enabled()).isFalse());
            // The offers of the page itself never have the GTIN field
            assertThat(source(index, HEAD).get("price").toString()).contains("darty.com").doesNotContain("gtin");
        }
    }

    @Test
    void existingIndexesGetTheTwinsInPlaceAtStartup() throws IOException {
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutTwins(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutTwins(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        String verticalIndex = concreteIndex(VerticalIndexManager.alias(VERTICAL));
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        weighing(twin, "72.5");
        BatchService.assignSameProductGroups(List.of(head, twin), vertical(), ENABLED);
        assertThatThrownBy(() -> operations.save(head)).hasMessageContaining("dynamic introduction of [twin");

        assertThat(new ProductIndexMappingRunner(operations, client, Duration.ZERO).applyMapping())
                .contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);
        assertThat(concreteIndex(VerticalIndexManager.alias(VERTICAL))).isEqualTo(verticalIndex);

        store(head, twin);
        for (String index : indexes()) {
            assertThat(idsWith(index, "modelGroup.twins.FR.minPrice.price", "479")).containsExactly(id(HEAD));
            assertThat(((Map<?, ?>) source(index, HEAD).get("modelGroup")).get("twinAttributes").toString())
                    .contains("72.5");
        }
    }

    @Test
    void thePassWritesTheDifferencesAloneInBothIndexes() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        weighing(twin, "72.5");
        indexed(ENABLED, head, twin);
        Map<?, ?> before = source(Product.DEFAULT_REPO, HEAD);

        TwinOffersSweepService.SweepReport idle = pass(NOW);
        assertThat(idle.read).isEqualTo(2);
        assertThat(idle.groups).isEqualTo(1);
        assertThat(idle.changed + idle.renewed + idle.updated + idle.noop + idle.failed).isZero();
        assertThat(source(Product.DEFAULT_REPO, HEAD)).isEqualTo(before);

        // A price written by the ingestion, and the last offer of the head that expires
        // with every field, so that a copy read back compares equal to its source
        AggregatedPrice full = offer("fnac.com", 459, 0);
        full.setFeedKey("feed");
        full.setImportedAt(NOW);
        full.setLastPassSeenAt(NOW);
        full.setHomeMarket(Market.BE);
        full.setDeclaredVerticals(Set.of("washing-machine", "it-washing-machine"));
        full.setLanguage("fr");
        full.setOfferName("WFQP901418VM blanc");
        full.setCompensation(1.5);
        full.setQuantityInStock(3);
        full.setStockStatus(InStock.INSTOCK);
        full.setShippingTime(2);
        full.setShippingCost(4.99);
        full.setAffiliationToken("token");
        twin.getPrice().setOffers(new HashSet<>(List.of(full)));
        head.getPrice().setOffers(new HashSet<>(List.of(offer("darty.com", 499, 60))));
        store(head, twin);
        TwinOffersSweepService.SweepReport changed = pass(NOW);
        assertThat(changed.changed).isEqualTo(2);
        assertThat(changed.updated).isEqualTo(2);
        assertThat(changed.headsWithoutOffer).isEqualTo(1);
        for (String index : indexes()) {
            Map<?, ?> source = source(index, HEAD);
            assertThat(twinPrices(source)).contains(459.0).doesNotContain(479.0);
            // Nothing else is rewritten
            assertThat(source.get("lastChange")).isEqualTo(before.get("lastChange"));
            assertThat(((Map<?, ?>) source.get("modelGroup")).get("headId")).isEqualTo(HEAD);
            assertThat(((Map<?, ?>) source.get("modelGroup")).get("twinAttributes")).isNotNull()
                    .isEqualTo(((Map<?, ?>) before.get("modelGroup")).get("twinAttributes"));
            // The twin loses the expired offer: the field is removed, not emptied
            assertThat((Map<String, Object>) source(index, TWIN).get("modelGroup")).doesNotContainKey("twins");
            assertThat(idsWith(index, "modelGroup.twins.FR.minPrice.price", "459")).containsExactly(id(HEAD));
        }
        assertThat(pass(NOW).changed).isZero();
    }

    /** GOU-5853: the copy stored before the rule leaves at the first pass, the offer stays on its own page. */
    @Test
    void thePassRemovesTheStoredCopyOfAnOfferOutOfStock() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        AggregatedPrice outOfStock = offer("fnac.com", 219, 1);
        outOfStock.setQuantityInStock(0);
        outOfStock.setStockStatus(InStock.OUTOFSTOCK);
        Product twin = page(TWIN, "WFQP901418VM blanc", outOfStock);
        indexed(ENABLED, head, twin);
        assertThat(head.getModelGroup().getTwins()).as("not copied by the batch").isNull();
        head.getModelGroup().setTwins(Map.of(Market.FR, new TwinPrices(
                new TwinPrices.MinPrice(219.0, outOfStock.getTimeStamp(), outOfStock.getProductState(), null), 1,
                List.of(outOfStock.getProductState()), List.of(outOfStock.forTwin(twin.gtin())))));
        store(head);
        for (String index : indexes()) {
            assertThat(idsWith(index, "modelGroup.twins.FR.minPrice.price", "219")).containsExactly(id(HEAD));
        }

        TwinOffersSweepService.SweepReport report = pass(NOW);

        assertThat(report.changed).isEqualTo(1);
        assertThat(report.updated).isEqualTo(1);
        for (String index : indexes()) {
            assertThat((Map<String, Object>) source(index, HEAD).get("modelGroup")).doesNotContainKey("twins");
            assertThat(source(index, TWIN).get("price")).asString().contains("price=219.0", "stockStatus=OUTOFSTOCK");
        }
        assertThat(pass(NOW).changed).isZero();
    }

    @Test
    void aPageGroupedAgainSinceTheReadIsLeftToTheBatchAndAGroupHalfWrittenIsSkipped() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        indexed(ENABLED, head, twin);
        twin.getPrice().setOffers(new HashSet<>(List.of(offer("fnac.com", 459, 0))));
        store(twin);

        // The batch writes the head alone in its case between the read and the write
        List<String> alone = List.of(id(HEAD));
        ProductRepository concurrent = new ProductRepository(operations, List.of(VERTICAL)) {
            @Override
            public SearchHits<Product> search(Query query, String index) {
                SearchHits<Product> hits = super.search(query, index);
                for (String written : indexes()) {
                    regroup(written, HEAD, alone);
                }
                return hits;
            }
        };
        TwinOffersSweepService.SweepReport report = new TwinOffersSweepService(concurrent, client,
                Product.DEFAULT_REPO, () -> List.of(VERTICAL), 1, 100).sweep(NOW);
        assertThat(report.read).as("pages of one product").isEqualTo(2);
        assertThat(report.changed).isEqualTo(1);
        assertThat(report.noop).isEqualTo(1);
        assertThat(report.updated).isZero();
        client.indices().refresh(r -> r.index(indexes()));

        // The other page still has the old list: the group is not finished
        TwinOffersSweepService.SweepReport half = pass(NOW);
        assertThat(half.skippedGroups).isEqualTo(1);
        assertThat(half.changed).isZero();
        for (String index : indexes()) {
            assertThat(twinPrices(source(index, HEAD))).contains(479.0);
        }
    }

    /** The batch has joined a third page and written the first two; the third one, not proved before, is not read yet. */
    @Test
    void aPageThatTheBatchHasNotWrittenYetErasesNothing() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        Product third = page(TWIN + 1, "WFQP901418VM inox", offer("boulanger.com", 459, 1));
        indexed(ENABLED, head, twin, third);
        unproven(TWIN + 1);

        TwinOffersSweepService service = sweep(100);
        TwinOffersSweepService.SweepReport first = service.sweep(NOW);
        assertThat(first.read).isEqualTo(2);
        assertThat(first.skippedGroups).isEqualTo(1);
        assertThat(first.changed + first.updated).isZero();
        for (String index : indexes()) {
            assertThat(twinPrices(source(index, HEAD))).contains(459.0, 479.0);
        }

        store(head, twin, third);
        TwinOffersSweepService.SweepReport finished = service.sweep(NOW);
        assertThat(finished.read).isEqualTo(3);
        assertThat(finished.skippedGroups + finished.changed).isZero();
    }

    /** Reclassified by a feed, the page leaves the index of the vertical: the others go on without it. */
    @Test
    void aPageMovedToAnotherVerticalLeavesItsGroupAtTheSecondPass() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        Product third = page(TWIN + 1, "WFQP901418VM inox", offer("boulanger.com", 459, 1));
        indexed(ENABLED, head, twin, third);
        third.setVertical("it-dryer");
        store(third);

        TwinOffersSweepService service = sweep(100);
        try (LogCaptor logs = new LogCaptor()) {
            TwinOffersSweepService.SweepReport first = service.sweep(NOW);
            assertThat(first.read).isEqualTo(2);
            assertThat(first.skippedGroups).isEqualTo(1);
            assertThat(first.changed + first.updated).isZero();

            TwinOffersSweepService.SweepReport second = service.sweep(NOW);
            assertThat(second.skippedGroups).isZero();
            assertThat(second.updated).isEqualTo(2);
            client.indices().refresh(r -> r.index(indexes()));
            for (String index : indexes()) {
                assertThat(twinPrices(source(index, HEAD))).contains(479.0).doesNotContain(459.0);
            }

            // The copies left are followed as before
            twin.getPrice().setOffers(new HashSet<>(List.of(offer("fnac.com", 439, 0))));
            store(twin);
            TwinOffersSweepService.SweepReport followed = service.sweep(NOW);
            assertThat(followed.skippedGroups).isZero();
            assertThat(followed.changed).isPositive();
            client.indices().refresh(r -> r.index(indexes()));
            assertThat(twinPrices(source(Product.DEFAULT_REPO, HEAD))).contains(439.0);
            // Nothing to repair: no warning (INFO lines are off in the tests)
            assertThat(logs.lines()).noneMatch(line -> line.startsWith("WARN") || line.startsWith("ERROR"));
        }
    }

    /** A feed that had read the page before the batch puts back its old list of GTINs. */
    @Test
    void aGroupWhosePagesDisagreeIsReportedFromTheSecondPass() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        Product third = page(TWIN + 1, "WFQP901418VM inox", offer("boulanger.com", 459, 1));
        indexed(ENABLED, head, twin, third);
        for (String index : indexes()) {
            regroup(index, HEAD, List.of(id(HEAD), id(TWIN)));
        }
        client.indices().refresh(r -> r.index(indexes()));

        TwinOffersSweepService service = sweep(100);
        try (LogCaptor logs = new LogCaptor()) {
            TwinOffersSweepService.SweepReport first = service.sweep(NOW);
            assertThat(first.skippedGroups).isEqualTo(2);
            assertThat(first.stuckGroups).isZero();
            assertThat(logs.lines()).noneMatch(line -> line.startsWith("WARN"));
            // A page not read as well does not release the group
            unproven(TWIN + 1);
            TwinOffersSweepService.SweepReport second = service.sweep(NOW);
            assertThat(second.stuckGroups).isEqualTo(2);
            assertThat(first.changed + second.changed).isZero();
            assertThat(logs.lines().getLast()).startsWith("WARN").contains("skipped again: " + id(HEAD));
        }

        // The head written again: the third page has only just gone missing, the group waits one more pass
        store(head);
        TwinOffersSweepService.SweepReport written = service.sweep(NOW);
        assertThat(written.skippedGroups).isEqualTo(1);
        assertThat(written.stuckGroups + written.changed).isZero();
    }

    /** An index that cannot be read is an incident: an error with its stack trace, and the other verticals go on. */
    @Test
    void aVerticalThatFailsDoesNotStopTheOthers() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        indexed(SameProductSettings.DEFAULT, head, twin);
        try (LogCaptor logs = new LogCaptor()) {
            TwinOffersSweepService.SweepReport report = new TwinOffersSweepService(
                    new ProductRepository(operations, List.of("it-missing", VERTICAL)), client, Product.DEFAULT_REPO,
                    () -> List.of("it-missing", VERTICAL), 500, 100).sweep(NOW);
            assertThat(report.updated).isEqualTo(2);
            assertThat(logs.lines()).first().asString().startsWith("ERROR").contains("it-missing");
            assertThat(logs.withStackTrace()).isEqualTo(1);
        }
    }

    /** A twin excluded by a feed between two batches. */
    @Test
    void theOffersOfAnExcludedTwinAreRemoved() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        indexed(ENABLED, head, twin);
        twin.setExcluded(true);
        store(twin);

        assertThat(pass(NOW).updated).isEqualTo(1);
        for (String index : indexes()) {
            assertThat((Map<String, Object>) source(index, HEAD).get("modelGroup")).doesNotContainKey("twins");
            assertThat((Map<String, Object>) source(index, TWIN).get("modelGroup")).containsKey("twins");
        }
    }

    /** The head moves in the sort order between the two searches: read twice, it must not stand for its twin. */
    @Test
    void aPageReadTwiceDoesNotHideAMissingOne() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        indexed(ENABLED, head, twin);
        ProductRepository moving = new ProductRepository(operations, List.of(VERTICAL)) {
            private final List<SearchHits<Product>> answers = new ArrayList<>();

            @Override
            @SuppressWarnings("unchecked")
            public SearchHits<Product> search(Query query, String index) {
                // The head, the head again, then nothing
                answers.add(answers.isEmpty() ? super.search(query, index)
                        : answers.size() == 1 ? answers.getFirst() : mock(SearchHits.class));
                return answers.getLast();
            }
        };

        try (LogCaptor logs = new LogCaptor()) {
            TwinOffersSweepService.SweepReport report = new TwinOffersSweepService(moving, client,
                    Product.DEFAULT_REPO, () -> List.of(VERTICAL), 1, 100).sweep(NOW);
            assertThat(report.read + report.changed + report.updated).isZero();
            // Expected while the batch writes: a warning without stack trace
            assertThat(logs.lines()).first().asString().startsWith("WARN").contains("1 pages read out of 2");
            assertThat(logs.withStackTrace()).isZero();
        }
    }

    @Test
    void aWriteRefusedByTheGlobalIndexAloneIsRepeated() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        indexed(ENABLED, head, twin);
        twin.getPrice().setOffers(new HashSet<>(List.of(offer("fnac.com", 459, 0))));
        store(twin);
        TwinOffersSweepService service = sweep(100);

        client.indices().putSettings(s -> s.index(Product.DEFAULT_REPO).settings(i -> i.blocks(b -> b.write(true))));
        TwinOffersSweepService.SweepReport refused = service.sweep(NOW);
        assertThat(refused.failed).isEqualTo(1);
        assertThat(refused.firstFailure).contains(id(HEAD));
        client.indices().putSettings(s -> s.index(Product.DEFAULT_REPO).settings(i -> i.blocks(b -> b.write(false))));
        client.indices().refresh(r -> r.index(indexes()));
        String verticalIndex = indexes().getLast();
        assertThat(twinPrices(source(verticalIndex, HEAD))).contains(459.0);

        // The index of the vertical shows no difference any more
        assertThat(service.sweep(NOW).updated).isEqualTo(1);
        assertThat(twinPrices(source(Product.DEFAULT_REPO, HEAD))).contains(459.0);
        client.indices().refresh(r -> r.index(indexes()));
        assertThat(service.sweep(NOW).updated).isZero();
    }

    @Test
    void anIncompleteReadWritesNothing() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        // Without the last sort key on both, the second search misses the other page
        head.getGtinInfos().setNormalizedGtin14(null);
        twin.getGtinInfos().setNormalizedGtin14(null);
        indexed(ENABLED, head, twin);

        TwinOffersSweepService.SweepReport report = new TwinOffersSweepService(
                new ProductRepository(operations, List.of(VERTICAL)), client, Product.DEFAULT_REPO,
                () -> List.of(VERTICAL), 1, 100).sweep(NOW);
        assertThat(report.read).isZero();
        assertThat(report.changed + report.updated).isZero();
        for (String index : indexes()) {
            assertThat(twinPrices(source(index, HEAD))).contains(479.0);
        }
    }

    @Test
    void theMaximumOfWritesLeavesTheOthersToTheNextPass() throws IOException {
        Product head = page(HEAD, "WFQP901418VM 9 kg", offer("darty.com", 499, 1));
        Product twin = page(TWIN, "WFQP901418VM blanc", offer("fnac.com", 479, 1));
        // As after an activation, the batch not run yet
        indexed(SameProductSettings.DEFAULT, head, twin);

        TwinOffersSweepService.SweepReport first = sweep(1).sweep(NOW);
        assertThat(first.updated).isEqualTo(1);
        assertThat(first.postponed).isEqualTo(1);
        client.indices().refresh(r -> r.index(indexes()));
        TwinOffersSweepService.SweepReport second = sweep(1).sweep(NOW);
        assertThat(second.updated).isEqualTo(1);
        assertThat(second.postponed).isZero();
    }

    /** Both indexes, with the pages as the batch step leaves them. */
    private static void indexed(SameProductSettings settings, Product... pages) throws IOException {
        operations.indexOps(Product.class).createWithMapping();
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.CREATED);
        BatchService.assignSameProductGroups(List.of(pages), vertical(), settings);
        assertThat(pages[0].getModelGroup().getGtins()).hasSize(pages.length);
        store(pages);
    }

    private static void store(Product... pages) throws IOException {
        new ProductRepository(operations, List.of(VERTICAL)).store(List.of(pages));
        client.indices().refresh(r -> r.index(indexes()));
    }

    private static TwinOffersSweepService sweep(int maxWrites) {
        return new TwinOffersSweepService(new ProductRepository(operations, List.of(VERTICAL)), client,
                Product.DEFAULT_REPO, () -> List.of(VERTICAL), 500, maxWrites);
    }

    private static TwinOffersSweepService.SweepReport pass(long now) throws IOException {
        TwinOffersSweepService.SweepReport report = sweep(100).sweep(now);
        client.indices().refresh(r -> r.index(indexes()));
        return report;
    }

    /** The global index, then the index of the vertical. */
    private static List<String> indexes() {
        return List.of(Product.DEFAULT_REPO, VerticalIndexManager.alias(VERTICAL));
    }

    /** The page is no longer proved, so no longer read. */
    private static void unproven(long id) throws IOException {
        for (String index : indexes()) {
            client.update(u -> u.index(index).id(id(id))
                    .doc(Map.of("modelGroup", Map.of("confidence", "UNPROVEN"))), Map.class);
        }
        client.indices().refresh(r -> r.index(indexes()));
    }

    private static void regroup(String index, long id, List<String> gtins) {
        try {
            client.update(u -> u.index(index).id(id(id)).doc(Map.of("modelGroup", Map.of("gtins", gtins))), Map.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    /** Prices carried by the offers of the twins in a stored head; independent of the timestamps in the same tree. */
    private static List<Double> twinPrices(Map<?, ?> source) {
        List<Double> prices = new java.util.ArrayList<>();
        collectPrices(((Map<?, ?>) source.get("modelGroup")).get("twins"), prices);
        return prices;
    }

    private static void collectPrices(Object node, List<Double> prices) {
        if (node instanceof Map<?, ?> map) {
            map.forEach((k, v) -> {
                if ("price".equals(k) && v instanceof Number n) {
                    prices.add(n.doubleValue());
                } else {
                    collectPrices(v, prices);
                }
            });
        } else if (node instanceof Iterable<?> items) {
            items.forEach(i -> collectPrices(i, prices));
        }
    }

    private static Map<String, Object> source(String index, long id) throws IOException {
        return client.get(g -> g.index(index).id(id(id)), Map.class).source();
    }

    private static String id(long id) {
        return String.valueOf(id);
    }

    private static AggregatedPrice offer(String merchant, double price, int ageInHours) {
        AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
        offer.setDatasourceName(merchant);
        offer.setUrl("https://" + merchant + "/offer");
        offer.setProductState(ProductCondition.NEW);
        offer.setTimeStamp(NOW - Duration.ofHours(ageInHours).toMillis());
        return offer;
    }

    private static VerticalIndexManager verticalManager(VerticalIndexMappingFactory factory) {
        return new VerticalIndexManager(operations, mock(VerticalsConfigService.class), factory,
                (vertical, index, since) -> {
                }, List.of(), Clock.systemUTC());
    }

    private static VerticalConfig vertical() {
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId(VERTICAL);
        AttributeConfig weight = new AttributeConfig();
        weight.setKey("WEIGHT");
        weight.setGovernance(new AttributeGovernance(MatrixStatus.LEGACY, List.of(), null, null, Set.of(), List.of(),
                null));
        vertical.setAttributesConfig(new AttributesConfig(List.of(weight)));
        return vertical;
    }

    private static void weighing(Product page, String weight) {
        IndexedAttribute attribute = new IndexedAttribute("WEIGHT", weight);
        attribute.setProvenance(new ValueProvenance("ICECAT", "icecat.biz", "Weight", 94, NOW, SourceConfidence.HIGH));
        page.getAttributes().getIndexed().put("WEIGHT", attribute);
    }

    /** The mapping without {@code modelGroup}, as before GOU-5502. */
    @SuppressWarnings("unchecked")
    private static Document withoutModelGroup(Document mapping) {
        assertThat(((Map<String, Object>) mapping.get("properties")).remove("modelGroup")).isNotNull();
        return mapping;
    }

    @SuppressWarnings("unchecked")
    private static Document withoutLines(Document mapping) {
        Map<String, Map<String, Object>> fields = (Map<String, Map<String, Object>>) mapping.get("properties");
        Map<String, Object> group = (Map<String, Object>) fields.get("modelGroup").get("properties");
        for (String field : List.of("challengerId", "name", "lineKey", "lineHeadId", "lineChallengerId", "lineHead",
                "shade", "line", "variants", "clicks")) {
            assertThat(group.remove(field)).as(field).isNotNull();
        }
        return mapping;
    }

    @SuppressWarnings("unchecked")
    private static Document withoutTwins(Document mapping) {
        Map<String, Map<String, Object>> fields = (Map<String, Map<String, Object>>) mapping.get("properties");
        assertThat(((Map<String, Object>) fields.get("modelGroup").get("properties")).remove("twins")).isNotNull();
        assertThat(((Map<String, Object>) fields.get("modelGroup").get("properties")).remove("twinAttributes"))
                .isNotNull();
        return mapping;
    }

    private static List<String> idsWith(String index, String field, String value) throws IOException {
        return client.search(s -> s.index(index).query(q -> q.term(t -> t.field(field).value(value))), Map.class)
                .hits().hits().stream().map(hit -> hit.id()).sorted().toList();
    }

    private static String concreteIndex(String alias) throws IOException {
        return client.indices().getAlias(a -> a.name(alias)).aliases().keySet().iterator().next();
    }

    private static Product page(long id, String title, AggregatedPrice... offers) {
        Product product = new Product(id);
        product.setVertical(VERTICAL);
        product.setLastChange(System.currentTimeMillis());
        product.getGtinInfos().setNormalizedGtin14(String.format("%014d", id));
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "HISENSE");
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "WFQP901418VM");
        product.getOfferNames().add(title);
        ProductDuplicateGroup group = new ProductDuplicateGroup();
        group.setKey(VERTICAL + "|HISENSE|WFQP901418VM");
        group.setVertical(VERTICAL);
        group.setMasterId(6_901_101_826_053L);
        product.setDuplicateGroup(group);
        for (AggregatedPrice offer : offers) {
            product.getPrice().addOffer(offer);
        }
        return product;
    }

    /** Logs of the pass while it is open. */
    private static final class LogCaptor implements AutoCloseable {

        private final Logger logger = (Logger) LoggerFactory.getLogger(TwinOffersSweepService.class);
        private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

        LogCaptor() {
            appender.start();
            logger.addAppender(appender);
        }

        List<String> lines() {
            return appender.list.stream().map(event -> event.getLevel() + " " + event.getFormattedMessage()).toList();
        }

        long withStackTrace() {
            return appender.list.stream().filter(event -> event.getThrowableProxy() != null).count();
        }

        @Override
        public void close() {
            logger.detachAppender(appender);
        }
    }
}
