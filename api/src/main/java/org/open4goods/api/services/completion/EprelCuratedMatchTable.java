package org.open4goods.api.services.completion;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.reference.ReferenceMatcher;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.DefaultResourceLoader;

import tools.jackson.databind.MappingIterator;
import tools.jackson.dataformat.csv.CsvMapper;
import tools.jackson.dataformat.csv.CsvReadFeature;
import tools.jackson.dataformat.csv.CsvSchema;

/**
 * Curated table of EPREL matches (lever 9, GOU-4048): a GTIN, or a brand and a model, that the automatic rules do not
 * match, with the EPREL registration number a proposer found and an independent verifier confirmed. Format 2, CSV
 * with the exact header {@link #COLUMNS}; the procedure is in {@code docs/operations/eprel-curated-matches.md}.
 * Applied by {@code EprelCompletionService} after every other rule, under {@code eprel-matching.curated-matches}.
 *
 * <p>An entry is refused at load, with an error log, when: its key is not exactly a GTIN (8 to 14 digits) or a brand
 * and a model; the registration number is not numeric; the product group, the proposer or the verifier is blank; the
 * verifier is the proposer; the proof is not an http(s) URL; the date is not {@code yyyy-MM-dd}; the display model is
 * set but not one a product can store; another entry has the same key. A table whose header is not {@link #COLUMNS} is
 * refused whole.
 */
public final class EprelCuratedMatchTable {

	private static final Logger logger = LoggerFactory.getLogger(EprelCuratedMatchTable.class);

	/** Location of the table shipped with the api. */
	public static final String DEFAULT_LOCATION = "classpath:eprel/eprel-curated-matches-v2.csv";

	/** Columns of format 2, in order. */
	public static final List<String> COLUMNS = List.of("gtin", "brand", "model", "label", "eprelRegistrationNumber",
			"productGroup", "proofUrl", "date", "proposer", "verifier", "source", "displayModel");

	private static final Pattern GTIN = Pattern.compile("\\d{8,14}");
	private static final Pattern REGISTRATION_NUMBER = Pattern.compile("\\d{1,18}");

	/**
	 * One verified match. Either {@code gtin}, or {@code brand} and {@code model}, is set. {@code displayModel} is the
	 * model shown on a product without model while the match stays (GOU-5429), {@code null} for none.
	 */
	public record Entry(String gtin, String brand, String model, String label, String eprelRegistrationNumber,
			String productGroup, String proofUrl, LocalDate date, String proposer, String verifier, String source,
			String displayModel) {

		/** @return the registration number as the value of the product trace */
		public long number() {
			return Long.parseLong(eprelRegistrationNumber);
		}
	}

	/** An entry refused at load: its line in the file (header = 1) and the reason. */
	public record Rejection(int line, String reason) {
	}

	private final List<Entry> entries;
	private final List<Rejection> rejections;
	private final Map<Long, Entry> byGtin = new HashMap<>();
	private final Map<String, Entry> byBrandModel = new HashMap<>();

	private EprelCuratedMatchTable(List<Entry> entries, List<Rejection> rejections) {
		this.entries = List.copyOf(entries);
		this.rejections = List.copyOf(rejections);
		for (Entry entry : this.entries) {
			if (entry.gtin() != null) {
				byGtin.put(ReferenceMatcher.numericGtin(entry.gtin()), entry);
			} else {
				byBrandModel.put(brandModelKey(entry.brand(), entry.model()), entry);
			}
		}
	}

	/** The empty table, used when the location is blank or the file cannot be read. */
	public static EprelCuratedMatchTable empty() {
		return new EprelCuratedMatchTable(List.of(), List.of());
	}

	/**
	 * Loads the table from a Spring resource location ({@code classpath:}, {@code file:}). An unreadable file or a
	 * wrong header gives an empty table and an error log: the batch goes on without the source.
	 *
	 * @param location resource location
	 * @return the valid entries and the rejections
	 */
	public static EprelCuratedMatchTable load(String location) {
		try (InputStream input = new DefaultResourceLoader().getResource(location).getInputStream()) {
			EprelCuratedMatchTable table = read(input);
			logger.info("EPREL curated matches: {} entries loaded from {}, {} refused", table.entries.size(), location,
					table.rejections.size());
			return table;
		} catch (IOException | RuntimeException e) {
			logger.error("EPREL curated matches: cannot read {}, the source is left empty", location, e);
			return empty();
		}
	}

	/**
	 * Reads a table in format 2.
	 *
	 * @param input CSV content
	 * @return the valid entries and the rejections
	 * @throws IOException on a read error
	 * @throws IllegalArgumentException when the header is not {@link #COLUMNS}
	 */
	static EprelCuratedMatchTable read(InputStream input) throws IOException {
		CsvMapper mapper = CsvMapper.builder().enable(CsvReadFeature.TRIM_SPACES, CsvReadFeature.WRAP_AS_ARRAY).build();
		List<Entry> entries = new ArrayList<>();
		List<Rejection> rejections = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		try (MappingIterator<List<String>> rows = mapper.readerForListOf(String.class)
				.with(CsvSchema.emptySchema().withoutHeader()).readValues(input)) {
			if (!rows.hasNext() || !COLUMNS.equals(rows.next())) {
				throw new IllegalArgumentException("EPREL curated matches header must be " + String.join(",", COLUMNS));
			}
			int line = 1;
			while (rows.hasNext()) {
				line++;
				List<String> row = rows.next();
				if (row.stream().allMatch(StringUtils::isBlank)) {
					continue;
				}
				try {
					Entry entry = entry(row);
					String key = entry.gtin() != null ? "gtin:" + ReferenceMatcher.numericGtin(entry.gtin())
							: "model:" + brandModelKey(entry.brand(), entry.model());
					if (!keys.add(key)) {
						throw new IllegalArgumentException("duplicate key " + key);
					}
					entries.add(entry);
				} catch (IllegalArgumentException e) {
					logger.error("EPREL curated match refused, line {}: {}", line, e.getMessage());
					rejections.add(new Rejection(line, e.getMessage()));
				}
			}
		}
		return new EprelCuratedMatchTable(entries, rejections);
	}

	private static Entry entry(List<String> row) {
		if (row.size() != COLUMNS.size()) {
			throw new IllegalArgumentException(row.size() + " columns instead of " + COLUMNS.size());
		}
		String gtin = StringUtils.trimToNull(row.get(0));
		String brand = StringUtils.trimToNull(row.get(1));
		String model = StringUtils.trimToNull(row.get(2));
		if (gtin != null && (brand != null || model != null) || gtin == null && (brand == null || model == null)) {
			throw new IllegalArgumentException("the key must be a GTIN, or a brand and a model");
		}
		if (gtin != null && !GTIN.matcher(gtin).matches()) {
			throw new IllegalArgumentException("GTIN is not 8 to 14 digits: " + gtin);
		}
		String number = required(row, 4);
		if (!REGISTRATION_NUMBER.matcher(number).matches()) {
			throw new IllegalArgumentException("eprelRegistrationNumber is not numeric: " + number);
		}
		String proposer = required(row, 8);
		String verifier = required(row, 9);
		if (Objects.equals(ProductModelCandidateHelper.compactModel(proposer),
				ProductModelCandidateHelper.compactModel(verifier))) {
			throw new IllegalArgumentException("the verifier must not be the proposer");
		}
		return new Entry(gtin, brand, model, StringUtils.trimToNull(row.get(3)), number, required(row, 5),
				proofUrl(required(row, 6)), date(required(row, 7)), proposer, verifier,
				StringUtils.trimToNull(row.get(10)), displayModel(StringUtils.trimToNull(row.get(11))));
	}

	private static String required(List<String> row, int column) {
		String value = StringUtils.trimToNull(row.get(column));
		if (value == null) {
			throw new IllegalArgumentException(COLUMNS.get(column) + " is missing");
		}
		return value;
	}

	private static String proofUrl(String value) {
		try {
			URI uri = new URI(value);
			if (("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
					&& StringUtils.isNotBlank(uri.getHost())) {
				return value;
			}
		} catch (Exception e) {
			// Refused below
		}
		throw new IllegalArgumentException("proofUrl is not an http(s) URL: " + value);
	}

	private static String displayModel(String value) {
		String model = ProductModelCandidateHelper.cleanEprelRecordModel(value);
		if (value != null && model == null) {
			throw new IllegalArgumentException("displayModel cannot be stored as a model: " + value);
		}
		return model;
	}

	private static LocalDate date(String value) {
		try {
			return LocalDate.parse(value);
		} catch (DateTimeParseException e) {
			throw new IllegalArgumentException("date is not yyyy-MM-dd: " + value);
		}
	}

	private static String brandModelKey(String brand, String model) {
		return ProductModelCandidateHelper.compactModel(brand) + "|" + ProductModelCandidateHelper.compactModel(model);
	}

	/**
	 * Finds the entry of a product: its GTIN first, else its catalogue brand with one of its model candidates,
	 * compared in compact form. Several entries for the candidates give none.
	 *
	 * @param gtin product GTIN
	 * @param brand catalogue brand, null when unknown
	 * @param models model candidates
	 * @return the entry, or empty
	 */
	public Optional<Entry> find(String gtin, String brand, Collection<String> models) {
		Long numericGtin = ReferenceMatcher.numericGtin(gtin);
		Entry entry = numericGtin == null ? null : byGtin.get(numericGtin);
		if (entry != null || byBrandModel.isEmpty() || StringUtils.isBlank(brand) || models == null) {
			return Optional.ofNullable(entry);
		}
		List<Entry> found = models.stream().filter(StringUtils::isNotBlank)
				.map(model -> byBrandModel.get(brandModelKey(brand, model))).filter(Objects::nonNull).distinct().toList();
		return found.size() == 1 ? Optional.of(found.get(0)) : Optional.empty();
	}

	public List<Entry> entries() {
		return entries;
	}

	public List<Rejection> rejections() {
		return rejections;
	}
}
