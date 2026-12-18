package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.verticals.ImpactScoreMethodology;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

/**
 * GOU-4442: {@code BRAND_RELIABILITY} is active in beta for wave 1 (tv, smartphones, dishwasher) and nowhere in prod
 * nor by default, so that no prod score moves. Boots Spring with the config location and the profiles of the
 * deployment ({@code classpath:/application.yml}, {@code spring.profiles.active=nudger,<env>}). front-api reads the
 * same value in each profile (BrandCriteriaVerticalsParityTest of front-api).
 */
class BrandReliabilityVerticalsProfilesTest {

	@Test
	void waveOneInBeta() {
		assertThat(verticals("nudger,beta")).containsExactlyInAnyOrder("tv", "smartphones", "dishwasher");
	}

	@Test
	void noneInProd() {
		assertThat(verticals("nudger,prod")).isEmpty();
	}

	@Test
	void noneByDefault() {
		assertThat(verticals("nudger")).isEmpty();
	}

	private static Set<String> verticals(String profiles) {
		SpringApplication application = new SpringApplication(EmptyConfiguration.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		application.setBannerMode(Banner.Mode.OFF);
		try (ConfigurableApplicationContext context = application.run(
				"--spring.config.location=classpath:/application.yml",
				"--spring.profiles.active=" + profiles,
				"--spring.docker.compose.enabled=false",
				"--logging.register-shutdown-hook=false")) {
			String raw = context.getEnvironment().getProperty(BrandReliabilityFlag.VERTICALS_PROPERTY);
			// Declared in application.yml, not only defaulted by @Value
			assertThat(raw).as(profiles).isNotNull();
			return ImpactScoreMethodology.parseBrandCriteriaVerticals(raw);
		}
	}

	@Configuration(proxyBeanMethods = false)
	static class EmptyConfiguration {
	}
}
