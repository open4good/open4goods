package org.open4goods.api.config.yml;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the twin offers sweep (GOU-5504, {@code TwinOffersSweepService}). No switch of its own: it only works on
 * the verticals whose joined view is on.
 */
@ConfigurationProperties(prefix = "api.twin-offers-sweep")
public class TwinOffersSweepProperties {

	/** Delay between the end of a pass and the start of the next one. */
	private Duration interval = Duration.ofMinutes(10);

	/** Delay before the first pass after start-up. */
	private Duration initialDelay = Duration.ofMinutes(5);

	/** Pages read per search and written per bulk. */
	private int pageSize = 500;

	/** Pages written at most per pass; the others wait for the next pass. */
	private int maxWritesPerPass = 2_000;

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

	public int getMaxWritesPerPass() {
		return maxWritesPerPass;
	}

	public void setMaxWritesPerPass(int maxWritesPerPass) {
		this.maxWritesPerPass = maxWritesPerPass;
	}
}
