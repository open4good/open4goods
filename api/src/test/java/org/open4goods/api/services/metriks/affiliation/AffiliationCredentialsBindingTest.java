package org.open4goods.api.services.metriks.affiliation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.open4goods.services.contribution.service.AffiliationClickStatsService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * Shows that the {@code METRIKS_AFFILIATION_*} OS environment variables, rendered into
 * {@code /etc/open4goods/api.env} by {@code scripts/deploy/render-service-secrets.sh} and exported by
 * {@code publish-jars.sh} (GOU-957), reach the {@code metriks.affiliation.*} properties of the Metriks affiliation
 * clients through Spring Boot's relaxed binding, and that the properties default to empty (missing credential).
 */
class AffiliationCredentialsBindingTest {

    private static final Map<String, Object> RENDERED = Map.of(
            "METRIKS_AFFILIATION_AWIN_PUBLISHER_ID", "100000",
            "METRIKS_AFFILIATION_AWIN_API_TOKEN", "awin-token",
            "METRIKS_AFFILIATION_EFFILIATION_API_KEY", "effi-key",
            "METRIKS_AFFILIATION_KWANKO_API_TOKEN", "kwanko-token",
            "METRIKS_AFFILIATION_TRADETRACKER_CUSTOMER_ID", "98765",
            "METRIKS_AFFILIATION_TRADETRACKER_PASSPHRASE", "fake-tradetracker-value");

    @TempDir
    Path tempDir;

    @Test
    void osEnvironmentVariablesBindToTheAffiliationProperties() throws IOException {
        try (ConfigurableApplicationContext context = start(RENDERED)) {
            AwinReportClient awin = context.getBean(AwinReportClient.class);
            assertThat(awin).extracting("publisherId", "apiToken").containsExactly("100000", "awin-token");
            assertThat(awin.missingCredentials()).isEmpty();

            EffiliationReportClient effiliation = context.getBean(EffiliationReportClient.class);
            assertThat(effiliation).extracting("apiKey").isEqualTo("effi-key");
            assertThat(effiliation.missingCredentials()).isEmpty();

            KwankoReportClient kwanko = context.getBean(KwankoReportClient.class);
            assertThat(kwanko).extracting("apiToken").isEqualTo("kwanko-token");
            assertThat(kwanko.missingCredentials()).isEmpty();

            TradeTrackerReportClient tradeTracker = context.getBean(TradeTrackerReportClient.class);
            assertThat(tradeTracker).extracting("customerId", "passphrase").containsExactly("98765", "fake-tradetracker-value");
            assertThat(tradeTracker.missingCredentials()).isEmpty();

            assertThat(context.getBean(AffiliationMetriksService.class)).extracting("clients")
                    .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).hasSize(4);
        }
    }

    @Test
    void propertiesDefaultToEmpty_soEveryCredentialIsReportedMissing() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of())) {
            assertThat(context.getBean(AwinReportClient.class).missingCredentials()).containsExactly(
                    "metriks.affiliation.awin.publisher-id", "metriks.affiliation.awin.api-token");
            assertThat(context.getBean(EffiliationReportClient.class).missingCredentials())
                    .containsExactly("metriks.affiliation.effiliation.api-key");
            assertThat(context.getBean(KwankoReportClient.class).missingCredentials())
                    .containsExactly("metriks.affiliation.kwanko.api-token");
            assertThat(context.getBean(TradeTrackerReportClient.class).missingCredentials()).containsExactly(
                    "metriks.affiliation.tradetracker.customer-id", "metriks.affiliation.tradetracker.passphrase");
        }
    }

    /** The TradeTracker credentials default to the feed ones ({@code affiliation-config.tradetracker-*}). */
    @Test
    void tradeTrackerFallsBackToTheFeedCredentials() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of(), "classpath:/application.yml",
                "--affiliation-config.tradetracker-customer-id=4321", "--affiliation-config.tradetracker-api-key=feed-pass")) {
            TradeTrackerReportClient client = context.getBean(TradeTrackerReportClient.class);
            assertThat(client).extracting("customerId", "passphrase").containsExactly("4321", "feed-pass");
            assertThat(client.missingCredentials()).isEmpty();
        }
    }

    /** The Kwanko token defaults to the feed token {@code affiliation-config.kwanko-token} (API_KWANKO_TOKEN). */
    @Test
    void kwankoTokenFallsBackToTheFeedToken() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of(), "classpath:/application.yml",
                "--affiliation-config.kwanko-token=feed-token")) {
            KwankoReportClient kwanko = context.getBean(KwankoReportClient.class);
            assertThat(kwanko).extracting("apiToken").isEqualTo("feed-token");
            assertThat(kwanko.missingCredentials()).isEmpty();
        }
    }

    @Test
    void kwankoDedicatedTokenWinsOverTheFeedToken() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of("METRIKS_AFFILIATION_KWANKO_API_TOKEN", "dedicated"),
                "classpath:/application.yml", "--affiliation-config.kwanko-token=feed-token")) {
            assertThat(context.getBean(KwankoReportClient.class)).extracting("apiToken").isEqualTo("dedicated");
        }
    }

    /**
     * Materiel.net stays out of the report until it is enabled, so that its missing login cannot put the totals in
     * error (GOU-3453).
     */
    @Test
    void materielNetIsNotRegisteredUntilEnabled() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of(), "classpath:/application.yml")) {
            assertThat(context.getBeansOfType(MaterielNetReportClient.class)).isEmpty();
            assertThat(context.getBean(AffiliationMetriksService.class)).extracting("clients")
                    .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).hasSize(4);
        }
    }

    /** Enabled, it reads the login and password rendered in the api config tree. */
    @Test
    void materielNetEnabledReadsItsLogin() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of("METRIKS_AFFILIATION_MATERIELNET_ENABLED", "true"),
                "classpath:/application.yml", "--metriks.affiliation.materielnet.login=affiliate@example.com",
                "--metriks.affiliation.materielnet.password=fake-materielnet-value")) {
            MaterielNetReportClient client = context.getBean(MaterielNetReportClient.class);
            assertThat(client).extracting("login", "password")
                    .containsExactly("affiliate@example.com", "fake-materielnet-value");
            assertThat(client.missingCredentials()).isEmpty();
            assertThat(context.getBean(AffiliationMetriksService.class)).extracting("clients")
                    .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).hasSize(5);
        }
    }

    /** Enabled without its login, it is reported as a missing credential, never as zero. */
    @Test
    void materielNetEnabledWithoutLoginReportsTheMissingCredentials() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of("METRIKS_AFFILIATION_MATERIELNET_ENABLED", "true"),
                "classpath:/application.yml")) {
            assertThat(context.getBean(MaterielNetReportClient.class).missingCredentials()).containsExactly(
                    "metriks.affiliation.materielnet.login", "metriks.affiliation.materielnet.password");
        }
    }

    /** TimeOne stays out of the report until enabled (GOU-4387): no event, no error in the totals. */
    @Test
    void timeOneIsNotRegisteredUntilEnabled() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of(), "classpath:/application.yml")) {
            assertThat(context.getBeansOfType(TimeOneReportClient.class)).isEmpty();
            assertThat(context.getBean(AffiliationMetriksService.class)).extracting("clients")
                    .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).hasSize(4);
        }
    }

    /** Enabled, it reads the partner id and key rendered in the api config tree. */
    @Test
    void timeOneEnabledReadsItsCredentials() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of("METRIKS_AFFILIATION_TIMEONE_ENABLED", "true"),
                "classpath:/application.yml", "--metriks.affiliation.timeone.partner-id=12345",
                "--metriks.affiliation.timeone.api-key=fake-timeone-value")) {
            TimeOneReportClient client = context.getBean(TimeOneReportClient.class);
            assertThat(client).extracting("partnerId", "apiKey", "baseUrl")
                    .containsExactly("12345", "fake-timeone-value", "https://api.performance.timeone.io");
            assertThat(client.missingCredentials()).isEmpty();
            assertThat(context.getBean(AffiliationMetriksService.class)).extracting("clients")
                    .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).hasSize(5);
        }
    }

    /** Enabled without credentials, it is reported as a missing credential, never as zero. */
    @Test
    void timeOneEnabledWithoutCredentialsReportsThemMissing() throws IOException {
        try (ConfigurableApplicationContext context = start(Map.of("METRIKS_AFFILIATION_TIMEONE_ENABLED", "true"),
                "classpath:/application.yml")) {
            assertThat(context.getBean(TimeOneReportClient.class).missingCredentials()).containsExactly(
                    "metriks.affiliation.timeone.partner-id", "metriks.affiliation.timeone.api-key");
        }
    }

    /**
     * Starts a non-web Spring Boot application holding only the Metriks affiliation beans, with the given map as OS
     * environment and an empty configuration file.
     */
    private ConfigurableApplicationContext start(Map<String, Object> osEnvironment) throws IOException {
        return start(osEnvironment, null);
    }

    private ConfigurableApplicationContext start(Map<String, Object> osEnvironment, String extraLocation,
            String... args) throws IOException {
        Path config = Files.writeString(tempDir.resolve("application-active.yml"), "metriks:\n  gsc:\n    window-days: 28\n");
        StandardEnvironment environment = new StandardEnvironment() {
            @Override
            protected void customizePropertySources(MutablePropertySources propertySources) {
                propertySources.addLast(new SystemEnvironmentPropertySource(
                        SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, osEnvironment));
            }
        };
        SpringApplication application = new SpringApplication(AffiliationConfig.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        application.setEnvironment(environment);
        String location = "file:" + config + (extraLocation == null ? "" : "," + extraLocation);
        String[] all = new String[args.length + 2];
        all[args.length + 1] = "--spring.main.web-application-type=none";
        all[0] = "--spring.config.location=" + location;
        System.arraycopy(args, 0, all, 1, args.length);
        return application.run(all);
    }

    @Configuration(proxyBeanMethods = false)
    @Import({ AwinReportClient.class, EffiliationReportClient.class, KwankoReportClient.class, TradeTrackerReportClient.class,
            MaterielNetReportClient.class, TimeOneReportClient.class, AffiliationMetriksService.class })
    static class AffiliationConfig {

        /** Click reader without Elasticsearch: only the credential binding is under test. */
        @Bean
        AffiliationClickStatsService affiliationClickStatsService() {
            return AffiliationTestSupport.noClicks();
        }

        @Bean
        MerchantDatasourceResolver merchantDatasourceResolver() {
            return MerchantDatasourceResolver.none();
        }
    }
}
