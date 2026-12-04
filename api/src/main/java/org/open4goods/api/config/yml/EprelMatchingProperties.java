package org.open4goods.api.config.yml;

import java.util.ArrayList;
import java.util.List;

/**
 * Switches of the EPREL matching rules of {@code EprelCompletionService} (GOU-3278, GOU-3281), bound under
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

	/**
	 * When true, a purely numeric model or MPN of at least 5 digits ({@code 01928}) is searched as an exact EPREL
	 * model when the other candidates give no match, and is kept only if the EPREL supplier is the catalogue brand
	 * (GOU-3281). Such references are otherwise dropped as order numbers.
	 */
	private boolean sameBrandNumericModel = true;

	/**
	 * When true, the EPREL model that a Cecotec-style reference embeds after a short prefix
	 * ({@code A01_EU01_117901} gives {@code EU01_117901}) is added to the model candidates (GOU-3281).
	 */
	private boolean embeddedReferenceModel = true;

	/**
	 * When true, a catalogue brand other than the EPREL supplier is accepted on an equal model (evidence score 3)
	 * when both brands are equivalent (GOU-3280): equal once spaces, apostrophes and case are removed
	 * ({@code De'Longhi} / {@code DELONGHI}), the same brand through the vertical {@code brandsAlias} ({@code AEG} →
	 * {@code Electrolux}), members of one {@link #brandGroups brand group}, or a catalogue brand that is a
	 * {@link #placeholderBrands placeholder} (marketplace seller, "OEM").
	 */
	private boolean brandEquivalenceOnEqualModel = true;

	/**
	 * Brands registered in EPREL under one another (industrial groups and alias), compared in compact form. A
	 * supplier made of several brands ({@code HOTPOINT/ARISTON}) belongs to the group of each of them.
	 */
	private List<List<String>> brandGroups = new ArrayList<>(List.of(
			List.of("AEG", "Electrolux"),
			List.of("Bosch", "Siemens", "Balay", "Gaggenau", "Neff"),
			List.of("Whirlpool", "Hotpoint", "Ariston", "Indesit"),
			List.of("Candy", "Hoover", "Rosieres"),
			List.of("Brandt", "Fagor", "De Dietrich", "Sauter"),
			List.of("Smart Tech", "Smartek"),
			List.of("Linarie", "LeCepage"),
			List.of("Koenig", "H.Koenig", "Les Petits Champs", "Maison Cavist"),
			List.of("Climadiff", "Avintage")));

	/**
	 * Catalogue brands that name no manufacturer (marketplace sellers, placeholders), compared in compact form; a
	 * trailing {@code *} matches a prefix ({@code SUPERMERCHANT*} covers {@code SUPERMERCHANTPL}).
	 */
	private List<String> placeholderBrands = new ArrayList<>(List.of("SUPERMERCHANT*", "NON RENSEIGNE", "OEM"));

	/**
	 * When true, the records of a split system ({@code INDOOR / OUTDOOR}, {@code A+B}) in the
	 * {@link #splitSystemGroups} are matched part by part (GOU-3279): every product reference equal to a part of a
	 * candidate must be a part of the selected record; without such a part, two tied split records are rejected
	 * instead of picked; an indoor or outdoor unit sold alone (offer titles) is not matched to a system record.
	 */
	private boolean splitSystemReferences = true;

	/** EPREL product groups whose records describe split systems, read by {@link #splitSystemReferences}. */
	private List<String> splitSystemGroups = new ArrayList<>(List.of("airconditioners"));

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

	public boolean isSameBrandNumericModel() {
		return sameBrandNumericModel;
	}

	public void setSameBrandNumericModel(boolean sameBrandNumericModel) {
		this.sameBrandNumericModel = sameBrandNumericModel;
	}

	public boolean isEmbeddedReferenceModel() {
		return embeddedReferenceModel;
	}

	public void setEmbeddedReferenceModel(boolean embeddedReferenceModel) {
		this.embeddedReferenceModel = embeddedReferenceModel;
	}

	public boolean isBrandEquivalenceOnEqualModel() {
		return brandEquivalenceOnEqualModel;
	}

	public void setBrandEquivalenceOnEqualModel(boolean brandEquivalenceOnEqualModel) {
		this.brandEquivalenceOnEqualModel = brandEquivalenceOnEqualModel;
	}

	public List<List<String>> getBrandGroups() {
		return brandGroups;
	}

	public void setBrandGroups(List<List<String>> brandGroups) {
		this.brandGroups = brandGroups == null ? new ArrayList<>() : brandGroups;
	}

	public List<String> getPlaceholderBrands() {
		return placeholderBrands;
	}

	public void setPlaceholderBrands(List<String> placeholderBrands) {
		this.placeholderBrands = placeholderBrands == null ? new ArrayList<>() : placeholderBrands;
	}

	public boolean isSplitSystemReferences() {
		return splitSystemReferences;
	}

	public void setSplitSystemReferences(boolean splitSystemReferences) {
		this.splitSystemReferences = splitSystemReferences;
	}

	public List<String> getSplitSystemGroups() {
		return splitSystemGroups;
	}

	public void setSplitSystemGroups(List<String> splitSystemGroups) {
		this.splitSystemGroups = splitSystemGroups;
	}
}
