package org.open4goods.api.config.yml;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the expiry of offers by feed read (GOU-4803, GOU-4800): an offer expires once its feed ended, after the
 * offer was seen, a valid read without it. Off by default: without {@code api.offer-expiry.by-feed-read}, offers keep
 * the 48 h rule ({@code ProductRepository.VALID_UNTIL_DURATION}) and one offer per (datasource name, condition).
 */
@ConfigurationProperties(prefix = "api.offer-expiry")
public class OfferExpiryProperties {

	/** What the expiry by feed read does. */
	public enum Mode {
		/** Nothing: the 48 h rule only, as before GOU-4803. */
		OFF,
		/** Offers are stored per feed, nothing expires by feed read: the measure runs before the activation. */
		DRY_RUN,
		/** Offers are stored per feed, and an offer older than the last valid read of its feed expires. */
		ON
	}

	/** Mode of the expiry by feed read: {@code off}, {@code dry-run} or {@code on}. */
	private Mode byFeedRead = Mode.OFF;

	/**
	 * Share of the median offers indexed by the 3 previous {@code OK} reads of a feed that an {@code OK} read must
	 * reach to be valid: a read whose volume falls below makes nothing expire.
	 */
	private double minVolumeRatio = 0.7;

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
}
