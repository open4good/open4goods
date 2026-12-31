package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.LineSummary;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantPrices;
import org.open4goods.model.product.VariantPrices.BestPrice;
import org.open4goods.model.product.VariantSummaries;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductLineDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataAccessResourceFailureException;

/** What the shared reader keeps of the summaries the batch and the pass stored (ADR 0031, GOU-5760). */
class ProductVariantsServiceTest {

    private static final String VERTICAL = "smartphones";
    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
    private static final long FRESH = NOW.minus(Duration.ofHours(3)).toEpochMilli();
    private static final long STALE = NOW.minus(Duration.ofDays(30)).toEpochMilli();
    private static final long PAGE = 8_806_095_000_001L;
    private static final long BLUE = 8_806_095_000_002L;
    private static final long GONE = 8_806_095_000_003L;

    private final Map<Long, Product> stored = new HashMap<>();
    private ProductRepository repository;
    private VerticalConfig vertical;
    private ProductVariantsService service;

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
        ProductI18nElements home = new ProductI18nElements();
        home.setVerticalHomeUrl("smartphones");
        vertical.setI18n(Map.of("fr", home));
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        service = new ProductVariantsService(mock(VerticalsConfigService.class), new VariantsProperties(), freshness,
                repository);
        stored.put(BLUE, other(BLUE, VERTICAL));
        stored.put(GONE, other(GONE, "tablets"));
    }

    @Test
    void theLineKeepsItsFreshPricesNewAndUsedApart() {
        Product head = page(PAGE);
        head.getModelGroup().setLineHead(true);
        head.getModelGroup().setLine(new LineSummary(Map.of(Market.FR,
                new VariantPrices(best(799.0, 3, FRESH, null), best(520.0, 1, FRESH, null))),
                List.of("Bleu", "Noir")));

        ProductVariantsService.Line line = service.line(head, Edition.FR_FR);

        assertThat(line.name()).isEqualTo("Galaxy S25");
        assertThat(line.prices().newPrice().price()).isEqualTo(799.0);
        assertThat(line.prices().usedPrice().price()).isEqualTo(520.0);
        assertThat(line.colors()).containsExactly("Bleu", "Noir");
        assertThat(service.line(head, Edition.DE_AT).prices()).as("no price in Austria").isNull();
    }

    @Test
    void aStalePriceIsDroppedUnlessItsOfferIsStillValid() {
        Product head = page(PAGE);
        head.getModelGroup().setLineHead(true);
        head.getModelGroup().setLine(new LineSummary(Map.of(Market.FR,
                new VariantPrices(best(799.0, 3, STALE, null), best(520.0, 1, STALE, NOW.plusSeconds(60).toEpochMilli()))),
                null));

        ProductVariantsService.Line line = service.line(head, Edition.FR_FR);

        assertThat(line.prices().newPrice()).isNull();
        assertThat(line.prices().usedPrice().price()).as("valid by its end of validity").isEqualTo(520.0);

        head.getModelGroup().setLine(new LineSummary(Map.of(Market.FR,
                new VariantPrices(best(799.0, 3, STALE, null), null)), null));
        assertThat(service.line(head, Edition.FR_FR)).isNull();
    }

    @Test
    void aPageThatDoesNotHeadItsLineOrChangedVerticalHasNoSummary() {
        Product page = page(PAGE);
        page.getModelGroup().setLine(new LineSummary(null, List.of("Noir")));
        assertThat(service.line(page, Edition.FR_FR)).as("not the head").isNull();

        page.getModelGroup().setLineHead(true);
        page.setVertical("tablets");
        assertThat(service.line(page, Edition.FR_FR)).as("moved since the batch").isNull();
        assertThat(service.variants(page, vertical, Edition.FR_FR)).isNull();
        verifyNoInteractions(repository);
    }

    /** GOU-5763: the card of a line head, from its stored summary and variants alone. */
    @Test
    void theCardOfALineShowsItsPricesItsOffersAndOnePagePerColour() {
        VerticalConfig smartphones = smartphones();
        Product head = page(PAGE);
        ProductModelGroup group = head.getModelGroup();
        group.setCandidateKey("smartphones|SAMSUNG|S25");
        group.setLineKey("smartphones|SAMSUNG|S25|128");
        group.setLineHead(true);
        group.setLine(new LineSummary(Map.of(Market.FR,
                new VariantPrices(best(699.0, 5, FRESH, null), best(520.0, 2, FRESH, null))), List.of("BLACK", "BLUE")));
        group.setVariants(new VariantList(5, List.of(
                variant(PAGE, "BLACK", new VariantPrices(best(799.0, 2, FRESH, null), null)),
                variant(PAGE + 5, "BLUE", new VariantPrices(best(750.0, 1, FRESH, null), null)),
                variant(BLUE, "BLUE", new VariantPrices(best(699.0, 2, FRESH, null), best(520.0, 2, FRESH, null))),
                variant(PAGE + 6, null, null),
                new VariantList.Variant(String.valueOf(GONE), 256.0, 12.0, "GREEN", null, Map.of("fr", "other"), null))));

        ProductLineDto card = service.card(head, smartphones, Edition.FR_FR, null);
        assertThat(card.offersCount()).isEqualTo(7);
        assertThat(card.bestPrice()).isEqualTo(card.usedPrice());
        assertThat(card.newPrice().price()).isEqualTo(699.0);
        assertThat(card.newPrice().fullSlug()).as("the page that has the price").contains("/" + BLUE + "-");
        assertThat(card.colors()).extracting(ProductLineDto.Color::color, ProductLineDto.Color::label,
                ProductLineDto.Color::gtin).containsExactly(tuple("BLACK", "Noir", String.valueOf(PAGE)),
                        tuple("BLUE", "Bleu", String.valueOf(BLUE)));

        ProductLineDto onlyNew = service.card(head, smartphones, Edition.FR_FR, ProductCondition.NEW);
        assertThat(onlyNew.offersCount()).isEqualTo(5);
        assertThat(onlyNew.bestPrice()).isEqualTo(onlyNew.newPrice());
        assertThat(service.card(head, smartphones, Edition.DE_AT, null)).as("no price in Austria").isNull();

        // Several memories for this model and capacity: the line has one of them
        group.setLineKey("smartphones|SAMSUNG|S25|128|8");
        assertThat(service.card(head, smartphones, Edition.FR_FR, null).colors()).isEmpty();
        group.setLineKey("smartphones|SAMSUNG|S25|128|12");
        assertThat(service.card(head, smartphones, Edition.FR_FR, null).colors()).hasSize(2);

        // Alone on its line, which has its barcode for key: the id has lost the leading zero, the barcode keeps it
        Product alone = page(Long.parseLong("0840023292187"));
        alone.getModelGroup().setConfidence(Confidence.UNPROVEN);
        alone.getModelGroup().setLineKey("0840023292187");
        alone.getModelGroup().setLineHead(true);
        alone.getModelGroup().setLine(group.getLine());
        alone.getModelGroup().setVariants(new VariantList(2, List.of(variant(PAGE, "BLACK", null),
                new VariantList.Variant("840023292187", 128.0, null, "BLUE", null, Map.of("fr", "moto"), null))));
        assertThat(service.card(alone, smartphones, Edition.FR_FR, null).colors())
                .extracting(ProductLineDto.Color::color).containsExactly("BLUE");
        verifyNoInteractions(repository);
    }

    /** GOU-5763: two blues of one model are two swatches, as on the mockup; a page that only says "bleu" adds none. */
    @Test
    void theCardShowsOneSwatchPerShade() {
        VerticalConfig smartphones = smartphones();
        Product head = page(PAGE);
        ProductModelGroup group = head.getModelGroup();
        group.setCandidateKey("smartphones|SAMSUNG|S25");
        group.setLineKey("smartphones|SAMSUNG|S25|128");
        group.setLineHead(true);
        group.setLine(new LineSummary(Map.of(Market.FR, new VariantPrices(best(699.0, 5, FRESH, null), null)),
                List.of("BLACK", "BLUE")));
        group.setVariants(new VariantList(6, List.of(shade(PAGE, "BLACK", "NOIRE", 720),
                shade(PAGE + 1, "BLUE", "BLEU NUIT", 750), shade(PAGE + 2, "BLUE", "BLEU NUIT", 740),
                shade(PAGE + 3, "BLUE", "BLEU CLAIR", 760), shade(PAGE + 4, "BLUE", "BLEU", 699),
                shade(PAGE + 5, "BLUE", null, 710))));

        assertThat(service.card(head, smartphones, Edition.FR_FR, null).colors())
                .extracting(ProductLineDto.Color::color, ProductLineDto.Color::shade, ProductLineDto.Color::label,
                        ProductLineDto.Color::gtin)
                .containsExactly(tuple("BLACK", null, "Noir", String.valueOf(PAGE)),
                        tuple("BLUE", "bleu clair", "Bleu clair", String.valueOf(PAGE + 3)),
                        tuple("BLUE", "bleu nuit", "Bleu nuit", String.valueOf(PAGE + 2)));
    }

    /**
     * GOU-5763: a model sold with 8 and 12 GB, and a blue page whose 8 GB is in its titles only. Its line has its price
     * and its colour: the card must link to it and show its swatch.
     */
    @Test
    void theCardKeepsAPageWhoseMemoryIsInItsTitlesOnly() {
        VerticalConfig smartphones = smartphones();
        Product black = phone(PAGE, "BLACK", 8.0, "Samsung Galaxy S25 128 Go 8 Go RAM Noir", 500);
        Product blue = phone(BLUE, "BLUE", null, "Samsung Galaxy S25 128 Go 8 Go RAM Bleu", 400);
        Product white = phone(GONE, "WHITE", 12.0, "Samsung Galaxy S25 128 Go 12 Go RAM Blanc", 700);
        List<Product> model = List.of(black, blue, white);
        Duration maxAge = new OfferFreshnessProperties().getMaxAge();
        VariantLines.assign(model, smartphones, SameProductCorrections.NONE, NOW.toEpochMilli(), maxAge);
        VariantSummaries.assign(model, smartphones, NOW.toEpochMilli(), maxAge);

        assertThat(blue.getModelGroup().getLineKey()).isEqualTo(black.getModelGroup().getLineKey()).endsWith("|128|8");
        Product head = Boolean.TRUE.equals(black.getModelGroup().getLineHead()) ? black : blue;
        ProductLineDto card = service.card(head, smartphones, Edition.FR_FR, null);

        assertThat(card.offersCount()).isEqualTo(2);
        assertThat(card.newPrice().price()).isEqualTo(400.0);
        assertThat(card.newPrice().fullSlug()).as("the page that sells at 400").contains("/" + BLUE + "-");
        assertThat(card.colors()).extracting(ProductLineDto.Color::color).containsExactly("BLACK", "BLUE");
        assertThat(service.card(white, smartphones, Edition.FR_FR, null).colors())
                .extracting(ProductLineDto.Color::color).containsExactly("WHITE");
    }

    @Test
    void aVariantThatLeftTheVerticalIsDroppedAndTheOthersKeepTheirFreshPrices() {
        Product page = page(PAGE);
        page.getModelGroup().setVariants(new VariantList(3, List.of(
                variant(PAGE, "Noir", new VariantPrices(best(799.0, 2, FRESH, null), null)),
                variant(BLUE, "Bleu", new VariantPrices(best(789.0, 1, STALE, null), null)),
                variant(GONE, "Vert", new VariantPrices(best(700.0, 1, FRESH, null), null)))));

        ProductVariantsService.Variants variants = service.variants(page, vertical, Edition.FR_FR);

        assertThat(variants.count()).isEqualTo(2);
        assertThat(variants.variants()).extracting(ProductVariantsService.Variant::color).containsExactly("Noir",
                "Bleu");
        ProductVariantsService.Variant own = variants.variants().getFirst();
        assertThat(own.current()).isTrue();
        assertThat(own.hasOffer()).isTrue();
        assertThat(own.url()).isEqualTo("/smartphones/" + PAGE + "-galaxy-s25");
        ProductVariantsService.Variant blue = variants.variants().get(1);
        assertThat(blue.current()).isFalse();
        assertThat(blue.hasOffer()).as("its only offer is stale").isFalse();
        verify(repository).multiGetFields(List.of(BLUE, GONE), "id", "vertical");
    }

    @Test
    void aJoinedPageShowsTheProductOfItsHeadAsItsOwn() {
        Product twin = page(PAGE + 10);
        twin.getModelGroup().setHeadId(PAGE);
        twin.getModelGroup().setVariants(new VariantList(1, List.of(variant(PAGE, "Noir", null))));

        assertThat(service.variants(twin, vertical, Edition.FR_FR).variants().getFirst().current()).isTrue();
        verifyNoInteractions(repository);
    }

    @Test
    void aFailedReadServesThePageWithoutItsVariants() {
        when(repository.multiGetFields(anyCollection(), any(String[].class)))
                .thenThrow(new DataAccessResourceFailureException("down"));
        Product page = page(PAGE);
        page.getModelGroup().setVariants(new VariantList(2, List.of(variant(PAGE, "Noir", null),
                variant(BLUE, "Bleu", null))));

        assertThat(service.variants(page, vertical, Edition.FR_FR)).isNull();
    }

    private static VerticalConfig smartphones() {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver()).getConfigById(VERTICAL);
    }

    private static VariantList.Variant shade(long gtin, String color, String shade, double price) {
        return new VariantList.Variant(String.valueOf(gtin), 128.0, 12.0, color, shade, Map.of("fr", gtin + "-galaxy-s25"),
                Map.of(Market.FR, new VariantPrices(best(price, 1, FRESH, null), null)));
    }

    /** A page of the Galaxy S25 128 GB as the feeds give it, not linked yet. */
    private static Product phone(long id, String color, Double memory, String title, double price) {
        Product page = page(id);
        page.setModelGroup(null);
        page.setOfferNames(Set.of(title));
        page.getNames().getUrl().put("fr", id + "-galaxy-s25");
        page.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "SAMSUNG");
        page.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", color));
        capacity(page, "STORAGE_CAPACITY", 128.0);
        capacity(page, "RAM_CAPACITY", memory);
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName("shop");
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setProductState(ProductCondition.NEW);
        offer.setTimeStamp(FRESH);
        page.setPrice(new AggregatedPrices());
        page.getPrice().addOffer(offer);
        return page;
    }

    private static void capacity(Product page, String key, Double value) {
        if (value != null) {
            IndexedAttribute attribute = new IndexedAttribute(key, String.valueOf(value.intValue()));
            attribute.setNumericValue(value);
            page.getAttributes().getIndexed().put(key, attribute);
        }
    }

    private static Product page(long id) {
        Product product = new Product(id);
        product.setVertical(VERTICAL);
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical(VERTICAL);
        group.setName("Galaxy S25");
        group.setConfidence(Confidence.CERTAIN);
        group.setHeadId(id);
        product.setModelGroup(group);
        return product;
    }

    private static Product other(long id, String vertical) {
        Product product = new Product(id);
        product.setVertical(vertical);
        return product;
    }

    private static VariantList.Variant variant(long gtin, String color, VariantPrices prices) {
        return new VariantList.Variant(String.valueOf(gtin), 128.0, 12.0, color, null,
                Map.of("fr", gtin + "-galaxy-s25"), prices == null ? null : Map.of(Market.FR, prices));
    }

    private static BestPrice best(double price, int offers, long timeStamp, Long expiresAt) {
        return new BestPrice(price, offers, timeStamp, expiresAt);
    }
}
