package org.open4goods.api.services;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;

import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.model.FeedRead;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Expiry of offers by feed read (GOU-4803, rule decided on GOU-4800): an offer is active as long as its feed has not
 * ended, since the offer was seen, a valid read without it. An offer older than the start of the last valid read of
 * its feed has expired; the 48 h cap of {@code ProductRepository.VALID_UNTIL_DURATION} stays.
 *
 * <p>A read is valid when it ended {@code OK}, is settled (its fragments are aggregated, see
 * {@link FeedReadJournalService#settleReads()}) and indexed at least {@code minVolumeRatio} of the median offers of the
 * (up to 3) {@code OK} reads before it. A read without any {@code OK} read before it has no volume to be judged
 * against: it is not valid. A failed, interrupted, unsettled or falling read makes nothing expire: the previous valid
 * read, if any, still applies. A feed without valid read, or an offer without feed key, keeps the 48 h rule.
 *
 * <p>The mode decides what {@code PriceAggregationService} does: {@link Mode#OFF} nothing (one offer per datasource
 * name and condition, 48 h rule). {@link Mode#DRY_RUN}: the shown offers are computed as in off, from
 * {@code price.offers} alone; the offer of each other feed is only stored, in {@code price.feedOffers}, and nothing
 * expires by feed read. {@link Mode#ON}: the offers of every feed are candidates to the display, and expire by feed
 * read.
 */
public class OfferExpiryByFeedRead {

	private static final Logger logger = LoggerFactory.getLogger(OfferExpiryByFeedRead.class);

	/** Reads remembered as already logged. */
	private static final int MAX_WARNED_READS = 10_000;

	/** No expiry by feed read: the behaviour before GOU-4803. */
	public static final OfferExpiryByFeedRead OFF = new OfferExpiryByFeedRead(Mode.OFF, 0, null);

	private final Mode mode;
	private final double minVolumeRatio;
	private final FeedReadJournalService journal;

	/** Reads already logged as not valid (feed key and start), the most recent ones: one WARN per read. */
	private final Set<String> warnedReads = Collections.synchronizedSet(Collections.newSetFromMap(
			new LinkedHashMap<String, Boolean>() {
				@Override
				protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
					return size() > MAX_WARNED_READS;
				}
			}));

	/**
	 * @param mode           what the expiry does, {@code null} read as {@link Mode#OFF}
	 * @param minVolumeRatio share of the median offers of the previous {@code OK} reads a valid read reaches
	 * @param journal        feed read journal, {@code null} read as {@link Mode#OFF}
	 */
	public OfferExpiryByFeedRead(Mode mode, double minVolumeRatio, FeedReadJournalService journal) {
		this.mode = mode == null || journal == null ? Mode.OFF : mode;
		this.minVolumeRatio = minVolumeRatio;
		this.journal = journal;
	}

	/**
	 * @return true when the aggregation stores the offer of each other feed of a datasource name
	 *         ({@link Mode#DRY_RUN} and {@link Mode#ON})
	 */
	public boolean storesOfferPerFeed() {
		return mode != Mode.OFF;
	}

	/**
	 * @return true in {@link Mode#ON}: offers expire by feed read, and those of the other feeds are candidates to the
	 *         display
	 */
	public boolean expiresOffers() {
		return mode == Mode.ON;
	}

	/**
	 * @param offer an offer
	 * @return true in {@link Mode#ON} when the offer is older than the start of the last valid read of its feed
	 */
	public boolean isExpired(AggregatedPrice offer) {
		if (mode != Mode.ON || offer.getFeedKey() == null || offer.getTimeStamp() == null) {
			return false;
		}
		OptionalLong validRead = validReadStart(offer.getFeedKey());
		return validRead.isPresent() && offer.getTimeStamp() < validRead.getAsLong();
	}

	/**
	 * Returns the start of the last valid read of a feed, settling first the reads whose fragments are aggregated.
	 *
	 * @param feedKey key of the feed
	 * @return start of its last valid read (epoch ms), empty when it has none
	 */
	public OptionalLong validReadStart(String feedKey) {
		if (journal == null || feedKey == null) {
			return OptionalLong.empty();
		}
		journal.settleReads();
		journal.lastRead(feedKey).filter(read -> !read.running() && read.outcome() != FeedReadOutcome.OK)
				.ifPresent(read -> warnOnce(feedKey, read, "ended " + read.outcome()));
		for (FeedRead read : journal.okReads(feedKey)) {
			if (read.settledAt() == null) {
				continue;
			}
			List<FeedRead> previous = journal.okReadsBefore(feedKey, read.startedAt());
			if (previous.isEmpty()) {
				continue;
			}
			double median = median(previous.stream().mapToLong(FeedRead::offersIndexed).sorted().toArray());
			if (read.offersIndexed() >= minVolumeRatio * median) {
				return OptionalLong.of(read.startedAt());
			}
			warnOnce(feedKey, read, "indexed " + read.offersIndexed() + " offers, below " + minVolumeRatio
					+ " times the median " + median + " of the " + previous.size() + " previous OK reads");
		}
		return OptionalLong.empty();
	}

	/**
	 * Logs once per read why it makes nothing expire.
	 */
	private void warnOnce(String feedKey, FeedRead read, String reason) {
		if (warnedReads.add(feedKey + '\n' + read.startedAt())) {
			logger.warn("Feed read of {} started at {} makes no offer expire: it {} ({} lines read, {} offers indexed)",
					feedKey, read.startedAt(), reason, read.linesRead(), read.offersIndexed());
		}
	}

	/**
	 * @param sorted values in ascending order, not empty
	 * @return their median, the mean of the two middle values for an even count
	 */
	private static double median(long[] sorted) {
		int middle = sorted.length / 2;
		return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2.0;
	}
}
