package org.open4goods.verticals;

import java.util.Map;
import java.util.Set;

import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;

/**
 * Resolves the datasource name carried by a product attribute ({@code SourcedAttribute.dataSourcename}) to its
 * {@link SourceClass} (ADR 0024, section 3), and a source class back to the single datasource it stands for.
 * <p>
 * A name that is neither a reference dataset nor a known datasource is a merchant feed or page (the datasource
 * configurations name them after the merchant: {@code amazon.fr}, {@code rakuten.com}).
 */
public final class SourceClassResolver {

	/** {@code eprel}, as written by the EPREL completion. */
	public static final String EPREL_DATASOURCE = "eprel";

	/** {@code IcecatConstants.DATASOURCE_NAME}. */
	public static final String ICECAT_DATASOURCE = "icecat.biz";

	/** {@code WikidataCompletionService.DATASOURCE_NAME}. */
	public static final String WIKIDATA_DATASOURCE = "wikidata.org";

	/** {@code AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE}: values read from the offer titles. */
	public static final String TITLE_RULES_DATASOURCE = "offerNames";

	/** {@code AttributeValueDerivation.CATEGORY_SOURCE_NAME}: values derived from the merchant categories. */
	public static final String COMPUTED_DATASOURCE = "CATEGORY";

	/**
	 * Ids of the reference datasets ({@code services/reference-datasets}, {@code FrRepairabilityIndexProvider.ID},
	 * {@code FrDurabilityIndexProvider.ID}), which are also the datasource names of their values.
	 */
	public static final Set<String> REGISTRY_DATASETS = Set.of("fr-indice-reparabilite", "fr-indice-durabilite");

	private static final Map<SourceKind, String> DATASOURCE_BY_KIND = Map.of(SourceKind.EPREL, EPREL_DATASOURCE,
			SourceKind.ICECAT, ICECAT_DATASOURCE, SourceKind.WIKIDATA, WIKIDATA_DATASOURCE, SourceKind.TITLE_RULES,
			TITLE_RULES_DATASOURCE, SourceKind.COMPUTED, COMPUTED_DATASOURCE);

	private SourceClassResolver() {
	}

	/**
	 * @param datasourceName name of a contributing datasource, compared ignoring case
	 * @return its source class; {@link SourceKind#MERCHANT} for an unknown or missing name
	 */
	public static SourceClass resolve(String datasourceName) {
		if (datasourceName == null || datasourceName.isBlank()) {
			return SourceClass.of(SourceKind.MERCHANT);
		}
		String name = datasourceName.trim();
		for (String dataset : REGISTRY_DATASETS) {
			if (dataset.equalsIgnoreCase(name)) {
				return SourceClass.registry(dataset);
			}
		}
		for (Map.Entry<SourceKind, String> entry : DATASOURCE_BY_KIND.entrySet()) {
			if (entry.getValue().equalsIgnoreCase(name)) {
				return SourceClass.of(entry.getKey());
			}
		}
		return SourceClass.of(SourceKind.MERCHANT);
	}

	/**
	 * @param sourceClass a source class of a matrix
	 * @return the single datasource name the class stands for, or {@code null} when it groups several datasources
	 *         ({@code MERCHANT}, {@code TITLE_AI}, {@code MANUFACTURER}, {@code ANY})
	 */
	public static String datasourceName(SourceClass sourceClass) {
		if (sourceClass.kind() == SourceKind.REGISTRY) {
			return sourceClass.name();
		}
		return DATASOURCE_BY_KIND.get(sourceClass.kind());
	}
}
