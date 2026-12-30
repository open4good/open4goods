package org.open4goods.api.services.aggregation.services.realtime;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.SourceAttribution;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.verticals.SourceClassResolver;

/**
 * Builds the {@link ValueProvenance} of an elected indexed value (GOU-3941). Nothing here changes the elected value
 * nor the score: it only records which source gave it.
 */
final class AttributeProvenance {

	private AttributeProvenance() {
	}

	/**
	 * @param attr      indexed attribute, its value elected
	 * @param attrConf  configuration of the attribute, with its compiled governance when the vertical has a matrix
	 * @param product   the product, for the dates of its sources
	 * @param resolver  source class of a datasource
	 * @param producer  class of the producer of a value read from the offer titles or derived, {@code null} when the
	 *                  value was elected among the datasources
	 * @param electedAt time of this aggregation, the date of a produced value
	 * @return the provenance, or {@code null} when no source holds the elected value
	 */
	static ValueProvenance of(IndexedAttribute attr, AttributeConfig attrConf, Product product,
			SourceClassResolver resolver, SourceClass producer, long electedAt) {
		SourcedAttribute source = electedSource(attr, attrConf.getPreferredSources(), producer == null);
		if (source == null) {
			return null;
		}
		SourceClass sourceClass = producer != null ? producer : resolver.resolve(source.getDataSourcename());
		Integer featureId = sourceClass.kind() == SourceKind.ICECAT ? source.getIcecatTaxonomyId() : null;

		return new ValueProvenance(sourceClass.toString(), source.getDataSourcename(), source.getName(), featureId,
				dateOf(sourceClass, source.getDataSourcename(), product, electedAt),
				attrConf.getGovernance() == null ? null : attrConf.getGovernance().confidenceOf(sourceClass, featureId));
	}

	/**
	 * The source of the elected value: among the sources holding it (all of them for a produced value), the best
	 * ranked in the trusted order of the attribute, then by datasource and field name.
	 */
	private static SourcedAttribute electedSource(IndexedAttribute attr, List<String> priority, boolean holdingValue) {
		return attr.getSource().stream()
				.filter(source -> !holdingValue || holds(source, attr.getValue()))
				.min(Comparator.<SourcedAttribute>comparingInt(
						source -> SourcableAttribute.trustedSourcePriority(source.getDataSourcename(), priority))
						.thenComparing(SourcedAttribute::getDataSourcename, Comparator.nullsLast(Comparator.naturalOrder()))
						.thenComparing(SourcedAttribute::getName, Comparator.nullsLast(Comparator.naturalOrder())))
				.orElse(null);
	}

	/**
	 * @return {@code true} when the cleaned value of the source equals the elected value, ignoring case and spaces, or
	 *         as numbers ({@code 1.50} holds {@code 1.5})
	 */
	private static boolean holds(SourcedAttribute source, String elected) {
		String candidate = source.getCleanedValue() != null ? source.getCleanedValue() : source.getValue();
		if (StringUtils.isBlank(candidate) || StringUtils.isBlank(elected)) {
			return false;
		}
		if (normalize(candidate).equals(normalize(elected))) {
			return true;
		}
		try {
			return new BigDecimal(candidate.trim().replace(',', '.'))
					.compareTo(new BigDecimal(elected.trim().replace(',', '.'))) == 0;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	private static String normalize(String value) {
		return StringUtils.normalizeSpace(value).toLowerCase(Locale.ROOT);
	}

	/**
	 * The date a source class gives: when Nudger read the record of a registry or the page of a brand
	 * ({@code sourceAttributions}); the last successful call of an EPREL, Icecat or Wikidata completion (a timestamp in
	 * {@code datasourceCodes}, where a feed keeps a hash instead); the latest offer of a merchant; this aggregation for a produced value.
	 */
	private static Long dateOf(SourceClass sourceClass, String datasource, Product product, long electedAt) {
		return switch (sourceClass.kind()) {
		case REGISTRY, MANUFACTURER -> {
			SourceAttribution attribution = product.getSourceAttributions()
					.get(SourceClassResolver.datasourceName(sourceClass));
			yield attribution == null ? null : attribution.retrievedAt();
		}
		case EPREL, ICECAT, WIKIDATA -> datasource == null ? null : product.getDatasourceCodes().get(datasource);
		case MERCHANT -> datasource == null || product.getPrice() == null ? null
				: product.getPrice().offersOfEveryMarket().stream()
						.filter(offer -> datasource.equalsIgnoreCase(offer.getDatasourceName()))
						.map(AggregatedPrice::getTimeStamp).filter(Objects::nonNull).max(Long::compare).orElse(null);
		case TITLE_RULES, COMPUTED -> electedAt;
		default -> null;
		};
	}
}
