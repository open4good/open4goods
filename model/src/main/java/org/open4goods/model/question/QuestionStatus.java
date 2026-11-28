package org.open4goods.model.question;

import java.util.EnumSet;
import java.util.Set;

/**
 * Workflow status of a {@link QuestionRequest} (ADR 0023 section 2). The wire value is the lower-case snake form
 * ({@code grill_ready}), used by the API; the index stores the constant name.
 *
 * <p>Allowed transitions ({@link #canMoveTo}):
 * <pre>
 * submitted ----------> grill_ready ------> grill_answered ----> generating ----> awaiting_review
 *     |                      |                   ^   ^                |                |   |   |
 *     |                      |                   |   +-- (retry) -----+                |   |   +--> rejected
 *     +--> rejected          +--> expired        +-- regenerate (editor, also on published)   |
 *                                                                                      v   v
 *                                                                                 published (approve)
 * </pre>
 * {@code submitted} may also fall back on itself (grill run retry) and every non final status may {@code expire}.
 * A run that fails twice moves the request to {@code failed}, from which the editor may regenerate.
 */
public enum QuestionStatus {

	/** Registered, waiting for the grill run. */
	SUBMITTED("submitted"),
	/** Grill generated, waiting for the visitor answers. */
	GRILL_READY("grill_ready"),
	/** Grill answered, waiting for the article run. */
	GRILL_ANSWERED("grill_answered"),
	/** Article run in progress. */
	GENERATING("generating"),
	/** Article written, waiting for the editor. */
	AWAITING_REVIEW("awaiting_review"),
	/** Approved and public. */
	PUBLISHED("published"),
	/** Refused (out of scope, or by the editor). Final. */
	REJECTED("rejected"),
	/** Grill unanswered for 7 days. Final. */
	EXPIRED("expired"),
	/** The run failed twice or was refused by the validator; visible to the editor, who may regenerate. */
	FAILED("failed");

	private final String value;

	QuestionStatus(String value) {
		this.value = value;
	}

	/** @return wire value, e.g. {@code grill_ready} */
	public String value() {
		return value;
	}

	/**
	 * Parses a wire value.
	 *
	 * @param value wire value
	 * @return the status
	 * @throws IllegalArgumentException when unknown
	 */
	public static QuestionStatus fromValue(String value) {
		for (QuestionStatus status : values()) {
			if (status.value.equals(value)) {
				return status;
			}
		}
		throw new IllegalArgumentException("Unknown question status: " + value);
	}

	/** @return {@code true} for {@link #REJECTED} and {@link #EXPIRED} */
	public boolean isFinal() {
		return this == REJECTED || this == EXPIRED;
	}

	/**
	 * Whether a request in this status may move to {@code target}.
	 *
	 * @param target the next status
	 * @return {@code true} when the transition is allowed
	 */
	public boolean canMoveTo(QuestionStatus target) {
		return allowedTargets().contains(target);
	}

	private Set<QuestionStatus> allowedTargets() {
		return switch (this) {
			case SUBMITTED -> EnumSet.of(SUBMITTED, GRILL_READY, REJECTED, EXPIRED, FAILED);
			case GRILL_READY -> EnumSet.of(GRILL_ANSWERED, EXPIRED);
			case GRILL_ANSWERED -> EnumSet.of(GENERATING, EXPIRED);
			case GENERATING -> EnumSet.of(GENERATING, AWAITING_REVIEW, GRILL_ANSWERED, REJECTED, FAILED);
			case AWAITING_REVIEW -> EnumSet.of(PUBLISHED, REJECTED, GRILL_ANSWERED);
			case PUBLISHED -> EnumSet.of(GRILL_ANSWERED);
			case FAILED -> EnumSet.of(SUBMITTED, GRILL_ANSWERED, REJECTED);
			case REJECTED, EXPIRED -> EnumSet.noneOf(QuestionStatus.class);
		};
	}
}
