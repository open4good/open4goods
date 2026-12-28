package org.open4goods.api.config.yml;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the expiry of offers by feed read (GOU-4803, GOU-4800, GOU-4952): an offer expires once every feed of its
 * datasource configuration was validly read again without it, in one feed pass started after the offer was seen. Off by default: without {@code api.offer-expiry.by-feed-read}, offers keep
 * the 48 h rule ({@code ProductRepository.VALID_UNTIL_DURATION}) and one offer per (datasource name, condition).
 */
@ConfigurationProperties(prefix = "api.offer-expiry")
public class OfferExpiryProperties {

	/** What the expiry by feed read does. */
	public enum Mode {
		/** Nothing: the 48 h rule only, as before GOU-4803. */
		OFF,
		/**
		 * Offers are stored per feed, nothing expires by feed read: the measure runs before the activation. The lowest
		 * mode in which a feed can be read again between two passes (GOU-5438).
		 */
		DRY_RUN,
		/**
		 * Offers are stored per feed, and an offer older than the last complete pass over the feeds of its
		 * datasource configuration expires.
		 */
		ON
	}

	/** Mode of the expiry by feed read: {@code off}, {@code dry-run} or {@code on}. */
	private Mode byFeedRead = Mode.OFF;

	/**
	 * Share of the median offers indexed by the 3 previous {@code OK} reads of a feed that an {@code OK} read must
	 * reach to be valid: a read whose volume falls below makes nothing expire.
	 */
	private double minVolumeRatio = 0.7;

	/**
	 * Longest wait, after the end of an {@code OK} read, for its fragments to be aggregated: past it, the read is never
	 * settled and its offers expire with the next valid read of the feed.
	 */
	private Duration settleTimeout = Duration.ofHours(6);

	/** Delay between two checks of the settled reads: a group whose pass they complete is swept (dry run and on). */
	private Duration sweepInterval = Duration.ofMinutes(5);

	/**
	 * Wait between the last settled read of a complete pass and the sweep of its group: above the {@code refresh_interval}
	 * of the products index (80 s), for the products written last to be visible to the search (GOU-5311).
	 */
	private Duration sweepDelay = Duration.ofMinutes(5);

	/** Products read, and updated in mode on, per page of the sweep of a group. */
	private int sweepPageSize = 500;

	public Mode getByFeedRead() {
		return byFeedRead;
	}

	public void setByFeedRead(Mode byFeedRead) {
		this.byFeedRead = byFeedRead;
	}

	public double getMinVolumeRatio() {
		return minVolumeRatio;
	}

	public void setMinVolumeRatio(double minVolumeRatio) {
		this.minVolumeRatio = minVolumeRatio;
	}

	public Duration getSettleTimeout() {
		return settleTimeout;
	}

	public void setSettleTimeout(Duration settleTimeout) {
		this.settleTimeout = settleTimeout;
	}

	public Duration getSweepInterval() {
		return sweepInterval;
	}

	public void setSweepInterval(Duration sweepInterval) {
		this.sweepInterval = sweepInterval;
	}

	public Duration getSweepDelay() {
		return sweepDelay;
	}

	public void setSweepDelay(Duration sweepDelay) {
		this.sweepDelay = sweepDelay;
	}

	public int getSweepPageSize() {
		return sweepPageSize;
	}

	public void setSweepPageSize(int sweepPageSize) {
		this.sweepPageSize = sweepPageSize;
	}
}
