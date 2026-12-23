package org.open4goods.model.vertical;

import java.util.List;

/**
 * Derivation of a fixed value of an attribute (a yes/no attribute set to {@code OUI}) from signals spread over the
 * product, used only when no datasource gave a value that could be indexed (GOU-3349), unless the entry lists the datasources it
 * overrides ({@code overridesSources}, GOU-4448).
 *
 * <p>The value is given when one of the signals is found: a raw value of one of the {@code attributes} matched by an
 * attribute pattern, a merchant category matched by a category pattern, at least {@code minTitles} distinct offer
 * titles matched by a title pattern, or an indexed numeric value in the {@code numericRange} (GOU-4505). The patterns are regular expressions, case-insensitive, tried on the text without
 * accents: write them without accents. The text matched by an excluded pattern is removed before ("NETTOYAGE VAPEUR"
 * is not a steam cooking). Without a signal the attribute stays absent: the opposite value is never deduced.
 *
 * <p>Among the {@code valueDerivations} of an attribute (GOU-4440), the entries with a signal are candidates; a
 * candidate drops the values listed in its {@code overrides}. The value is given when a single value remains, else
 * none: two merchants that disagree give no value. An entry whose value is {@code NC} gives no value and only drops
 * its {@code overrides} (a "combined fridge-freezer" title vetoes "one door"); the values it drops drop nothing
 * themselves (GOU-4939).
 *
 * @param value             value given by a signal, as indexed ({@code OUI})
 * @param attributes        attributes read, by key of their configuration ({@code OVEN_COOKING_MODES}) or by raw
 *                          name ({@code THEME}); the raw value of each datasource is tried, so a value that the parser
 *                          of its own attribute rejects still counts
 * @param attributePatterns patterns tried on the raw values of the {@code attributes}
 * @param categoryPatterns  patterns tried on the merchant category of each datasource
 * @param titlePatterns     patterns tried on each distinct offer title
 * @param minTitles         minimum number of distinct titles (compared without case) matched, 2 by default
 * @param excludedPatterns  patterns whose matches are removed from every text before the other patterns are tried
 * @param overrides         values of the other {@code valueDerivations} that this entry drops when both have a
 *                          signal (a washer-dryer is also front-loading)
 * @param overridesSources  datasources whose indexed value this entry replaces (GOU-4448), empty by default: only on a
 *                          merchant category or numeric range signal, when the derivation leaves this single value and
 *                          when every source of the indexed value is listed
 * @param overridesValues   indexed values that {@code overridesSources} and {@code overridesSourceClasses} replace,
 *                          compared without case (GOU-4462); empty by default: every value of the listed datasources
 * @param numericRange      range of an indexed numeric attribute that gives the value (GOU-4505), none by default
 * @param overridesSourceClasses source classes ({@code MERCHANT}) whose indexed value this entry replaces (GOU-4505),
 *                          empty by default: same rules as {@code overridesSources}, every source of the indexed value
 *                          being of a listed class
 * @param categoryNeedsTitle whether a merchant category counts only when at least one offer title is matched by a title
 *                          pattern (GOU-4936), no when absent
 * @param eprelGroups       EPREL product groups ({@code washingmachines2019}) the product must belong to for the entry to
 *                          count (GOU-4939): a condition, never a signal; empty by default: any product, with or
 *                          without EPREL record
 */
public record AttributeValueDerivationConfig(String value, List<String> attributes, List<String> attributePatterns,
		List<String> categoryPatterns, List<String> titlePatterns, Integer minTitles, List<String> excludedPatterns,
		List<String> overrides, List<String> overridesSources, List<String> overridesValues,
		AttributeNumericRangeConfig numericRange, List<String> overridesSourceClasses, Boolean categoryNeedsTitle,
		List<String> eprelGroups) {

	public AttributeValueDerivationConfig {
		attributes = attributes == null ? List.of() : attributes;
		attributePatterns = attributePatterns == null ? List.of() : attributePatterns;
		categoryPatterns = categoryPatterns == null ? List.of() : categoryPatterns;
		titlePatterns = titlePatterns == null ? List.of() : titlePatterns;
		minTitles = minTitles == null ? 2 : minTitles;
		excludedPatterns = excludedPatterns == null ? List.of() : excludedPatterns;
		overrides = overrides == null ? List.of() : overrides;
		overridesSources = overridesSources == null ? List.of() : overridesSources;
		overridesValues = overridesValues == null ? List.of() : overridesValues;
		overridesSourceClasses = overridesSourceClasses == null ? List.of() : overridesSourceClasses;
		eprelGroups = eprelGroups == null ? List.of() : eprelGroups;
	}

	/**
	 * An entry without numeric range, source classes to override, title needed by a category nor EPREL group (GOU-4448,
	 * GOU-4462).
	 */
	public AttributeValueDerivationConfig(String value, List<String> attributes, List<String> attributePatterns,
			List<String> categoryPatterns, List<String> titlePatterns, Integer minTitles, List<String> excludedPatterns,
			List<String> overrides, List<String> overridesSources, List<String> overridesValues) {
		this(value, attributes, attributePatterns, categoryPatterns, titlePatterns, minTitles, excludedPatterns,
				overrides, overridesSources, overridesValues, null, null, null, null);
	}

	/** @return whether the entry replaces an indexed value of some datasources */
	public boolean overridesIndexedValues() {
		return !overridesSources.isEmpty() || !overridesSourceClasses.isEmpty();
	}
}
