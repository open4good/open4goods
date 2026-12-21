package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.OfferExpiryProperties;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * GOU-4803: the expiry of offers by feed read is off without configuration, and its three modes bind, including the
 * YAML {@code off} and {@code on} that YAML reads as booleans.
 */
class OfferExpiryConfigTest {

	@TempDir
	Path folder;

	private ApplicationContextRunner runner() {
		return new ApplicationContextRunner().withUserConfiguration(OfferExpiryConfig.class)
				.withBean(FeedReadJournalService.class,
						() -> new FeedReadJournalService(folder.resolve("journal.json"), Clock.systemUTC()));
	}

	@Test
	void offWithoutConfiguration() {
		runner().run(context -> {
			assertThat(context.getBean(OfferExpiryProperties.class).getByFeedRead()).isEqualTo(Mode.OFF);
			assertThat(context.getBean(OfferExpiryProperties.class).getMinVolumeRatio()).isEqualTo(0.7);
			assertThat(context.getBean(OfferExpiryByFeedRead.class).storesOfferPerFeed()).isFalse();
		});
	}

	@Test
	void dryRunStoresOneOfferPerFeed() {
		runner().withPropertyValues("api.offer-expiry.by-feed-read=dry-run", "api.offer-expiry.min-volume-ratio=0.8")
				.run(context -> {
					assertThat(context.getBean(OfferExpiryProperties.class).getByFeedRead()).isEqualTo(Mode.DRY_RUN);
					assertThat(context.getBean(OfferExpiryProperties.class).getMinVolumeRatio()).isEqualTo(0.8);
					assertThat(context.getBean(OfferExpiryByFeedRead.class).storesOfferPerFeed()).isTrue();
				});
	}

	@Test
	void yamlBooleansBindAsOffAndOn() {
		assertThat(bind(Boolean.FALSE)).isEqualTo(Mode.OFF);
		assertThat(bind(Boolean.TRUE)).isEqualTo(Mode.ON);
		assertThat(bind("on")).isEqualTo(Mode.ON);
		assertThat(bind("dry-run")).isEqualTo(Mode.DRY_RUN);
	}

	private static Mode bind(Object value) {
		Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("api.offer-expiry.by-feed-read", value)));
		return binder.bind("api.offer-expiry", OfferExpiryProperties.class).get().getByFeedRead();
	}
}
