package org.open4goods.api.services.completion;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.ObjIntConsumer;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.util.ProductModelCandidateHelper;

import tools.jackson.databind.MappingIterator;
import tools.jackson.dataformat.csv.CsvMapper;
import tools.jackson.dataformat.csv.CsvReadFeature;
import tools.jackson.dataformat.csv.CsvSchema;

/**
 * Reading of the CSV tables curated by hand and reviewed in a PR ({@link EprelCuratedMatchTable},
 * {@link SameProductCorrectionTable}): exact header, one entry per line, a refused entry does not refuse the others,
 * and an entry is always verified by someone else than its proposer.
 */
final class CuratedCsv {

	/** GTIN as written in a table. */
	static final Pattern GTIN = Pattern.compile("\\d{8,14}");

	private CuratedCsv() {
	}

	/**
	 * Read the entries of a table.
	 *
	 * @param input   CSV content
	 * @param columns exact header
	 * @param name    name of the table in the error message
	 * @param entry   receives the values of each line that is not blank; an {@link IllegalArgumentException} refuses it
	 * @param refused receives the reason of a refusal and its line in the file (header = 1)
	 * @throws IOException              on a read error
	 * @throws IllegalArgumentException when the header is not {@code columns}
	 */
	static void read(InputStream input, List<String> columns, String name, Consumer<List<String>> entry,
			ObjIntConsumer<String> refused) throws IOException {
		CsvMapper mapper = CsvMapper.builder().enable(CsvReadFeature.TRIM_SPACES, CsvReadFeature.WRAP_AS_ARRAY).build();
		try (MappingIterator<List<String>> rows = mapper.readerForListOf(String.class)
				.with(CsvSchema.emptySchema().withoutHeader()).readValues(input)) {
			if (!rows.hasNext() || !columns.equals(rows.next())) {
				throw new IllegalArgumentException(name + " header must be " + String.join(",", columns));
			}
			int line = 1;
			while (rows.hasNext()) {
				line++;
				List<String> row = rows.next();
				if (row.stream().allMatch(StringUtils::isBlank)) {
					continue;
				}
				try {
					if (row.size() != columns.size()) {
						throw new IllegalArgumentException(row.size() + " columns instead of " + columns.size());
					}
					entry.accept(row);
				} catch (IllegalArgumentException e) {
					refused.accept(e.getMessage(), line);
				}
			}
		}
	}

	/** Value of a mandatory column. */
	static String required(List<String> row, List<String> columns, String column) {
		String value = StringUtils.trimToNull(row.get(columns.indexOf(column)));
		if (value == null) {
			throw new IllegalArgumentException(column + " is missing");
		}
		return value;
	}

	/** Refuse an entry whose verifier is its proposer. */
	static void requireAnotherVerifier(String proposer, String verifier) {
		if (Objects.equals(ProductModelCandidateHelper.compactModel(proposer),
				ProductModelCandidateHelper.compactModel(verifier))) {
			throw new IllegalArgumentException("the verifier must not be the proposer");
		}
	}

	static String proofUrl(String value) {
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

	static LocalDate date(String value) {
		try {
			return LocalDate.parse(value);
		} catch (DateTimeParseException e) {
			throw new IllegalArgumentException("date is not yyyy-MM-dd: " + value);
		}
	}
}
