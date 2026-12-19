package org.open4goods.model.product;
/**
 * The item condition.
 *
 * <p>Readers only distinguish two buckets: {@link #NEW} and everything else, which is second-hand
 * ({@link #OCCASION}, {@link #REFURBISHED}). Price histories and trends exist for these two buckets only
 * (GOU-4578): use {@link #bucket()} to pick one, and {@link #isUsed()} to ask "is it not new".
 *
 * <p>Persisted by name in a keyword field: no Elasticsearch migration is needed to add a value.
 *
 * @author goulven
 *
 */
public enum ProductCondition {
//	UNKNOWN,
	OCCASION,
	NEW,
	/** Refurbished item, sent to Google as {@code refurbished}; counted as second-hand by readers. */
	REFURBISHED;

	/**
	 * @return {@code true} for every condition that is not {@link #NEW} (second-hand, refurbished included)
	 */
	public boolean isUsed() {
		return this != NEW;
	}

	/**
	 * @return {@link #NEW} for {@link #NEW}, {@link #OCCASION} for every second-hand condition: the condition
	 *         under which prices, histories and trends are kept
	 */
	public ProductCondition bucket() {
		return isUsed() ? OCCASION : NEW;
	}

}
