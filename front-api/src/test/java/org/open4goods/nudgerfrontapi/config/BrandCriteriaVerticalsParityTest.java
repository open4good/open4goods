package org.open4goods.nudgerfrontapi.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.service.SameProductViewService;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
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
import org.springframework.util.StringUtils;

/**
 * GOU-4408 (condition of the CTO review of GOU-4406): front-api reads the same
 * {@value VerticalsConfigService#BRAND_CRITERIA_VERTICALS_PROPERTY} as the api. Otherwise a listed vertical has two
 * matrices: the api stores the ImpactScore and its {@code methodologyRevision} with {@code BRAND_RELIABILITY} and the
 * other weights x 0.95, front-api exposes the weights and the revision without them.
 * <p>
 * GOU-5502: same rule for {@value SameProductGroups#ENABLED_VERTICALS_PROPERTY}, otherwise the batch log and the pages
 * disagree on the verticals whose joined view is on.
 * <p>
 * GOU-4937: same rule for {@value ProductIndexWriter#VERTICAL_INDEXES_PROPERTY}, read by the api, front-api and ui.
 * <p>
 * GOU-5759: same rule for {@value VariantLines#ENABLED_VERTICALS_PROPERTY} (ADR 0031, section 7).
 */
class BrandCriteriaVerticalsParityTest {

    /** Sources of the api module, read from the front-api module directory (Maven runs the tests there). */
    private static final Path API_APPLICATION_YML = Path.of("..", "api", "src", "main", "resources", "application.yml");

    /** {@code impactscore.reserved-places-verticals} of both application-beta.yml (GOU-5766). */
    private static final String RESERVED_PLACES_BETA =
            "dishwasher,freezer,laptop,oven,refrigerator,smartphones,tv,washing-machine,wine-cooler";

    private static final Path UI_APPLICATION_YML = Path.of("..", "ui", "src", "main", "resources", "application.yml");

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

    /**
     * GOU-5744: otherwise the api ranks with reserved places that front-api neither sorts nor explains. On in beta
     * only (GOU-5766), for every vertical with a {@code v2.reservedPlaces} block: air-conditioner has none. Prod and
     * the default stay off: turning a vertical on changes both files, and this test.
     */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void bothModulesReserveTheFirstPlacesOfTheSameVerticals(String profiles) {
        String placeholder = "${" + VerticalsConfigService.RESERVED_PLACES_VERTICALS_PROPERTY + "}";
        String api = resolve("file:" + API_APPLICATION_YML.toAbsolutePath(), profiles, placeholder);

        assertThat(api).as("api %s", profiles).isEqualTo(profiles.endsWith("beta") ? RESERVED_PLACES_BETA : "");
        assertThat(resolve("classpath:/application.yml", profiles, placeholder)).as("front-api %s", profiles)
                .isEqualTo(api);
    }

    /** The beta list is every vertical whose YAML reserves places, and front-api starts with it. */
    @Test
    void theBetaListHoldsEveryVerticalThatReservesPlaces() {
        VerticalsConfigService frontApi = new AppConfig().verticalsConfigService(new PathMatchingResourcePatternResolver(),
                new SerialisationService(), mock(GoogleTaxonomyService.class), "", "", RESERVED_PLACES_BETA);

        List<String> reserving = frontApi.getConfigsWithoutDefault().stream()
                .filter(vertical -> vertical.getImpactScoreConfig() != null
                        && vertical.getImpactScoreConfig().getV2() != null
                        && vertical.getImpactScoreConfig().getV2().getReservedPlaces() != null)
                .map(VerticalConfig::getId).toList();
        assertThat(reserving).doesNotContain("air-conditioner")
                .containsExactlyInAnyOrder(RESERVED_PLACES_BETA.split(","));
        assertThat(reserving).allSatisfy(id -> assertThat(frontApi.getConfigById(id).getImpactScoreConfig()
                .reservedPlaces()).as(id).isNotNull());
    }

    /**
     * The environment list of the joined view is filled in beta only (GOU-5504): a vertical of the list changes both
     * files. A vertical that its YAML flag turns on everywhere is not added to it.
     */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void bothModulesListTheSameVerticalsOfTheJoinedView(String profiles) {
        String placeholder = "${" + SameProductGroups.ENABLED_VERTICALS_PROPERTY + "}";
        String api = resolve("file:" + API_APPLICATION_YML.toAbsolutePath(), profiles, placeholder);

        assertThat(api).as("api %s", profiles)
                .isEqualTo(profiles.endsWith("beta") ? "washing-machine,dishwasher,tv,refrigerator" : "");
        assertThat(resolve("classpath:/application.yml", profiles, placeholder)).as("front-api %s", profiles)
                .isEqualTo(api);
    }

    /**
     * GOU-5750, GOU-5507: with the vertical files, the joined view is on for the dishwashers and the washing machines
     * in every environment, by their YAML flag, in both modules. Without the beta profile, {@code tv} and
     * {@code refrigerator} stay off; beta keeps the four verticals of its list.
     */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void theJoinedViewIsOnForTheSameVerticalsInBothModules(String profiles) {
        String placeholder = "${" + SameProductGroups.ENABLED_VERTICALS_PROPERTY + "}";
        VerticalsConfigService verticals = frontApiService("");
        SameProductProperties properties = new SameProductProperties();
        properties.setEnabledVerticals(
                StringUtils.commaDelimitedListToSet(resolve("classpath:/application.yml", profiles, placeholder)));
        SameProductViewService frontApi = new SameProductViewService(verticals, properties);
        // The rule of the batch and of the twin offers pass of the api, on the list of the api
        Set<String> apiList = StringUtils.commaDelimitedListToSet(
                resolve("file:" + API_APPLICATION_YML.toAbsolutePath(), profiles, placeholder));
        List<String> api = verticals.getConfigsWithoutDefault().stream()
                .filter(vertical -> SameProductGroups.isEnabled(vertical, apiList)).map(VerticalConfig::getId).toList();

        boolean beta = profiles.endsWith("beta");
        assertThat(frontApi.enabledVerticals()).as("front-api %s", profiles).containsExactlyInAnyOrder(
                beta ? new String[] { "washing-machine", "dishwasher", "tv", "refrigerator" }
                        : new String[] { "dishwasher", "washing-machine" });
        assertThat(api).as("api %s", profiles).containsExactlyInAnyOrderElementsOf(frontApi.enabledVerticals());
        assertThat(List.of("tv", "refrigerator"))
                .allSatisfy(id -> assertThat(frontApi.isEnabled(id)).as("%s %s", id, profiles).isEqualTo(beta));
    }

    /**
     * ADR 0031 (GOU-5759): the variants are off in every environment, in both modules, until a lot turns them on in
     * beta.
     */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void bothModulesListTheSameVerticalsOfTheVariants(String profiles) {
        String placeholder = "${" + VariantLines.ENABLED_VERTICALS_PROPERTY + "}";
        String api = resolve("file:" + API_APPLICATION_YML.toAbsolutePath(), profiles, placeholder);

        assertThat(api).as("api %s", profiles).isEmpty();
        assertThat(resolve("classpath:/application.yml", profiles, placeholder)).as("front-api %s", profiles)
                .isEqualTo(api);
    }

    /**
     * GOU-5765: the Google list turns smartphones on in beta only; the ui leaves out of its sitemap the exact duplicates
     * whose canonical the front-api points to their variant head, so both read the same list.
     */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void bothModulesListTheSameVerticalsSentToGoogle(String profiles) {
        String placeholder = "${" + VariantLines.GOOGLE_VERTICALS_PROPERTY + "}";
        String frontApi = resolve("classpath:/application.yml", profiles, placeholder);

        assertThat(frontApi).as("front-api %s", profiles).isEqualTo(profiles.endsWith("beta") ? "smartphones" : "");
        assertThat(resolve("file:" + UI_APPLICATION_YML.toAbsolutePath(), profiles, placeholder)).as("ui %s", profiles)
                .isEqualTo(frontApi);
    }

    /** GOU-5753: declared, and off in every environment until the site shows it. */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void theNearModelsAreOffInEachEnvironment(String profiles) {
        assertThat(resolve("classpath:/application.yml", profiles, "${same-product.near-model-verticals}")).isEmpty();
    }

    /** Otherwise the pages and the scores rely on two versions of the brand referential for a while (GOU-4967). */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void bothModulesReloadTheBrandReferentialAtTheSameTime(String profiles) throws Exception {
        String cron = BrandService.class.getMethod("reloadReferential").getAnnotation(Scheduled.class).cron();
        String api = resolve("file:" + API_APPLICATION_YML.toAbsolutePath(), profiles, cron);
        String frontApi = resolve("classpath:/application.yml", profiles, cron);

        // "-", the default without the key, disables the reload
        assertThat(CronExpression.isValidExpression(api)).as("api %s", api).isTrue();
        assertThat(frontApi).isEqualTo(api);
    }

    /**
     * GOU-4937: a configured vertical without index keeps its scores and attributes on the global index, whose clean
     * reindex no longer maps them; a module with another list reads another index than the one the api writes.
     */
    @ParameterizedTest
    @ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
    void theThreeModulesListEveryConfiguredVerticalIndex(String profiles) {
        assertThat(UI_APPLICATION_YML).exists();
        String placeholder = "${" + ProductIndexWriter.VERTICAL_INDEXES_PROPERTY + ":}";
        String api = resolve("file:" + API_APPLICATION_YML.toAbsolutePath(), profiles, placeholder);

        // Disabled verticals included (laptop), as ProductIndexMappingRunner and GlobalReindexService compare them
        assertThat(api.split(",")).as("api %s", profiles).containsExactlyInAnyOrderElementsOf(
                frontApiService("").getConfigsWithoutDefault().stream().map(VerticalConfig::getId).toList());
        assertThat(resolve("classpath:/application.yml", profiles, placeholder)).as("front-api %s", profiles)
                .isEqualTo(api);
        assertThat(resolve("file:" + UI_APPLICATION_YML.toAbsolutePath(), profiles, placeholder)).as("ui %s", profiles)
                .isEqualTo(api);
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
                new SerialisationService(), mock(GoogleTaxonomyService.class), "", brandCriteriaVerticals, "");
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
