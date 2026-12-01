package org.open4goods.api.services.reference;

/**
 * Result of a {@link ReferenceMatcher} selection.
 *
 * @param <T>       candidate type (a source record, such as an EPREL product)
 * @param status    outcome
 * @param candidate the attached candidate when {@link ReferenceMatchStatus#isMatched()}, otherwise {@code null}
 */
public record ReferenceMatch<T>(ReferenceMatchStatus status, T candidate) {

	/**
	 * @param <T> candidate type
	 * @return a result without candidate
	 */
	public static <T> ReferenceMatch<T> noMatch() {
		return new ReferenceMatch<>(ReferenceMatchStatus.NO_MATCH, null);
	}

	/**
	 * @param <T> candidate type
	 * @return an ambiguous result, without candidate
	 */
	public static <T> ReferenceMatch<T> ambiguous() {
		return new ReferenceMatch<>(ReferenceMatchStatus.AMBIGUOUS, null);
	}

	/**
	 * @return {@code true} when the record is attached to {@link #candidate()}
	 */
	public boolean isMatched() {
		return status.isMatched();
	}
}
