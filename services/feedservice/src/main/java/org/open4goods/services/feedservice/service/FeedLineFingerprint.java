package org.open4goods.services.feedservice.service;

import java.util.Map;
import java.util.Set;

import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 64-bit fingerprint of a feed line (GOU-5704, ADR 0030): two lines with the same fingerprint give the same offer.
 *
 * <p>The fingerprint covers each column of the normalised line, name and value, in any order (an XML product lists
 * its elements in its own order), so that a column added, removed or renamed in the header changes it. It also covers
 * a seed ({@link #seed}): the configuration of the feed, the {@link #READ_VERSION} of the parsing and whether the
 * stock of the feed proves nothing (GOU-5306), each of which changes the offer made of the same line.
 */
public final class FeedLineFingerprint {

	private static final Logger LOGGER = LoggerFactory.getLogger(FeedLineFingerprint.class);

	/**
	 * Version of the parsing of a line: raised when a change of the code changes the offer made of the same line, so
	 * that every line counts as changed at the next read.
	 */
	public static final int READ_VERSION = 1;

	/** Fields of a datasource that do not change the offer made of a line: dates, schedules, URLs, logs. */
	private static final Set<String> NOT_PARSING = Set.of("importedAt", "networkFeedId", "feedKey", "cronRefresh",
			"internalCron", "logLevel", "dedicatedLogLevel");

	/**
	 * Columns left out of the fingerprint: a line that changes by them alone counts as unchanged, so it is skipped in mode
	 * {@code on}. None: a column enters here only once the measure (GOU-5706) proves that it is noise. Any change here
	 * makes every line holding the column count as changed once.
	 */
	static final Set<String> IGNORED_COLUMNS = Set.of();

	private static final JsonMapper MAPPER = JsonMapper.builder()
			.enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

	private static final long FNV_OFFSET = 0xcbf29ce484222325L;

	private static final long FNV_PRIME = 0x100000001b3L;

	private FeedLineFingerprint() {
	}

	/**
	 * Fingerprint of a line and of each of its columns. The column hashes let a sample tell which columns changed, their
	 * kinds whether only the price, the stock, the URL or a date changed (GOU-5714).
	 *
	 * @param fingerprint  fingerprint of the whole line
	 * @param columns      names of the columns, in the order of the line
	 * @param columnHashes hash of the name and value of each column, in the same order
	 * @param kinds        kind of each column, in the same order
	 * @param awinImageHashes for each image column holding an Awin address, the hash of its value without the values of
	 *                     {@code feedId}, else 0; {@code null} when the line has no such column
	 */
	public record Line(long fingerprint, String[] columns, long[] columnHashes, FeedLineColumns.Kind[] kinds,
			long[] awinImageHashes) {
	}

	/**
	 * Seed of the fingerprints of the lines of one read.
	 *
	 * @param datasource         configuration of the feed
	 * @param stockProvesNothing whether the stock of the feed proves nothing at this read (GOU-5306)
	 * @return the seed
	 */
	public static long seed(DataSourceProperties datasource, boolean stockProvesNothing) {
		long seed = fnv(FNV_OFFSET, configuration(datasource));
		seed = mix(seed ^ READ_VERSION);
		return mix(seed ^ (stockProvesNothing ? 0x5bd1e995L : 0x27d4eb2fL));
	}

	/**
	 * Configuration of a datasource that makes the offers of its lines, as JSON with sorted keys.
	 */
	static String configuration(DataSourceProperties datasource) {
		try {
			JsonNode tree = MAPPER.valueToTree(datasource);
			if (tree instanceof ObjectNode object) {
				NOT_PARSING.forEach(object::remove);
				if (object.get("csvDatasource") instanceof ObjectNode csv) {
					// Their tokens change, the feed stays the same
					csv.remove("datasourceUrls");
				}
			}
			return MAPPER.writeValueAsString(tree);
		} catch (RuntimeException e) {
			// The name alone: a change of the configuration then goes unseen until READ_VERSION changes
			LOGGER.warn("Configuration of {} not serialisable for the line fingerprints: {}", datasource, e.getMessage());
			return String.valueOf(datasource.getName());
		}
	}

	/**
	 * Fingerprints a normalised line, never changed, every column of kind {@link FeedLineColumns.Kind#OTHER}.
	 *
	 * @param seed seed of the read ({@link #seed})
	 * @param line the line, after the normalisation of its values and before its parsing
	 * @return the fingerprint
	 */
	public static Line of(long seed, Map<String, String> line) {
		return of(seed, line, FeedLineColumns.NONE);
	}

	/**
	 * Fingerprints a normalised line, never changed. The kinds of its columns do not change the fingerprint.
	 *
	 * @param seed    seed of the read ({@link #seed})
	 * @param line    the line, after the normalisation of its values and before its parsing
	 * @param columns kinds of the columns of the feed
	 * @return the fingerprint
	 */
	public static Line of(long seed, Map<String, String> line, FeedLineColumns columns) {
		return of(seed, line, columns, IGNORED_COLUMNS);
	}

	static Line of(long seed, Map<String, String> line, FeedLineColumns columns, Set<String> ignored) {
		String[] names = new String[line.size()];
		long[] hashes = new long[line.size()];
		FeedLineColumns.Kind[] kinds = new FeedLineColumns.Kind[line.size()];
		long[] awinImageHashes = null;
		long sum = 0;
		int covered = 0;
		int i = 0;
		for (Map.Entry<String, String> column : line.entrySet()) {
			String value = column.getValue() == null ? "" : column.getValue();
			long name = fnv(FNV_OFFSET, column.getKey()) * FNV_PRIME;
			long hash = mix(fnv(name, value) ^ seed);
			names[i] = column.getKey();
			hashes[i] = hash;
			kinds[i] = columns.kind(column.getKey());
			if (kinds[i] == FeedLineColumns.Kind.IMAGE) {
				String withoutFeedId = FeedLineColumns.withoutAwinFeedId(value);
				if (withoutFeedId != null) {
					if (awinImageHashes == null) {
						awinImageHashes = new long[line.size()];
					}
					awinImageHashes[i] = mix(fnv(name, withoutFeedId) ^ seed);
				}
			}
			// A sum does not depend on the order of the columns
			if (!ignored.contains(column.getKey())) {
				sum += hash;
				covered++;
			}
			i++;
		}
		return new Line(mix(sum ^ mix(seed + covered)), names, hashes, kinds, awinImageHashes);
	}

	/** FNV-1a over the UTF-16 characters of a text, from a given state. */
	private static long fnv(long state, String text) {
		long hash = state;
		for (int i = 0; i < text.length(); i++) {
			hash ^= text.charAt(i);
			hash *= FNV_PRIME;
		}
		return hash;
	}

	/**
	 * Finaliser of SplitMix64: spreads every bit of its input over the whole result.
	 *
	 * @param value value to mix
	 * @return the mixed value
	 */
	public static long mix(long value) {
		long z = value;
		z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
		z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
		return z ^ (z >>> 31);
	}
}
