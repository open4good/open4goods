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
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.resource.Resource;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.model.EntryState;
import org.open4goods.services.referencedatasets.model.ReferenceSnapshot;
import org.open4goods.services.referencedatasets.model.SnapshotEntry;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;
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

    /**
     * GOU-5536: the images are wanted for the pages attached to a product, and for those the last projection did not
     * see; for none before a first projection, nor when the brand is off or projected without its images.
     */
    @Test
    void onlyTheImagesOfThePagesAttachedToAProductAreWanted() throws IOException {
        MockEnvironment on = new MockEnvironment().withProperty("reference-datasets.brand-bosch.enabled", "true")
                .withProperty("reference-datasets.brand-bosch.projection", "ENRICH_EXISTING")
                .withProperty("reference-datasets.brand-bosch.project", "ATTRIBUTES,RESOURCES");
        assertThat(images(on).wanted("bosch")).rejects("ATTACHED", "NEW");
        new ReferenceSnapshotService(root.resolve("reference-datasets")).save(new ReferenceSnapshot("brand-bosch",
                Instant.now(), 2, Map.of("bosch:ATTACHED", new SnapshotEntry("a", EntryState.PROJECTED),
                        "bosch:WITHOUT-PRODUCT", new SnapshotEntry("b", EntryState.PENDING))));

        assertThat(images(on).wanted("bosch")).accepts("ATTACHED", "NEW").rejects("WITHOUT-PRODUCT");
        assertThat(images(on.withProperty("reference-datasets.brand-bosch.project", "ATTRIBUTES")).wanted("bosch"))
                .rejects("ATTACHED");
        assertThat(images(new MockEnvironment()).wanted("bosch")).rejects("ATTACHED");

        // The file the image completion reads: it exists only once the session wrote it
        String url = "https://media3.bsh-group.com/1.webp";
        Resource resource = new Resource();
        resource.setCacheKey(IdHelper.generateResourceId(url));
        assertThat(images(on).file(url)).isEqualTo(new ResourceService(root.resolve("cache").toString())
                .getCacheFile(resource).toPath());
    }

    private BrandImageCache images(MockEnvironment environment) {
        ApiProperties apiProperties = new ApiProperties();
        apiProperties.setRootFolder(root.toString());
        return new BrandImageCache(ReferenceDatasetsProperties.bind(environment),
                new ResourceService(root.resolve("cache").toString()), apiProperties);
    }

    private BrandSiteSessionService service(MockEnvironment environment) {
        ApiProperties apiProperties = new ApiProperties();
        apiProperties.setRootFolder(root.toString());
        return new BrandSiteSessionService(BrandSiteCatalog.load(), BrandSitesProperties.bind(environment),
                new BarcodeValidationService(), scheduler, apiProperties, images(environment));
    }
}
