package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.SameProductConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductNearModelDifferenceDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductNearModelDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.dao.DataAccessResourceFailureException;
import org.yaml.snakeyaml.Yaml;

/** Which page a separate one links, and the difference it shows (GOU-5753). The verdicts are those of the real batch. */
class ProductNearModelServiceTest {

    private static final String VERTICAL = "washing-machine";
    /** An UPC-12: its GTIN is padded with zeros, unlike the id of the document. */
    private static final long PAGE = 400_000_000_001L;
    private static final long B = 4_000_000_000_002L;
    private static final long C = 4_000_000_000_003L;
    private static final long D = 4_000_000_000_004L;

    private final Map<Long, Product> stored = new HashMap<>();
    private ProductRepository repository;
    private SameProductProperties properties;
    private VerticalConfig vertical;
    private ProductNearModelService service;

    @BeforeEach
    void setUp() {
        repository = mock(ProductRepository.class);
        when(repository.multiGetFields(anyCollection(), any(String[].class))).thenAnswer(call -> {
            Map<Long, Product> found = new HashMap<>(stored);
            found.keySet().retainAll(call.<Collection<Long>>getArgument(0));
            return found;
        });
        vertical = new VerticalConfig();
        vertical.setId(VERTICAL);
        vertical.setI18n(Map.of("fr", home("lave-linge"), "de", home("waschmaschinen")));
        vertical.setSameProduct(new SameProductConfig());
        vertical.getSameProduct().setNearModel(true);
        vertical.getSameProduct().setLabelAttributes(List.of("SPIN", "CLASS", "TYPE", "DIAGONALE_POUCES",
                "NOISE"));
        vertical.setAttributesConfig(new AttributesConfig(List.of(
                attribute("SPIN", "Vitesse d'essorage", "tr/min"), attribute("CLASS", "Classe énergétique (SDR)", null),
                coded(attribute("TYPE", "Type de pose", null)), sized(),
                attribute("NOISE", "Niveau sonore (essorage)", "dB"))));
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigById(VERTICAL)).thenReturn(vertical);
        properties = new SameProductProperties();
        service = new ProductNearModelService(repository, new SameProductViewService(verticals, properties));
    }

    // Choice of the page to link

    @Test
    void anUnprovenPageLinksTheHeadOfTheJoinedPagesRatherThanTheMaster() {
        Product page = unproven(B, B, C, D);
        head(stored.get(D));

        ProductNearModelDto near = map(page);

        assertThat(near).isEqualTo(new ProductNearModelDto("UNPROVEN", D, "ACME X" + D, "/lave-linge/" + D + "-acme",
                null));
        verify(repository, times(1)).multiGetFields(anyCollection(), any(String[].class));
    }

    @Test
    void withoutJoinedPagesItLinksTheMasterThenTheFirstOtherPage() {
        assertThat(map(unproven(C, B, C, D)).gtin()).as("master").isEqualTo(C);
        // A certain page alone in its case is its own head: it is not the head of joined pages
        stored.get(D).setModelGroup(group(Relation.UNCERTAIN, Confidence.CERTAIN, D));
        stored.get(D).getModelGroup().setHead(true);
        assertThat(map(unproven(PAGE, D, C, B)).gtin()).as("the page is the master").isEqualTo(B);
        assertThat(map(unproven(null, D, C, B)).gtin()).as("no master").isEqualTo(B);
    }

    @Test
    void aPageOfAnotherVerticalGoneOrWithoutPathIsNotLinked() {
        Product page = unproven(B, B, C, D);
        head(stored.get(B));
        stored.get(B).setVertical("dishwasher");
        assertThat(map(page).gtin()).as("the head has moved").isEqualTo(C);

        stored.remove(C);
        stored.get(D).getNames().getUrl().clear();
        assertThat(map(page)).as("moved, deleted, without slug").isNull();
        // No German slug: no Austrian page, never a link to the French one
        assertThat(service.map(unproven(B, B), vertical, Edition.DE_AT)).isNull();
        assertThat(map(unproven(PAGE))).as("no other candidate").isNull();
    }

    /** The head was joined in another vertical, then moved to this one: its link is stale. */
    @Test
    void aStaleHeadIsOnlyACandidate() {
        Product page = unproven(B, B, C);
        head(stored.get(C));
        stored.get(C).getModelGroup().setVertical("dishwasher");

        assertThat(map(page).gtin()).isEqualTo(B);
    }

    @Test
    void anUnprovenPageNeverShowsADifference() {
        Product page = unproven(B, B);
        page.getModelGroup().setEvidence(List.of(new Evidence(EvidenceKind.TITLE, "OTHER_MODEL", "Acme Y", null, null),
                new Evidence(EvidenceKind.MEASURE, "KILOGRAMS", "9.0", "7.0", page.gtin())));

        assertThat(map(page)).isNotNull().extracting(ProductNearModelDto::difference).isNull();
    }

    // Nothing to read

    @Test
    void nothingIsReadWithoutFlagVerdictOrVertical() {
        Product page = unproven(B, B);
        page.setVertical("dishwasher");
        assertThat(map(page)).as("moved since the batch").isNull();
        page.setVertical(VERTICAL);
        page.getModelGroup().setConfidence(Confidence.CERTAIN);
        assertThat(map(page)).as("certain, alone in its case").isNull();
        page.getModelGroup().setConfidence(null);
        assertThat(map(page)).isNull();
        page.getModelGroup().setConfidence(Confidence.UNPROVEN);
        page.getModelGroup().setRelation(Relation.SAME_PRODUCT);
        assertThat(map(page)).as("joined").isNull();
        page.getModelGroup().setRelation(Relation.UNCERTAIN);
        page.getDuplicateGroup().setVertical("dishwasher");
        assertThat(map(page)).as("stale candidates").isNull();
        page.getDuplicateGroup().setVertical(VERTICAL);
        vertical.getSameProduct().setNearModel(false);
        vertical.getSameProduct().setEnabled(true);
        properties.setEnabledVerticals(Set.of(VERTICAL));
        assertThat(map(page)).as("the joined view is another flag").isNull();
        page.setModelGroup(null);
        properties.setNearModelVerticals(Set.of(VERTICAL));
        assertThat(map(page)).as("no verdict").isNull();
        verifyNoInteractions(repository);

        assertThat(map(unproven(B, B))).as("on by the environment").isNotNull();
    }

    @Test
    void theVerticalsNeverConcernedStayOff() {
        vertical.setId("laptop");
        assertThat(SameProductGroups.isNearModelEnabled(vertical, Set.of("laptop"))).isFalse();
        vertical.setId("smartphones");
        assertThat(SameProductGroups.isNearModelEnabled(vertical, Set.of("smartphones"))).isFalse();
        assertThat(SameProductGroups.isNearModelEnabled(null, Set.of())).isFalse();
    }

    @Test
    void aFailedReadLeavesThePageWithoutNearModel() {
        Product page = unproven(B, B);
        when(repository.multiGetFields(anyCollection(), any(String[].class)))
                .thenThrow(new DataAccessResourceFailureException("down"))
                .thenThrow(new IllegalArgumentException("No enum constant Relation.FAMILY"));

        assertThat(map(page)).as("Elasticsearch down").isNull();
        assertThat(map(page)).as("a candidate that cannot be read back").isNull();
        verify(repository, times(2)).multiGetFields(anyCollection(), any(String[].class));
    }

    // Differences, from the verdicts of the batch

    /** The names of the measures come from the model: a new or renamed one must get its text here. */
    @ParameterizedTest
    @CsvSource({ "9 kg, 7 kg, KILOGRAMS, Capacité, 9, 7, kg", "'7,5 kg', 9 kg, KILOGRAMS, Capacité, '7,5', 9, kg",
            "55 pouces, 65 pouces, INCHES, Diagonale, 55, 65, pouces", "250 L, 350 L, LITRES, Volume, 250, 350, L",
            "14 couverts, 10 couverts, PLACE_SETTINGS, Capacité, 14, 10, couverts" })
    void aMeasureOfTheTitlesIsReadyToDisplay(String here, String there, String key, String name, String value,
            String otherValue, String unit) {
        Product page = judged(SameProductCorrections.NONE, "Acme WFQP901418VM " + here, "Acme WFQP901418VM " + there);

        assertThat(map(page)).isEqualTo(new ProductNearModelDto("CONTRADICTED", B, "ACME X" + B, "/lave-linge/" + B
                + "-acme", new ProductNearModelDifferenceDto("MEASURE", key, name, value, otherValue, unit)));
    }

    /** GOU-5890: only the colour differs, else the other difference is shown. */
    @Test
    void anotherColourIsShownInTheLanguageOfTheEditionAndOnlyWhenNothingElseDiffers() {
        vertical.getSameProduct().setColors(Map.of("WHITE", List.of("blanc"), "BLACK", List.of("noir")));
        Product page = judged(SameProductCorrections.NONE, "Acme WFQP901418VM blanc", "Acme WFQP901418VM noir");
        stored.get(B).getNames().getUrl().put("de", "acme-de");

        assertThat(map(page).difference())
                .isEqualTo(new ProductNearModelDifferenceDto("MEASURE", "COLOR", "Couleur", "blanc", "noir", null));
        assertThat(service.map(page, vertical, Edition.DE_AT).difference())
                .isEqualTo(new ProductNearModelDifferenceDto("MEASURE", "COLOR", "Farbe", "Weiß", "Schwarz", null));

        page = judged(SameProductCorrections.NONE, "Acme WFQP901418VM blanc 7 kg", "Acme WFQP901418VM noir 9 kg");
        assertThat(map(page).difference().key()).isEqualTo("KILOGRAMS");
    }

    /** Every family of the shipped verticals has a text, or its pages would lose the difference. */
    @Test
    void everyColourFamilyOfTheVerticalsHasATextInEachLanguage() throws IOException {
        Set<String> families = new TreeSet<>();
        for (String id : List.of("dishwasher", "washing-machine", "refrigerator", "oven", "tv")) {
            try (InputStream yaml = getClass().getResourceAsStream("/verticals/" + id + ".yml")) {
                Map<String, Object> config = new Yaml().load(yaml);
                families.addAll(((Map<String, Map<String, ?>>) config.get("sameProduct")).get("colors").keySet());
            }
        }

        assertThat(families).contains("WHITE", "GREY", "BLACK").allSatisfy(family -> {
            assertThat(EditionTexts.text(Edition.FR_FR, "near-model.COLOR." + family)).isNotBlank();
            assertThat(EditionTexts.text(Edition.DE_AT, "near-model.COLOR." + family)).isNotBlank();
        });
    }

    @ParameterizedTest
    @CsvSource({ "SPIN, 1400.0, 1200, Vitesse d'essorage, 1400, 1200, tr/min", "CLASS, A, C, Classe énergétique (SDR), A, C,",
            "NOISE, 72, 76, Niveau sonore (essorage), 72, 76, dB",
            "DIAGONALE_POUCES, 54.6, 65, Diagonale, '54,6', 65, '\"'", "DIAGONALE_POUCES, 55 pouces, 65, Diagonale (en pouces), 55 pouces, 65,",
            "TYPE, FREE, BUILT_IN, Type de pose, Pose libre, BUILT_IN," })
    void aLabelValueTakesTheNameUnitAndLabelsOfTheMatrix(String key, String here, String there, String name,
            String value, String otherValue, String unit) {
        assertThat(map(labelled(key, here, there)).difference())
                .isEqualTo(new ProductNearModelDifferenceDto("LABEL", key, name, value, otherValue, unit));
    }

    @Test
    void theAustrianPageReadsTheDifferenceInGerman() {
        Product page = judged(SameProductCorrections.NONE, "Acme WFQP901418VM 7,5 kg", "Acme WFQP901418VM 9 kg");
        stored.get(B).getNames().getUrl().put("de", "acme-de");
        assertThat(service.map(page, vertical, Edition.DE_AT)).isEqualTo(new ProductNearModelDto("CONTRADICTED", B,
                "ACME X" + B, "/waschmaschinen/acme-de", new ProductNearModelDifferenceDto("MEASURE", "KILOGRAMS",
                        "Fassungsvermögen", "7,5", "9", "kg")));

        page = labelled("DIAGONALE_POUCES", "54.6", "65.0");
        stored.get(B).getNames().getUrl().put("de", "acme-de");
        assertThat(service.map(page, vertical, Edition.DE_AT).difference())
                .isEqualTo(new ProductNearModelDifferenceDto("LABEL", "DIAGONALE_POUCES", "Diagonale", "54,6", "65", "Zoll"));

        // No German name: the link alone, never the French name
        page = labelled("SPIN", "1400", "1200");
        stored.get(B).getNames().getUrl().put("de", "acme-de");
        assertThat(service.map(page, vertical, Edition.DE_AT).difference()).isNull();
    }

    @Test
    void aLotGivesTheTwoTitlesWithoutSayingWhichOneItIs() {
        vertical.getSameProduct().setBundleTerms(List.of("hotte"));
        Product page = judged(SameProductCorrections.NONE, "Acme WFQP901418VM + hotte", "Acme WFQP901418VM");

        assertThat(map(page).difference()).isEqualTo(new ProductNearModelDifferenceDto("TITLE", "BUNDLE", null,
                "Acme WFQP901418VM + hotte", "Acme WFQP901418VM", null));
        // The merchants write in French: the Austrian page only gets the fact
        stored.get(B).getNames().getUrl().put("de", "acme-de");
        assertThat(service.map(page, vertical, Edition.DE_AT).difference())
                .isEqualTo(new ProductNearModelDifferenceDto("TITLE", "BUNDLE", null, null, null, null));
    }

    @Test
    void aCorrectionNeverShowsItsProof() {
        Product page = judged((id, otherId) -> Optional.of(new Correction(Decision.SEPARATE, "https://proof.example")),
                "Acme WFQP901418VM", "Acme WFQP901418VM");

        assertThat(page.getModelGroup().getEvidence()).extracting(Evidence::value).contains("https://proof.example");
        assertThat(map(page).difference())
                .isEqualTo(new ProductNearModelDifferenceDto("CORRECTION", "SEPARATE", null, null, null, null));
    }

    /** The batch stores the evidence of the page alone first; a measure in doubt carries the page's own GTIN. */
    @Test
    void theDoubtsOfThePageAreNotTheDifferenceWithTheOther() {
        Product page = page(PAGE, "Acme WFQP901418VM 9 kg", "Acme WFQP901418VM 7 kg 14 couverts");
        Product other = page(B, "Acme WFQP901418VM 10 couverts");
        judge(SameProductCorrections.NONE, page, other);

        assertThat(page.getModelGroup().getEvidence()).extracting(Evidence::otherGtin)
                .containsExactly(null, page.gtin(), other.gtin());
        assertThat(map(page).difference().key()).isEqualTo("PLACE_SETTINGS");
    }

    @Test
    void aContradictedPageLinksItsWitnessOnly() {
        Product page = contradicted(new Evidence(EvidenceKind.MEASURE, "KILOGRAMS", "9.0", "7.0", String.valueOf(C)),
                new Evidence(EvidenceKind.MEASURE, "LITRES", "50.0", "70.0", String.valueOf(B)));
        assertThat(map(page).gtin()).isEqualTo(C);

        stored.get(C).setVertical("dishwasher");
        assertThat(map(page)).as("no other page instead").isNull();
    }

    @ParameterizedTest
    @CsvSource({ "MEASURE, DECIBELS, 50.0, 60.0", "MEASURE, KILOGRAMS, , 7.0", "MEASURE, KILOGRAMS, 9.0, ' '",
            "MEASURE, KILOGRAMS, 9.0, 9.0", "MEASURE, , 9.0, 7.0", "MEASURE, COLOR, WHITE, UNKNOWN", "LABEL, UNKNOWN, A, B", "LABEL, CLASS, A, ",
            "TITLE, OTHER_MODEL, Acme X, Acme Y", "CORRECTION, SAME, proof, ", ", KILOGRAMS, 9.0, 7.0" })
    void unknownOrIncompleteEvidenceGivesTheLinkWithoutDifference(EvidenceKind kind, String name, String value,
            String otherValue) {
        ProductNearModelDto near = map(contradicted(new Evidence(kind, name, value, otherValue, String.valueOf(B))));

        assertThat(near).isEqualTo(new ProductNearModelDto("CONTRADICTED", B, "ACME X" + B, "/lave-linge/" + B
                + "-acme", null));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "not a gtin", "0400000000001", "400000000001" })
    void aContradictionWithoutAnotherPageGivesNothing(String otherGtin) {
        assertThat(map(contradicted(new Evidence(EvidenceKind.MEASURE, "KILOGRAMS", "9.0", "7.0", otherGtin)))).isNull();
        assertThat(map(contradicted())).isNull();
        Product page = contradicted();
        page.getModelGroup().setEvidence(null);
        assertThat(map(page)).isNull();
        page.getModelGroup().setEvidence(Arrays.asList((Evidence) null));
        assertThat(map(page)).isNull();
    }

    // Helpers

    private ProductNearModelDto map(Product page) {
        return service.map(page, vertical, Edition.FR_FR);
    }

    /** An unproven page and the other candidates of its group, stored. */
    private Product unproven(Long masterId, long... others) {
        Product page = page(PAGE, "Lave-linge");
        ProductDuplicateGroup candidates = new ProductDuplicateGroup();
        candidates.setVertical(VERTICAL);
        candidates.setMasterId(masterId);
        candidates.getGtins().add(page.gtin());
        for (long other : others) {
            candidates.getGtins().add(stored.computeIfAbsent(other, id -> page(id, "Lave-linge")).gtin());
        }
        page.setDuplicateGroup(candidates);
        page.setModelGroup(group(Relation.UNCERTAIN, Confidence.UNPROVEN, PAGE));
        return page;
    }

    private Product contradicted(Evidence... evidence) {
        Product page = page(PAGE, "Lave-linge");
        stored.put(B, page(B, "Lave-linge"));
        stored.put(C, page(C, "Lave-linge"));
        page.setModelGroup(group(Relation.UNCERTAIN, Confidence.CONTRADICTED, PAGE));
        page.getModelGroup().setEvidence(List.of(evidence));
        return page;
    }

    private static void head(Product product) {
        product.setModelGroup(group(Relation.SAME_PRODUCT, Confidence.CERTAIN, product.getId()));
        product.getModelGroup().setHead(true);
    }

    private static ProductModelGroup group(Relation relation, Confidence confidence, long headId) {
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical(VERTICAL);
        group.setRelation(relation);
        group.setConfidence(confidence);
        group.setHeadId(headId);
        return group;
    }

    /** The first page after the batch judged it against the second one, its master. */
    private Product judged(SameProductCorrections corrections, String title, String otherTitle) {
        Product page = page(PAGE, title);
        judge(corrections, page, page(B, otherTitle));
        return page;
    }

    /** The first page, separated from the second one by a value of the energy label. */
    private Product labelled(String key, String here, String there) {
        Product page = page(PAGE, "Acme WFQP901418VM");
        Product other = page(B, "Acme WFQP901418VM");
        page.getAttributes().getIndexed().put(key, new IndexedAttribute(key, here));
        other.getAttributes().getIndexed().put(key, new IndexedAttribute(key, there));
        page.getExternalIds().setEprel("1");
        other.getExternalIds().setEprel("2");
        judge(SameProductCorrections.NONE, page, other);
        return page;
    }

    private void judge(SameProductCorrections corrections, Product page, Product master) {
        for (Product product : List.of(page, master)) {
            ProductDuplicateGroup candidates = new ProductDuplicateGroup();
            candidates.setKey(VERTICAL + "|ACME|WFQP901418VM");
            candidates.setVertical(VERTICAL);
            candidates.setMasterId(master.getId());
            candidates.setGtins(List.of(page.gtin(), master.gtin()));
            product.setDuplicateGroup(candidates);
        }
        SameProductGroups.assign(List.of(page, master), vertical, corrections, System.currentTimeMillis(),
                Duration.ofDays(2));
        assertThat(page.getModelGroup().getConfidence()).isEqualTo(Confidence.CONTRADICTED);
        stored.put(master.getId(), master);
    }

    private static Product page(long id, String... titles) {
        Product product = new Product(id);
        product.setVertical(VERTICAL);
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "ACME");
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "X" + id);
        product.getNames().getUrl().put("fr", id + "-acme");
        product.setOfferNames(new LinkedHashSet<>(List.of(titles)));
        AggregatedPrice offer = new AggregatedPrice();
        offer.setPrice(400.0);
        offer.setTimeStamp(System.currentTimeMillis());
        product.getPrice().getOffers().add(offer);
        return product;
    }

    private static ProductI18nElements home(String url) {
        ProductI18nElements elements = new ProductI18nElements();
        elements.setVerticalHomeUrl(url);
        return elements;
    }

    private static AttributeConfig attribute(String key, String name, String suffix) {
        AttributeConfig config = new AttributeConfig();
        config.setKey(key);
        config.setName(french(name));
        if (suffix != null) {
            config.setSuffix(french(suffix));
        }
        return config;
    }

    /** Its name repeats its unit in brackets. */
    private static AttributeConfig sized() {
        AttributeConfig config = attribute("DIAGONALE_POUCES", "Diagonale (en pouces)", "\"");
        config.getName().put("de", "Diagonale (in Zoll)");
        config.getSuffix().put("de", "Zoll");
        return config;
    }

    /** One of its two codes has a label. */
    private static AttributeConfig coded(AttributeConfig config) {
        config.setValues(Map.of("FREE", french("Pose libre")));
        return config;
    }

    private static Localisable<String, String> french(String text) {
        Localisable<String, String> texts = new Localisable<>();
        texts.put("fr", text);
        return texts;
    }
}
