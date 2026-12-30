package org.open4goods.model.price;

/**
 * Validity of an offer (GOU-5705): the one rule that every reader of the offers applies, in Java and in the
 * Elasticsearch queries.
 *
 * <p>An offer is valid when it was seen less than {@link #VALID_FOR_MILLIS} ago, <b>or</b> when its
 * {@link AggregatedPrice#getExpiresAt()} is in the future. Without {@code expiresAt}, which only the skip of unchanged
 * feed rows writes (GOU-5707, off everywhere), the rule is the former one: seen less than 2 days ago.
 *
 * <p>Not to be confused with {@link Price#validUntil()}, the date of the microdata.
 */
public final class OfferValidity {

	/**
	 * Duration in ms a seen offer stays valid without {@code expiresAt}: 2 days. Also exposed as
	 * {@code ProductRepository.VALID_UNTIL_DURATION}.
	 */
	public static final long VALID_FOR_MILLIS = 1000L * 3600 * 24 * 2;

	/**
	 * Duration in ms an offer stays valid after its read when its unchanged feed line may be skipped (GOU-5707): the line
	 * is sent again within 7 days, plus one day of margin.
	 */
	public static final long SKIPPABLE_FOR_MILLIS = 1000L * 3600 * 24 * 8;

	/** Name of the field, next to {@code timeStamp} in an offer and in a best price. */
	public static final String EXPIRES_AT = "expiresAt";

	private static final String TIME_STAMP = "timeStamp";

	private OfferValidity() {
	}

	/**
	 * @param timeStamp when the offer was seen, epoch ms, {@code null} when unknown
	 * @param expiresAt end of validity of the offer, epoch ms, {@code null} when it has none
	 * @param seenSince oldest date of a valid seen offer, epoch ms, usually {@code now - VALID_FOR_MILLIS}
	 * @param nowMillis current instant, epoch ms
	 * @return whether the offer is valid: seen at or after {@code seenSince}, or {@code expiresAt} after {@code now}
	 */
	public static boolean isValid(Long timeStamp, Long expiresAt, long seenSince, long nowMillis) {
		return timeStamp != null && timeStamp >= seenSince || expiresAt != null && expiresAt > nowMillis;
	}

	/**
	 * @param offer     the offer, may be {@code null}
	 * @param seenSince oldest date of a valid seen offer, epoch ms
	 * @param nowMillis current instant, epoch ms
	 * @return {@link #isValid(Long, Long, long, long)} on the offer, {@code false} without offer
	 */
	public static boolean isValid(AggregatedPrice offer, long seenSince, long nowMillis) {
		return offer != null && isValid(offer.getTimeStamp(), offer.getExpiresAt(), seenSince, nowMillis);
	}

	/**
	 * @param offer     the offer, may be {@code null}
	 * @param seenSince oldest date of a valid seen offer, epoch ms
	 * @return the former rule, which ignores {@code expiresAt}: seen at or after {@code seenSince}
	 */
	public static boolean isSeenSince(AggregatedPrice offer, long seenSince) {
		return offer != null && offer.getTimeStamp() != null && offer.getTimeStamp() >= seenSince;
	}

	/**
	 * @param timeStampPath index path of a {@code timeStamp}, for instance {@code price.minPrice.timeStamp}
	 * @return the path of the {@code expiresAt} next to it, for instance {@code price.minPrice.expiresAt}
	 */
	public static String expiresAtPath(String timeStampPath) {
		if (timeStampPath == null || !timeStampPath.endsWith(TIME_STAMP)) {
			throw new IllegalArgumentException("Not a timeStamp path: " + timeStampPath);
		}
		return timeStampPath.substring(0, timeStampPath.length() - TIME_STAMP.length()) + EXPIRES_AT;
	}
}
