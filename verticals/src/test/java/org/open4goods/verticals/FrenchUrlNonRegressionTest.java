package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4417: the migration of the attribute values to neutral codes changes no French URL (ADR 0025 &#167;10, D3).
 * The French paths of the sub-categories (as the sitemap writes them, {@code SitemapGenerationService}) and of the
 * subsets are compared with the snapshot taken before the migration, {@code french-urls/before-gou-4417.txt}.
 * <p>
 * To refresh the snapshot after a deliberate URL change, run with {@code -Dfrench-urls.write=<path of the file>}.
 */
class FrenchUrlNonRegressionTest {

	private static final String SNAPSHOT = "/french-urls/before-gou-4417.txt";

	@Test
	void theFrenchUrlsAreThoseOfTheSnapshot() throws IOException {
		VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		List<String> urls = frenchUrls(service);

		String target = System.getProperty("french-urls.write");
		if (target != null) {
			Files.write(Path.of(target), urls, StandardCharsets.UTF_8);
		}

		assertThat(urls).as("French sub-category and subset URLs").isNotEmpty().containsExactlyElementsOf(snapshot());
	}

	/** One line per URL, sorted: the kind of page, the vertical, then the French path. */
	private static List<String> frenchUrls(VerticalsConfigService service) {
		TreeSet<String> urls = new TreeSet<>();
		for (VerticalConfig vertical : service.getConfigsWithoutDefault()) {
			String home = vertical.i18n("fr").getVerticalHomeUrl();
			urls.add("vertical " + vertical.getId() + " /" + home);
			for (VerticalSubCategory subCategory : vertical.getSubCategories()) {
				String slug = subCategory.getSlug() == null ? null : subCategory.getSlug().i18n("fr");
				if (slug != null && !slug.isBlank()) {
					urls.add("sub-category " + vertical.getId() + " /" + home + "/" + slug);
				}
			}
			addSubsets(urls, "subset " + vertical.getId(), vertical.getSubsets());
			if (vertical.getNudgeToolConfig() != null) {
				addSubsets(urls, "nudge-subset " + vertical.getId(), vertical.getNudgeToolConfig().getSubsets());
			}
		}
		return new ArrayList<>(urls);
	}

	private static void addSubsets(TreeSet<String> urls, String prefix, List<VerticalSubset> subsets) {
		if (subsets == null) {
			return;
		}
		for (VerticalSubset subset : subsets) {
			String url = subset.getUrl() == null ? null : subset.getUrl().i18n("fr");
			if (url != null && !url.isBlank()) {
				urls.add(prefix + " " + subset.getId() + " " + url);
			}
		}
	}

	private static List<String> snapshot() throws IOException {
		try (InputStream in = FrenchUrlNonRegressionTest.class.getResourceAsStream(SNAPSHOT)) {
			assertThat(in).as(SNAPSHOT).isNotNull();
			return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		}
	}
}
