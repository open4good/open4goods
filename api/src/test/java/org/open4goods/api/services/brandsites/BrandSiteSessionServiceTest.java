package org.open4goods.api.services.brandsites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.brandsites.config.yml.BrandSitesProperties;
import org.open4goods.services.brandsites.model.BrandSiteState;
import org.open4goods.services.brandsites.service.BrandSiteCatalog;
import org.open4goods.services.brandsites.service.BrandSiteStore;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;

/**
 * Flags, cron and resume of the brand sites sessions (GOU-5534). No session reaches a brand site here: the tests
 * check only what is queued and scheduled.
 */
class BrandSiteSessionServiceTest {

    @TempDir
    Path root;

    private final TaskScheduler scheduler = mock(TaskScheduler.class);

    @Test
    void aDisabledBrandIsNeitherScheduledNorRead() {
        BrandSiteSessionService service = service(new MockEnvironment());

        service.afterSingletonsInstantiated();

        verify(scheduler, never()).schedule(any(Runnable.class), any(Trigger.class));
        verify(scheduler, never()).schedule(any(Runnable.class), any(Instant.class));
        assertThat(service.isKnown("bosch")).isTrue();
        assertThat(service.isEnabled("bosch")).isFalse();
        assertThat(service.submit("bosch")).isFalse();
        assertThat(service.statuses()).extracting(BrandSiteSessionService.BrandStatus::brand)
                .containsExactlyInAnyOrder("bosch", "smeg");
    }

    @Test
    void anEnabledBrandGetsItsCronAndAnInterruptedSessionIsResumed() {
        BrandSiteState state = new BrandSiteState();
        state.setSessionStartedAt(Instant.parse("2026-12-29T08:00:00Z"));
        new BrandSiteStore(root.resolve("brand-sites")).save("bosch", state);
        BrandSiteSessionService service = service(new MockEnvironment().withProperty("brand-sites.bosch.enabled", "true")
                .withProperty("brand-sites.smeg.enabled", "true"));

        service.afterSingletonsInstantiated();

        verify(scheduler, times(2)).schedule(any(Runnable.class), any(Trigger.class));
        verify(scheduler, times(1)).schedule(any(Runnable.class), any(Instant.class));
        assertThat(service.isEnabled("smeg")).isTrue();
        service.stop();
    }

    @Test
    void theRealFlagsReadBoschAndSmegInBetaOnly() throws IOException {
        for (String brand : new String[] { "bosch", "smeg" }) {
            assertThat(flags().brand(brand).isEnabled()).as("default " + brand).isFalse();
            assertThat(flags("application-beta.yml").brand(brand).isEnabled()).as("beta " + brand).isTrue();
            assertThat(flags("application-prod.yml").brand(brand).isEnabled()).as("prod " + brand).isFalse();
        }
    }

    /** The flags of application.yml, overridden by the profile files given. */
    private static BrandSitesProperties flags(String... profiles) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        for (String file : profiles) {
            for (PropertySource<?> source : loader.load(file, new ClassPathResource(file))) {
                environment.getPropertySources().addLast(source);
            }
        }
        for (PropertySource<?> source : loader.load("application.yml", new ClassPathResource("application.yml"))) {
            environment.getPropertySources().addLast(source);
        }
        return BrandSitesProperties.bind(environment);
    }

    private BrandSiteSessionService service(MockEnvironment environment) {
        ApiProperties apiProperties = new ApiProperties();
        apiProperties.setRootFolder(root.toString());
        return new BrandSiteSessionService(BrandSiteCatalog.load(), BrandSitesProperties.bind(environment),
                new BarcodeValidationService(), scheduler, apiProperties);
    }
}
