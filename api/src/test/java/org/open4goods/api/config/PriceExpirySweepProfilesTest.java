package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * GOU-3114: the expired price sweep is enabled in beta then prod (GOU-3125). Boots Spring with the config location and the profiles
 * of the deployment ({@code classpath:/application.yml}, {@code spring.profiles.active=nudger,<env>}) and reads the
 * resolved properties.
 */
class PriceExpirySweepProfilesTest {

	@Test
	void enabledInBeta() {
		try (ConfigurableApplicationContext context = boot("nudger,beta")) {
			Environment environment = context.getEnvironment();
			assertThat(environment.getProperty("api.price-expiry-sweep.enabled", Boolean.class)).isTrue();
			// The other values stay the application.yml defaults
			assertThat(environment.getProperty("api.price-expiry-sweep.interval")).isEqualTo("PT30M");
			assertThat(environment.getProperty("api.price-expiry-sweep.page-size", Integer.class)).isEqualTo(500);
			assertThat(environment.getProperty("api.price-expiry-sweep.max-products-per-pass", Integer.class))
					.isEqualTo(20000);
		}
	}

	@Test
	void enabledInProd() {
		try (ConfigurableApplicationContext context = boot("nudger,prod")) {
			assertThat(context.getEnvironment().getProperty("api.price-expiry-sweep.enabled", Boolean.class))
					.isTrue();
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
