package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Attribute parsing configuration
 * @author Goulven.Furet
 *
 */
public class AttributeParserConfig {

	/**
	 * If true, attribute value will be normalized (spaces)
	 */
	private Boolean normalize=true;

	/**
	 * If true, attribute value will be trimed (spaces)
	 */
	private Boolean trim=false;

	/**
	 * If true, attribute value will be lowercased
	 */
	private Boolean lowerCase=false;

	/**
	 * If true, attribute value will be uppercased
	 */
	private Boolean upperCase=true;

	/**
	 * If defined, this className will be used to parse the item. Must be a specialisation of AttributeParser, TextAttributeParser or BooleanAttributeParser
	 */
	private String clazz;

	/**
	 * If true all parentheses and inner text will be removed
	 */
	private boolean removeParenthesis = false;

	/**
	 * Will delete those texts from attribute value before handling
	 */
	private List<String> deleteTokens = new ArrayList<>();

	/**
	 * If one of the strings is found in the text as a whole word (no letter or digit right before or after it), the
	 * value becomes that string, mapped by the {@code mappings} of the attribute when it is one of their keys
	 * ("MIDNIGHT BLACK" gives BLACK, then NOIR). When several are found, the first in list order wins; an occurrence
	 * inside the occurrence of a longer string found in the value is ignored (A in A+++). A value that holds none of
	 * them is rejected.
	 */
	private List<String> tokenMatch;

	/**
	 * Physical dimension name used by {@code UnitAwareNumericParser} to look up
	 * conversion factors in the UUDC registry (e.g. "LENGTH", "MASS", "POWER").
	 * Ignored by other parsers.
	 */
	private String dimension;

	/**
	 * Default unit symbol applied when the raw value carries no unit (e.g. "cm" for LENGTH,
	 * "kg" for MASS). Used by {@code UnitAwareNumericParser} as a last-resort hint.
	 */
	private String defaultUnitHint;

	/**
	 * Unit in which {@code UnitAwareNumericParser} stores the value (e.g. "cm" for LENGTH), so that the indexed value
	 * is in the unit shown on the product page. {@code null} keeps the dimension's base unit.
	 */
	private String targetUnit;

	/**
	 * Units tried in order by {@code UnitAwareNumericParser} for a value sent without a unit, when the vertical bounds
	 * the attribute ({@code parsers.bounds}): the first reading inside the bounds wins. Icecat sends a width as "600"
	 * (mm) and EPREL as "60" (cm); with {@code [cm, mm]} both give 60 cm on a washing machine. Empty means
	 * {@link #defaultUnitHint} only.
	 */
	private List<String> unitlessHints = new ArrayList<>();

	/**
	 * Unit of the values that a raw attribute sends without a unit, by raw attribute name (compared after
	 * {@code IdHelper.normalizeAttributeName}). For example, EPREL sends the hourly consumption of an air conditioner
	 * as "1.1", in kWh/h. Only the watt conversion of the generic parser uses it. Remove an entry to go back to
	 * reading these values as they are.
	 */
	private Map<String, String> sourceUnits = new HashMap<>();

	/**
	 * Value of a raw attribute that is a yes/no flag, by raw attribute name (compared after
	 * {@code IdHelper.normalizeAttributeName}). EPREL sends one flag per climate class ({@code CLIMATECLASSN},
	 * {@code CLIMATECLASSST}...) set to "true" for each class covered. For each datasource, the values of its flags set
	 * to "true" are joined with "-" in the order of this map ("N-ST"), and the joined value is parsed as one value of
	 * the attribute. A datasource whose flags are all "false" gives no value. Remove an entry to ignore the flag.
	 */
	private Map<String, String> flagValues = new LinkedHashMap<>();

	/**
	 * Lower bound of a plausible numeric value, in the unit of the attribute. A source whose parsed value is below it
	 * does not vote. {@code null} means no bound. A bound of the vertical ({@code parsers.bounds}) takes precedence.
	 */
	private Double minValue;

	/**
	 * Upper bound of a plausible numeric value, in the unit of the attribute (an identifier read as a screen size
	 * is far above any diagonal). A source whose parsed value is above it does not vote. {@code null} means no bound. A bound of the vertical
	 * ({@code parsers.bounds}) takes precedence.
	 */
	private Double maxValue;

	/**
	 * Conversion factors of a value written with an explicit unit, by unit token (case-insensitive): with
	 * {@code cm: 0.3937}, "165 cm" is read as 64.96. A value without unit, or with an unlisted unit, is unchanged.
	 */
	private Map<String, Double> unitFactors = new HashMap<>();




	//////////////////////////////////////////
	// Getters / Setters
	//////////////////////////////////////////


	public List<String> getDeleteTokens() {
		return deleteTokens;
	}

	public void setDeleteTokens(final List<String> deleteTokens) {
		this.deleteTokens = deleteTokens;
	}

	public Boolean getLowerCase() {
		return lowerCase;
	}

	public void setLowerCase(final Boolean lowerCase) {
		this.lowerCase = lowerCase;
	}

	public Boolean getUpperCase() {
		return upperCase;
	}

	public void setUpperCase(final Boolean upperCase) {
		this.upperCase = upperCase;
	}

	public String getClazz() {
		return clazz;
	}

	public void setClazz(final String clazz) {
		this.clazz = clazz;
	}

	public boolean isRemoveParenthesis() {
		return removeParenthesis;
	}

	public void setRemoveParenthesis(final boolean removeParenthesis) {
		this.removeParenthesis = removeParenthesis;
	}

	public List<String> getTokenMatch() {
		return tokenMatch;
	}

	public void setTokenMatch(final List<String> tokenMatch) {
		this.tokenMatch = tokenMatch;
	}

	public Boolean getTrim() {
		return trim;
	}

	public void setTrim(final Boolean trim) {
		this.trim = trim;
	}

	public Boolean getNormalize() {
		return normalize;
	}

	public void setNormalize(final Boolean normalize) {
		this.normalize = normalize;
	}

	public String getDimension()
	{
		return dimension;
	}

	public void setDimension(String dimension)
	{
		this.dimension = dimension;
	}

	public String getDefaultUnitHint()
	{
		return defaultUnitHint;
	}

	public void setDefaultUnitHint(String defaultUnitHint)
	{
		this.defaultUnitHint = defaultUnitHint;
	}

	public String getTargetUnit() {
		return targetUnit;
	}

	public void setTargetUnit(String targetUnit) {
		this.targetUnit = targetUnit;
	}

	public List<String> getUnitlessHints() {
		return unitlessHints;
	}

	public void setUnitlessHints(List<String> unitlessHints) {
		this.unitlessHints = unitlessHints == null ? new ArrayList<>() : unitlessHints;
	}

	public Double getMinValue() {
		return minValue;
	}

	public void setMinValue(Double minValue) {
		this.minValue = minValue;
	}

	public Double getMaxValue() {
		return maxValue;
	}

	public void setMaxValue(Double maxValue) {
		this.maxValue = maxValue;
	}

	public Map<String, Double> getUnitFactors() {
		return unitFactors;
	}

	public void setUnitFactors(Map<String, Double> unitFactors) {
		this.unitFactors = unitFactors == null ? new HashMap<>() : unitFactors;
	}

	public Map<String, String> getSourceUnits() {
		return sourceUnits;
	}

	public void setSourceUnits(Map<String, String> sourceUnits) {
		this.sourceUnits = sourceUnits == null ? new HashMap<>() : sourceUnits;
	}

	public Map<String, String> getFlagValues() {
		return flagValues;
	}

	public void setFlagValues(Map<String, String> flagValues) {
		this.flagValues = flagValues == null ? new LinkedHashMap<>() : new LinkedHashMap<>(flagValues);
	}



}
