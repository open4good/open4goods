package org.open4goods.ui.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.ui.config.yml.UiConfig;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

/**
 * GOU-5922: the flag of the application files of the ui reaches the verticals, whose {@code methodologyRevision} decides
 * the pages without offer of the sitemap. Its equality with the api is checked by BrandCriteriaVerticalsParityTest of
 * front-api.
 */
class BrandCriteriaVerticalsWiringTest {

	@ParameterizedTest
	@CsvSource({ "'nudger,beta', true", "'nudger,prod', false" })
	void theFlagOfTheProfileReachesTheVerticals(String profiles, boolean enabled) {
		SpringApplication application = new SpringApplication(AppConfig.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		application.setBannerMode(Banner.Mode.OFF);
		// Only the verticals are built: neither Elasticsearch nor the remote taxonomy is needed
		application.setLazyInitialization(true);
		application.addInitializers((ApplicationContextInitializer<GenericApplicationContext>) context -> {
			context.registerBean(UiConfig.class, () -> new UiConfig());
			context.registerBean(SerialisationService.class, () -> new SerialisationService());
			context.registerBean("taxonomy", GoogleTaxonomyService.class, () -> mock(GoogleTaxonomyService.class),
					definition -> definition.setPrimary(true));
		});

		try (ConfigurableApplicationContext context = application.run("--spring.profiles.active=" + profiles,
				"--spring.docker.compose.enabled=false", "--logging.register-shutdown-hook=false")) {
			VerticalsConfigService verticals = context.getBean(VerticalsConfigService.class);

			for (String vertical : List.of("tv", "smartphones", "dishwasher")) {
				Map<String, Double> weights = verticals.getConfigById(vertical).getImpactScoreConfig()
						.activeCriteriasPonderation();
				assertThat(weights.containsKey("BRAND_RELIABILITY")).as("%s %s", profiles, vertical).isEqualTo(enabled);
			}
		}
	}
}
