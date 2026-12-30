package org.open4goods.api.services.completion;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.reference.ReferenceMatcher;
import org.open4goods.model.product.SameProductCorrections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * Corrections table of the same product rule (ADR 0027, GOU-5502): pairs of GTINs that a proposer declared the same
 * product or two products, or commercial names of one GTIN (ADR 0031), that another person verified. CSV with the exact header {@link #COLUMNS}, reviewed in a
 * PR; the procedure is in {@code docs/operations/same-product-corrections.md}.
 *
 * <p>An entry is refused at load, with an error log, when: a GTIN is not 8 to 14 digits; both GTINs are the same; the
 * decision is not {@code SAME}, {@code SEPARATE} or {@code NAME}; a pair gives a name or a vertical; a {@code NAME}
 * gives another GTIN, no name, or a vertical without variant axis; the GTIN already has a name; the proof is not an http(s) URL; the date is not
 * {@code yyyy-MM-dd}; the proposer or the verifier is blank, or they are the same; the pair is already in the table,
 * in either order. A table whose header is not {@link #COLUMNS} is refused whole.</p>
 */
public final class SameProductCorrectionTable implements SameProductCorrections {

	private static final Logger logger = LoggerFactory.getLogger(SameProductCorrectionTable.class);

	/** Location of the table shipped with the api. */
	public static final String DEFAULT_LOCATION = "classpath:same-product/same-product-corrections.csv";

	/** Columns, in order. */
	public static final List<String> COLUMNS = List.of("gtin", "otherGtin", "decision", "name", "vertical",
			"proofUrl", "date", "proposer", "verifier", "comment");

	/**
	 * One verified decision: on a pair of GTINs, without {@code name} nor {@code vertical}, or the {@code name} of
	 * {@code gtin} in {@code vertical}, without {@code otherGtin}.
	 */
	public record Entry(String gtin, String otherGtin, Decision decision, String name, String vertical,
			String proofUrl, LocalDate date, String proposer, String verifier, String comment) {
	}

	/** An entry refused at load: its line in the file (header = 1) and the reason. */
	public record Rejection(int line, String reason) {
	}

	/** A pair of GTINs, the smallest first. */
	private record Pair(long first, long second) {

		private static Pair of(long id, long otherId) {
			return new Pair(Math.min(id, otherId), Math.max(id, otherId));
		}
	}

	private final Map<Pair, Entry> pairs;
	private final Map<Long, Entry> names;
	private final List<Rejection> rejections;

	private SameProductCorrectionTable(Map<Pair, Entry> pairs, Map<Long, Entry> names, List<Rejection> rejections) {
		this.pairs = Map.copyOf(pairs);
		this.names = Map.copyOf(names);
		this.rejections = List.copyOf(rejections);
	}

	/**
	 * Loads the table from a Spring resource location ({@code classpath:}, {@code file:}). A blank location, an
	 * unreadable file or a wrong header gives an empty table, with an error log for the last two: the batch goes on
	 * with the rule alone.
	 *
	 * @param location    resource location, may be blank
	 * @param hasVariants true for a vertical id whose matrix declares a variant axis
	 * @return the table
	 */
	public static SameProductCorrectionTable load(String location, Predicate<String> hasVariants) {
		if (StringUtils.isBlank(location)) {
			return new SameProductCorrectionTable(Map.of(), Map.of(), List.of());
		}
		try (InputStream input = new DefaultResourceLoader().getResource(location).getInputStream()) {
			SameProductCorrectionTable table = read(input, hasVariants);
			logger.info("Same product corrections: {} pairs and {} names loaded from {}, {} refused", table.pairs.size(),
					table.names.size(), location, table.rejections.size());
			return table;
		} catch (IOException | RuntimeException e) {
			logger.error("Same product corrections: cannot read {}, no correction is applied", location, e);
			return new SameProductCorrectionTable(Map.of(), Map.of(), List.of());
		}
	}

	/**
	 * Reads a table.
	 *
	 * @param input       CSV content
	 * @param hasVariants true for a vertical id whose matrix declares a variant axis
	 * @return the table
	 * @throws IOException              on a read error
	 * @throws IllegalArgumentException when the header is not {@link #COLUMNS}
	 */
	static SameProductCorrectionTable read(InputStream input, Predicate<String> hasVariants) throws IOException {
		Map<Pair, Entry> pairs = new HashMap<>();
		Map<Long, Entry> names = new HashMap<>();
		List<Rejection> rejections = new ArrayList<>();
		CuratedCsv.read(input, COLUMNS, "Same product corrections", row -> {
			Entry entry = entry(row);
			if (entry.decision() == Decision.NAME) {
				addName(names, entry, hasVariants);
				return;
			}
			Pair pair = Pair.of(ReferenceMatcher.numericGtin(entry.gtin()),
					ReferenceMatcher.numericGtin(entry.otherGtin()));
			if (pair.first() == pair.second()) {
				throw new IllegalArgumentException("a pair needs two GTINs: " + entry.gtin());
			}
			if (pairs.putIfAbsent(pair, entry) != null) {
				throw new IllegalArgumentException("duplicate pair " + pair.first() + ", " + pair.second());
			}
		}, (reason, line) -> {
			logger.error("Same product correction refused, line {}: {}", line, reason);
			rejections.add(new Rejection(line, reason));
		});
		return new SameProductCorrectionTable(pairs, names, rejections);
	}

	private static void addName(Map<Long, Entry> names, Entry entry, Predicate<String> hasVariants) {
		if (!hasVariants.test(entry.vertical())) {
			throw new IllegalArgumentException("NAME needs a vertical with a variant axis: " + entry.vertical());
		}
		if (entry.name().chars().noneMatch(Character::isLetterOrDigit)) {
			throw new IllegalArgumentException("name has no letter nor digit: " + entry.name());
		}
		if (names.putIfAbsent(ReferenceMatcher.numericGtin(entry.gtin()), entry) != null) {
			throw new IllegalArgumentException("duplicate name for " + entry.gtin());
		}
	}

	private static Entry entry(List<String> row) {
		String proposer = CuratedCsv.required(row, COLUMNS, "proposer");
		String verifier = CuratedCsv.required(row, COLUMNS, "verifier");
		CuratedCsv.requireAnotherVerifier(proposer, verifier);
		Decision decision = decision(row);
		boolean name = decision == Decision.NAME;
		if (name) {
			requireBlank(row, "otherGtin", decision);
		} else {
			requireBlank(row, "name", decision);
			requireBlank(row, "vertical", decision);
		}
		return new Entry(gtin(row, "gtin"), name ? null : gtin(row, "otherGtin"), decision,
				name ? CuratedCsv.required(row, COLUMNS, "name") : null,
				name ? CuratedCsv.required(row, COLUMNS, "vertical") : null,
				CuratedCsv.proofUrl(CuratedCsv.required(row, COLUMNS, "proofUrl")),
				CuratedCsv.date(CuratedCsv.required(row, COLUMNS, "date")), proposer, verifier,
				StringUtils.trimToNull(row.get(COLUMNS.indexOf("comment"))));
	}

	private static void requireBlank(List<String> row, String column, Decision decision) {
		if (StringUtils.isNotBlank(row.get(COLUMNS.indexOf(column)))) {
			throw new IllegalArgumentException(column + " must be empty for " + decision);
		}
	}

	private static String gtin(List<String> row, String column) {
		String gtin = CuratedCsv.required(row, COLUMNS, column);
		if (!CuratedCsv.GTIN.matcher(gtin).matches()) {
			throw new IllegalArgumentException(column + " is not 8 to 14 digits: " + gtin);
		}
		return gtin;
	}

	private static Decision decision(List<String> row) {
		String decision = CuratedCsv.required(row, COLUMNS, "decision");
		try {
			return Decision.valueOf(decision);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("decision is not SAME, SEPARATE or NAME: " + decision, e);
		}
	}

	@Override
	public Optional<Correction> find(long id, long otherId) {
		return Optional.ofNullable(pairs.get(Pair.of(id, otherId)))
				.map(entry -> new Correction(entry.decision(), entry.proofUrl()));
	}

	@Override
	public Optional<NameCorrection> findName(String verticalId, long id) {
		return Optional.ofNullable(names.get(id)).filter(entry -> entry.vertical().equals(verticalId))
				.map(entry -> new NameCorrection(entry.name(), entry.proofUrl()));
	}

	/** The entries kept: the pairs, then the names. */
	public List<Entry> entries() {
		return Stream.concat(pairs.values().stream(), names.values().stream()).toList();
	}

	public List<Rejection> rejections() {
		return rejections;
	}
}
