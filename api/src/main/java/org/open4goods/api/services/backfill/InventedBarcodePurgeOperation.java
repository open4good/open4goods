package org.open4goods.api.services.backfill;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Deletes the products created by the barcodes that the maxxess.fr and moto-axxe.fr feeds invented, a new one per
 * article at each pass (GOU-5309, evidence in GOU-5307).
 *
 * <p>A product is deleted only when all of this is true: {@code gtinInfos.gs1Prefix} is {@value #GS1_PREFIX}, every
 * key of {@code datasourceCodes} (not empty) is one of {@link #MERCHANTS}, no offer of {@code price.offers} or
 * {@code price.feedOffers} comes from elsewhere, it has no {@code vertical}, {@code excluded} is true and
 * {@code creationDate} is not before {@link #CREATED_SINCE}. Anything missing or of an unexpected shape keeps the
 * product. {@code datasourceCodes} is not searchable, so every product of
 * the prefix is read and the dry run is the count.
 *
 * <p>{@link #DELETE_SCRIPT} checks the same conditions again on the document Elasticsearch is about to delete: a
 * product changed since it was read is kept when it no longer meets them.
 *
 * <p>The products created before {@link #CREATED_SINCE} are kept (GOU-5477): in the dry run of 28/12/2026 in
 * production, 36 of the 2,228 read kept in {@code attributes.all.*.source} the trace of another merchant, absent from
 * {@code datasourceCodes}; none of the 1,788 created since.
 *
 * <p>The deletion is irreversible: the backup holds what identifies the product (creation date, SKU, URL of its
 * offers), not the document, and there is no restore.
 */
public class InventedBarcodePurgeOperation implements BackfillOperation {

	/** Name of the operation, in the endpoint, the status and the backup file names. */
	public static final String NAME = "invented-barcode-purge";

	/** The two datasources whose feeds invented barcodes, as in {@code datasourceCodes} and in the offers. */
	public static final List<String> MERCHANTS = List.of("maxxess.fr", "moto-axxe.fr");

	/** GS1 prefix of the invented barcodes. */
	public static final String GS1_PREFIX = "300";

	/** Products created before this instant (UTC) are kept: {@link KeptReason#CREATED_BEFORE}. */
	public static final Instant CREATED_SINCE = Instant.parse("2025-12-01T00:00:00Z");

	/** Number of mixed products reported as examples. */
	static final int EXAMPLES_SIZE = 20;

	/** Same conditions as {@link #plan}, on the current document: deletes it, or leaves it untouched (noop). */
	static final String DELETE_SCRIPT = "def s = ctx._source; "
			+ "boolean delete = s.excluded == true && s.vertical == null "
			+ "&& s.gtinInfos instanceof Map && s.gtinInfos.gs1Prefix == params.prefix "
			+ "&& s.datasourceCodes instanceof Map && !s.datasourceCodes.isEmpty() "
			+ "&& params.merchants.containsAll(s.datasourceCodes.keySet()) "
			+ "&& s.price instanceof Map && s.price.offers != null "
			+ "&& s.creationDate instanceof Number && s.creationDate.longValue() >= params.createdSince; "
			+ "if (delete) { for (def offers : [s.price.offers, s.price.feedOffers]) { "
			+ "if (offers == null) { continue; } "
			+ "if (!(offers instanceof List)) { delete = false; break; } "
			+ "for (def offer : offers) { "
			+ "if (!(offer instanceof Map) || !params.merchants.contains(offer.datasourceName)) { delete = false; } } } } "
			+ "ctx.op = delete ? 'delete' : 'noop';";

	private static final Map<String, Object> SCRIPT_PARAMS = Map.of("prefix", GS1_PREFIX, "merchants", MERCHANTS,
			"createdSince", CREATED_SINCE.toEpochMilli());

	/** Why a product of the prefix is kept: the first reason met, in this order. */
	enum KeptReason {
		/** A field is missing or has an unexpected shape */
		UNEXPECTED_SHAPE,
		/** None of the two merchants in {@code datasourceCodes} */
		OTHER_DATASOURCES,
		/** One of the two merchants and another key: the invented barcode may be the one of a real product */
		MIXED,
		/** Only the two merchants in {@code datasourceCodes}, but an offer from elsewhere */
		OTHER_OFFERS,
		HAS_VERTICAL,
		NOT_EXCLUDED,
		/**
		 * Created before {@link #CREATED_SINCE}. Last, so that the other counts compare with the dry runs made before
		 * GOU-5477
		 */
		CREATED_BEFORE
	}

	private final Map<String, Long> kept = new TreeMap<>();
	private final List<String> mixedExamples = new ArrayList<>();

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public Query query() {
		return Query.of(q -> q.term(t -> t.field("gtinInfos.gs1Prefix").value(GS1_PREFIX)));
	}

	/** The offers are read whole: a filter on their fields would hide an offer without datasource name. */
	@Override
	public List<String> sourceFields() {
		return List.of("gtinInfos.gs1Prefix", "datasourceCodes", "price.offers", "price.feedOffers", "vertical",
				"excluded", "creationDate", "externalIds.sku");
	}

	@Override
	public Optional<BackfillChange> plan(String id, Map<String, Object> source) {
		KeptReason reason = keptReason(source);
		if (reason != null) {
			kept.merge(reason.name(), 1L, Long::sum);
			if (reason == KeptReason.MIXED && mixedExamples.size() < EXAMPLES_SIZE) {
				mixedExamples.add(id);
			}
			return Optional.empty();
		}
		long creationDate = ((Number) source.get("creationDate")).longValue();
		Map<String, Object> backup = new LinkedHashMap<>();
		backup.put("creationDate", creationDate);
		backup.put("sku", source.get("externalIds") instanceof Map<?, ?> ids && ids.get("sku") != null ? ids.get("sku")
				: List.of());
		backup.put("urls", offers(source).stream().map(offer -> ((Map<?, ?>) offer).get("url")).filter(Objects::nonNull)
				.distinct().toList());
		String month = YearMonth.from(Instant.ofEpochMilli(creationDate).atZone(ZoneOffset.UTC)).toString();
		return Optional.of(new BackfillChange(DELETE_SCRIPT, SCRIPT_PARAMS, backup, List.of("created=" + month)));
	}

	/** @return why the product is kept, null when it is to delete */
	private static KeptReason keptReason(Map<String, Object> source) {
		if (!(source.get("gtinInfos") instanceof Map<?, ?> gtinInfos) || !GS1_PREFIX.equals(gtinInfos.get("gs1Prefix"))
				|| !(source.get("datasourceCodes") instanceof Map<?, ?> codes) || codes.isEmpty()) {
			return KeptReason.UNEXPECTED_SHAPE;
		}
		if (!MERCHANTS.containsAll(codes.keySet())) {
			return codes.keySet().stream().anyMatch(MERCHANTS::contains) ? KeptReason.MIXED
					: KeptReason.OTHER_DATASOURCES;
		}
		if (!(source.get("price") instanceof Map<?, ?> price) || !(price.get("offers") instanceof Collection<?>)
				// Absent from the products written before GOU-4803
				|| !(price.get("feedOffers") == null || price.get("feedOffers") instanceof Collection<?>)
				|| !(source.get("excluded") instanceof Boolean excluded)
				|| !(source.get("creationDate") instanceof Number)) {
			return KeptReason.UNEXPECTED_SHAPE;
		}
		for (Object offer : offers(source)) {
			if (!(offer instanceof Map<?, ?> fields) || !(fields.get("datasourceName") instanceof String datasource)) {
				return KeptReason.UNEXPECTED_SHAPE;
			}
			if (!MERCHANTS.contains(datasource)) {
				return KeptReason.OTHER_OFFERS;
			}
		}
		if (source.get("vertical") != null) {
			return KeptReason.HAS_VERTICAL;
		}
		if (!excluded) {
			return KeptReason.NOT_EXCLUDED;
		}
		return ((Number) source.get("creationDate")).longValue() < CREATED_SINCE.toEpochMilli()
				? KeptReason.CREATED_BEFORE
				: null;
	}

	/** The offers of {@code price.offers} and {@code price.feedOffers}, whose shape is already checked. */
	private static List<Object> offers(Map<String, Object> source) {
		Map<?, ?> price = (Map<?, ?>) source.get("price");
		List<Object> offers = new ArrayList<>((Collection<?>) price.get("offers"));
		if (price.get("feedOffers") instanceof Collection<?> feedOffers) {
			offers.addAll(feedOffers);
		}
		return offers;
	}

	/** Null: the backup does not hold the document. */
	@Override
	public String restoreScript() {
		return null;
	}

	@Override
	public boolean writesBackup() {
		return true;
	}

	/** @return {@code kept} (products per {@link KeptReason}) and {@code mixedExamples} (ids), as a snapshot */
	@Override
	public Map<String, Object> details() {
		return Map.of("kept", Collections.unmodifiableMap(new TreeMap<>(kept)), "mixedExamples",
				List.copyOf(mixedExamples));
	}
}
