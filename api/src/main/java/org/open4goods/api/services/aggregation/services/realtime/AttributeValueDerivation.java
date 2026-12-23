package org.open4goods.api.services.aggregation.services.realtime;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributeNumericRangeConfig;
import org.open4goods.model.vertical.AttributeValueDerivationConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.verticals.SourceClassResolver;

/**
 * Derives the value of an attribute from the signals listed in its {@code valueDerivation} block (GOU-3349) or in its
 * {@code valueDerivations} (GOU-4440): raw values of other attributes, merchant categories, offer titles and indexed
 * numeric values ({@code numericRange}, GOU-4505).
 *
 * <p>The indexed attribute gets one source per signal found: the datasource of the raw attribute, of the category or
 * of the numeric value, or {@value AttributeRealtimeAggregationService#OFFER_NAMES_DATASOURCE} for the titles, with the
 * matched text as raw value. A datasource giving two signals keeps the first one, in that order.
 */
final class AttributeValueDerivation {

	/** Value of an entry that gives no value and only drops its {@code overrides}. */
	static final String REJECTED_VALUE = "NC";

	/** Source name of a signal read in a merchant category. */
	static final String CATEGORY_SOURCE_NAME = "CATEGORY";

	/** Compiled patterns, by expression. */
	private static final Map<String, Pattern> PATTERNS = new ConcurrentHashMap<>();

	private AttributeValueDerivation() {
	}

	/**
	 * @param product          product whose attributes, categories and offer titles are read
	 * @param attrConf         configuration of the derived attribute, with a {@code valueDerivation} block or
	 *                         {@code valueDerivations}
	 * @param attributesConfig attribute configurations of the vertical, to resolve the key of a raw attribute
	 * @param indexed          attributes indexed from the datasources in this pass, read by a {@code numericRange}
	 * @return the derived attribute, or {@code null} when no signal is found or when the signals do not leave a single
	 *         value once the {@code overrides} applied
	 */
	static IndexedAttribute derive(Product product, AttributeConfig attrConf, AttributesConfig attributesConfig,
			Map<String, IndexedAttribute> indexed) {
		Map<String, IndexedAttribute> candidates = new LinkedHashMap<>();
		Map<String, Set<String>> overriddenBy = new HashMap<>();
		for (AttributeValueDerivationConfig conf : attrConf.valueDerivationEntries()) {
			IndexedAttribute derived = deriveOne(product, attrConf.getKey(), conf, attributesConfig, indexed);
			if (derived == null) {
				continue;
			}
			overriddenBy.computeIfAbsent(conf.value(), value -> new HashSet<>()).addAll(conf.overrides());
			if (!REJECTED_VALUE.equals(conf.value())) {
				candidates.merge(conf.value(), derived, (first, next) -> {
					first.getSource().addAll(next.getSource());
					return first;
				});
			}
		}
		// A value dropped by an NC entry drops nothing itself (GOU-4939)
		Set<String> rejected = overriddenBy.getOrDefault(REJECTED_VALUE, Set.of());
		candidates.keySet().removeAll(rejected);
		overriddenBy.keySet().removeAll(rejected);
		overriddenBy.values().forEach(candidates.keySet()::removeAll);
		return candidates.size() == 1 ? candidates.values().iterator().next() : null;
	}

	/**
	 * The derived value that replaces an indexed value given by datasources an entry overrides (GOU-4448): the
	 * derivation leaves a single value, an entry of that value with {@code overridesSources} or
	 * {@code overridesSourceClasses} found it in a merchant category or in its {@code numericRange} (GOU-4505), every
	 * source of the indexed value is listed there (by datasource or by source class) and the entry has no
	 * {@code overridesValues} or lists the indexed value (GOU-4462). A value also carried by a datasource that is not
	 * listed (EPREL, Icecat) is never replaced.
	 *
	 * @param product          product whose attributes, categories and offer titles are read
	 * @param attrConf         configuration of the derived attribute
	 * @param attributesConfig attribute configurations of the vertical, to resolve the key of a raw attribute
	 * @param indexed          attributes indexed from the datasources in this pass, with the value of {@code attrConf}
	 * @param resolver         source class of a datasource, for {@code overridesSourceClasses}
	 * @return the derived attribute that replaces the indexed value of {@code attrConf}, or {@code null}
	 */
	static IndexedAttribute overriding(Product product, AttributeConfig attrConf, AttributesConfig attributesConfig,
			Map<String, IndexedAttribute> indexed, SourceClassResolver resolver) {
		IndexedAttribute replaced = indexed.get(attrConf.getKey());
		if (replaced == null || replaced.getSource().isEmpty() || !hasOverriddenSources(attrConf)) {
			return null;
		}
		IndexedAttribute derived = derive(product, attrConf, attributesConfig, indexed);
		if (derived == null || derived.getValue().equalsIgnoreCase(replaced.getValue())) {
			return null;
		}
		Set<String> overridden = new HashSet<>();
		Set<SourceClass> overriddenClasses = new HashSet<>();
		for (AttributeValueDerivationConfig conf : attrConf.valueDerivationEntries()) {
			if (derived.getValue().equals(conf.value()) && conf.overridesIndexedValues()
					&& overridesValue(conf, replaced.getValue())
					&& fromCategoryOrRange(deriveOne(product, attrConf.getKey(), conf, attributesConfig, indexed),
							conf)) {
				conf.overridesSources().forEach(name -> overridden.add(name.toLowerCase(Locale.ROOT)));
				conf.overridesSourceClasses().forEach(name -> overriddenClasses.add(SourceClass.parse(name)));
			}
		}
		boolean onlyOverridden = replaced.getSource().stream().map(SourcedAttribute::getDataSourcename)
				.allMatch(name -> name != null && (overridden.contains(name.toLowerCase(Locale.ROOT))
						|| overriddenClasses.contains(resolver.resolve(name))));
		return onlyOverridden ? derived : null;
	}

	/** @return whether an entry of the attribute lists datasources or source classes it overrides */
	static boolean hasOverriddenSources(AttributeConfig attrConf) {
		return attrConf.valueDerivationEntries().stream()
				.anyMatch(AttributeValueDerivationConfig::overridesIndexedValues);
	}

	/** @return whether the entry replaces this indexed value: any value without {@code overridesValues} (GOU-4462) */
	private static boolean overridesValue(AttributeValueDerivationConfig conf, String value) {
		return conf.overridesValues().isEmpty()
				|| conf.overridesValues().stream().anyMatch(listed -> listed.equalsIgnoreCase(value));
	}

	/** @return whether a signal of the entry was read in a merchant category or in its numeric range */
	private static boolean fromCategoryOrRange(IndexedAttribute derived, AttributeValueDerivationConfig conf) {
		return derived != null && derived.getSource().stream()
				.anyMatch(source -> CATEGORY_SOURCE_NAME.equals(source.getName()) || (conf.numericRange() != null
						&& conf.numericRange().attribute().equals(source.getName())));
	}

	/** @return whether the EPREL record of the product is in one of the groups; always without group (GOU-4939) */
	private static boolean inEprelGroups(Product product, List<String> groups) {
		return groups.isEmpty() || (product.getEprelDatas() != null
				&& groups.stream().anyMatch(group -> group.equalsIgnoreCase(product.getEprelDatas().getProductGroup())));
	}

	/**
	 * @return the value of one entry with a source per signal found, or {@code null} without signal or outside its
	 *         {@code eprelGroups}
	 */
	private static IndexedAttribute deriveOne(Product product, String key, AttributeValueDerivationConfig conf,
			AttributesConfig attributesConfig, Map<String, IndexedAttribute> indexed) {
		if (StringUtils.isBlank(conf.value()) || !inEprelGroups(product, conf.eprelGroups())) {
			return null;
		}
		List<Pattern> excluded = compile(conf.excludedPatterns());
		IndexedAttribute derived = new IndexedAttribute(key, conf.value());

		Set<String> names = conf.attributes().stream().map(IdHelper::normalizeAttributeName).collect(Collectors.toSet());
		List<Pattern> attributePatterns = compile(conf.attributePatterns());
		for (ProductAttribute attr : product.getAttributes().getAll().values()) {
			if (!isListed(attr, names, attributesConfig)) {
				continue;
			}
			for (SourcedAttribute source : attr.getSource()) {
				addSource(derived, source.getDataSourcename(), attr.getName(),
						find(source.getValue(), attributePatterns, excluded));
			}
		}

		List<Pattern> categoryPatterns = compile(conf.categoryPatterns());
		List<Pattern> titlePatterns = compile(conf.titlePatterns());
		boolean categoriesCount = !Boolean.TRUE.equals(conf.categoryNeedsTitle())
				|| fromTitles(product.getOfferNames(), titlePatterns, excluded, 1) != null;
		if (categoriesCount && product.getCategoriesByDatasources() != null) {
			product.getCategoriesByDatasources().forEach((datasource, category) -> addSource(derived, datasource,
					CATEGORY_SOURCE_NAME, find(category, categoryPatterns, excluded)));
		}

		addSource(derived, AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE, key,
				fromTitles(product.getOfferNames(), titlePatterns, excluded, conf.minTitles()));

		addRangeSource(derived, conf.numericRange(), indexed);

		return derived.getSource().isEmpty() ? null : derived;
	}

	/**
	 * Adds a source for the numeric signal (GOU-4505): the values of the listed datasources of the indexed attribute,
	 * or its elected value without datasource listed (source of its provenance), all in the range. The source is named
	 * after the attribute read, on the first listed datasource that gives a value.
	 */
	private static void addRangeSource(IndexedAttribute derived, AttributeNumericRangeConfig range,
			Map<String, IndexedAttribute> indexed) {
		IndexedAttribute numeric = range == null || indexed == null ? null : indexed.get(range.attribute());
		if (numeric == null) {
			return;
		}
		if (range.sources().isEmpty()) {
			if (numeric.getNumericValue() != null && range.contains(numeric.getNumericValue())) {
				addSource(derived, numeric.getProvenance() == null ? null : numeric.getProvenance().datasource(),
						range.attribute(), numeric.getValue());
			}
			return;
		}
		Set<String> listed = range.sources().stream().map(name -> name.toLowerCase(Locale.ROOT))
				.collect(Collectors.toSet());
		SourcedAttribute first = null;
		for (SourcedAttribute source : numeric.getSource()) {
			if (source.getDataSourcename() == null
					|| !listed.contains(source.getDataSourcename().toLowerCase(Locale.ROOT))) {
				continue;
			}
			Double value = parseDouble(source.getCleanedValue());
			if (value == null) {
				continue;
			}
			if (!range.contains(value)) {
				return;
			}
			first = first == null ? source : first;
		}
		if (first != null) {
			addSource(derived, first.getDataSourcename(), range.attribute(), first.getCleanedValue());
		}
	}

	/** @return the number in a cleaned value, or {@code null} */
	private static Double parseDouble(String value) {
		if (StringUtils.isBlank(value)) {
			return null;
		}
		try {
			return Double.valueOf(value.trim().replace(',', '.'));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** @return whether the raw attribute is listed, by its name or by the key of its configuration */
	private static boolean isListed(ProductAttribute attr, Set<String> names, AttributesConfig attributesConfig) {
		if (names.isEmpty()) {
			return false;
		}
		if (names.contains(IdHelper.normalizeAttributeName(attr.getName()))) {
			return true;
		}
		return attributesConfig.resolveAllFromProductAttribute(attr).stream()
				.anyMatch(resolved -> names.contains(resolved.getKey()));
	}

	/**
	 * @return the text matched in the first title, when at least {@code minTitles} distinct titles (compared without
	 *         case) are matched, else {@code null}
	 */
	private static String fromTitles(Collection<String> offerNames, List<Pattern> patterns, List<Pattern> excluded,
			int minTitles) {
		if (offerNames == null || patterns.isEmpty()) {
			return null;
		}
		Set<String> matchedTitles = new HashSet<>();
		String first = null;
		for (String title : offerNames) {
			String matched = find(title, patterns, excluded);
			if (matched != null && matchedTitles.add(StringUtils.normalizeSpace(title).toLowerCase(Locale.ROOT))) {
				first = first == null ? matched : first;
			}
		}
		return matchedTitles.size() >= Math.max(1, minTitles) ? first : null;
	}

	/**
	 * @return the text matched by the first pattern in {@code text} without accents, once the matches of the excluded
	 *         patterns are removed, or {@code null}
	 */
	private static String find(String text, List<Pattern> patterns, List<Pattern> excluded) {
		if (StringUtils.isBlank(text)) {
			return null;
		}
		String folded = StringUtils.stripAccents(text);
		for (Pattern pattern : excluded) {
			folded = pattern.matcher(folded).replaceAll(" ");
		}
		for (Pattern pattern : patterns) {
			Matcher matcher = pattern.matcher(folded);
			if (matcher.find()) {
				return matcher.group().trim();
			}
		}
		return null;
	}

	/** Adds a source for a signal, when {@code matched} is not {@code null}. */
	private static void addSource(IndexedAttribute derived, String datasource, String name, String matched) {
		if (matched == null) {
			return;
		}
		SourcedAttribute source = new SourcedAttribute();
		source.setDataSourcename(datasource);
		source.setName(name);
		source.setValue(matched);
		source.setCleanedValue(derived.getValue());
		derived.getSource().add(source);
	}

	private static List<Pattern> compile(List<String> expressions) {
		return expressions.stream().map(e -> PATTERNS.computeIfAbsent(e,
				ignored -> Pattern.compile(e, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE))).toList();
	}
}
