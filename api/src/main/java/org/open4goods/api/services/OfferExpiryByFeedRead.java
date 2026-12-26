package org.open4goods.api.services;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.model.FeedPass;
import org.open4goods.api.model.FeedRead;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Expiry of offers by feed read (GOU-4803, rule decided on GOU-4800 and GOU-4952): an offer expires once every feed
 * of its group was read again without it, in one feed pass started after it was seen. The group is the datasource
 * configuration: ManoMano splits its catalogue into 36 feeds and moves its products between them from one night to the
 * next, so a feed that no longer gives an offer says nothing until the others are read. The 48 h cap of
 * {@code ProductRepository.VALID_UNTIL_DURATION} stays.
 *
 * <p>A pass ({@link FeedPass}) is complete for a group once each feed configured when it started has a valid read queued
 * by this pass. An offer older than the start of the last complete pass of its group has expired, also when its own feed
 * is no longer configured. A read queued by an earlier pass or by hand completes no pass: the feeds would not have been
 * read together, and a product moved in between could be missed by all of them. A group of one feed has no such move:
 * its offers expire with any valid read of the feed started since the pass, at the start of this read.
 *
 * <p>A read is valid when it ended {@code OK}, is settled (its fragments are aggregated, see
 * {@link FeedReadJournalService#settleReads()}) and indexed at least {@code minVolumeRatio} of the median offers of the
 * (up to 3) {@code OK} reads before it. A read without any {@code OK} read before it has no volume to be judged
 * against: it is not valid. Neither is a read of a feed that does not give the whole catalogue (GOU-5035): this read, or
 * an {@code OK} read before it still in the journal, was cut at a cap of the network ({@link FeedRead#capped()}), so an
 * offer it lacks may still be on sale. A failed, interrupted, unsettled, falling or cut read leaves the pass incomplete
 * and makes nothing expire: the previous complete pass, if any, still applies. A group without complete pass, or an
 * offer without feed key, keeps the 48 h rule.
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

	/** Expiry date of each group, as of a version of the journal: asked for each offer of each aggregated product. */
	private final Map<String, GroupExpiry> groupExpiries = new ConcurrentHashMap<>();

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
	 * @return true in {@link Mode#ON} when the offer is older than {@link #expiredBefore} of its group
	 */
	public boolean isExpired(AggregatedPrice offer) {
		if (mode != Mode.ON || offer.getFeedKey() == null || offer.getTimeStamp() == null) {
			return false;
		}
		OptionalLong expiredBefore = expiredBefore(FeedKeys.datasourceConfigName(offer.getFeedKey()));
		return expiredBefore.isPresent() && offer.getTimeStamp() < expiredBefore.getAsLong();
	}

	/**
	 * Returns the date before which the offers of a group have expired: the start of its last complete pass, or of the
	 * last valid read of its feed for a group of one feed. Asked for each offer of each aggregation: it is computed again
	 * only when the journal changed, and otherwise takes no lock (GOU-4953). The sweep settles the reads.
	 *
	 * @param datasourceConfigName datasource configuration of the group
	 * @return the date (epoch ms), empty when no kept pass of the group is complete
	 */
	public OptionalLong expiredBefore(String datasourceConfigName) {
		Optional<CompletePass> pass = lastCompletePass(datasourceConfigName);
		return pass.isPresent() ? OptionalLong.of(pass.get().expiredBefore()) : OptionalLong.empty();
	}

	/**
	 * Returns what makes the offers of a group expire, with the date the sweep waits from (GOU-5311). Same cache as
	 * {@link #expiredBefore}.
	 *
	 * @param datasourceConfigName datasource configuration of the group
	 * @return its last complete pass, empty when no kept pass of the group is complete
	 */
	Optional<CompletePass> lastCompletePass(String datasourceConfigName) {
		if (journal == null || datasourceConfigName == null) {
			return Optional.empty();
		}
		// Read before the journal: a change meanwhile makes the next call compute it again
		long version = journal.version();
		GroupExpiry known = groupExpiries.get(datasourceConfigName);
		if (known == null || known.version() != version) {
			known = new GroupExpiry(version, computeLastCompletePass(datasourceConfigName));
			groupExpiries.put(datasourceConfigName, known);
		}
		return known.lastCompletePass();
	}

	private Optional<CompletePass> computeLastCompletePass(String datasourceConfigName) {
		for (FeedPass pass : journal.passes(datasourceConfigName)) {
			// Stays incomplete once the journal has dropped the cut read that made it so (GOU-5035)
			if (pass.incompleteBy() == PassIncompleteCause.NOT_EXHAUSTIVE) {
				continue;
			}
			if (pass.feedKeys().size() == 1) {
				Optional<FeedRead> read = lastValidRead(pass.feedKeys().get(0))
						.filter(valid -> valid.startedAt() >= pass.startedAt());
				if (read.isPresent()) {
					return Optional.of(new CompletePass(read.get().startedAt(), read.get().settledAt()));
				}
				continue;
			}
			// Every feed is judged, so that each read that keeps the pass incomplete is logged
			boolean complete = !pass.feedKeys().isEmpty();
			long settledAt = Long.MIN_VALUE;
			for (String feedKey : pass.feedKeys()) {
				Optional<FeedRead> read = validRead(feedKey, pass);
				complete &= read.isPresent();
				settledAt = Math.max(settledAt, read.map(FeedRead::settledAt).orElse(Long.MIN_VALUE));
			}
			if (complete) {
				return Optional.of(new CompletePass(pass.startedAt(), settledAt));
			}
		}
		return Optional.empty();
	}

	/**
	 * @return the valid read of the feed queued by the pass, empty when it has none
	 */
	private Optional<FeedRead> validRead(String feedKey, FeedPass pass) {
		warnFailedRead(feedKey);
		return journal.okReads(feedKey).stream()
				.filter(read -> Objects.equals(read.passStartedAt(), pass.startedAt()) && isValid(feedKey, read)).findFirst();
	}

	/**
	 * Records in the journal the passes of a group that a settled but not valid read keeps incomplete (GOU-4953). Only the
	 * last two are judged: the journal no longer holds the {@code OK} reads before the older ones.
	 *
	 * @param datasourceConfigName datasource configuration of the group
	 * @param after                epoch ms, the passes started until this date are not judged
	 */
	void recordInvalidReads(String datasourceConfigName, long after) {
		journal.passes(datasourceConfigName).stream().limit(2)
				.filter(pass -> pass.incompleteBy() == null && pass.startedAt() > after)
				.forEach(pass -> pass.feedKeys().forEach(feedKey -> journal.okReads(feedKey).stream()
						.filter(read -> Objects.equals(read.passStartedAt(), pass.startedAt()) && read.settledAt() != null)
						.flatMap(read -> invalidBy(feedKey, read).stream())
						.forEach(cause -> journal.passIncomplete(datasourceConfigName, pass.startedAt(), cause))));
	}

	/**
	 * Returns the last valid read of a feed, whatever queued it. It makes offers expire by itself only in a group of one
	 * feed; the sweep compares it with the rule by group ({@code movedShown}).
	 *
	 * @param feedKey key of the feed
	 * @return its last valid read, empty when it has none
	 */
	public Optional<FeedRead> lastValidRead(String feedKey) {
		if (journal == null || feedKey == null) {
			return Optional.empty();
		}
		warnFailedRead(feedKey);
		return journal.okReads(feedKey).stream().filter(read -> isValid(feedKey, read)).findFirst();
	}

	/**
	 * @return true when the {@code OK} read is settled and nothing makes it invalid
	 */
	private boolean isValid(String feedKey, FeedRead read) {
		return read.settledAt() != null && invalidBy(feedKey, read).isEmpty();
	}

	/**
	 * @return why a settled {@code OK} read makes nothing expire, empty when it is valid
	 */
	private Optional<PassIncompleteCause> invalidBy(String feedKey, FeedRead read) {
		Optional<FeedRead> capped = journal.okReads(feedKey).stream()
				.filter(kept -> kept.startedAt() <= read.startedAt() && kept.capped()).findFirst();
		if (capped.isPresent()) {
			warnOnce(feedKey, read, "does not give the whole catalogue, the read started at " + capped.get().startedAt()
					+ " was cut at " + capped.get().linesRead() + " lines");
			return Optional.of(PassIncompleteCause.NOT_EXHAUSTIVE);
		}
		List<FeedRead> previous = journal.okReadsBefore(feedKey, read.startedAt());
		if (previous.isEmpty()) {
			return Optional.of(PassIncompleteCause.NO_REFERENCE);
		}
		double median = median(previous.stream().mapToLong(FeedRead::offersIndexed).sorted().toArray());
		if (read.offersIndexed() >= minVolumeRatio * median) {
			return Optional.empty();
		}
		warnOnce(feedKey, read, "indexed " + read.offersIndexed() + " offers, below " + minVolumeRatio
				+ " times the median " + median + " of the " + previous.size() + " previous OK reads");
		return Optional.of(PassIncompleteCause.VOLUME_DROP);
	}

	private void warnFailedRead(String feedKey) {
		journal.lastRead(feedKey).filter(read -> !read.running() && read.outcome() != FeedReadOutcome.OK)
				.ifPresent(read -> warnOnce(feedKey, read, "ended " + read.outcome()));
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

	/**
	 * @param expiredBefore date before which the offers of the group have expired, epoch ms
	 * @param settledAt     latest {@link FeedRead#settledAt()} of the reads that complete the pass, epoch ms
	 */
	record CompletePass(long expiredBefore, long settledAt) {
	}

	/**
	 * @param version          version of the journal it was computed from
	 * @param lastCompletePass last complete pass of the group, empty when it has none
	 */
	private record GroupExpiry(long version, Optional<CompletePass> lastCompletePass) {
	}
}
