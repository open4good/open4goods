package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyRecord;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyValues;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;

/**
 * GOU-3861: the laptop rows of each registry file, as family records. Fixtures: rows of TCO {@code certificates.json}
 * and ENERGY STAR {@code rxdj-2c88} read on 09/12/2026, EPEAT rows in the assumed shape with made-up values
 * ({@code src/test/resources/laptop-coverage/}).
 */
class LaptopRegistryTest {

	@Test
	void tcoKeepsNotebookCertificatesWithTheirGenerationAndBrand() throws Exception {
		LaptopRegistry.Read read = read(LaptopRegistry.TCO_CERTIFIED);
		Map<String, FamilyRecord<String>> byId = byId(read);

		assertThat(List.of(read.rows(), (long) read.records().size(), read.duplicates())).containsExactly(8L, 6L, 0L);
		assertThat(byId).doesNotContainKeys("C921110005", "D921110039");
		assertThat(byId.get("N922030040").request().models())
				.containsExactlyInAnyOrder("HP EliteBook 840 14 inch G9 Notebook PC", "HSN-I45C-4");
		assertThat(byId.get("N924020398").request().models())
				.containsExactlyInAnyOrder("ASUS BR1204C", "BR1204CG, BR1204CGA, BR1204CTA");
		assertThat(byId).extractingFromEntries(e -> e.getKey() + " " + e.getValue().request().brand() + " "
				+ e.getValue().value()).containsExactlyInAnyOrder("N922030040 HP G9", "N924020398 ASUS G9",
						"N1026070410 ASUS G10", "N922070135 DELL G9", "N923010185 DELL G9", "N922030029 LENOVO G9");
	}

	@Test
	void energyStarKeepsTheFourLaptopTypesAndReadsNameNumberAndProcessor() throws Exception {
		LaptopRegistry.Read read = read(LaptopRegistry.ENERGY_STAR);
		Map<String, FamilyRecord<String>> byId = byId(read);

		assertThat(List.of(read.rows(), (long) read.records().size(), read.duplicates())).containsExactly(7L, 6L, 0L);
		assertThat(byId).doesNotContainKey("4742354");
		FamilyRecord<String> rugged = byId.get("4690294");
		assertThat(rugged.request().brand()).isEqualTo("DELL");
		assertThat(rugged.request().models()).containsExactlyInAnyOrder("P211G", "Dell Pro Rugged 14 PR514260", "Intel");
		assertThat(rugged.value()).isEqualTo("14.1");
		// additional_model_information cites other families: not read
		assertThat(byId.get("4439213").request().models()).containsExactlyInAnyOrder("X1605V", "Intel");
	}

	@Test
	void epeatKeepsNotebooksOncePerIdentifier() throws Exception {
		LaptopRegistry.Read read = read(LaptopRegistry.EPEAT);
		Map<String, FamilyRecord<String>> byId = byId(read);

		assertThat(List.of(read.rows(), (long) read.records().size(), read.duplicates())).containsExactly(7L, 5L, 1L);
		assertThat(byId).doesNotContainKey("1005");
		assertThat(byId.get("1004").request().brand()).isEqualTo("ASUSTeK Computer Inc.");
		assertThat(byId.get("1004").request().models())
				.containsExactly("ASUS FA608 (Series: FA608UP, FA608UM, FA608UH)");
		assertThat(byId.get("1004").value()).isEqualTo("SILVER NO");
		assertThat(byId.get("1006").value()).isNull();
	}

	/** The records feed {@link ReferenceMatcher#matchFamilies}: BR1204C is certified in G9 and in G10. */
	@Test
	void tcoRecordsLinkByFamily() throws Exception {
		Product chromebook = laptop(1, "ASUS", "ASUS BR1204CGA-R80097 Chromebook");
		Product elitebook = laptop(2, "HP", "HP EliteBook 840 G9 Core i5 16 Go");
		Product thinkpad = laptop(3, "LENOVO", "ThinkPad L13 Yoga Gen 3 Core i5");
		ReferenceMatcher matcher = new ReferenceMatcher();

		FamilyValues<String> values = matcher.matchFamilies(read(LaptopRegistry.TCO_CERTIFIED).records(),
				matcher.familyPopulation(List.of(chromebook, elitebook, thinkpad), b -> b.toUpperCase(Locale.ROOT)));

		assertThat(values.values()).containsOnly(entry(2L, "G9"));
		assertThat(values.conflicts()).containsOnly(entry(1L, Map.of("N924020398", "G9", "N1026070410", "G10")));
	}

	private static LaptopRegistry.Read read(LaptopRegistry registry) throws Exception {
		return registry.read(Path.of(LaptopRegistryTest.class.getResource("/laptop-coverage/" + registry.file()).toURI()));
	}

	private static Map<String, FamilyRecord<String>> byId(LaptopRegistry.Read read) {
		return read.records().stream().collect(Collectors.toMap(FamilyRecord::id, Function.identity()));
	}

	private static Product laptop(long gtin, String brand, String title) {
		Product product = new Product(gtin);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		product.setOfferNames(Set.of(title));
		return product;
	}
}
