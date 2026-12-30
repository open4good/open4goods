package org.open4goods.api.config.yml;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the expired price sweep (GOU-3099, {@code PriceExpirySweepService}). Off by default: without
 * {@code api.price-expiry-sweep.enabled=true}, no bean is created and nothing is written.
 */
@ConfigurationProperties(prefix = "api.price-expiry-sweep")
public class PriceExpirySweepProperties {

	/** Whether the sweep runs. */
	private boolean enabled = false;

	/** Delay between the end of a pass and the start of the next one. */
	private Duration interval = Duration.ofMinutes(30);

	/** Delay before the first pass after start-up. */
	private Duration initialDelay = Duration.ofMinutes(10);

	/** Products read and updated per page (one search, one bulk). */
	private int pageSize = 500;

	/** Products handled at most per pass; the others wait for the next pass. */
	private int maxProductsPerPass = 20_000;

	/**
	 * Whether an offer whose {@code expiresAt} is in the future has not expired (GOU-5705). Off: the 2 days apply to
	 * every offer, the way back while the expiry by feed read is off.
	 */
	private boolean honourExpiresAt = false;

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public Duration getInterval() {
		return interval;
	}

	public void setInterval(Duration interval) {
		this.interval = interval;
	}

	public Duration getInitialDelay() {
		return initialDelay;
	}

	public void setInitialDelay(Duration initialDelay) {
		this.initialDelay = initialDelay;
	}

	public int getPageSize() {
		return pageSize;
	}

	public void setPageSize(int pageSize) {
		this.pageSize = pageSize;
	}

	public int getMaxProductsPerPass() {
		return maxProductsPerPass;
	}

	public void setMaxProductsPerPass(int maxProductsPerPass) {
		this.maxProductsPerPass = maxProductsPerPass;
	}

	public boolean isHonourExpiresAt() {
		return honourExpiresAt;
	}

	public void setHonourExpiresAt(boolean honourExpiresAt) {
		this.honourExpiresAt = honourExpiresAt;
	}
}
