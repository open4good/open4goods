package org.open4goods.api.services.reference;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyRecord;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MappingIterator;
import tools.jackson.databind.json.JsonMapper;

/**
 * The laptop registries of the coverage report (P0-12, GOU-3861), read from a file holding a JSON array of their rows:
 * one {@link FamilyRecord} per laptop row, whose value is the one a projection would write. Nothing is stored.
 */
public enum LaptopRegistry {

	/**
	 * TCO Certified {@code certificates.json}: notebook certificates ({@code N}), model name and sales names. The model
	 * name stays one value: split on its commas ({@code CX3402CB, CB3402CB, ...}), it makes 50 of the 1 001 notebook
	 * certificates of 09/12/2026 ambiguous instead of 13. The file has no brand: the first word of the sales name when a
	 * rule names it, else the brand whose series it cites ({@code ThinkPad}, {@code Latitude}). Value: the generation,
	 * read in the number ({@code N92...} 9, {@code N10...} 10).
	 */
	TCO_CERTIFIED("tco-certificates.json") {
		@Override
		FamilyRecord<String> record(JsonNode row) {
			Matcher number = TCO_NOTEBOOK.matcher(text(row, "number"));
			if (!number.matches()) {
				return null;
			}
			List<String> salesNames = row.path("sales_name").valueStream().map(name -> name.asString("")).toList();
			Set<String> models = models(Stream.concat(salesNames.stream(), Stream.of(text(row, "model_name"))));
			String first = salesNames.isEmpty() ? "" : ModelFamilyResolver.normalize(salesNames.getFirst()).split(" ")[0];
			String brand = StringUtils.defaultIfBlank(RESOLVER.resolve(first, models).brand(), first);
			return new FamilyRecord<>(number.group(), new ReferenceMatchRequest(null, brand, models, null),
					"G" + number.group(1));
		}
	},

	/**
	 * ENERGY STAR computers V9, Socrata JSON of {@code rxdj-2c88}: the four laptop types, model name, model number and
	 * processor brand (P0-12, never {@code additional_model_information}). Value: the TEC in kWh.
	 */
	ENERGY_STAR("energy-star-computers.json") {
		@Override
		FamilyRecord<String> record(JsonNode row) {
			if (!ENERGY_STAR_LAPTOPS.contains(text(row, "type").toUpperCase(Locale.ROOT))) {
				return null;
			}
			Set<String> models = models(Stream.of("model_name", "model_number", "processor_brand").map(f -> text(row, f)));
			return new FamilyRecord<>(text(row, "pd_id"), new ReferenceMatchRequest(null, text(row, "brand_name"), models,
					null), StringUtils.trimToNull(text(row, "tec_of_model_kwh")));
		}
	},

	/**
	 * EPEAT registry, for internal measurement only: rows of type notebook, manufacturer and name (with its
	 * {@code Series:} list). Value: tier and Climate+ as written. Assumed shape, not verified on a full export: the
	 * search hits with {@code productId} (else {@code objectID}), {@code name}, {@code mfr}, {@code type}, {@code tier},
	 * {@code climate}.
	 */
	EPEAT("epeat-registry.json") {
		@Override
		FamilyRecord<String> record(JsonNode row) {
			if (!text(row, "type").toUpperCase(Locale.ROOT).contains("NOTEBOOK")) {
				return null;
			}
			String tier = text(row, "tier");
			return new FamilyRecord<>(StringUtils.defaultIfBlank(text(row, "productId"), text(row, "objectID")),
					new ReferenceMatchRequest(null, text(row, "mfr"), models(Stream.of(text(row, "name"))), null),
					tier.isEmpty() ? null : (tier + " " + text(row, "climate")).strip().toUpperCase(Locale.ROOT));
		}
	};

	/** Notebook certificate: generation, then the two digits of the year ({@code N92...}, {@code N1025...}). */
	private static final Pattern TCO_NOTEBOOK = Pattern.compile("N([0-9]+?)2[0-9][0-9]{6}");

	private static final Set<String> ENERGY_STAR_LAPTOPS = Set.of("NOTEBOOK", "TWO-IN-ONE NOTEBOOK",
			"RUGGEDIZED NOTEBOOK", "MOBILE WORKSTATION");

	private static final ModelFamilyResolver RESOLVER = new ModelFamilyResolver();

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final String file;

	LaptopRegistry(String file) {
		this.file = file;
	}

	/**
	 * Records of a registry file.
	 *
	 * @param records    laptop records, one per identifier
	 * @param rows       rows of the file
	 * @param duplicates laptop rows left out because an earlier row has their identifier
	 */
	public record Read(List<FamilyRecord<String>> records, long rows, long duplicates) {
	}

	/** @return name of the registry file in the folder of the report */
	public String file() {
		return file;
	}

	/** @return the record of a laptop row, {@code null} for a row of another product type */
	abstract FamilyRecord<String> record(JsonNode row);

	/**
	 * Reads the file as a stream of rows.
	 *
	 * @param path the file, a JSON array
	 * @return its laptop records
	 */
	public Read read(Path path) {
		List<FamilyRecord<String>> records = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		long rows = 0;
		long duplicates = 0;
		try (MappingIterator<JsonNode> iterator = MAPPER.readerFor(JsonNode.class).readValues(path)) {
			while (iterator.hasNext()) {
				rows++;
				FamilyRecord<String> record = record(iterator.next());
				if (record == null || record.id().isEmpty()) {
					continue;
				}
				if (ids.add(record.id())) {
					records.add(record);
				} else {
					duplicates++;
				}
			}
		}
		return new Read(records, rows, duplicates);
	}

	private static String text(JsonNode row, String field) {
		return row.path(field).asString("").strip();
	}

	private static Set<String> models(Stream<String> values) {
		return values.filter(StringUtils::isNotBlank).collect(Collectors.toSet());
	}
}
