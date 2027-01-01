package org.open4goods.api.services;

import java.util.List;

/**
 * Outcome of the batch of one vertical that did not throw (GOU-5867).
 *
 * @param endLine    its {@code Batch of vertical ... : end in ...} line, {@code null} when nothing was indexed
 * @param notIndexed why nothing was indexed, {@code null} when its products were queued for indexation
 * @param alerts     violations of the ImpactScore checks of this batch, blocking ones included
 */
record VerticalOutcome(String endLine, String notIndexed, List<ImpactScoreBatchGuard.Violation> alerts) {

	static VerticalOutcome notIndexed(String reason, List<ImpactScoreBatchGuard.Violation> alerts) {
		return new VerticalOutcome(null, reason, alerts);
	}
}
