package org.open4goods.model.vertical;

import java.util.Map;

/**
 * Texts of the ImpactScore audit that depend on the market, written for one edition (ADR 0025 section 3, GOU-5238). The
 * method, the weights and the sources are the same everywhere and stay in {@code aiResult}.
 *
 * @param geoScope                 geographic scope of the comparison
 * @param whatItMeansForUsers      meaning of the score, {@code null} when the shared text names no market
 * @param whyRelativeIsStillUseful why a relative score is useful, {@code null} when the shared text names no market
 * @param rationales               rationale by criterion key, only for those whose shared text names a market
 */
public record ImpactScoreAuditTexts(String geoScope, String whatItMeansForUsers, String whyRelativeIsStillUseful,
		Map<String, String> rationales) {

	public ImpactScoreAuditTexts {
		rationales = rationales == null ? Map.of() : Map.copyOf(rationales);
	}
}
