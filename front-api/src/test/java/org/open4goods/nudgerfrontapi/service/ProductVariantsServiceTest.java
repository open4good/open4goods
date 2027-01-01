package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.open4goods.model.product.TwinPrices;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantPrices.BestPrice;
import org.open4goods.model.product.VariantPrices;
import org.open4goods.model.product.VariantSummaries;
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
    private static final long BIG = 8_806_095_000_004L;
    private static final String LINE = "smartphones|SAMSUNG|S25|128";
    private static final long GONE = 8_806_095_000_003L;

    private final Map<Long, Product> stored = new HashMap<>();
    private final VariantsProperties properties = new VariantsProperties();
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
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        vertical = verticals.getConfigById(VERTICAL);
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties(),
                Clock.fixed(NOW, ZoneOffset.UTC));
        service = new ProductVariantsService(verticals, properties, freshness,
                repository);
        stored.put(BLUE, other(BLUE, VERTICAL));
        stored.put(BIG, other(BIG, VERTICAL));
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
        properties.setEnabledVerticals(Set.of(VERTICAL));
        assertThat(service.page(page, vertical, Edition.FR_FR).model()).isNull();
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
                variant(PAGE, 128, 12.0, "BLACK", null, new VariantPrices(best(799.0, 2, FRESH, null), null)),
                variant(PAGE + 5, 128, 12.0, "BLUE", null, new VariantPrices(best(750.0, 1, FRESH, null), null)),
                variant(BLUE, 128, 12.0, "BLUE", null, new VariantPrices(best(699.0, 2, FRESH, null), best(520.0, 2, FRESH, null))),
                variant(PAGE + 6, 128, 12.0, null, null, null),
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
        alone.getModelGroup().setVariants(new VariantList(2, List.of(variant(PAGE, 128, 12.0, "BLACK", null, null),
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

    /** GOU-5763: a list of new offers opens the page of a colour that sells new, not the cheapest second-hand one. */
    @Test
    void theSwatchesOpenThePageOfTheConditionFiltered() {
        VerticalConfig smartphones = smartphones();
        Product head = page(PAGE);
        ProductModelGroup group = head.getModelGroup();
        group.setCandidateKey("smartphones|SAMSUNG|S25");
        group.setLineKey("smartphones|SAMSUNG|S25|128");
        group.setLineHead(true);
        VariantPrices usedOnly = new VariantPrices(null, best(400.0, 1, FRESH, null));
        group.setLine(new LineSummary(Map.of(Market.FR,
                new VariantPrices(best(699.0, 1, FRESH, null), best(400.0, 2, FRESH, null))), List.of("BLACK", "BLUE")));
        group.setVariants(new VariantList(3, List.of(shade(PAGE, "BLUE", null, 699),
                variant(PAGE + 1, 128, 12.0, "BLUE", null, usedOnly),
                variant(PAGE + 2, 128, 12.0, "BLACK", null, usedOnly))));

        assertThat(service.card(head, smartphones, Edition.FR_FR, null).colors()).as("no filter: the cheapest")
                .extracting(ProductLineDto.Color::color, ProductLineDto.Color::gtin)
                .containsExactly(tuple("BLACK", String.valueOf(PAGE + 2)), tuple("BLUE", String.valueOf(PAGE + 1)));
        assertThat(service.card(head, smartphones, Edition.FR_FR, ProductCondition.NEW).colors())
                .as("new only: a colour without new offer stays")
                .extracting(ProductLineDto.Color::color, ProductLineDto.Color::gtin)
                .containsExactly(tuple("BLACK", String.valueOf(PAGE + 2)), tuple("BLUE", String.valueOf(PAGE)));
        assertThat(service.card(head, smartphones, Edition.FR_FR, ProductCondition.OCCASION).colors())
                .extracting(ProductLineDto.Color::color, ProductLineDto.Color::gtin)
                .containsExactly(tuple("BLACK", String.valueOf(PAGE + 2)), tuple("BLUE", String.valueOf(PAGE + 1)));
    }

    /** GOU-5763: German names no shade. Two blacks are one "Schwarz", that opens the cheapest page and has no shade. */
    @Test
    void theAustrianCardShowsOneSwatchPerLabel() {
        VerticalConfig smartphones = smartphones();
        Product head = page(PAGE);
        ProductModelGroup group = head.getModelGroup();
        group.setCandidateKey("smartphones|SAMSUNG|S25");
        group.setLineKey("smartphones|SAMSUNG|S25|128");
        group.setLineHead(true);
        group.setLine(new LineSummary(Map.of(Market.AT, new VariantPrices(best(699.0, 5, FRESH, null), null)),
                List.of("BLACK", "BLUE")));
        group.setVariants(new VariantList(5, List.of(austrian(PAGE, "BLACK", "NOIRE", 720),
                austrian(PAGE + 1, "BLACK", "NOIR MINUIT", 699), austrian(PAGE + 2, "BLUE", "BLEU NUIT", 750),
                austrian(PAGE + 3, "BLUE", "BLEU NUIT", 740), austrian(PAGE + 4, "GREEN", null, 800))));

        assertThat(service.card(head, smartphones, Edition.DE_AT, null).colors())
                .extracting(ProductLineDto.Color::color, ProductLineDto.Color::shade, ProductLineDto.Color::label,
                        ProductLineDto.Color::gtin)
                .containsExactly(tuple("BLACK", null, "Schwarz", String.valueOf(PAGE + 1)),
                        tuple("BLUE", "bleu nuit", "Blau", String.valueOf(PAGE + 3)),
                        tuple("GREEN", null, "Grün", String.valueOf(PAGE + 4)));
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

    /** One request serves the swatches, the grid and the Google group; nothing is read when both flags are off. */
    @Test
    void thePageReadsTheOtherVariantsOnceWhateverTheFlagsThatAreOn() {
        Product page = galaxy();

        assertThat(service.page(page, vertical, Edition.FR_FR).model()).as("flags off").isNull();
        verifyNoInteractions(repository);

        properties.setGoogleVerticals(Set.of(VERTICAL));
        ProductVariantsService.PageVariants google = service.page(page, vertical, Edition.FR_FR);
        assertThat(google.group()).isNotNull();
        assertThat(google.model()).as("Google alone shows no swatch").isNull();
        verify(repository, times(1)).multiGetFields(anyCollection(), any(String[].class));

        clearInvocations(repository);
        properties.setEnabledVerticals(Set.of(VERTICAL));
        ProductVariantsService.PageVariants both = service.page(page, vertical, Edition.FR_FR);
        assertThat(both.group()).isEqualTo(google.group());
        assertThat(both.model()).isNotNull();
        verify(repository, times(1)).multiGetFields(List.of(BLUE, BIG, GONE), VariantLines.LINE_NAME_FIELDS);
    }

    @Test
    void theModelIsServedByLineWithoutAPageThatLeftTheVertical() {
        ProductVariantsService.Model model = shown(galaxy(), Edition.FR_FR);

        assertThat(model.count()).isEqualTo(3);
        assertThat(model.linesOnly()).isFalse();
        assertThat(model.lines()).extracting(ProductVariantsService.ModelLine::storage).containsExactly(128.0, 256.0);
        assertThat(model.lines()).extracting(ProductVariantsService.ModelLine::memory).as("one memory a storage")
                .containsOnlyNulls();
        ProductVariantsService.ModelVariant own = model.lines().getFirst().variants().getFirst();
        assertThat(own.variant().current()).isTrue();
        assertThat(own.variant().url()).isEqualTo("/smartphones/" + PAGE + "-galaxy-s25");
        ProductVariantsService.ModelVariant blue = model.lines().getFirst().variants().get(1);
        assertThat(blue.variant().current()).isFalse();
        assertThat(blue.variant().prices()).as("its only offer is stale").isNull();
        VariantPrices big = model.lines().getLast().variants().getFirst().variant().prices();
        assertThat(big.newPrice().price()).isEqualTo(899.0);
        assertThat(big.usedPrice().price()).as("new and used apart").isEqualTo(610.0);
    }

    /** The swatch of the page says what its buy box says, not the price stored up to 10 minutes ago. */
    @Test
    void theProductOfThePageHasThePricesOfItsOwnOffersAndOfItsTwins() {
        Product page = galaxy();
        AggregatedPrice own = offer("fnac.com", 780.0);
        page.setPrice(new AggregatedPrices());
        page.getPrice().setOffers(new HashSet<>(Set.of(own)));

        assertThat(ownPrice(page)).isEqualTo(780.0);

        page.getModelGroup().setTwins(Map.of(Market.FR, new TwinPrices(
                new TwinPrices.MinPrice(750.0, FRESH, ProductCondition.NEW, null), 1, List.of(ProductCondition.NEW),
                List.of(offer("darty.com", 750.0)))));
        assertThat(ownPrice(page)).as("an offer of a joined page").isEqualTo(750.0);

        page.setPrice(null);
        page.getModelGroup().setTwins(null);
        assertThat(ownPrice(page)).as("no offer left, whatever the stored price").isNull();
    }

    @Test
    void aJoinedPageIsItsOwnVariantAndKeepsItsPath() {
        Product twin = galaxy();
        twin.setId(PAGE + 10);
        twin.getNames().getUrl().put("fr", (PAGE + 10) + "-galaxy-s25");

        ProductVariantsService.Variant own = shown(twin, Edition.FR_FR).lines().getFirst().variants().getFirst()
                .variant();

        assertThat(own.current()).isTrue();
        assertThat(own.url()).as("never sent to the head page").isEqualTo("/smartphones/" + (PAGE + 10) + "-galaxy-s25");
    }

    /**
     * The pass of 10 minutes stores the product under another of its barcodes once its head page left the vertical. A
     * barcode keeps its leading zero in the list, not in the id of a page.
     */
    @ParameterizedTest
    @ValueSource(strings = { "8806095000099", "0840493601595" })
    void aProductStoredUnderAnotherOfItsBarcodesIsStillThePage(String joined) {
        Product page = galaxy();
        page.getModelGroup().setGtins(List.of(String.valueOf(PAGE), joined));
        List<VariantList.Variant> pages = new ArrayList<>(page.getModelGroup().getVariants().pages());
        VariantList.Variant own = pages.getFirst();
        pages.set(0, new VariantList.Variant(joined, own.storage(), own.memory(), own.color(), own.shade(), own.url(),
                own.prices()));
        page.getModelGroup().setVariants(new VariantList(4, pages));
        properties.setGoogleVerticals(Set.of(VERTICAL));

        ProductVariantsService.Model model = shown(page, Edition.FR_FR);

        assertThat(model.lines().getFirst().variants().getFirst().variant().current()).isTrue();
        assertThat(model.count()).isEqualTo(3);
        assertThat(service.page(page, vertical, Edition.FR_FR).group()).as("its Google group too").isNotNull();
        verify(repository, times(2)).multiGetFields(List.of(Long.parseLong(joined), BLUE, BIG, GONE),
                VariantLines.LINE_NAME_FIELDS);
    }

    /** The memory names a line only when one storage comes with several; unknown, it stays unsaid. */
    @Test
    void severalMemoriesOfOneStorageAreSeveralLines() {
        Product page = page(PAGE);
        page.getModelGroup().setVariants(new VariantList(3, List.of(
                variant(PAGE, 256, 8.0, "BLACK", null, null), variant(BLUE, 256, 12.0, "BLUE", null, null),
                variant(BIG, 256, null, "BLUE", null, null))));
        stored.get(BLUE).getModelGroup().setLineKey(LINE + "|12");
        stored.get(BIG).getModelGroup().setLineKey(String.valueOf(BIG));

        assertThat(shown(page, Edition.FR_FR).lines()).extracting(ProductVariantsService.ModelLine::memory)
                .containsExactly(8.0, 12.0, null);
    }

    /** A cut list keeps its grid when no cell is missing; stored before {@code linesOnly}, it shows the lines (GOU-5978). */
    @ParameterizedTest
    @CsvSource(value = { "null, true", "true, true", "false, false" }, nullValues = "null")
    void aCutListShowsTheLinesOnlyWhenItLacksACell(Boolean stored, boolean linesOnly) {
        Product page = galaxy();
        page.getModelGroup().setVariants(new VariantList(75, page.getModelGroup().getVariants().pages(), stored));

        ProductVariantsService.Model model = shown(page, Edition.FR_FR);

        assertThat(model.linesOnly()).isEqualTo(linesOnly);
        assertThat(model.count()).isEqualTo(74);
    }

    /** The shade is French: written with its accents in France, replaced by the colour in Austria. */
    @Test
    void theColourIsNamedInTheLanguageOfTheEdition() {
        assertThat(label("BLUE", "BLEU NUIT", Edition.FR_FR)).isEqualTo("Bleu nuit");
        assertThat(label("BLUE", "BLEU OCEAN", Edition.FR_FR)).isEqualTo("Bleu océan");
        assertThat(label("BLACK", "NOIRE", Edition.FR_FR)).as("only the colour").isEqualTo("Noir");
        assertThat(label("BLACK", "BLACK", Edition.FR_FR)).isEqualTo("Noir");
        assertThat(label("BLUE", "BLEU NUIT", Edition.DE_AT)).isEqualTo("Blau");
        assertThat(label(null, "BLEU NUIT", Edition.DE_AT)).as("the colour of the shade").isEqualTo("Blau");
        assertThat(label(null, null, Edition.FR_FR)).as("unknown, never guessed").isNull();
    }

    @Test
    void noModelOnAnUnprovenPageAloneInItsModelOrWhoseReadFails() {
        Product unproven = galaxy();
        unproven.getModelGroup().setConfidence(Confidence.UNPROVEN);
        assertThat(shown(unproven, Edition.FR_FR)).isNull();
        verifyNoInteractions(repository);

        Product alone = galaxy();
        stored.clear();
        assertThat(shown(alone, Edition.FR_FR)).as("alone").isNull();

        when(repository.multiGetFields(anyCollection(), any(String[].class)))
                .thenThrow(new DataAccessResourceFailureException("down"));
        assertThat(shown(galaxy(), Edition.FR_FR)).as("failed read").isNull();
    }

    private ProductVariantsService.Model shown(Product page, Edition edition) {
        properties.setEnabledVerticals(Set.of(VERTICAL));
        return service.page(page, vertical, edition).model();
    }

    private Double ownPrice(Product page) {
        VariantPrices prices = shown(page, Edition.FR_FR).lines().getFirst().variants().getFirst().variant().prices();
        return prices == null ? null : prices.newPrice().price();
    }

    /** The shade tells two swatches of one colour apart, whatever the edition; a word that only names it says nothing. */
    @Test
    void theShadeIsServedAsTheVocabularyWritesItWhenItSaysMoreThanTheColour() {
        assertThat(first("BLUE", "BLEU OCEAN", Edition.FR_FR).shade()).isEqualTo("bleu océan");
        assertThat(first("BLUE", "BLEU OCEAN", Edition.DE_AT).shade()).isEqualTo("bleu océan");
        assertThat(first("BLACK", "NOIRE", Edition.FR_FR).shade()).as("only the colour").isNull();
        assertThat(first("BLUE", null, Edition.FR_FR).shade()).isNull();
    }

    private String label(String color, String shade, Edition edition) {
        return first(color, shade, edition).colorLabel();
    }

    private ProductVariantsService.ModelVariant first(String color, String shade, Edition edition) {
        Product page = page(PAGE);
        page.getModelGroup().setVariants(new VariantList(2, List.of(variant(PAGE, 128, 12.0, color, shade, null),
                variant(BLUE, 128, 12.0, "RED", null, null))));
        return shown(page, edition).lines().getFirst().variants().getFirst();
    }

    private static AggregatedPrice offer(String merchant, double price) {
        return OfferFreshnessServiceTest.offer(merchant, price, ProductCondition.NEW, FRESH);
    }

    /** Galaxy S25: 128 GB black (the page) and blue, 256 GB blue, and a page that left the vertical. */
    private static Product galaxy() {
        Product page = page(PAGE);
        page.getModelGroup().setVariants(new VariantList(4, List.of(
                variant(PAGE, 128, 12.0, "BLACK", null, new VariantPrices(best(799.0, 2, FRESH, null), null)),
                variant(BLUE, 128, 12.0, "BLUE", null, new VariantPrices(best(789.0, 1, STALE, null), null)),
                variant(BIG, 256, 12.0, "BLUE", null,
                        new VariantPrices(best(899.0, 1, FRESH, null), best(610.0, 1, FRESH, null))),
                variant(GONE, 256, 12.0, "GREEN", null, new VariantPrices(best(700.0, 1, FRESH, null), null)))));
        return page;
    }

    private static VerticalConfig smartphones() {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver()).getConfigById(VERTICAL);
    }

    private static VariantList.Variant shade(long gtin, String color, String shade, double price) {
        return new VariantList.Variant(String.valueOf(gtin), 128.0, 12.0, color, shade, Map.of("fr", gtin + "-galaxy-s25"),
                Map.of(Market.FR, new VariantPrices(best(price, 1, FRESH, null), null)));
    }

    private static VariantList.Variant austrian(long gtin, String color, String shade, double price) {
        return new VariantList.Variant(String.valueOf(gtin), 128.0, 12.0, color, shade, Map.of("de", gtin + "-galaxy-s25"),
                Map.of(Market.AT, new VariantPrices(best(price, 1, FRESH, null), null)));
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
        group.setLineKey(LINE);
        product.getNames().getUrl().put("fr", id + "-galaxy-s25");
        product.getNames().getUrl().put("de", id + "-galaxy-s25");
        product.setModelGroup(group);
        return product;
    }

    private static Product other(long id, String vertical) {
        Product product = new Product(id);
        product.setVertical(vertical);
        product.setModelGroup(new ProductModelGroup());
        product.getModelGroup().setLineKey(id == BIG ? "smartphones|SAMSUNG|S25|256" : LINE);
        product.getModelGroup().setName("Galaxy S25");
        return product;
    }

    private static VariantList.Variant variant(long gtin, double storage, Double memory, String color, String shade,
            VariantPrices prices) {
        String slug = gtin + "-galaxy-s25";
        return new VariantList.Variant(String.valueOf(gtin), storage, memory, color, shade,
                Map.of("fr", slug, "de", slug), prices == null ? null : Map.of(Market.FR, prices));
    }

    private static BestPrice best(double price, int offers, long timeStamp, Long expiresAt) {
        return new BestPrice(price, offers, timeStamp, expiresAt);
    }
}
