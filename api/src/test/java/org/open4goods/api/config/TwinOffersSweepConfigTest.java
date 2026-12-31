package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.services.TwinOffersSweepService;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.StringUtils;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-5504: the pass is always scheduled, but reads and writes nothing while no vertical has the joined view. In
 * production, where the environment list is empty, the YAML flags of the dishwashers (GOU-5750) and of the washing
 * machines (GOU-5507) are the only ones on.
 */
class TwinOffersSweepConfigTest {

	private final ProductRepository repository = mock(ProductRepository.class);
	private final ElasticsearchClient client = mock(ElasticsearchClient.class);

	private ApplicationContextRunner runner(Set<String> enabledVerticals) {
		VerticalsConfigService verticals = mock(VerticalsConfigService.class);
		when(verticals.getConfigsWithoutDefault()).thenReturn(List.of(vertical("tv"), vertical("laptop")));
		return new ApplicationContextRunner().withUserConfiguration(TwinOffersSweepConfig.class)
				.withBean(ProductRepository.class, () -> repository)
				.withBean(ElasticsearchClient.class, () -> client)
				.withBean(VerticalsConfigService.class, () -> verticals)
				.withBean(SameProductSettings.class,
						() -> new SameProductSettings(enabledVerticals, SameProductCorrections.NONE));
	}

	/** A laptop listed by mistake is not enabled either. */
	@ParameterizedTest
	@ValueSource(strings = { "", "laptop" })
	void withoutEnabledVerticalAPassSendsNoRequest(String enabledVerticals) {
		runner(StringUtils.commaDelimitedListToSet(enabledVerticals)).run(context -> {
			context.getBean(TwinOffersSweepService.class).scheduledSweep();
			verifyNoInteractions(repository, client);
		});
	}

	@Test
	void aVerticalWithoutIndexOfItsOwnIsNeverReadInTheGlobalIndex() {
		runner(Set.of("tv")).run(context -> {
			context.getBean(TwinOffersSweepService.class).scheduledSweep();
			verify(repository).verticalSearchIndex("tv");
			verify(repository, never()).search(any());
			verify(repository, never()).search(any(), any());
			verifyNoInteractions(client);
		});
	}

	/**
	 * GOU-5750, GOU-5507: with the vertical files and the empty list of production, the pass asks for the indexes of
	 * the dishwashers and of the washing machines, and for no other one: {@code tv} and {@code refrigerator} are not
	 * read.
	 */
	@Test
	void withoutEnvironmentListThePassReadsTheDishwashersAndTheWashingMachinesOnly() {
		VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		new ApplicationContextRunner().withUserConfiguration(TwinOffersSweepConfig.class)
				.withBean(ProductRepository.class, () -> repository)
				.withBean(ElasticsearchClient.class, () -> client)
				.withBean(VerticalsConfigService.class, () -> verticals)
				.withBean(SameProductSettings.class, () -> SameProductSettings.DEFAULT).run(context -> {
					context.getBean(TwinOffersSweepService.class).scheduledSweep();
					// The mock has no index of their own for them: the pass stops there, as for a vertical without index
					verify(repository).verticalSearchIndex("dishwasher");
					verify(repository).verticalSearchIndex("washing-machine");
					verifyNoMoreInteractions(repository);
					verifyNoInteractions(client);
				});
	}

	@ParameterizedTest
	@ValueSource(strings = { "nudger", "nudger,beta", "nudger,prod" })
	void onlyBetaTurnsOnVerticals(String profiles) {
		SpringApplication application = new SpringApplication(EmptyConfiguration.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		application.setBannerMode(Banner.Mode.OFF);
		try (ConfigurableApplicationContext context = application.run(
				"--spring.config.location=classpath:/application.yml", "--spring.profiles.active=" + profiles,
				"--spring.docker.compose.enabled=false", "--logging.register-shutdown-hook=false")) {
			assertThat(context.getEnvironment().getProperty(SameProductGroups.ENABLED_VERTICALS_PROPERTY))
					.isEqualTo(profiles.endsWith("beta") ? "washing-machine,dishwasher,tv,refrigerator" : "");
			assertThat(context.getEnvironment().getProperty("api.twin-offers-sweep.interval")).isEqualTo("PT10M");
		}
	}

	private static VerticalConfig vertical(String id) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(id);
		return vertical;
	}

	@Configuration(proxyBeanMethods = false)
	static class EmptyConfiguration {
	}
}
