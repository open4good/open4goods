package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.open4goods.brand.config.BrandServiceProperties;
import org.open4goods.brand.service.BrandRecallService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

/**
 * Starts a real Spring application holding the runner and the real {@link BrandRecallService}; only the downloads
 * are replaced.
 */
class BrandRecallPreloadRunnerTest {

    private static final String RAPPEL_CONSO = "RappelConso";
    private static final String SAFETY_GATE = "Safety Gate weekly reports";

    /** Labels of the requested files, in order. */
    private final List<String> requested = new CopyOnWriteArrayList<>();
    private final CountDownLatch bothRequested = new CountDownLatch(2);

    @Test
    void startupRequestsEachSourceOnceWithoutWaitingForIt() throws Exception {
        CountDownLatch neverReleased = new CountDownLatch(1);

        try (ConfigurableApplicationContext context = start("prod", () -> neverReleased.await())) {
            assertThat(bothRequested.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(requested).containsExactlyInAnyOrder(RAPPEL_CONSO, SAFETY_GATE);

            // A visit during the preload is answered at once and starts no other load
            BrandRecallService service = context.getBean(BrandRecallService.class);
            assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> assertThat(service.recallsForBrand("SAMSUNG")).isEmpty());
            assertThat(requested).hasSize(2);
        }
    }

    @Test
    void failingSourcesDoNotFailTheStartup() throws Exception {
        try (ConfigurableApplicationContext context = start("prod", () -> {
            throw new IOException("source down");
        })) {
            assertThat(bothRequested.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(context.isRunning()).isTrue();
            assertThat(context.getBean(BrandRecallService.class).recallsForBrand("SAMSUNG")).isEmpty();
        }
    }

    @Test
    void localProfileStartsWithoutPreload() throws Exception {
        try (ConfigurableApplicationContext context = start("local", () -> { })) {
            assertThat(context.getBeanNamesForType(BrandRecallPreloadRunner.class)).isEmpty();
        }
    }

    /**
     * @param download what a load does once it has requested its file
     */
    private ConfigurableApplicationContext start(String profile, Download download) throws Exception {
        RemoteFileCachingService cachingService = mock(RemoteFileCachingService.class);
        Answer<Object> answer = call -> {
            requested.add(call.getArgument(2));
            bothRequested.countDown();
            download.run();
            return null;
        };
        when(cachingService.getResource(anyString(), anyInt(), anyString())).thenAnswer(answer);
        BrandService brandService = mock(BrandService.class);
        when(brandService.reviewedCanonicalName("SAMSUNG")).thenReturn(Optional.of("SAMSUNG"));

        SpringApplicationBuilder application = new SpringApplicationBuilder(BrandRecallPreloadRunner.class)
                .web(WebApplicationType.NONE)
                .profiles(profile)
                .initializers(context -> ((GenericApplicationContext) context)
                        .registerBean(BrandRecallService.class, () -> new BrandRecallService(cachingService,
                                new SerialisationService(), brandService, new BrandServiceProperties().getRecalls())));
        // Without the configuration files of front-api
        return assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> application.run("--spring.config.location=optional:classpath:/no-config/"));
    }

    @FunctionalInterface
    private interface Download {
        void run() throws Exception;
    }
}
