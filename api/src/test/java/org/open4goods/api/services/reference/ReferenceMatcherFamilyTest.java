package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyMatch;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyPopulation;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyRecord;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyValues;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;

/**
 * {@link ReferenceMatcher#matchFamily} and {@link ReferenceMatcher#matchFamilies} (P0-12), on registry names of ENERGY
 * STAR {@code rxdj-2c88} read on 08/12/2026; the values are made up.
 */
class ReferenceMatcherFamilyTest {

	private static final UnaryOperator<String> BRANDS = brand -> brand.toUpperCase(Locale.ROOT);

	private final ReferenceMatcher matcher = new ReferenceMatcher();

	@Test
	void aFamilyRecordLinksEveryProductOfItsFamily() {
		Product va = laptop(1, "ASUS", "X1605VA-MB123W", "ASUS Vivobook 16 X1605VA Core i5");
		Product vap = laptop(2, "Asus", null, "Vivobook 16 X1605VAP-MB024W Core 5");
		Product other = laptop(3, "ASUS", "M1605YA", "ASUS Vivobook 16 M1605YA Ryzen 7");

		FamilyMatch match = matcher.matchFamily(record("ASUS", "X1605V"), population(va, vap, other));

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.MATCHED_FAMILY);
		assertThat(match.family()).isEqualTo("X1605V");
		assertThat(match.products()).containsExactlyInAnyOrder(va, vap);
	}

	@Test
	void aCodeLinksByPrefixInBothDirectionsWithoutCuttingANumberOrTheProcessorLetter() {
		FamilyPopulation population = population(laptop(1, "ASUS", null, "TUF Gaming A16 FA608UP-RV098W"),
				laptop(2, "ASUS", null, "ASUS Vivobook 16 X1605VA"), laptop(3, "ASUS", null, "ASUS Vivobook S4100VA"),
				laptop(4, "ASUS", null, "ASUS Zenbook A14 UX3407"));

		FamilyMatch series = matcher.matchFamily(record("ASUSTeK Computer Inc.", "ASUS FA608 (Series: FA608UP)"),
				population);

		assertThat(gtins(series)).containsExactly(1L);
		assertThat(gtins(matcher.matchFamily(record("ASUS", "X1605VAP"), population))).containsExactly(2L);
		assertThat(matcher.matchFamily(record("ASUS", "FA608UMI"), population).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchFamily(record("ASUS", "S410"), population).products()).isEmpty();
		// The product code stops at its digits: it does not say which processor the record names
		assertThat(matcher.matchFamily(record("ASUS", "UX3407Q"), population).products()).isEmpty();
		assertThat(gtins(matcher.matchFamily(record("ASUS", "UX3407"), population))).containsExactly(4L);
	}

	/** The declared brands are compared: series names read in the titles of another brand link nothing. */
	@Test
	void aProductOfAnotherBrandIsNotLinked() {
		FamilyPopulation population = population(laptop(1, "ACER", null, "Zenbook 14 UX3405CA Core Ultra 5"),
				laptop(2, "FNAC FR", null, "ASUS Zenbook 14 UX3405CA"), laptop(3, "LENOVO", null, "X1605VA"));

		assertThat(matcher.matchFamily(record("ASUS", "UX3405C"), population).products()).isEmpty();
		assertThat(matcher.matchFamily(record("ASUS", "X1605V"), population).products()).isEmpty();
	}

	@Test
	void recordsOfDifferentValuesForAProductGiveNoValueAndAreListed() {
		FamilyPopulation population = population(laptop(1, "ASUS", null, "Vivobook 16 X1605VAP"),
				laptop(2, "ASUS", null, "Vivobook 17 X1704VAP"), laptop(3, "ASUS", null, "Vivobook 16 M1605YA"));

		FamilyValues<Double> result = matcher.matchFamilies(List.of(
				new FamilyRecord<>("v", record("ASUS", "X1605V"), 13.4),
				new FamilyRecord<>("vap", record("ASUS", "X1605VAP"), 15.4),
				new FamilyRecord<>("x17", record("ASUS", "X1704V"), 12.0),
				new FamilyRecord<>("x17p", record("ASUS", "X1704VAP"), 12.0),
				new FamilyRecord<>("m16", record("ASUS", "M1605Y"), 20.1)), population);

		assertThat(result.conflicts()).containsOnly(entry(1L, Map.of("v", 13.4, "vap", 15.4)));
		assertThat(result.values()).containsOnly(entry(2L, 12.0), entry(3L, 20.1));
	}

	/** CTO, GOU-3860: a variant the key does not read is read beside it, or nothing is linked. */
	@Test
	void aSingleRecordOfAnotherVariantWritesNothing() {
		FamilyPopulation population = population(laptop(1, "LENOVO", null, "Lenovo ThinkPad L13 Gen 6 Core Ultra 5"),
				laptop(2, "HP", null, "HP EliteBook 8 G1i 14\" Core Ultra 5 16 Go"),
				laptop(3, "HP", null, "HP EliteBook 8 G1i Notebook AI Core Ultra 5"),
				laptop(4, "HP", null, "HP EliteBook 8 G1i 16 pouces Core Ultra 7"));

		FamilyValues<Double> result = matcher.matchFamilies(
				List.of(new FamilyRecord<>("21RB", record("Lenovo", "ThinkPad L13 Gen 6 AMD"), 15.2),
						new FamilyRecord<>("HSN-I62C-6", record("HP", "HP EliteBook 8 G1i 16 inch Notebook AI PC"),
								18.9)),
				population);

		assertThat(result.values()).containsOnly(entry(4L, 18.9));
		assertThat(result.conflicts()).isEmpty();
	}

	/** Same name, two processors: a Ryzen title links the AMD record only, an Intel title the other one. */
	@Test
	void theProcessorOfAThinkPadChoosesItsRecord() {
		FamilyPopulation population = population(
				laptop(1, "Lenovo", null, "Lenovo ThinkPad P14s Gen 6 21QL Ryzen 7 PRO 8840HS"),
				laptop(2, "Lenovo", "21QT0001FR", "ThinkPad P14s Gen 6 Core Ultra 7 255H"));

		FamilyValues<Double> result = matcher.matchFamilies(
				List.of(new FamilyRecord<>("21QT", record("Lenovo", "ThinkPad P14s Gen 6"), 21.0),
						new FamilyRecord<>("21QL", record("Lenovo", "ThinkPad P14s Gen 6 AMD"), 17.5)),
				population);

		assertThat(result.values()).containsOnly(entry(1L, 17.5), entry(2L, 21.0));
	}

	/** ENERGY STAR writes the Dell regulatory model in model_name and the commercial name in model_number. */
	@Test
	void theRecordKeyIsReadFromAllItsModelValues() {
		FamilyPopulation population = population(laptop(1, "DELL", null, "Dell 14S DS14260 Core Ultra 5 16 Go"));

		assertThat(gtins(matcher.matchFamily(record("DELL", "P206G", "Dell 14S DS14260"), population)))
				.containsExactly(1L);
		assertThat(matcher.matchFamily(record("DELL", "P206G"), population).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchFamily(record("ASUS", "M3607H", "M3607K"), population).status())
				.isEqualTo(ReferenceMatchStatus.AMBIGUOUS);
	}

	private FamilyPopulation population(Product... products) {
		return matcher.familyPopulation(List.of(products), BRANDS);
	}

	private static ReferenceMatchRequest record(String brand, String... models) {
		return new ReferenceMatchRequest(Set.of(), brand, Set.of(models), null);
	}

	private static List<Long> gtins(FamilyMatch match) {
		return match.products().stream().map(Product::getId).toList();
	}

	private static Product laptop(long gtin, String brand, String model, String title) {
		Product product = new Product(gtin);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		if (model != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		}
		product.setOfferNames(Set.of(title));
		return product;
	}
}
