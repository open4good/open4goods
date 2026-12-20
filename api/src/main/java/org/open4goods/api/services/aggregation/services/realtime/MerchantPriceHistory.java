package org.open4goods.api.services.aggregation.services.realtime;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.ProductCondition;

/**
 * Price history of each merchant of a condition bucket (GOU-3211), new or second-hand, as opposed to the best price
 * history of {@link PriceAggregationService}: the best price history records a merchant only when it is the cheapest, so the
 * merchant of the displayed offer rarely had three prices of its own to compute a usual price from.
 *
 * <p>For each current offer, an entry with its datasource is appended when:
 * <ul>
 *   <li>the merchant has no entry yet, or its price differs from its latest entry;</li>
 *   <li>its price is unchanged since {@link #REMINDER_INTERVAL}: a merchant that keeps its price gets an entry a
 *       week, so that a stable price gets as many records as its duration, not a single one.</li>
 * </ul>
 * A merchant keeps one entry a day: a second price on the day of its latest entry replaces that entry, and a price
 * back to the previous entry's one within the day leaves no trace. A merchant with both a used and a refurbished offer
 * has one second-hand price (GOU-4580): the lowest of its latest feed run
 * ({@link PriceAggregationService#currentOffer}). An offer seen before the merchant's latest entry is ignored, so
 * replaying an aggregation on the same offers ({@code PriceExpirySweepService}) adds nothing.
 *
 * <p>Retention: entries priced 0, older than 2 years (as the best price history) or beyond the
 * {@link #MAX_ENTRIES_PER_MERCHANT} latest of their merchant are dropped. Entries without datasource are dropped:
 * a merchant history has no entry of an unknown merchant.
 */
final class MerchantPriceHistory {

	/** An unchanged price of a merchant is recorded again after this interval. */
	static final long REMINDER_INTERVAL = Duration.ofDays(7).toMillis();

	/** Latest entries kept per merchant: about a year of weekly reminders with a few price changes. */
	static final int MAX_ENTRIES_PER_MERCHANT = 60;

	private static final long DAY = Duration.ofDays(1).toMillis();

	private MerchantPriceHistory() {
	}

	/**
	 * Adds the current offers of a condition bucket to its merchant history and applies the retention.
	 *
	 * @param stored the stored merchant history of the bucket, may be {@code null}
	 * @param offers the current offers of the product, one per (datasource, condition) pair, all conditions
	 * @param state  a condition of the bucket whose history is computed ({@link ProductCondition#bucket()})
	 * @param now    current time, epoch millis
	 * @return the new merchant history, in time order (then by datasource)
	 */
	static List<PriceHistory> record(List<PriceHistory> stored, Collection<AggregatedPrice> offers,
			ProductCondition state, long now) {

		Map<String, List<PriceHistory>> byMerchant = new LinkedHashMap<>();
		if (stored != null) {
			for (PriceHistory entry : stored) {
				if (entry != null && entry.getTimestamp() != null && entry.getPrice() != null
						&& entry.datasourceName() != null) {
					byMerchant.computeIfAbsent(entry.datasourceName(), merchant -> new ArrayList<>()).add(entry);
				}
			}
		}
		byMerchant.values().forEach(own -> own.sort(Comparator.comparingLong(PriceHistory::getTimestamp)));

		// One price per merchant: its used and its refurbished offers share the second-hand history
		Map<String, List<AggregatedPrice>> offersByMerchant = new LinkedHashMap<>();
		for (AggregatedPrice offer : offers) {
			if (offer.getProductState() != null && offer.getProductState().bucket() == state.bucket()
					&& offer.getDatasourceName() != null && offer.getTimeStamp() != null
					&& offer.getPrice() != null && offer.getPrice() != 0.0) {
				offersByMerchant.computeIfAbsent(offer.getDatasourceName(), merchant -> new ArrayList<>()).add(offer);
			}
		}
		offersByMerchant.forEach((merchant, own) -> recordOffer(
				byMerchant.computeIfAbsent(merchant, name -> new ArrayList<>()),
				PriceAggregationService.currentOffer(own)));

		long twoYearsAgo = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().minusYears(2)
				.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
		List<PriceHistory> history = new ArrayList<>();
		for (List<PriceHistory> own : byMerchant.values()) {
			List<PriceHistory> kept = own.stream()
					.filter(entry -> entry.getPrice() != 0.0 && entry.getTimestamp() > twoYearsAgo)
					.toList();
			history.addAll(kept.subList(Math.max(0, kept.size() - MAX_ENTRIES_PER_MERCHANT), kept.size()));
		}
		history.sort(Comparator.comparingLong(PriceHistory::getTimestamp).thenComparing(PriceHistory::datasourceName));
		return history;
	}

	/**
	 * Records an offer in the entries of its merchant.
	 *
	 * @param own   entries of the offer's merchant, in time order, updated in place
	 * @param offer current offer of that merchant, with a timestamp and a price
	 */
	static void recordOffer(List<PriceHistory> own, AggregatedPrice offer) {
		long seenAt = offer.getTimeStamp();
		PriceHistory last = own.isEmpty() ? null : own.getLast();
		if (last != null && seenAt <= last.getTimestamp()) {
			// Already recorded, or older than the latest entry
			return;
		}
		if (last != null && last.getDay() == seenAt / DAY && Double.compare(last.getPrice(), offer.getPrice()) != 0) {
			// One entry a day per merchant: the latest price of the day replaces the earlier one
			own.removeLast();
			last = own.isEmpty() ? null : own.getLast();
		}
		if (last == null || Double.compare(last.getPrice(), offer.getPrice()) != 0
				|| seenAt - last.getTimestamp() >= REMINDER_INTERVAL) {
			own.add(new PriceHistory(offer));
		}
	}
}
