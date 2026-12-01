package org.open4goods.api.config.yml;

/**
 * Switches of the EPREL matching rules of {@code EprelCompletionService} (GOU-3278), bound under
 * {@code eprel-matching} in {@code application.yml}. Each precision rule can be turned off without a revert; the
 * regression set of 70 controlled matches ({@code EprelMatchingRegressionTest}) is replayed with each switch.
 */
public class EprelMatchingProperties {

	/**
	 * When true, an EPREL model that only contains the product model as a whole word (evidence score 1) needs a
	 * product model of at least 7 compact characters, as the compact containment already does. A short reference
	 * such as {@code 14S44} no longer proves a model such as {@code 966565 SBI 14S44 D SAD929C}.
	 */
	private boolean shortWordEvidenceGuard = true;

	/**
	 * When true, the EPREL model replaces the product model ({@code promoteModel}) only on strong evidence: a GTIN
	 * match or an equal model (evidence score 3). A weaker match still attaches the EPREL record.
	 */
	private boolean promoteModelOnStrongEvidenceOnly = true;

	/**
	 * When true, a model match is replaced by a longer sibling EPREL model of the same brand that the offer titles
	 * name ({@code Blade10} → {@code Blade10 Ultra Energy}); the match is rejected when the titles name several
	 * such siblings.
	 */
	private boolean preferTitledSibling = true;

	public boolean isShortWordEvidenceGuard() {
		return shortWordEvidenceGuard;
	}

	public void setShortWordEvidenceGuard(boolean shortWordEvidenceGuard) {
		this.shortWordEvidenceGuard = shortWordEvidenceGuard;
	}

	public boolean isPromoteModelOnStrongEvidenceOnly() {
		return promoteModelOnStrongEvidenceOnly;
	}

	public void setPromoteModelOnStrongEvidenceOnly(boolean promoteModelOnStrongEvidenceOnly) {
		this.promoteModelOnStrongEvidenceOnly = promoteModelOnStrongEvidenceOnly;
	}

	public boolean isPreferTitledSibling() {
		return preferTitledSibling;
	}

	public void setPreferTitledSibling(boolean preferTitledSibling) {
		this.preferTitledSibling = preferTitledSibling;
	}
}
