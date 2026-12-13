package org.open4goods.api.config.yml;

/**
 * Re-aggregation of the products without vertical that still hold a brand of the {@code brandsExclusion} of
 * {@code _default.yml} (GOU-4179), bound under {@code excludedBrandCleanup} in {@code application.yml}. No vertical
 * batch loads them and an unchanged offer only gets a partial update, which never replays the brand election. At the
 * end of the batch, {@code BatchService} counts them and, when {@link #enabled}, re-aggregates them.
 */
public class ExcludedBrandCleanupProperties {

	/**
	 * When false (default), the batch only counts and logs the products it would re-aggregate, and writes nothing.
	 */
	private boolean enabled = false;

	/** Maximum number of products re-aggregated by one batch run; the rest waits for the next run. */
	private long maxProducts = 200_000;

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public long getMaxProducts() {
		return maxProducts;
	}

	public void setMaxProducts(long maxProducts) {
		this.maxProducts = maxProducts;
	}
}
