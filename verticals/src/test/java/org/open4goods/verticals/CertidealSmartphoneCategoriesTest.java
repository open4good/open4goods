package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.CategoryVoteReplay.ExportedProduct;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Certideal feed categories of {@code smartphones.yml} (GOU-3487), replayed on the export of GOU-3446
 * ({@value #EXPORT}: the 423 products carrying a Certideal category in {@code products-moustik}, read on 2026-12-03).
 * "Before" is the shipped YAML without the three Certideal feed keys, "after" is the YAML as shipped; both use the
 * vote, as the aggregation does.
 */
class CertidealSmartphoneCategoriesTest {

	private static final String EXPORT = "/category-vote/certideal-export-2026-12-03.json";

	private static final List<String> CERTIDEAL_KEYS = List.of("Certideal FR - Référentiel produit",
			"Certideal FR - R&eacute;f&eacute;rentiel produit", "CERTIDEAL FR - Affinitaire");

	private static final Pattern ACCESSORY_TITLE = Pattern.compile("coque|chargeur|c[âa]ble|protection|verre|support|housse|\\bfilm\\b",
			Pattern.CASE_INSENSITIVE);

	/**
	 * Samsung Galaxy S9 filed as an accessory by Fnac and Darty, with no offer: it gains {@code smartphones} through the
	 * Certideal row (three for, two against), without any current offer, so no effect on the offers of a vertical.
	 */
	private static final String KNOWN_ACCESSORY_LOOKALIKE = "8801643195069";

	private static VerticalsConfigService before;
	private static VerticalsConfigService after;
	private static Map<String, ExportedProduct> export;

	@BeforeAll
	static void setUp() throws IOException {
		before = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new CertidealKeyRemovingResolver());
		after = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
		try (InputStream in = CertidealSmartphoneCategoriesTest.class.getResourceAsStream(EXPORT)) {
			export = CategoryVoteReplay.readExport(in);
		}
	}

	private static String id(VerticalsConfigService service, ExportedProduct p) {
		VerticalConfig v = service.getVerticalForCategories(p.categoriesByDatasources(), p.eprelGroup());
		return v == null ? null : v.getId();
	}

	@Test
	void replayGainsSmartphonesAndLosesNothing() {
		List<String> gained = new ArrayList<>();
		List<String> lost = new ArrayList<>();
		List<String> moved = new ArrayList<>();
		for (Entry<String, ExportedProduct> e : export.entrySet()) {
			String b = id(before, e.getValue());
			String a = id(after, e.getValue());
			if ("smartphones".equals(a) && !"smartphones".equals(b)) {
				gained.add(e.getKey());
			}
			if ("smartphones".equals(b) && !"smartphones".equals(a)) {
				lost.add(e.getKey());
			}
			if (b != null && a != null && !b.equals(a)) {
				moved.add(e.getKey());
			}
		}
		System.out.println("GOU-3487 replay: " + export.size() + " products, " + gained.size() + " gain smartphones, "
				+ lost.size() + " lose it, " + moved.size() + " change vertical");
		assertThat(lost).isEmpty();
		assertThat(moved).isEmpty();
		assertThat(gained).hasSizeBetween(200, 215);
	}

	@Test
	void noAccessoryEntersAndTabletsAndPromotionalShelvesStayOut() {
		for (Entry<String, ExportedProduct> e : export.entrySet()) {
			ExportedProduct p = e.getValue();
			if (!"smartphones".equals(id(after, p)) || "smartphones".equals(id(before, p))) {
				continue;
			}
			if (!KNOWN_ACCESSORY_LOOKALIKE.equals(e.getKey())) {
				assertThat(after.getNatureForCategories(p.categoriesByDatasources().values()))
						.as("nature of %s", e.getKey()).isNull();
			}
			assertThat(p.offerNames()).as("offers of %s", e.getKey())
					.noneMatch(n -> n != null && ACCESSORY_TITLE.matcher(n).find());
			assertThat(p.categoriesByDatasources().values().stream()
					.noneMatch(c -> c.toUpperCase(Locale.ROOT).contains("IPAD"))).as("iPad %s", e.getKey()).isTrue();
		}
		for (String shelf : List.of("DURS A CUIRE (-50%)", "SANS FACE ID OU SANS TOUCH ID (-25%)",
				"CATEGORIE CORRECTS", "TOUS LES PRODUITS", "IPAD 11 WIFI + 5G")) {
			for (String key : CERTIDEAL_KEYS) {
				assertThat(after.getVerticalForCategories(
						Map.of(key, "APPAREILS ELECTRONIQUES | TELEPHONIE | " + shelf), null)).as(shelf).isNull();
			}
		}
	}

	@Test
	void bothSuffixFormsOfAModelMatchUnderEveryKey() {
		String suffix = " | APPAREILS ELECTRONIQUES > COMMUNICATIONS > TELEPHONIE > TELEPHONES MOBILES";
		for (String key : CERTIDEAL_KEYS) {
			String model = "APPAREILS ELECTRONIQUES | TELEPHONES MOBILES | IPHONE 13 PRO";
			assertThat(after.getVerticalForCategories(Map.of(key, model), null).getId()).isEqualTo("smartphones");
			assertThat(after.getVerticalForCategories(Map.of(key, model + suffix), null).getId())
					.isEqualTo("smartphones");
		}
	}

	/** Serves the vertical YAMLs without the Certideal feed keys of {@code matchingCategories}. */
	private static final class CertidealKeyRemovingResolver extends PathMatchingResourcePatternResolver {

		@Override
		public Resource[] getResources(String locationPattern) throws IOException {
			Resource[] resources = super.getResources(locationPattern);
			if (!"classpath:/verticals/*.yml".equals(locationPattern)) {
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

		private static String strip(String text) {
			List<String> targets = CERTIDEAL_KEYS.stream().map(k -> "  " + k + ":").toList();
			StringBuilder sb = new StringBuilder();
			boolean skipping = false;
			for (String line : text.split("\n", -1)) {
				if (skipping) {
					if (line.startsWith("    ") || line.isBlank()) {
						continue;
					}
					skipping = false;
				}
				if (targets.contains(line.stripTrailing())) {
					skipping = true;
					continue;
				}
				sb.append(line).append('\n');
			}
			return sb.toString();
		}
	}
}
