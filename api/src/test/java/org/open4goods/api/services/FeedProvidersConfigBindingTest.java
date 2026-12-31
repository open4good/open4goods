package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.localization.Market;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.config.FeedIndexingProperties.PresumedStock;
import org.open4goods.services.feedservice.config.SecondMarketDeclaration;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

/**
 * Reproduces the GOU-173 binding gap: application.yml declares the per-network
 * feed scheduling under {@code feed.providers.<network>.*}, but every reader of
 * that configuration (the {@code @Scheduled(cron = "${feed.<network>.cron:-}")}
 * annotations in the network feed services, and {@code FeedConfiguration}'s
 * {@code awin}/{@code effiliation}/... nested fields bound at the {@code feed}
 * prefix) only ever looks at {@code feed.<network>.*} directly. The
 * {@code feed.providers.*} sub-tree is therefore silently ignored.
 *
 * <p>This test loads the real {@code api/src/main/resources/application.yml} and
 * asserts that the resolved value of {@code feed.<network>.cron} (the property the
 * schedulers actually read) is a real cron expression rather than the disabling
 * sentinel. It fails while the YAML nests these keys under {@code providers:} and
 * passes once the YAML is aligned to the flat {@code feed.<network>.*} form that
 * the code already reads everywhere else.
 */
class FeedProvidersConfigBindingTest {

    private static final List<String> NETWORKS = List.of(
            "awin", "effiliation", "tradetracker", "kwanko", "webgains", "cj");

    private StandardEnvironment loadApplicationYml() throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("application.yml",
                new ClassPathResource("application.yml"));
        StandardEnvironment environment = new StandardEnvironment();
        for (PropertySource<?> source : sources) {
            environment.getPropertySources().addLast(source);
        }
        return environment;
    }

    @Test
    void feedNetworkCronIsResolvedDirectlyUnderFeedPrefix() throws IOException {
        StandardEnvironment environment = loadApplicationYml();

        for (String network : NETWORKS) {
            String property = "feed." + network + ".cron";
            String value = environment.getProperty(property);

            assertThat(value)
                    .as("'%s' must resolve to a real cron expression, not be left unset "
                            + "(which makes the @Scheduled annotation on the %s feed service "
                            + "resolve its '${%s:-}' placeholder to the disabling '-' sentinel)",
                            property, network, property)
                    .isNotNull()
                    .isNotBlank();
        }
    }

    /** GOU-5308: beta and prod define {@code feed.providers.effiliation} with their own list, as here. */
    @Test
    void excludedFeedsApplyToEffiliationWithItsDeployedOverride() throws IOException {
        StandardEnvironment environment = loadApplicationYml();
        environment.getPropertySources().addFirst(new MapPropertySource("deployed",
                Map.of("feed.providers.effiliation.exclude-feed-key-contains[0]", "standby")));

        FeedConfiguration feed = Binder.get(environment).bind("feed", FeedConfiguration.class).get();

        assertThat(feed.provider("effiliation").getExcludeFeedKeyContains())
                .containsExactlyInAnyOrder("standby", "maxxess.fr", "moto-axxe.fr");
    }

    /** GOU-5190: no maximum import age by default; beta and prod define {@code feed.providers.awin}, so set it there. */
    @Test
    void theMaximumImportAgeOfAwinFeedsIsOffUnlessDeployed() throws IOException {
        StandardEnvironment environment = loadApplicationYml();
        assertThat(Binder.get(environment).bind("feed", FeedConfiguration.class).get().provider("awin").getAwin()
                .getMaxImportAge()).isZero();
        environment.getPropertySources().addFirst(new MapPropertySource("deployed",
                Map.of("feed.providers.awin.awin.max-import-age", "30d")));

        assertThat(Binder.get(environment).bind("feed", FeedConfiguration.class).get().provider("awin").getAwin()
                .getMaxImportAge()).isEqualTo(Duration.ofDays(30));
    }

    /** GOU-5615: a host is a key with dots, and the sites declared by the deployment are added to nudger.fr. */
    @Test
    void theMarketsOfTheTradeTrackerSitesAreAddedToTheFrenchOne(@TempDir Path folder) throws IOException {
        StandardEnvironment environment = loadApplicationYml();
        Path deployed = Files.writeString(folder.resolve("deployed.yml"), """
                feed:
                  providers:
                    tradetracker:
                      tradetracker:
                        site-markets:
                          nudger.be: BE
                """);
        new YamlPropertySourceLoader().load("deployed", new FileSystemResource(deployed))
                .forEach(environment.getPropertySources()::addFirst);

        assertThat(Binder.get(environment).bind("feed", FeedConfiguration.class).get().provider("tradetracker")
                .getTradetracker().getSiteMarkets())
                .containsExactlyInAnyOrderEntriesOf(Map.of("nudger.fr", Market.FR, "nudger.be", Market.BE));
    }

    /** GOU-5306: off by default, on in beta (GOU-5441); YAML reads off and on as booleans. The api bean gets the value. */
    @Test
    void thePresumedStockIsOffByDefaultAndOnInBeta() throws IOException {
        assertThat(new FeedIndexingProperties().getPresumedStock()).isEqualTo(PresumedStock.OFF);
        StandardEnvironment environment = loadApplicationYml();
        assertThat(boundIndexing(environment).getPresumedStock()).isEqualTo(PresumedStock.OFF);
        new YamlPropertySourceLoader().load("beta", new ClassPathResource("application-beta.yml"))
                .forEach(environment.getPropertySources()::addFirst);
        assertThat(boundIndexing(environment).getPresumedStock()).isEqualTo(PresumedStock.ON);
    }

    /**
     * GOU-5704, GOU-5708: the line registry is off by default and in prod, and skips the unchanged lines in beta; YAML
     * reads off and on as booleans.
     */
    @ParameterizedTest
    @ValueSource(strings = {"application-beta.yml", "application-prod.yml"})
    void theLineRegistrySkipsLinesInBetaOnly(String profileFile) throws IOException {
        assertThat(new FeedIndexingProperties().getLineRegistry()).isEqualTo(FeedIndexingProperties.LineRegistry.OFF);
        StandardEnvironment environment = loadApplicationYml();
        assertThat(boundIndexing(environment).getLineRegistry()).isEqualTo(FeedIndexingProperties.LineRegistry.OFF);

        new YamlPropertySourceLoader().load(profileFile, new ClassPathResource(profileFile))
                .forEach(environment.getPropertySources()::addFirst);

        assertThat(boundIndexing(environment).getLineRegistry()).isEqualTo(profileFile.contains("beta")
                ? FeedIndexingProperties.LineRegistry.ON
                : FeedIndexingProperties.LineRegistry.OFF);
    }

    /**
     * GOU-5247, GOU-5440: off in application.yml, on in beta and in prod, read by the {@code FeedIndexingProperties}
     * bean of ApiConfig. A single worker, so that the next feed of the queue is covered too.
     */
    @ParameterizedTest
    @ValueSource(strings = {"application-beta.yml", "application-prod.yml"})
    void theNextFeedFileIsDownloadedAheadInBetaAndProd(String profileFile) throws IOException {
        StandardEnvironment environment = loadApplicationYml();
        assertThat(boundIndexing(environment).isDownloadAhead()).isFalse();

        new YamlPropertySourceLoader().load(profileFile, new ClassPathResource(profileFile))
                .forEach(environment.getPropertySources()::addFirst);

        assertThat(boundIndexing(environment).isDownloadAhead()).isTrue();
        assertThat(boundIndexing(environment).getConcurrentFetcherTask()).isEqualTo(1);
    }

    /** GOU-5539: a pass cut by a restart is resumed in beta only, until prod is measured without it. */
    @Test
    void aCutPassIsResumedInBetaOnly() throws IOException {
        for (String profileFile : List.of("application-prod.yml", "application-beta.yml")) {
            StandardEnvironment environment = loadApplicationYml();
            new YamlPropertySourceLoader().load(profileFile, new ClassPathResource(profileFile))
                    .forEach(environment.getPropertySources()::addFirst);
            FeedIndexingProperties.ResumePass resumePass = boundIndexing(environment).getResumePass();

            assertThat(resumePass.isEnabled()).isEqualTo(profileFile.contains("beta"));
            assertThat(resumePass.getMaxAge()).isEqualTo(Duration.ofHours(16));
            assertThat(resumePass.getMaxResumes()).isEqualTo(3);
        }
    }

    /** GOU-5439: no feed and no slot by default nor in prod; in beta 7 Darty and 6 Cdiscount feeds, twice a day. */
    @Test
    void feedsAreReadAgainBetweenTwoPassesInBetaOnly() throws Exception {
        StandardEnvironment prod = loadApplicationYml();
        new YamlPropertySourceLoader().load("prod", new ClassPathResource("application-prod.yml"))
                .forEach(prod.getPropertySources()::addFirst);
        StandardEnvironment beta = loadApplicationYml();
        new YamlPropertySourceLoader().load("beta", new ClassPathResource("application-beta.yml"))
                .forEach(beta.getPropertySources()::addFirst);
        Scheduled slot = FeedRereadService.class.getMethod("rereadChangedFeeds").getAnnotation(Scheduled.class);

        assertThat(boundIndexing(prod).getReread().getFeedIds()).isEmpty();
        assertThat(prod.resolveRequiredPlaceholders(slot.cron())).isEqualTo(Scheduled.CRON_DISABLED);
        assertThat(new StandardEnvironment().resolveRequiredPlaceholders(slot.cron())).isEqualTo(Scheduled.CRON_DISABLED);

        assertThat(boundIndexing(beta).getReread().getFeedIds()).containsExactly("116516", "116517", "116518", "116519",
                "116520", "116523", "116537", "88636", "88331", "88332", "44863", "111863", "88711");
        CronExpression cron = CronExpression.parse(beta.resolveRequiredPlaceholders(slot.cron()));
        LocalDateTime first = cron.next(LocalDateTime.of(2026, 12, 29, 0, 0));
        assertThat(first).isEqualTo(LocalDateTime.of(2026, 12, 29, 11, 30));
        assertThat(cron.next(first)).isEqualTo(LocalDateTime.of(2026, 12, 29, 18, 30));
        assertThat(slot.zone()).isEqualTo("Europe/Paris");
    }

    /** GOU-5870: on by default, as without configuration; the bean ApiConfig hands to the downloads gets the deployed values. */
    @Test
    void theNewAttemptsOfADownloadAreBound() throws IOException {
        ApplicationContextRunner api = new ApplicationContextRunner()
                .withUserConfiguration(PropertiesBinding.class, RemoteFileCachingProperties.class);
        StandardEnvironment environment = loadApplicationYml();
        api.withInitializer(context -> context.setEnvironment(environment)).run(context ->
                assertThat(context.getBean(RemoteFileCachingProperties.class)).usingRecursiveComparison()
                        .isEqualTo(new RemoteFileCachingProperties()));
        api.withPropertyValues("remote-file-caching.download-attempts=5", "remote-file-caching.first-retry-pause=10s",
                "remote-file-caching.next-retry-pause=1m").run(context -> {
                    RemoteFileCachingProperties deployed = context.getBean(RemoteFileCachingProperties.class);
                    assertThat(deployed.getDownloadAttempts()).isEqualTo(5);
                    assertThat(deployed.getFirstRetryPause()).isEqualTo(Duration.ofSeconds(10));
                    assertThat(deployed.getNextRetryPause()).isEqualTo(Duration.ofMinutes(1));
                });
        for (String refused : List.of("download-attempts=0", "first-retry-pause=0s", "next-retry-pause=-1s")) {
            api.withPropertyValues("remote-file-caching." + refused).run(context -> assertThat(context).hasFailed());
        }
    }

    private static FeedIndexingProperties boundIndexing(StandardEnvironment environment) {
        AtomicReference<FeedIndexingProperties> bound = new AtomicReference<>();
        // As in ApiConfig: a bean created by hand, bound once a configuration enables the binding
        new ApplicationContextRunner().withInitializer(context -> context.setEnvironment(environment))
                .withUserConfiguration(PropertiesBinding.class)
                .withBean(FeedIndexingProperties.class, FeedIndexingProperties::new)
                .run(context -> bound.set(context.getBean(FeedIndexingProperties.class)));
        return bound.get();
    }

    @EnableConfigurationProperties
    static class PropertiesBinding {
    }

    /**
     * GOU-5257, GOU-5258: no feed excluded by its id by default; application-beta.yml and application-prod.yml add theirs
     * to the {@code feed.providers.awin} of the deployed configuration, without replacing it.
     * GOU-5376, GOU-5695: both also leave out the feeds imported more than 30 days ago.
     */
    @ParameterizedTest
    @ValueSource(strings = {"application-beta.yml", "application-prod.yml"})
    void awinFeedsAreLeftOutByIdAndByImportAgeInBetaAndProd(String profileFile) throws IOException {
        StandardEnvironment environment = loadApplicationYml();
        environment.getPropertySources().addFirst(new MapPropertySource("deployed",
                Map.of("feed.providers.awin.datasource-key-attribute", "Advertiser Name")));
        assertThat(Binder.get(environment).bind("feed", FeedConfiguration.class).get().provider("awin").getAwin()
                .getExcludeFeedIds()).isEmpty();
        environment.getPropertySources().addAfter("deployed", new YamlPropertySourceLoader()
                .load(profileFile, new ClassPathResource(profileFile)).getFirst());

        FeedConfiguration awin = Binder.get(environment).bind("feed", FeedConfiguration.class).get().provider("awin");

        assertThat(awin.getAwin().getExcludeFeedIds()).containsExactly("88329");
        assertThat(awin.getAwin().getMaxImportAge()).isEqualTo(Duration.ofDays(30));
        assertThat(awin.getDatasourceKeyAttribute()).isEqualTo("Advertiser Name");
    }

    /**
     * GOU-5349: one feed is also declared for Belgium, in beta only, beside the {@code feed.providers.awin} of the
     * deployed configuration. The feed must not be excluded by its id, or the declaration gives nothing.
     */
    @Test
    void aSecondMarketIsDeclaredInBetaOnly() throws IOException {
        FeedConfiguration.AwinConfig beta = deployedAwin("application-beta.yml");

        assertThat(beta.getSecondMarkets()).containsExactly(new SecondMarketDeclaration("6948", Market.BE,
                Set.of("44863"), Set.of("smartphones"), "https://www.cdiscount.com/livraison-garantie.html",
                LocalDate.of(2026, 12, 25)));
        assertThat(beta.getSecondMarkets()).allMatch(SecondMarketDeclaration::isComplete);
        assertThat(beta.getExcludeFeedIds()).doesNotContain("44863");
        assertThat(deployedAwin("application-prod.yml").getSecondMarkets()).isEmpty();
    }

    private FeedConfiguration.AwinConfig deployedAwin(String profileFile) throws IOException {
        StandardEnvironment environment = loadApplicationYml();
        environment.getPropertySources().addFirst(new MapPropertySource("deployed",
                Map.of("feed.providers.awin.datasource-key-attribute", "Advertiser Name")));
        environment.getPropertySources().addAfter("deployed", new YamlPropertySourceLoader()
                .load(profileFile, new ClassPathResource(profileFile)).getFirst());
        return Binder.get(environment).bind("feed", FeedConfiguration.class).get().provider("awin").getAwin();
    }

    @Test
    void feedProvidersSubtreeIsNotTheBoundForm() throws IOException {
        StandardEnvironment environment = loadApplicationYml();

        // Documents the historical, non-functional shape so a future re-introduction
        // of the "providers:" nesting is caught: it must not be the only place a
        // network's cron is declared.
        PropertySource<?> yamlSource = environment.getPropertySources().stream()
                .filter(MapPropertySource.class::isInstance)
                .findFirst()
                .orElseThrow();
        Object providersAwinCron = ((MapPropertySource) yamlSource).getProperty("feed.providers.awin.cron");

        if (providersAwinCron != null) {
            assertThat(environment.getProperty("feed.awin.cron"))
                    .as("feed.providers.awin.cron is declared but nothing reads it; "
                            + "feed.awin.cron must carry the real value instead")
                    .isEqualTo(providersAwinCron);
        }
    }
}
