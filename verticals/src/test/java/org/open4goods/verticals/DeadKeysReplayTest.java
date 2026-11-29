package org.open4goods.verticals;

import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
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
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Before/after replay of the removal of {@code matchingCategories} keys (GOU-2916), on an export in the format of
 * {@code verticals/README.md} ("Before/after replay"). Runs only with {@code -Ddeadkeys.replay.input}; procedure in
 * {@code verticals/README.md} ("Removing a dead feed key").
 *
 * <p>"Before" is the vote with the YAML as versioned; "after" is the vote with the given keys removed from every
 * vertical. A product is lost when after gives no vertical and its EPREL group does not confirm the before vertical
 * (the aggregation keeps an EPREL-confirmed vertical); kept by EPREL otherwise; moved when after gives another vertical.
 */
@EnabledIfSystemProperty(named = "deadkeys.replay.input", matches = ".+")
class DeadKeysReplayTest {

	private static final String VERTICALS_PATTERN = "classpath:/verticals/*.yml";

	@Test
	void replay() throws IOException {
		Map<String, ExportedProduct> export;
		try (InputStream in = Files.newInputStream(Path.of(System.getProperty("deadkeys.replay.input")))) {
			export = CategoryVoteReplay.readExport(in);
		}
		List<String> keys = Arrays.stream(System.getProperty("deadkeys.replay.keys").split("\\|\\|"))
				.map(String::trim).filter(k -> !k.isEmpty()).toList();
		VerticalsConfigService before = service(List.of());

		StringBuilder md = new StringBuilder("# Dead keys replay\n\nProducts: " + export.size() + "\n\n");
		for (String key : keys) {
			md.append(scenario("Key « " + key + " »", before, service(List.of(key)), export));
		}
		md.append(scenario("All keys together", before, service(keys), export));

		Path out = Path.of(System.getProperty("deadkeys.replay.output", "target/dead-keys-replay.md"));
		Files.createDirectories(out.toAbsolutePath().getParent());
		Files.writeString(out, md.toString(), StandardCharsets.UTF_8);
	}

	private static String scenario(String title, VerticalsConfigService before, VerticalsConfigService after,
			Map<String, ExportedProduct> export) {
		Map<String, int[]> byVertical = new TreeMap<>(); // before, lost, keptByEprel, movedOut
		List<String> lost = new ArrayList<>();
		List<String> moved = new ArrayList<>();
		for (Entry<String, ExportedProduct> e : export.entrySet()) {
			ExportedProduct p = e.getValue();
			if (p.categoriesByDatasources() == null) {
				continue;
			}
			VerticalConfig b = before.getVerticalForCategories(p.categoriesByDatasources(), p.eprelGroup());
			if (b == null) {
				continue;
			}
			VerticalConfig a = after.getVerticalForCategories(p.categoriesByDatasources(), p.eprelGroup());
			int[] c = byVertical.computeIfAbsent(b.getId(), k -> new int[4]);
			c[0]++;
			if (a == null) {
				if (before.isConfirmedByEprel(b, p.eprelGroup())) {
					c[2]++;
				} else {
					c[1]++;
					lost.add("| " + e.getKey() + " | " + b.getId() + " | " + Objects.toString(p.eprelGroup(), "")
							+ " | " + p.categoriesByDatasources().toString().replace("|", "/") + " |");
				}
			} else if (!a.getId().equals(b.getId())) {
				c[3]++;
				moved.add("| " + e.getKey() + " | " + b.getId() + " → " + a.getId() + " |");
			}
		}
		StringBuilder md = new StringBuilder("## " + title + "\n\n| vertical | before | lost | kept by EPREL | moved |\n|---|---|---|---|---|\n");
		byVertical.forEach((v, c) -> md.append("| ").append(v).append(" | ").append(c[0]).append(" | ").append(c[1])
				.append(" | ").append(c[2]).append(" | ").append(c[3]).append(" |\n"));
		md.append("\nLost: ").append(lost.size()).append(". Moved: ").append(moved.size()).append(".\n\n");
		if (!lost.isEmpty()) {
			md.append("| id | before | EPREL | categories |\n|---|---|---|---|\n");
			lost.stream().limit(60).forEach(l -> md.append(l).append('\n'));
			md.append('\n');
		}
		moved.stream().limit(30).forEach(l -> md.append(l).append('\n'));
		return md.append('\n').toString();
	}

	private static VerticalsConfigService service(List<String> removedKeys) {
		return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new KeyRemovingResolver(removedKeys));
	}

	/** Serves the vertical YAMLs with the given {@code matchingCategories} keys (2-space indented blocks) removed. */
	private static final class KeyRemovingResolver extends PathMatchingResourcePatternResolver {

		private final List<String> keys;

		KeyRemovingResolver(List<String> keys) {
			this.keys = keys;
		}

		@Override
		public Resource[] getResources(String locationPattern) throws IOException {
			Resource[] resources = super.getResources(locationPattern);
			if (keys.isEmpty() || !VERTICALS_PATTERN.equals(locationPattern)) {
				return resources;
			}
			Resource[] out = new Resource[resources.length];
			for (int i = 0; i < resources.length; i++) {
				Resource r = resources[i];
				String text;
				try (InputStream in = r.getInputStream()) {
					text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
				}
				String filename = r.getFilename();
				out[i] = new ByteArrayResource(strip(text).getBytes(StandardCharsets.UTF_8)) {
					@Override
					public String getFilename() {
						return filename;
					}
				};
			}
			return out;
		}

		private String strip(String text) {
			Map<String, Boolean> targets = new LinkedHashMap<>();
			keys.forEach(k -> targets.put("  " + k + ":", true));
			StringBuilder sb = new StringBuilder();
			boolean skipping = false;
			for (String line : text.split("\n", -1)) {
				if (skipping) {
					boolean child = line.startsWith("    ") || line.isBlank();
					if (child) {
						continue;
					}
					skipping = false;
				}
				if (targets.containsKey(line.stripTrailing())) {
					skipping = true;
					continue;
				}
				sb.append(line).append('\n');
			}
			return sb.toString();
		}
	}
}
