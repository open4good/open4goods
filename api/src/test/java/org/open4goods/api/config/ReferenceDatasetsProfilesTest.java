package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

/**
 * GOU-3309, GOU-3710: the data.gouv durability and repairability sources are enabled in beta, then in prod, and stay
 * disabled by default. GOU-4168, GOU-4170, GOU-4171: TCO Certified and ENERGY STAR computers are enabled in beta only.
 * Boots Spring with the config location and the profiles of the deployment
 * ({@code classpath:/application.yml}, {@code spring.profiles.active=nudger,<env>}) and binds the settings as the
 * application does.
 * <p>
 * Limit: only the jar classpath is read. The config repository ({@code configs/<env>/api/application-active.yml} of
 * open4goods-config) is loaded on top of it in beta and prod and wins over {@code application-<env>.yml}: a value set
 * there is not seen by this test (rollback, api/AGENTS.md, GOU-3907).
 */
class ReferenceDatasetsProfilesTest {

	private static final String DURABILITY = "fr-indice-durabilite";
	private static final String REPAIRABILITY = "fr-indice-reparabilite";
	private static final String TCO = "tco-certified";
	private static final String ENERGY_STAR = "energy-star-computers";
	private static final String BOSCH = "brand-bosch";
	private static final String SMEG = "brand-smeg";

	@Test
	void enabledInBeta() {
		assertEnabledWithDefaults("nudger,beta", true);
	}

	@Test
	void enabledInProd() {
		assertEnabledWithDefaults("nudger,prod", false);
	}

	@Test
	void disabledByDefault() {
		try (ConfigurableApplicationContext context = boot("nudger")) {
			assertThat(ReferenceDatasetsProperties.bind(context.getEnvironment()).enabledSources()).isEmpty();
		}
	}

	/**
	 * @param profiles  active profiles
	 * @param registries whether TCO Certified, ENERGY STAR computers and the brand sites are enabled (beta only until
	 *                   their checks, GOU-4170, GOU-4171 and GOU-5535)
	 */
	private static void assertEnabledWithDefaults(String profiles, boolean registries) {
		try (ConfigurableApplicationContext context = boot(profiles)) {
			ReferenceDatasetsProperties properties = ReferenceDatasetsProperties.bind(context.getEnvironment());
			if (registries) {
				assertThat(properties.enabledSources()).containsExactlyInAnyOrder(DURABILITY, REPAIRABILITY, TCO, ENERGY_STAR,
						BOSCH, SMEG);
			} else {
				assertThat(properties.enabledSources()).containsExactlyInAnyOrder(DURABILITY, REPAIRABILITY);
			}
			// Plan 17 (GOU-4168): weekly family pass, the application.yml values in every profile
			ReferenceSourceProperties tco = properties.source(TCO);
			assertThat(tco.isEnabled()).isEqualTo(registries);
			assertThat(tco.getMatch().name()).isEqualTo("FAMILY");
			assertThat(tco.getCron()).isEqualTo("0 15 5 * * MON");
			assertThat(tco.getProjection()).isEqualTo(ProjectionMode.ENRICH_EXISTING);
			assertThat(tco.getProject()).containsExactly(ProjectionPart.ATTRIBUTES);
			// Plan 14 section 11 (GOU-4181): the same for the ENERGY STAR TEC of laptops
			ReferenceSourceProperties energyStar = properties.source(ENERGY_STAR);
			assertThat(energyStar.isEnabled()).isEqualTo(registries);
			assertThat(energyStar.getMatch().name()).isEqualTo("FAMILY");
			assertThat(energyStar.getCron()).isEqualTo("0 30 5 * * MON");
			assertThat(energyStar.getProjection()).isEqualTo(ProjectionMode.ENRICH_EXISTING);
			assertThat(energyStar.getProject()).containsExactly(ProjectionPart.ATTRIBUTES);
			// ADR 0028 (GOU-5535): the brand sites, on in beta only, by exact GTIN, before the batch of 13:00
			for (String brand : new String[] { BOSCH, SMEG }) {
				ReferenceSourceProperties source = properties.source(brand);
				assertThat(source.isEnabled()).as(brand).isEqualTo(registries);
				assertThat(source.getMatch().name()).isEqualTo("GTIN_ONLY");
				assertThat(source.getProjection()).isEqualTo(ProjectionMode.ENRICH_EXISTING);
				assertThat(source.getProject()).containsExactly(ProjectionPart.ATTRIBUTES);
			}
			assertThat(properties.source(BOSCH).getCron()).isEqualTo("0 0 11 * * *");
			assertThat(properties.source(SMEG).getCron()).isEqualTo("0 30 11 * * *");
			// The other values stay the application.yml defaults: enrich existing products, attributes only (P0-10, P0-11)
			ReferenceSourceProperties durability = properties.source(DURABILITY);
			ReferenceSourceProperties repairability = properties.source(REPAIRABILITY);
			assertThat(durability.getCron()).isEqualTo("0 30 4 * * *");
			assertThat(durability.getMatch().name()).isEqualTo("GTIN_THEN_BRAND_MODEL");
			assertThat(repairability.getCron()).isEqualTo("0 45 4 * * *");
			for (ReferenceSourceProperties source : new ReferenceSourceProperties[] { durability, repairability }) {
				assertThat(source.getProjection()).isEqualTo(ProjectionMode.ENRICH_EXISTING);
				assertThat(source.getProject()).containsExactly(ProjectionPart.ATTRIBUTES);
			}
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
