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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.model.price.AggregatedPrice;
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
        return new CssDryRunService(repository, verticals, domains, CssTestFixtures.eligibility(),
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
