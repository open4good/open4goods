package org.open4goods.verticals;

import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.CategoryVoteReplay.ExportedProduct;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Before/after replay of the title rule (GOU-3313), on an export in the format of {@code verticals/README.md}
 * ("Before/after replay") with the {@code offerNames} of each product. Runs only with
 * {@code -Dtitles.replay.input}; procedure in {@code verticals/README.md} ("Products outside the perimeter of a
 * vertical").
 *
 * <p>"Before" is the vertical of the categories, "after" the vertical of the categories and the titles. A product
 * leaves when after gives no vertical; an EPREL-confirmed product never does.
 */
@EnabledIfSystemProperty(named = "titles.replay.input", matches = ".+")
class TitleExclusionReplayTest {

	@Test
	void replay() throws IOException {
		Map<String, ExportedProduct> export;
		try (InputStream in = Files.newInputStream(Path.of(System.getProperty("titles.replay.input")))) {
			export = CategoryVoteReplay.readExport(in);
		}
		VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());

		Map<String, int[]> byVertical = new TreeMap<>(); // before, left
		List<String> left = new ArrayList<>();
		for (Entry<String, ExportedProduct> e : export.entrySet()) {
			ExportedProduct p = e.getValue();
			if (p.categoriesByDatasources() == null) {
				continue;
			}
			VerticalConfig before = service.getVerticalForCategories(p.categoriesByDatasources(), p.eprelGroup());
			if (before == null) {
				continue;
			}
			int[] counts = byVertical.computeIfAbsent(before.getId(), k -> new int[2]);
			counts[0]++;
			if (service.getVerticalForProduct(p.categoriesByDatasources(), p.offerNames(), p.eprelGroup()) == null) {
				counts[1]++;
				String title = p.offerNames().stream().max(Comparator.comparingInt(String::length)).orElse("");
				left.add("| " + e.getKey() + " | " + before.getId() + " | " + Objects.toString(p.eprelGroup(), "")
						+ " | " + p.offerNames().size() + " | " + title.replace("|", "/") + " |");
			}
		}

		StringBuilder md = new StringBuilder("# Title exclusion replay\n\nProducts: " + export.size()
				+ "\n\n| vertical | before | left |\n|---|---|---|\n");
		byVertical.forEach((v, c) -> md.append("| ").append(v).append(" | ").append(c[0]).append(" | ").append(c[1])
				.append(" |\n"));
		md.append("\n| id | vertical | EPREL | titles | longest title |\n|---|---|---|---|---|\n");
		left.stream().sorted(Comparator.comparing((String l) -> l.split(" \\| ")[1]).thenComparing(l -> l))
				.forEach(l -> md.append(l).append('\n'));

		Path out = Path.of(System.getProperty("titles.replay.output", "target/title-exclusion-replay.md"));
		Files.createDirectories(out.toAbsolutePath().getParent());
		Files.writeString(out, md.toString(), StandardCharsets.UTF_8);
	}
}
