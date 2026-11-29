package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.PriceExpirySweepService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-3099: the expired price sweep merges disabled. Without {@code api.price-expiry-sweep.enabled=true}, no sweep
 * bean exists, so nothing is scheduled and nothing is written.
 */
class PriceExpirySweepConfigTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(PriceExpirySweepConfig.class)
			.withBean(ProductRepository.class, () -> mock(ProductRepository.class))
			.withBean(ElasticsearchClient.class, () -> mock(ElasticsearchClient.class));

	@Test
	void disabledByDefault() {
		runner.run(context -> assertThat(context).doesNotHaveBean(PriceExpirySweepService.class));
	}

	@Test
	void disabledWhenFlagIsFalse() {
		runner.withPropertyValues("api.price-expiry-sweep.enabled=false")
				.run(context -> assertThat(context).doesNotHaveBean(PriceExpirySweepService.class));
	}

	@Test
	void enabledByTheFlag() {
		runner.withPropertyValues("api.price-expiry-sweep.enabled=true", "api.price-expiry-sweep.page-size=200")
				.run(context -> assertThat(context).hasSingleBean(PriceExpirySweepService.class));
	}
}
