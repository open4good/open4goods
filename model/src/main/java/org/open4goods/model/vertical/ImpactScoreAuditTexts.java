package org.open4goods.model.vertical;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Texts of the ImpactScore audit that depend on the market, written for one edition (ADR 0025 section 3, GOU-5238). The
 * method, the weights and the sources are the same everywhere and stay in {@code aiResult}.
 * <p>
 * An edition in French replaces only the texts that name a market. An edition in another language writes them all
 * ({@link #isComplete}): it never shows a French text.
 * </p>
 *
 * @param geoScope                 geographic scope of the comparison
 * @param whatItMeansForUsers      meaning of the score, {@code null} to keep the shared text
 * @param whyRelativeIsStillUseful why a relative score is useful, {@code null} to keep the shared text
 * @param whatIsMissingVsFullLca   what a full life cycle assessment has in addition, {@code null} to keep the shared text
 * @param mitigations              how the limits are reduced, empty to keep the shared texts
 * @param rationales               rationale by criterion key, a missing key keeps the shared text
 */
public record ImpactScoreAuditTexts(String geoScope, String whatItMeansForUsers, String whyRelativeIsStillUseful,
		String whatIsMissingVsFullLca, List<String> mitigations, Map<String, String> rationales) {

	public ImpactScoreAuditTexts {
		mitigations = mitigations == null ? List.of() : List.copyOf(mitigations);
		rationales = rationales == null ? Map.of() : Map.copyOf(rationales);
	}

	/**
	 * @param criteria the keys of the weighted criteria of the audit
	 * @return {@code true} when no shared text is left to show
	 */
	public boolean isComplete(Collection<String> criteria) {
		return whatItMeansForUsers != null && whyRelativeIsStillUseful != null && whatIsMissingVsFullLca != null
				&& !mitigations.isEmpty() && rationales.keySet().containsAll(criteria);
	}
}
