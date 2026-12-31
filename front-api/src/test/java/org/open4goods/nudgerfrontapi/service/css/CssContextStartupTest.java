package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.controller.api.CssDryRunController;
import org.open4goods.nudgerfrontapi.service.AffiliationService;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService;
import org.open4goods.nudgerfrontapi.service.OfferFreshnessService;
import org.open4goods.nudgerfrontapi.service.ProductDuplicateGroupService;
import org.open4goods.nudgerfrontapi.service.ProductSeoMetaService;
import org.open4goods.nudgerfrontapi.service.SameProductViewService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Starts the real CSS beans the way Spring does (GOU-4355): a bean with several constructors must tell Spring which
 * one to use, otherwise front-api fails at startup as soon as {@code front.css.enabled=true}.
 */
class CssContextStartupTest {

    @Configuration
    @EnableConfigurationProperties({ CssProperties.class, ApiProperties.class })
    static class PropertiesOnly {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesOnly.class, CssEligibilityService.class, CssDuplicateOffers.class,
                    CssProductInputMapper.class, CssDryRunService.class, CssDryRunController.class, CssSyncConfig.class, CssSyncService.class,
                    CssDryRunStartupRunner.class, CssSyncStatsService.class, CssVerdictService.class)
            .withBean(ProductRepository.class, () -> mock(ProductRepository.class))
            .withBean(VerticalsConfigService.class, () -> mock(VerticalsConfigService.class))
            .withBean(MerchantDomainsService.class, () -> mock(MerchantDomainsService.class))
            .withBean(OfferFreshnessService.class, () -> mock(OfferFreshnessService.class))
            .withBean(AffiliationService.class, () -> mock(AffiliationService.class))
            .withBean(ProductSeoMetaService.class, () -> mock(ProductSeoMetaService.class))
            .withBean(ProductDuplicateGroupService.class, () -> mock(ProductDuplicateGroupService.class))
            .withBean(SameProductViewService.class, () -> mock(SameProductViewService.class))
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new);

    @Test
    void defaultConfigurationCreatesNoCssBean() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(CssDryRunController.class);
            assertThat(context).doesNotHaveBean(CssDryRunService.class);
            assertThat(context).doesNotHaveBean(CssProductInputMapper.class);
            assertThat(context).doesNotHaveBean(CssDuplicateOffers.class);
            assertThat(context).doesNotHaveBean(CssSyncService.class);
            assertThat(context).doesNotHaveBean(CssDryRunStartupRunner.class);
            assertThat(context).doesNotHaveBean(CssSyncStatsService.class);
            assertThat(context).doesNotHaveBean(CssVerdictService.class);
        });
    }

    @Test
    void verdictReadStartsWithTheSynchronisationDisabled() {
        runner.withPropertyValues("front.css.enabled=true", "front.css.verdict.enabled=true",
                "front.css.sync.simulated=true").run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(CssVerdictService.class);
                    assertThat(context).hasSingleBean(SimulatedCssProductsClient.class);
                    assertThat(context).doesNotHaveBean(CssSyncService.class);
                });
    }

    @Test
    void dryRunEnabledStarts() {
        runner.withPropertyValues("front.css.enabled=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(CssDryRunController.class);
            assertThat(context).hasSingleBean(CssDryRunService.class);
            assertThat(context).hasSingleBean(CssProductInputMapper.class);
            assertThat(context).hasSingleBean(CssDuplicateOffers.class);
            assertThat(context).doesNotHaveBean(CssSyncService.class);
        });
    }

    /** GOU-4949, GOU-5407: the rules on the headline offer are off by default, and with an empty environment variable. */
    @ParameterizedTest
    @ValueSource(strings = { "front.css.enabled=true",
            "front.css.excluded-headline-merchants=|front.css.allowed-headline-merchants="
                    + "|front.css.headline-max-shipping-days=" })
    void merchantAndDeliveryRulesAreOffWithoutValue(String values) {
        runner.withPropertyValues(values.split("[|]")).run(context -> {
            CssProperties properties = context.getBean(CssProperties.class);
            assertThat(properties.getExcludedHeadlineMerchants()).isEmpty();
            assertThat(properties.getAllowedHeadlineMerchants()).isEmpty();
            assertThat(properties.getHeadlineMaxShippingDays()).isNull();
        });
    }

    @Test
    void merchantListsAndDeliveryLimitAreRead() {
        runner.withPropertyValues("front.css.enabled=true",
                "front.css.excluded-headline-merchants=shop-a.fr, shop-b.fr",
                "front.css.allowed-headline-merchants=MDA Electromenager , shop-c.fr",
                "front.css.headline-max-shipping-days=1").run(context -> {
                    CssProperties properties = context.getBean(CssProperties.class);
                    assertThat(properties.getExcludedHeadlineMerchants()).containsExactly("shop-a.fr", "shop-b.fr");
                    assertThat(properties.getAllowedHeadlineMerchants()).containsExactly("MDA Electromenager", "shop-c.fr");
                    assertThat(properties.getHeadlineMaxShippingDays()).isEqualTo(1);
                });
    }

    /** GOU-4949: such a limit would delete from Google, with no guard, nearly every product of known delivery time. */
    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void deliveryLimitBelowOneDayStopsTheStartup(int days) {
        runner.withPropertyValues("front.css.headline-max-shipping-days=" + days)
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("headlineMaxShippingDays"));
    }

    @Configuration
    @EnableScheduling
    static class Scheduling {
    }

    @Test
    void scheduledDryRunIsDisabledByDefault() {
        runner.withUserConfiguration(Scheduling.class).withPropertyValues("front.css.enabled=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(CssSyncStatsService.class);
            assertThat(cronTasks(context)).isEmpty();
        });
    }

    @Test
    void scheduledDryRunFollowsTheConfiguredCron() {
        runner.withUserConfiguration(Scheduling.class)
                .withPropertyValues("front.css.enabled=true", "front.css.dry-run-cron=0 0 4 * * *").run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(cronTasks(context)).extracting(CronTask::getExpression).containsExactly("0 0 4 * * *");
                });
    }

    @Test
    void scheduledDryRunWithoutCssEnabledSchedulesNothing() {
        runner.withUserConfiguration(Scheduling.class).withPropertyValues("front.css.dry-run-cron=0 0 4 * * *")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(CssSyncStatsService.class);
                    assertThat(cronTasks(context)).isEmpty();
                });
    }

    private static java.util.List<CronTask> cronTasks(AssertableApplicationContext context) {
        return context.getBeansOfType(ScheduledTaskHolder.class).values().stream()
                .flatMap(holder -> holder.getScheduledTasks().stream()).map(t -> t.getTask())
                .filter(CronTask.class::isInstance).map(CronTask.class::cast).toList();
    }

    @Test
    void dryRunOnStartupWritesTheReportOnceReady(@TempDir Path directory) {
        runner.withPropertyValues("front.css.enabled=true", "front.css.dry-run-on-startup=true",
                "front.css.output-directory=" + directory).run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(CssDryRunStartupRunner.class);
                    assertThat(directory.resolve("report.json")).doesNotExist();

                    publishApplicationReady(context);

                    CssDryRunService service = context.getBean(CssDryRunService.class);
                    long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                    while (service.lastReport() == null && System.nanoTime() < deadline) {
                        Thread.sleep(20);
                    }
                    assertThat(service.lastReport()).isNotNull();
                    assertThat(directory.resolve("report.json")).isRegularFile();
                    assertThat(directory.resolve("report.md")).isRegularFile();
                });
    }

    @Test
    void dryRunOnStartupOffStartsNoRun(@TempDir Path directory) {
        runner.withPropertyValues("front.css.enabled=true", "front.css.dry-run-on-startup=false",
                "front.css.output-directory=" + directory).run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(CssDryRunStartupRunner.class);

                    publishApplicationReady(context);

                    CssDryRunService service = context.getBean(CssDryRunService.class);
                    assertThat(service.isRunning()).isFalse();
                    assertThat(service.lastReport()).isNull();
                    try (var files = Files.list(directory)) {
                        assertThat(files).isEmpty();
                    }
                });
    }

    @Test
    void dryRunOnStartupWithoutCssEnabledCreatesNoBean() {
        runner.withPropertyValues("front.css.dry-run-on-startup=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(CssDryRunStartupRunner.class);
            assertThat(context).doesNotHaveBean(CssDryRunService.class);
        });
    }

    /** ApplicationContextRunner refreshes the context but never publishes {@link ApplicationReadyEvent}. */
    private static void publishApplicationReady(AssertableApplicationContext context) {
        context.publishEvent(new ApplicationReadyEvent(new SpringApplication(), new String[0],
                context.getSourceApplicationContext(), Duration.ZERO));
    }

    @Test
    void syncRunsOnceReadyOnItsOwnThreadNotOnAScheduler(@TempDir Path directory) {
        runner.withUserConfiguration(Scheduling.class).withPropertyValues("front.css.enabled=true",
                "front.css.sync.enabled=true", "front.css.sync.simulated=true", "front.css.sync.initial-delay=0s",
                "front.css.sync.state-file=" + directory.resolve("state.json")).run(context -> {
                    assertThat(context).hasNotFailed();
                    // Not a @Scheduled task, and no scheduler bean that would take those of the other services
                    assertThat(context.getBeansOfType(ScheduledTaskHolder.class).values().stream()
                            .flatMap(holder -> holder.getScheduledTasks().stream()).map(Object::toString))
                            .isNotEmpty().noneMatch(task -> task.contains("CssSyncService"));
                    assertThat(context).doesNotHaveBean(TaskScheduler.class);
                    assertThat(context).doesNotHaveBean(ScheduledExecutorService.class);
                    CssSyncService service = context.getBean(CssSyncService.class);
                    assertThat(service.lastReport()).isNull();

                    publishApplicationReady(context);

                    long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                    while (service.lastReport() == null && System.nanoTime() < deadline) {
                        Thread.sleep(20);
                    }
                    assertThat(service.lastReport()).isNotNull();
                });
    }

    @Test
    void simulatedSyncEnabledStarts() {
        runner.withPropertyValues("front.css.enabled=true", "front.css.sync.enabled=true",
                "front.css.sync.simulated=true").run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(CssDryRunController.class);
                    assertThat(context).hasSingleBean(CssDryRunService.class);
                    assertThat(context).hasSingleBean(CssProductInputMapper.class);
                    assertThat(context).hasSingleBean(CssSyncService.class);
                    assertThat(context).hasSingleBean(SimulatedCssProductsClient.class);
                });
    }
}
