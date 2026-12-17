package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.controller.api.CssDryRunController;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService;
import org.open4goods.nudgerfrontapi.service.OfferFreshnessService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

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
            .withUserConfiguration(PropertiesOnly.class, CssEligibilityService.class, CssProductInputMapper.class,
                    CssDryRunService.class, CssDryRunController.class, CssSyncConfig.class, CssSyncService.class)
            .withBean(ProductRepository.class, () -> mock(ProductRepository.class))
            .withBean(VerticalsConfigService.class, () -> mock(VerticalsConfigService.class))
            .withBean(MerchantDomainsService.class, () -> mock(MerchantDomainsService.class))
            .withBean(OfferFreshnessService.class, () -> mock(OfferFreshnessService.class))
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new);

    @Test
    void defaultConfigurationCreatesNoCssBean() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(CssDryRunController.class);
            assertThat(context).doesNotHaveBean(CssDryRunService.class);
            assertThat(context).doesNotHaveBean(CssProductInputMapper.class);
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
            assertThat(context).doesNotHaveBean(CssSyncService.class);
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
