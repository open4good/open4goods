package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.google.protobuf.util.JsonFormat;
import com.google.shopping.css.v1.CssProductInput;

/** Persisted report and scheduled dry run (GOU-4497): files only, no network. */
@ExtendWith(OutputCaptureExtension.class)
class CssDryRunServiceTest {

    @TempDir
    Path tmp;

    private final ProductRepository repository = mock(ProductRepository.class);
    private CssProperties properties;

    @BeforeEach
    void setUp() {
        properties = new CssProperties();
        properties.setEnabled(true);
        properties.setOutputDirectory(tmp.toString());
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(CssTestFixtures.product(
                CssTestFixtures.offer("shop-a.fr", 100))));
    }

    private CssDryRunService service() {
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigsWithoutDefault(true)).thenReturn(List.of(CssTestFixtures.vertical()));
        MerchantDomainsService domains = mock(MerchantDomainsService.class);
        when(domains.domainResolver()).thenReturn(CssTestFixtures.resolver());
        Clock clock = Clock.fixed(Instant.parse("2026-12-18T04:00:00Z"), ZoneOffset.UTC);
        return new CssDryRunService(repository, verticals, domains, CssTestFixtures.eligibility(properties),
                CssTestFixtures.mapper(properties, clock), properties, clock);
    }

    @Test
    void cronIsDisabledByDefault() {
        assertThat(new CssProperties().getDryRunCron()).isEqualTo("-");
    }

    @Test
    void persistedReportIsReadBackByANewInstanceWithoutRunning() throws Exception {
        CssDryRunReport written = service().run();

        CssDryRunService restarted = service();
        assertThat(restarted.persistedReport()).contains(written);
        assertThat(restarted.persistedReport().orElseThrow().generatedAt()).isEqualTo("2026-12-18T04:00:00Z");
        assertThat(restarted.lastReport()).isNull();
        assertThat(restarted.isRunning()).isFalse();
        verify(repository, times(1)).getProductsMatchingVerticalId(any());
        assertThat(tmp.resolve("report.json.tmp")).doesNotExist();
    }

    /** GOU-4567: the dry run counts the images with added text of the eligible products. */
    @Test
    void reportCountsTheImagesWithAddedText() throws Exception {
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(flagged(true), flagged(false)));

        CssDryRunReport report = service().run();

        assertThat(report.verticals().values()).singleElement()
                .extracting(CssDryRunReport.VerticalReport::eligible, CssDryRunReport.VerticalReport::images)
                .containsExactly(2L, new CssDryRunReport.ImageReport(1, 1, 1));
    }

    /** GOU-4733: every input of the NDJSON carries the tracking parameters on {@code cppLink}, and only there. */
    @Test
    void dryRunFilesCarryTheTrackedCppLink() throws Exception {
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(flagged(false)));

        service().run();

        List<String> lines = Files.readAllLines(tmp.resolve(CssTestFixtures.vertical().getId() + ".ndjson"));
        assertThat(lines).isNotEmpty().allSatisfy(line -> {
            CssProductInput.Builder input = CssProductInput.newBuilder();
            JsonFormat.parser().merge(line, input);
            assertThat(input.getAttributes().getCppLink()).isEqualTo(
                    "https://nudger.fr/televisions/acme-x-100-4006381333931?utm_source=google&utm_medium=css");
            assertThat(input.getAttributes().getHeadlineOfferLink()).doesNotContain("utm_");
        });
    }

    /** GOU-4732: a lone occasion headline offer is counted under its reason and never written to the files. */
    @Test
    void reportCountsTheSingleOfferInHeadlineConditionAndNoFileCarriesOneOffer() throws Exception {
        AggregatedPrice occasion = CssTestFixtures.offer("shop-c.fr", 50);
        occasion.setProductState(ProductCondition.OCCASION);
        Product single = flagged(false);
        single.getPrice().getOffers().add(occasion);
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(single, flagged(false)));

        CssDryRunReport report = service().run();

        CssDryRunReport.VerticalReport tv = report.verticals().values().iterator().next();
        assertThat(tv.eligible()).isEqualTo(1);
        assertThat(tv.exclusions()).containsEntry(CssExclusionReason.SINGLE_OFFER_IN_HEADLINE_CONDITION, 1L);
        List<String> lines = Files.readAllLines(tmp.resolve(CssTestFixtures.vertical().getId() + ".ndjson"));
        assertThat(lines).hasSize(1).allSatisfy(line -> {
            CssProductInput.Builder input = CssProductInput.newBuilder();
            JsonFormat.parser().merge(line, input);
            assertThat(input.getAttributes().getNumberOfOffers()).isGreaterThanOrEqualTo(2);
        });
    }

    /**
     * GOU-4907: the stock of the headline offers that pass every other rule, the same with the setting on or off.
     */
    @Test
    void reportCountsTheStockOfTheHeadlineOffersWhateverTheSetting() throws Exception {
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(
                stocked("shop-a.fr", InStock.INSTOCK), stocked("shop-a.fr", InStock.UNKNOWN),
                stocked("amazon.fr", InStock.UNKNOWN), stocked("amazon.fr", InStock.UNKNOWN),
                stocked("shop-c.fr", InStock.OUTOFSTOCK), stocked("shop-c.fr", null),
                stocked("shop-d.fr", InStock.PRESUMED),
                // Left out by another rule: a single merchant
                CssTestFixtures.product(CssTestFixtures.offer("shop-a.fr", 100, InStock.UNKNOWN))));

        CssDryRunReport off = service().run();
        CssDryRunReport.VerticalReport tvOff = off.verticals().get("tv");
        properties.setRequireConfirmedStock(true);
        CssDryRunReport on = service().run();
        CssDryRunReport.VerticalReport tvOn = on.verticals().get("tv");

        assertThat(tvOff.eligible()).isEqualTo(7);
        assertThat(tvOff.exclusions()).doesNotContainKey(CssExclusionReason.UNCONFIRMED_HEADLINE_STOCK);
        assertThat(tvOn.eligible()).isEqualTo(1);
        // The last product fails both rules
        assertThat(tvOn.exclusions()).containsEntry(CssExclusionReason.UNCONFIRMED_HEADLINE_STOCK, 7L);
        for (CssDryRunReport.VerticalReport tv : List.of(tvOff, tvOn)) {
            assertThat(tv.headlineStock()).isEqualTo(new CssHeadlineStock(1, 3, 1, 1, 1));
            assertThat(tv.unconfirmedBySource()).containsExactlyInAnyOrderEntriesOf(
                    Map.of("amazon.fr", 2L, "shop-c.fr", 2L, "shop-a.fr", 1L, "shop-d.fr", 1L));
        }
        assertThat(service().persistedReport()).contains(on);
        assertThat(Files.readString(tmp.resolve("report.md"))).contains("| tv | 1 | 1 | 3 | 1 | 1 |")
                .contains("| amazon.fr | 2 |");
    }

    /**
     * GOU-4949: the headline offers that pass every other rule, by source and delivery time, the same with the settings
     * on or off, as the stock counts; a listed source below the top changes no line of the files.
     */
    @Test
    void reportCountsTheSourceAndDeliveryTimeOfTheHeadlineOffersWhateverTheSettings() throws Exception {
        List<Integer> days = Arrays.asList(null, 0, 7, 8, 14, 15, 30, 31);
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.concat(
                days.stream().map(d -> deliveredFrom("shop-a.fr", d)),
                Stream.of(deliveredFrom("shop-b.fr", 40), deliveredFrom("shop-b.fr", null),
                        // Left out by another rule: a single merchant
                        CssTestFixtures.product(CssTestFixtures.delivered("shop-a.fr", 100, 40)))));

        CssDryRunReport.VerticalReport off = service().run().verticals().get("tv");
        List<String> linesOff = Files.readAllLines(tmp.resolve("tv.ndjson"));
        properties.setExcludedHeadlineMerchants(Set.of("shop-z.fr"));
        CssDryRunReport.VerticalReport notAtTheTop = service().run().verticals().get("tv");
        List<String> linesNotAtTheTop = Files.readAllLines(tmp.resolve("tv.ndjson"));
        properties.setExcludedHeadlineMerchants(Set.of("SHOP-B.fr"));
        properties.setHeadlineMaxShippingDays(14);
        CssDryRunReport last = service().run();
        CssDryRunReport.VerticalReport on = last.verticals().get("tv");

        assertThat(off.eligible()).isEqualTo(10);
        assertThat(off.exclusions()).doesNotContainKeys(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT,
                CssExclusionReason.SLOW_HEADLINE_DELIVERY);
        assertThat(notAtTheTop).isEqualTo(off);
        assertThat(linesNotAtTheTop).hasSize(10).isEqualTo(linesOff);
        assertThat(on.eligible()).isEqualTo(5);
        assertThat(on.exclusions()).containsEntry(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT, 2L)
                // 15, 30 and 31 days, the 40 days of shop-b.fr and the product of a single merchant
                .containsEntry(CssExclusionReason.SLOW_HEADLINE_DELIVERY, 5L);
        for (CssDryRunReport.VerticalReport tv : List.of(off, on)) {
            assertThat(tv.deliveryBySource()).containsExactlyInAnyOrderEntriesOf(
                    Map.of("shop-a.fr", new CssHeadlineDelivery(1, 2, 2, 2, 1), "shop-b.fr",
                            new CssHeadlineDelivery(1, 0, 0, 0, 1)));
            assertThat(tv.headlineStock()).isEqualTo(new CssHeadlineStock(0, 0, 0, 10, 0));
            assertThat(tv.unconfirmedBySource()).containsExactlyInAnyOrderEntriesOf(
                    Map.of("shop-a.fr", 8L, "shop-b.fr", 2L));
        }
        assertThat(service().persistedReport()).contains(last);
        assertThat(Files.readString(tmp.resolve("report.md"))).contains("| shop-a.fr | 8 | 1 | 2 | 2 | 2 | 1 |")
                .contains("| **All** | 10 | 2 | 2 | 2 | 2 | 2 |");

        // The confirmed stock rule is one of the other rules: no product of this index passes it
        properties.setRequireConfirmedStock(true);
        assertThat(service().run().verticals().get("tv").deliveryBySource()).isEmpty();
    }

    /** GOU-5407: the allowed sources change the eligible products and their lines, never the counts by source. */
    @Test
    void reportCountsTheHeadlineOffersWhateverTheAllowedMerchants() throws Exception {
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(deliveredFrom("shop-a.fr", 3),
                deliveredFrom("shop-b.fr", 3), deliveredFrom("shop-b.fr", null)));

        CssDryRunReport.VerticalReport off = service().run().verticals().get("tv");
        properties.setAllowedHeadlineMerchants(Set.of("SHOP-A.fr "));
        CssDryRunReport.VerticalReport on = service().run().verticals().get("tv");

        assertThat(off.eligible()).isEqualTo(3);
        assertThat(on.eligible()).isEqualTo(1);
        assertThat(Files.readAllLines(tmp.resolve("tv.ndjson"))).hasSize(1);
        assertThat(on.exclusions()).containsExactly(Map.entry(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT, 2L));
        assertThat(on.deliveryBySource()).isEqualTo(off.deliveryBySource()).containsOnlyKeys("shop-a.fr", "shop-b.fr");
        assertThat(on.headlineStock()).isEqualTo(off.headlineStock());
        assertThat(on.unconfirmedBySource()).isEqualTo(off.unconfirmedBySource());
    }

    /** An eligible product whose headline offer, the cheapest, comes from {@code source} in this many days. */
    private static Product deliveredFrom(String source, Integer days) {
        return CssTestFixtures.product(CssTestFixtures.delivered(source, 100, days),
                CssTestFixtures.offer("shop-z.fr", 110));
    }

    /** An eligible product whose headline offer, the cheapest, comes from {@code source} with this stock. */
    private static Product stocked(String source, InStock stock) {
        return CssTestFixtures.product(CssTestFixtures.offer(source, 100, stock),
                CssTestFixtures.offer("shop-z.fr", 110, InStock.INSTOCK));
    }

    /** GOU-5306: a report counted before the presumed state has none. */
    @Test
    void aReportWrittenBeforeThePresumedStockIsStillRead() throws Exception {
        Files.writeString(tmp.resolve("report.json"), "{\"generatedAt\":\"2026-12-25T04:00:00Z\",\"verticals\":{\"tv\":"
                + "{\"examined\":2,\"eligible\":1,\"exclusions\":{},\"headlineStock\":{\"inStock\":1,\"unknown\":2,"
                + "\"outOfStock\":3,\"neverRead\":4}}}}");

        assertThat(service().persistedReport().orElseThrow().verticals().get("tv").headlineStock())
                .isEqualTo(new CssHeadlineStock(1, 2, 3, 4, 0));
    }

    /** GOU-4907: null, not zero, in a report written before the stock was counted. */
    @Test
    void aReportWrittenBeforeTheStockCountsIsStillRead() throws Exception {
        Files.writeString(tmp.resolve("report.json"), "{\"generatedAt\":\"2026-12-18T04:00:00Z\",\"verticals\":{\"tv\":"
                + "{\"examined\":2,\"eligible\":1,\"exclusions\":{\"NO_IMAGE\":1},\"images\":{\"flaggedCovers\":0,"
                + "\"removed\":1,\"notAnalysed\":2}}}}");

        CssDryRunReport report = service().persistedReport().orElseThrow();

        assertThat(report.verticals().get("tv").headlineStock()).isNull();
        assertThat(report.verticals().get("tv").unconfirmedBySource()).isNull();
        // Nor the delivery times of GOU-4949
        assertThat(report.verticals().get("tv").deliveryBySource()).isNull();
        assertThat(report.toMarkdown()).contains("| tv | - | - | - | - |")
                .doesNotContain("Source and delivery time");
    }

    @Test
    void aReportWrittenBeforeTheImageCountsIsStillRead() throws Exception {
        Files.writeString(tmp.resolve("report.json"), "{\"generatedAt\":\"2026-12-18T04:00:00Z\",\"verticals\":{\"tv\":"
                + "{\"examined\":2,\"eligible\":1,\"exclusions\":{\"NO_IMAGE\":1}}}}");

        assertThat(service().persistedReport().orElseThrow().verticals().get("tv").images()).isNull();
    }

    /** A product with its cover, one other image with the same verdict and, when clean, one image not analysed. */
    private static Product flagged(boolean addedText) {
        Product product = CssTestFixtures.product(CssTestFixtures.offer("shop-a.fr", 100),
                CssTestFixtures.offer("shop-b.fr", 110));
        product.getResources().iterator().next().getImageInfo().setAddedText(addedText);
        var other = CssTestFixtures.image("other", "other", "jpg", 800, 800);
        other.setGroup(7);
        other.getImageInfo().setAddedText(addedText ? Boolean.TRUE : null);
        product.getResources().add(other);
        return product;
    }

    @Test
    void missingReportGivesEmptyWithWarning(CapturedOutput output) {
        assertThat(service().persistedReport()).isEmpty();
        assertThat(output).contains("WARN").contains("CSS dry run report").contains("not found");
    }

    @Test
    void corruptReportGivesEmptyWithWarning(CapturedOutput output) throws Exception {
        Files.writeString(tmp.resolve("report.json"), "{\"generatedAt\":\"2026-12-18T04:00:00Z\",\"verticals\":{");

        assertThat(service().persistedReport()).isEmpty();
        assertThat(output).contains("WARN").contains("unreadable");
    }

    @Test
    void scheduledRunIsSkippedWhileARunIsInProgress(CapturedOutput output) throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> {
            entered.countDown();
            release.await(10, TimeUnit.SECONDS);
            return Stream.<Product>empty();
        });
        CssDryRunService service = service();

        assertThat(service.start()).isTrue(); // manual run, as POST /admin/css/dry-run
        assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
        service.scheduledRun();
        release.countDown();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (service.isRunning() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }

        assertThat(output).contains("Scheduled CSS dry run skipped: a run is already in progress");
        verify(repository, times(1)).getProductsMatchingVerticalId(any());
        assertThat(service.persistedReport()).isPresent();
    }
}
