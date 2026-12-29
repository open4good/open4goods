package org.open4goods.api.services.completion;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.reference.ReferenceMatcher;
import org.open4goods.model.product.SameProductCorrections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * Corrections table of the same product rule (ADR 0027, GOU-5502): pairs of GTINs that a proposer declared the same
 * product or two products, and that another person verified. CSV with the exact header {@link #COLUMNS}, reviewed in a
 * PR; the procedure is in {@code docs/operations/same-product-corrections.md}.
 *
 * <p>An entry is refused at load, with an error log, when: a GTIN is not 8 to 14 digits; both GTINs are the same; the
 * decision is not {@code SAME} or {@code SEPARATE}; the proof is not an http(s) URL; the date is not
 * {@code yyyy-MM-dd}; the proposer or the verifier is blank, or they are the same; the pair is already in the table,
 * in either order. A table whose header is not {@link #COLUMNS} is refused whole.</p>
 */
public final class SameProductCorrectionTable implements SameProductCorrections {

	private static final Logger logger = LoggerFactory.getLogger(SameProductCorrectionTable.class);

	/** Location of the table shipped with the api. */
	public static final String DEFAULT_LOCATION = "classpath:same-product/same-product-corrections.csv";

	/** Columns, in order. */
	public static final List<String> COLUMNS = List.of("gtin", "otherGtin", "decision", "proofUrl", "date", "proposer",
			"verifier", "comment");

	/** One verified decision on a pair of GTINs. */
	public record Entry(String gtin, String otherGtin, Decision decision, String proofUrl, LocalDate date,
			String proposer, String verifier, String comment) {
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

	private final Map<Pair, Entry> entries;
	private final List<Rejection> rejections;

	private SameProductCorrectionTable(Map<Pair, Entry> entries, List<Rejection> rejections) {
		this.entries = Map.copyOf(entries);
		this.rejections = List.copyOf(rejections);
	}

	/**
	 * Loads the table from a Spring resource location ({@code classpath:}, {@code file:}). A blank location, an
	 * unreadable file or a wrong header gives an empty table, with an error log for the last two: the batch goes on
	 * with the rule alone.
	 *
	 * @param location resource location, may be blank
	 * @return the table
	 */
	public static SameProductCorrectionTable load(String location) {
		if (StringUtils.isBlank(location)) {
			return new SameProductCorrectionTable(Map.of(), List.of());
		}
		try (InputStream input = new DefaultResourceLoader().getResource(location).getInputStream()) {
			SameProductCorrectionTable table = read(input);
			logger.info("Same product corrections: {} pairs loaded from {}, {} refused", table.entries.size(), location,
					table.rejections.size());
			return table;
		} catch (IOException | RuntimeException e) {
			logger.error("Same product corrections: cannot read {}, no correction is applied", location, e);
			return new SameProductCorrectionTable(Map.of(), List.of());
		}
	}

	/**
	 * Reads a table.
	 *
	 * @param input CSV content
	 * @return the table
	 * @throws IOException              on a read error
	 * @throws IllegalArgumentException when the header is not {@link #COLUMNS}
	 */
	static SameProductCorrectionTable read(InputStream input) throws IOException {
		Map<Pair, Entry> entries = new HashMap<>();
		List<Rejection> rejections = new ArrayList<>();
		CuratedCsv.read(input, COLUMNS, "Same product corrections", row -> {
			Entry entry = entry(row);
			Pair pair = Pair.of(ReferenceMatcher.numericGtin(entry.gtin()),
					ReferenceMatcher.numericGtin(entry.otherGtin()));
			if (pair.first() == pair.second()) {
				throw new IllegalArgumentException("a pair needs two GTINs: " + entry.gtin());
			}
			if (entries.putIfAbsent(pair, entry) != null) {
				throw new IllegalArgumentException("duplicate pair " + pair.first() + ", " + pair.second());
			}
		}, (reason, line) -> {
			logger.error("Same product correction refused, line {}: {}", line, reason);
			rejections.add(new Rejection(line, reason));
		});
		return new SameProductCorrectionTable(entries, rejections);
	}

	private static Entry entry(List<String> row) {
		String proposer = CuratedCsv.required(row, COLUMNS, "proposer");
		String verifier = CuratedCsv.required(row, COLUMNS, "verifier");
		CuratedCsv.requireAnotherVerifier(proposer, verifier);
		return new Entry(gtin(row, "gtin"), gtin(row, "otherGtin"), decision(row),
				CuratedCsv.proofUrl(CuratedCsv.required(row, COLUMNS, "proofUrl")),
				CuratedCsv.date(CuratedCsv.required(row, COLUMNS, "date")), proposer, verifier,
				StringUtils.trimToNull(row.get(COLUMNS.indexOf("comment"))));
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
			throw new IllegalArgumentException("decision is not SAME or SEPARATE: " + decision, e);
		}
	}

	@Override
	public Optional<Correction> find(long id, long otherId) {
		return Optional.ofNullable(entries.get(Pair.of(id, otherId)))
				.map(entry -> new Correction(entry.decision(), entry.proofUrl()));
	}

	public List<Entry> entries() {
		return List.copyOf(entries.values());
	}

	public List<Rejection> rejections() {
		return rejections;
	}
}
