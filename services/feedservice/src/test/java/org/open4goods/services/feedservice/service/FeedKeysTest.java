package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FeedKeysTest {

	private static final String SECRET = "0123456789abcdef";

	@Test
	void keyJoinsConfigNameAndUrlLabelWithoutApiKey() {
		String url = "https://productdata.awin.com/datafeed/download/apikey/" + SECRET + "/fid/42/format/csv?k=" + SECRET;

		String key = FeedKeys.of("darty.com.yml", url);

		assertThat(key).isEqualTo("darty.com.yml | " + FeedIndexingWorker.loggableFeedUrl(url));
		assertThat(key).doesNotContain(SECRET).doesNotContain("/datafeed");
	}

	@Test
	void twoUrlsOfTheSameHostGiveTwoKeys() {
		String first = "https://productdata.awin.com/datafeed/download/fid/1";
		String second = "https://productdata.awin.com/datafeed/download/fid/2";

		assertThat(FeedKeys.of("shop.yml", first)).isNotEqualTo(FeedKeys.of("shop.yml", second));
		assertThat(FeedKeys.of("shop.yml", first)).isEqualTo(FeedKeys.of("shop.yml", first));
	}

	@Test
	void sameUrlInTwoConfigurationsGivesTwoKeys() {
		String url = "https://feeds.example.org/catalog.csv";

		assertThat(FeedKeys.of("a.yml", url)).isNotEqualTo(FeedKeys.of("b.yml", url));
	}

	@Test
	void labelAndUrlFormsAgree() {
		String url = "https://feeds.example.org/catalog.csv?token=" + SECRET;

		assertThat(FeedKeys.fromLabel("a.yml", FeedIndexingWorker.loggableFeedUrl(url))).isEqualTo(FeedKeys.of("a.yml", url));
	}

	@Test
	void missingUrlGivesNoKey() {
		assertThat(FeedKeys.of("a.yml", null)).isNull();
		assertThat(FeedKeys.fromLabel("a.yml", null)).isNull();
		assertThat(FeedKeys.of(null, "https://feeds.example.org/x.csv")).startsWith(" | ");
	}

	@Test
	void theConfigurationNameIsReadBackFromTheKey() {
		String url = "https://feeds.example.org/catalog.csv";

		assertThat(FeedKeys.datasourceConfigName(FeedKeys.of("manomano.fr", url))).isEqualTo("manomano.fr");
		assertThat(FeedKeys.datasourceConfigName(FeedKeys.of("a | b", url))).isEqualTo("a | b");
		assertThat(FeedKeys.datasourceConfigName(FeedKeys.of(null, url))).isEmpty();
		assertThat(FeedKeys.datasourceConfigName("not a feed key")).isNull();
		assertThat(FeedKeys.datasourceConfigName(null)).isNull();
		assertThat(FeedKeys.of("manomano.fr", url)).startsWith(FeedKeys.prefix("manomano.fr"));
	}
}
