package org.open4goods.api.services.aggregation.services.realtime;

import java.util.Collection;
import java.util.HashSet;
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
import org.open4goods.model.vertical.AttributeValueDerivationConfig;
import org.open4goods.model.vertical.AttributesConfig;

/**
 * Derives the value of an attribute from the signals listed in its {@code valueDerivation} block (GOU-3349): raw
 * values of other attributes, merchant categories and offer titles.
 *
 * <p>The indexed attribute gets one source per signal found: the datasource of the raw attribute or of the category,
 * or {@value AttributeRealtimeAggregationService#OFFER_NAMES_DATASOURCE} for the titles, with the matched text as raw
 * value. A datasource giving two signals keeps the first one, in that order.
 */
final class AttributeValueDerivation {

	/** Source name of a signal read in a merchant category. */
	static final String CATEGORY_SOURCE_NAME = "CATEGORY";

	/** Compiled patterns, by expression. */
	private static final Map<String, Pattern> PATTERNS = new ConcurrentHashMap<>();

	private AttributeValueDerivation() {
	}

	/**
	 * @param product          product whose attributes, categories and offer titles are read
	 * @param attrConf         configuration of the derived attribute, with a {@code valueDerivation} block
	 * @param attributesConfig attribute configurations of the vertical, to resolve the key of a raw attribute
	 * @return the derived attribute, or {@code null} when no signal is found
	 */
	static IndexedAttribute derive(Product product, AttributeConfig attrConf, AttributesConfig attributesConfig) {
		AttributeValueDerivationConfig conf = attrConf.getValueDerivation();
		if (conf == null || StringUtils.isBlank(conf.value())) {
			return null;
		}
		List<Pattern> excluded = compile(conf.excludedPatterns());
		IndexedAttribute derived = new IndexedAttribute(attrConf.getKey(), conf.value());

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
		if (product.getCategoriesByDatasources() != null) {
			product.getCategoriesByDatasources().forEach((datasource, category) -> addSource(derived, datasource,
					CATEGORY_SOURCE_NAME, find(category, categoryPatterns, excluded)));
		}

		addSource(derived, AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE, attrConf.getKey(),
				fromTitles(product.getOfferNames(), compile(conf.titlePatterns()), excluded, conf.minTitles()));

		return derived.getSource().isEmpty() ? null : derived;
	}

	/** @return whether the raw attribute is listed, by its name or by the key of its configuration */
	private static boolean isListed(ProductAttribute attr, Set<String> names, AttributesConfig attributesConfig) {
		if (names.isEmpty()) {
			return false;
		}
		if (names.contains(IdHelper.normalizeAttributeName(attr.getName()))) {
			return true;
		}
		AttributeConfig resolved = attributesConfig.resolveFromProductAttribute(attr);
		return resolved != null && names.contains(resolved.getKey());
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
