package org.open4goods.api.services.backfill;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.api.services.backfill.InventedBarcodePurgeOperation.KeptReason;

/** GOU-5309: which products are planned for deletion. {@link InventedBarcodePurgeIT} covers the script. */
class InventedBarcodePurgeOperationTest {

	/** 2026-12-10T21:18:28Z */
	static final long CREATED = 1_796_937_508_410L;

	private final InventedBarcodePurgeOperation operation = new InventedBarcodePurgeOperation();

	@Test
	void plansTheDeletionAndSavesWhatIdentifiesTheProduct() {
		BackfillChange change = operation.plan("3004390985838", invented()).orElseThrow();

		assertThat(change.backup()).isEqualTo(Map.of("creationDate", CREATED, "sku", List.of("300211049 1001"), "urls",
				List.of("https://moto-axxe.fr/p")));
		assertThat(change.labels()).containsExactly("created=2026-12");
		assertThat(kept()).isEqualTo(Map.of());
	}

	@Test
	void bothMerchantsTheirFeedOffersOrNoOfferLeftAreStillDeleted() {
		assertThat(operation.plan("1", with("datasourceCodes", Map.of("maxxess.fr", 1, "moto-axxe.fr", 2)))).isPresent();
		assertThat(operation.plan("2", with("price", Map.of("offers", List.of(offer("maxxess.fr")), "feedOffers",
				List.of(offer("moto-axxe.fr")))))).isPresent();
		assertThat(operation.plan("3", with("price", Map.of("offers", List.of())))).isPresent();
	}

	@ParameterizedTest(name = "{0} -> {2}")
	@MethodSource("neighbours")
	void neighbourIsKeptAndCounted(String what, Map<String, Object> source, KeptReason reason) {
		assertThat(operation.plan("42", source)).isEmpty();

		assertThat(kept()).isEqualTo(Map.of(reason.name(), 1L));
		assertThat(operation.details().get("mixedExamples"))
				.isEqualTo(reason == KeptReason.MIXED ? List.of("42") : List.of());
	}

	/** Products that miss one condition each, also used on a real Elasticsearch. */
	static Stream<Arguments> neighbours() {
		return Stream.of(
				Arguments.of("other prefix", with("gtinInfos", Map.of("gs1Prefix", "301")), KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("no prefix", with("gtinInfos", null), KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("no datasourceCodes", with("datasourceCodes", null), KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("empty datasourceCodes", with("datasourceCodes", Map.of()), KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("other merchant", with("datasourceCodes", Map.of("cdiscount.com", 1)),
						KeptReason.OTHER_DATASOURCES),
				Arguments.of("mixed", with("datasourceCodes", Map.of("moto-axxe.fr", 1, "cdiscount.com", 2)),
						KeptReason.MIXED),
				Arguments.of("no price", with("price", null), KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("no offers field", with("price", Map.of("conditions", List.of())), KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("offers not a list", with("price", Map.of("offers", offer("moto-axxe.fr"))),
						KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("feedOffers not a list",
						with("price", Map.of("offers", List.of(), "feedOffers", offer("moto-axxe.fr"))),
						KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("offer without datasource",
						with("price", Map.of("offers", List.of(offer("moto-axxe.fr"), Map.of("price", 12)))),
						KeptReason.UNEXPECTED_SHAPE),
				Arguments.of("offer of another merchant",
						with("price", Map.of("offers", List.of(offer("moto-axxe.fr"), offer("cdiscount.com")))),
						KeptReason.OTHER_OFFERS),
				Arguments.of("feed offer of another merchant",
						with("price", Map.of("offers", List.of(offer("moto-axxe.fr")), "feedOffers",
								List.of(offer("cdiscount.com")))),
						KeptReason.OTHER_OFFERS),
				Arguments.of("vertical", with("vertical", "tv"), KeptReason.HAS_VERTICAL),
				Arguments.of("not excluded", with("excluded", false), KeptReason.NOT_EXCLUDED),
				Arguments.of("no excluded", with("excluded", null), KeptReason.UNEXPECTED_SHAPE));
	}

	@Test
	void productWithoutCreationDateIsKept() {
		assertThat(operation.plan("1", with("creationDate", null))).isEmpty();
		assertThat(kept()).isEqualTo(Map.of("UNEXPECTED_SHAPE", 1L));
	}

	private Object kept() {
		return operation.details().get("kept");
	}

	/** A product as moto-axxe.fr created them. */
	static Map<String, Object> invented() {
		Map<String, Object> source = new HashMap<>();
		source.put("gtinInfos", Map.of("gs1Prefix", "300", "upcType", "GTIN_13"));
		source.put("datasourceCodes", Map.of("moto-axxe.fr", -1907403087));
		source.put("price", Map.of("offers", List.of(offer("moto-axxe.fr"))));
		source.put("excluded", true);
		source.put("creationDate", CREATED);
		source.put("externalIds", Map.of("sku", List.of("300211049 1001")));
		return source;
	}

	/** An invented product with one field replaced, or removed when the value is null. */
	static Map<String, Object> with(String field, Object value) {
		Map<String, Object> source = invented();
		if (value == null) {
			source.remove(field);
		} else {
			source.put(field, value);
		}
		return source;
	}

	private static Map<String, Object> offer(String datasource) {
		return Map.of("datasourceName", datasource, "url", "https://" + datasource + "/p", "price", 59.99);
	}
}
