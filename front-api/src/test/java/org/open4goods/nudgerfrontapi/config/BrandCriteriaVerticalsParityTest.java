package org.open4goods.nudgerfrontapi.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.ImpactScoreMethodology;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

/**
 * GOU-4408 (condition of the CTO review of GOU-4406): front-api reads the same
 * {@value VerticalsConfigService#BRAND_CRITERIA_VERTICALS_PROPERTY} as the api. Otherwise a listed vertical has two
 * matrices: the api stores the ImpactScore and its {@code methodologyRevision} with {@code BRAND_RELIABILITY} and the
 * other weights x 0.95, front-api exposes the weights and the revision without them.
 */
class BrandCriteriaVerticalsParityTest {

    /** Sources of the api module, read from the front-api module directory (Maven runs the tests there). */
    private static final Path API_APPLICATION_YML = Path.of("..", "api", "src", "main", "resources", "application.yml");

    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void bothModulesDeclareTheSameFlagInEachEnvironment(String profiles) {
        assertThat(API_APPLICATION_YML).exists();
        // Deployment profiles: spring.profiles.active=nudger,<env> (jvm-launch.sh of open4goods-config)
        String api = flag("file:" + API_APPLICATION_YML.toAbsolutePath(), profiles);
        String frontApi = flag("classpath:/application.yml", profiles);
        assertThat(api).as("api %s", profiles).isNotNull();
        // Declared in application.yml, not only defaulted by @Value: an activation is a visible change of the file
        assertThat(frontApi).as("front-api %s", profiles).isNotNull();
        assertThat(ImpactScoreMethodology.parseBrandCriteriaVerticals(frontApi)).as(profiles)
                .isEqualTo(ImpactScoreMethodology.parseBrandCriteriaVerticals(api));
    }

    /** Both download the brand referential into the same cache folder of the server (GOU-4967). */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void bothModulesReloadTheBrandReferentialAtDifferentTimes(String profiles) throws Exception {
        String cron = BrandService.class.getMethod("reloadReferential").getAnnotation(Scheduled.class).cron();
        String api = resolve("file:" + API_APPLICATION_YML.toAbsolutePath(), profiles, cron);
        String frontApi = resolve("classpath:/application.yml", profiles, cron);

        // "-", the default without the key, disables the reload
        assertThat(CronExpression.isValidExpression(api)).as("api %s", api).isTrue();
        assertThat(CronExpression.isValidExpression(frontApi)).as("front-api %s", frontApi).isTrue();
        assertThat(frontApi).isNotEqualTo(api);
    }

    @Test
    void theSameFlagGivesTheSameMatrixAndRevisionInBothModules() {
        // As ApiConfig#verticalConfigsService builds it in the api
        VerticalsConfigService api = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver(), "",
                ImpactScoreMethodology.parseBrandCriteriaVerticals("refrigerator"));
        VerticalsConfigService frontApi = frontApiService("refrigerator");
        VerticalsConfigService frontApiOff = frontApiService("");

        ImpactScoreConfig apiRefrigerator = api.getConfigById("refrigerator").getImpactScoreConfig();
        ImpactScoreConfig frontApiRefrigerator = frontApi.getConfigById("refrigerator").getImpactScoreConfig();
        assertThat(frontApiRefrigerator.activeCriteriasPonderation()).containsEntry("BRAND_RELIABILITY", 0.05)
                .isEqualTo(apiRefrigerator.activeCriteriasPonderation());
        assertThat(frontApiRefrigerator.getMethodologyRevision()).isEqualTo(apiRefrigerator.getMethodologyRevision())
                .isNotEqualTo(frontApiOff.getConfigById("refrigerator").getImpactScoreConfig().getMethodologyRevision());

        // A vertical that is not listed keeps the matrix of its file in both modules
        for (String unlisted : List.of("tv", "washing-machine")) {
            Map<String, Double> weights = frontApi.getConfigById(unlisted).getImpactScoreConfig()
                    .activeCriteriasPonderation();
            assertThat(weights).as(unlisted).doesNotContainKey("BRAND_RELIABILITY")
                    .isEqualTo(api.getConfigById(unlisted).getImpactScoreConfig().activeCriteriasPonderation());
        }
        assertThat(frontApiOff.getConfigById("refrigerator").getImpactScoreConfig().activeCriteriasPonderation())
                .doesNotContainKey("BRAND_RELIABILITY");
    }

    private static VerticalsConfigService frontApiService(String brandCriteriaVerticals) {
        return new AppConfig().verticalsConfigService(new PathMatchingResourcePatternResolver(),
                new SerialisationService(), mock(GoogleTaxonomyService.class), "", brandCriteriaVerticals);
    }

    private static String flag(String configLocation, String profiles) {
        String unset = "unset";
        String value = resolve(configLocation, profiles,
                "${" + VerticalsConfigService.BRAND_CRITERIA_VERTICALS_PROPERTY + ":" + unset + "}");
        return unset.equals(value) ? null : value;
    }

    private static String resolve(String configLocation, String profiles, String placeholder) {
        SpringApplication application = new SpringApplication(EmptyConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        try (ConfigurableApplicationContext context = application.run(
                "--spring.config.location=" + configLocation,
                "--spring.profiles.active=" + profiles,
                "--spring.docker.compose.enabled=false",
                "--logging.register-shutdown-hook=false")) {
            return context.getEnvironment().resolveRequiredPlaceholders(placeholder);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class EmptyConfiguration {
    }
}
