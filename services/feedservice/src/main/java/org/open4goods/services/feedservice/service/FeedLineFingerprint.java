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

	private static final JsonMapper MAPPER = JsonMapper.builder()
			.enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

	private static final long FNV_OFFSET = 0xcbf29ce484222325L;

	private static final long FNV_PRIME = 0x100000001b3L;

	private FeedLineFingerprint() {
	}

	/**
	 * Fingerprint of a line and of each of its columns. The column hashes let a sample tell which columns changed.
	 *
	 * @param fingerprint  fingerprint of the whole line
	 * @param columns      names of the columns, in the order of the line
	 * @param columnHashes hash of the name and value of each column, in the same order
	 */
	public record Line(long fingerprint, String[] columns, long[] columnHashes) {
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
	 * Fingerprints a normalised line, never changed.
	 *
	 * @param seed seed of the read ({@link #seed})
	 * @param line the line, after the normalisation of its values and before its parsing
	 * @return the fingerprint
	 */
	public static Line of(long seed, Map<String, String> line) {
		String[] columns = new String[line.size()];
		long[] hashes = new long[line.size()];
		long sum = 0;
		int i = 0;
		for (Map.Entry<String, String> column : line.entrySet()) {
			long hash = fnv(FNV_OFFSET, column.getKey());
			hash = fnv(hash * FNV_PRIME, column.getValue() == null ? "" : column.getValue());
			hash = mix(hash ^ seed);
			columns[i] = column.getKey();
			hashes[i] = hash;
			// A sum does not depend on the order of the columns
			sum += hash;
			i++;
		}
		return new Line(mix(sum ^ mix(seed + columns.length)), columns, hashes);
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
