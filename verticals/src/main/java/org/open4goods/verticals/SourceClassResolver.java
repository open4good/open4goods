package org.open4goods.verticals;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;

/**
 * Resolves the datasource name carried by a product attribute ({@code SourcedAttribute.dataSourcename}) to its
 * {@link SourceClass} (ADR 0024, section 3), and a source class back to the single datasource it stands for.
 * <p>
 * The reference datasets are those declared under {@code reference-datasets.<id>} (the ids are also the datasource
 * names of their values): the api builds its resolver from that configuration, so a dataset declared there resolves
 * to {@code REGISTRY:<id>} without changing this class. A name that is neither a reference dataset nor a known
 * datasource is a merchant feed or page (the datasource configurations name them after the merchant:
 * {@code amazon.fr}, {@code rakuten.com}). {@code TITLE_AI} has no datasource yet: no name resolves to it.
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

	/** The values read on the brand sites, whatever the brand (ADR 0028, section 5). */
	public static final String MANUFACTURER_DATASOURCE = Product.MANUFACTURER_DATASOURCE;

	private static final Map<SourceKind, String> DATASOURCE_BY_KIND = Map.of(SourceKind.EPREL, EPREL_DATASOURCE,
			SourceKind.ICECAT, ICECAT_DATASOURCE, SourceKind.WIKIDATA, WIKIDATA_DATASOURCE, SourceKind.TITLE_RULES,
			TITLE_RULES_DATASOURCE, SourceKind.COMPUTED, COMPUTED_DATASOURCE, SourceKind.MANUFACTURER,
			MANUFACTURER_DATASOURCE);

	private final Set<String> registryDatasets;

	/**
	 * @param registryDatasets ids of the declared reference datasets ({@code reference-datasets.<id>})
	 */
	public SourceClassResolver(Collection<String> registryDatasets) {
		this.registryDatasets = Set.copyOf(registryDatasets);
	}

	/**
	 * @return ids of the declared reference datasets
	 */
	public Set<String> registryDatasets() {
		return registryDatasets;
	}

	/**
	 * @param datasourceName name of a contributing datasource, compared ignoring case
	 * @return its source class; {@link SourceKind#MERCHANT} for an unknown or missing name
	 */
	public SourceClass resolve(String datasourceName) {
		if (datasourceName == null || datasourceName.isBlank()) {
			return SourceClass.of(SourceKind.MERCHANT);
		}
		String name = datasourceName.trim();
		for (String dataset : registryDatasets) {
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
	 * @param configs vertical configurations, whose compiled matrices may list {@code REGISTRY:<id>} sources
	 * @return the {@code REGISTRY:<id>} sources of these matrices whose dataset is not declared, sorted
	 */
	public Set<String> undeclaredRegistries(Collection<VerticalConfig> configs) {
		Set<String> undeclared = new TreeSet<>();
		for (VerticalConfig config : configs) {
			if (config == null || config.getAttributesConfig() == null) {
				continue;
			}
			for (AttributeConfig attribute : config.getAttributesConfig().getConfigs()) {
				if (attribute.getGovernance() == null) {
					continue;
				}
				for (SourceClass source : attribute.getGovernance().sources()) {
					if (source.kind() == SourceKind.REGISTRY && !registryDatasets.contains(source.name())) {
						undeclared.add(config.getId() + "." + attribute.getKey() + ": " + source);
					}
				}
			}
		}
		return undeclared;
	}

	/**
	 * @param sourceClass a source class of a matrix
	 * @return the single datasource name the class stands for, or {@code null} when it groups several datasources
	 *         ({@code MERCHANT}, {@code ANY}) or has none yet ({@code TITLE_AI})
	 */
	public static String datasourceName(SourceClass sourceClass) {
		if (sourceClass.kind() == SourceKind.REGISTRY) {
			return sourceClass.name();
		}
		return DATASOURCE_BY_KIND.get(sourceClass.kind());
	}

	/**
	 * Entry of a source class in a compiled {@code preferredSources}, one rank per class: its datasource name;
	 * {@link SourcableAttribute#OTHER_SOURCES} for {@code MERCHANT}, which every name not in the order resolves to;
	 * the class notation ({@code TITLE_AI}) for a class without datasource yet, which holds its rank until it has one.
	 *
	 * @param sourceClass a source class of a governed matrix, not {@code ANY}
	 * @return its entry in the compiled order
	 */
	public static String rankKey(SourceClass sourceClass) {
		String datasource = datasourceName(sourceClass);
		if (datasource != null) {
			return datasource;
		}
		return sourceClass.kind() == SourceKind.MERCHANT ? SourcableAttribute.OTHER_SOURCES : sourceClass.toString();
	}
}
