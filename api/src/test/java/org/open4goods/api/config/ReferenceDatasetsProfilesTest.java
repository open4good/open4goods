package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

/**
 * GOU-3309, GOU-3710: the data.gouv durability and repairability sources are enabled in beta, then in prod, and stay
 * disabled by default. Boots Spring with the config location and the profiles of the deployment
 * ({@code classpath:/application.yml}, {@code spring.profiles.active=nudger,<env>}) and binds the settings as the
 * application does.
 */
class ReferenceDatasetsProfilesTest {

	private static final String DURABILITY = "fr-indice-durabilite";
	private static final String REPAIRABILITY = "fr-indice-reparabilite";

	@Test
	void enabledInBeta() {
		assertEnabledWithDefaults("nudger,beta");
	}

	@Test
	void enabledInProd() {
		assertEnabledWithDefaults("nudger,prod");
	}

	@Test
	void disabledByDefault() {
		try (ConfigurableApplicationContext context = boot("nudger")) {
			assertThat(ReferenceDatasetsProperties.bind(context.getEnvironment()).enabledSources()).isEmpty();
		}
	}

	private static void assertEnabledWithDefaults(String profiles) {
		try (ConfigurableApplicationContext context = boot(profiles)) {
			ReferenceDatasetsProperties properties = ReferenceDatasetsProperties.bind(context.getEnvironment());
			assertThat(properties.enabledSources()).containsExactly(DURABILITY, REPAIRABILITY);
			// The other values stay the application.yml defaults
			ReferenceSourceProperties durability = properties.source(DURABILITY);
			assertThat(durability.getCron()).isEqualTo("0 30 4 * * *");
			assertThat(durability.getProjection().name()).isEqualTo("ENRICH_EXISTING");
			assertThat(durability.getMatch().name()).isEqualTo("GTIN_THEN_BRAND_MODEL");
			assertThat(properties.source(REPAIRABILITY).getCron()).isEqualTo("0 45 4 * * *");
		}
	}

	private static ConfigurableApplicationContext boot(String profiles) {
		SpringApplication application = new SpringApplication(EmptyConfiguration.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		application.setBannerMode(Banner.Mode.OFF);
		return application.run(
				"--spring.config.location=classpath:/application.yml",
				"--spring.profiles.active=" + profiles,
				"--spring.docker.compose.enabled=false",
				"--logging.register-shutdown-hook=false");
	}

	@Configuration(proxyBeanMethods = false)
	static class EmptyConfiguration {
	}
}
