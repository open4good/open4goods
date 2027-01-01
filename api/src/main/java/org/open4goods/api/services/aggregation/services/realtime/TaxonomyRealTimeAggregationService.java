package org.open4goods.api.services.aggregation.services.realtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;

/**
 * Maps incoming product categories to a vertical.
 *
 * <p>The vertical association is a deterministic function of the product's
 * accumulated categories and offer names: it is resolved through
 * {@link VerticalsConfigService#getVerticalForProduct(Map, java.util.Collection, String)},
 * by a vote between datasources when {@code categoryVoteEnabled} is on (GOU-2256),
 * then by a majority of the offer names against the vertical (GOU-3313). Keeping it
 * stable matters for SEO — an unstable vertical changes the canonical product URL
 * and triggers 301 redirects. The product EPREL group never assigns a vertical,
 * but it protects a vertical it confirms from category noise (GOU-1700).
 *
 * <p>Processing steps ({@link #onProduct(Product, VerticalConfig)}):
 * <ol>
 *   <li>Refresh the product's flat {@code datasourceCategories} set from its
 *       {@code categoriesByDatasources} map.</li>
 *   <li>Resolve the best-matching vertical from those categories, and drop it
 *       when most offer names match its {@code excludingPatternsFromTitles}, or
 *       when it requires its Icecat category and Icecat files the product in
 *       another one ({@code externalIds.icecatCategoryId}, GOU-3919).</li>
 *   <li>When a vertical matches, set it and propagate its Google taxonomy ID.</li>
 *   <li>Otherwise keep the current vertical when the product EPREL registration
 *       confirms it (group, appliance type, compartments: GOU-3538, GOU-3569),
 *       also against an {@code unclassifiedProductsOnly} vertical, or in such a
 *       vertical unless EPREL files it in the other one (GOU-5623),
 *       and clear both in every other case. Generated names are left
 *       untouched — the URL slug is (re)generated downstream by
 *       {@code NamesAggregationService}.</li>
 *   <li>Set the product {@code nature} (accessory, spare part) from its
 *       categories when it has no vertical, clear it otherwise (GOU-2233).</li>
 * </ol>
 *
 * <p>The {@link #onDataFragment(DataFragment, Product, VerticalConfig)} hook stores
 * the incoming fragment's category in {@code categoriesByDatasources} and then
 * delegates to {@link #onProduct}.
 */
public class TaxonomyRealTimeAggregationService extends AbstractAggregationService {

	private final VerticalsConfigService verticalService;

	/**
	 * @param logger          dedicated aggregation logger
	 * @param verticalService service providing vertical-to-category mappings
	 */
	public TaxonomyRealTimeAggregationService(final Logger logger, final VerticalsConfigService verticalService) {
		super(logger);
		this.verticalService = verticalService;
	}

	/**
	 * Registers the fragment's category for its datasource, then delegates to
	 * {@link #onProduct(Product, VerticalConfig)}.
	 */
	@Override
	public void onDataFragment(final DataFragment input, final Product output,
			final VerticalConfig vConf) throws AggregationSkipException {

		String category = input.getCategory();
		if (!StringUtils.isEmpty(category)) {
			Map<String, String> categoriesByDatasources = output.getCategoriesByDatasources();
			if (categoriesByDatasources == null) {
				categoriesByDatasources = new HashMap<>();
				output.setCategoriesByDatasources(categoriesByDatasources);
			}
			categoriesByDatasources.put(input.getDatasourceConfigName(), category);
		}

		onProduct(output, vConf);
	}

	/**
	 * Resolves or clears the product's vertical based on its accumulated
	 * categories.
	 *
	 * <p>The vertical is set when {@link VerticalsConfigService#getVerticalForProduct(Map, java.util.Collection, String)}
	 * returns a match, and cleared only when it does not (no categories, no matching
	 * category, or an excluding token; with the vote, no vertical with more votes for
	 * than against, or an EPREL group that belongs to a vertical no category matches;
	 * more than half of the distinct offer names matching an excluding title pattern,
	 * GOU-3313). The offer names read are those accumulated on the product (the most
	 * recent ones are kept): a single new title cannot flip the majority, so a
	 * correctly-categorized product keeps a stable vertical (and therefore a stable
	 * URL) across re-aggregations. In {@link #onDataFragment} the title of the
	 * incoming fragment is added after this service runs, so it counts from the next
	 * aggregation.
	 *
	 * <p>A product whose EPREL group belongs to its current vertical keeps it: an
	 * excluding token found in another datasource category (a marketplace row
	 * categorised as a shoe-care accessory) or a feed category that no longer
	 * matches cannot clear it (GOU-1700).
	 *
	 * <p>Once the vertical is resolved, a product without vertical gets the nature
	 * read from its categories ({@link VerticalsConfigService#getNatureForCategories}),
	 * and a product with a vertical gets none. The nature is recomputed, and so
	 * cleared, on every call (GOU-2233).
	 */
	@Override
	public void onProduct(final Product data, final VerticalConfig vConf) throws AggregationSkipException {

		// Rebuild the flat category set from the per-datasource map
		data.getDatasourceCategories().clear();
		data.getDatasourceCategories().addAll(data.getCategoriesByDatasources().values());

		// Resolve the vertical deterministically from the accumulated categories and offer names
		String eprelGroup = data.getEprelDatas() == null ? null : data.getEprelDatas().getProductGroup();
		String eprelApplianceType = eprelApplianceType(data);
		List<String> eprelCompartmentTypes = eprelCompartmentTypes(data);
		Integer icecatCategoryId = data.getExternalIds() == null ? null : data.getExternalIds().getIcecatCategoryId();
		VerticalConfig vertical = verticalService.getVerticalForProduct(data.getCategoriesByDatasources(),
				data.getOfferNames(), eprelGroup, eprelApplianceType, eprelCompartmentTypes, icecatCategoryId);

		VerticalConfig current = verticalService.getConfigById(data.getVertical());
		boolean currentConfirmedByEprel = verticalService.isConfirmedByEprel(current, eprelGroup, eprelApplianceType,
				eprelCompartmentTypes) && !verticalService.isExcludedByIcecatCategory(current, icecatCategoryId);

		// Two verticals of one EPREL group (GOU-5623): a vertical for unclassified products does not take a product that
		// EPREL keeps in another one, and gives back its own only when EPREL files it there
		boolean keepsCurrent = vertical != null && currentConfirmedByEprel && !vertical.getId().equals(data.getVertical())
				&& (vertical.isUnclassifiedProductsOnly()
						|| current.isUnclassifiedProductsOnly() && !isFiledByEprel(data, vertical));
		if (vertical != null && !keepsCurrent) {
			if (data.getVertical() != null && !vertical.getId().equals(data.getVertical())) {
				dedicatedLogger.warn("Will erase existing vertical {} with {} for product {}",
						data.getVertical(), vertical.getId(), data.bestName());
			}
			data.setVertical(vertical.getId());
			data.setGoogleTaxonomyId(vertical.getGoogleTaxonomyId());
		} else if (currentConfirmedByEprel) {
			// EPREL confirms the current vertical: category noise must not remove it
			if (vertical == null) {
				dedicatedLogger.warn("Keeping vertical {} for product {}: no category matches it, but EPREL group {} does",
						data.getVertical(), data.getId(), eprelGroup);
			}
		} else {
			// No category matched a vertical: clear the association. Generated names
			// are left intact; NamesAggregationService regenerates the URL slug.
			data.setVertical(null);
			data.setGoogleTaxonomyId(null);
		}

		// Nature (accessory, spare part) only for a product left without vertical:
		// EPREL can keep a real appliance in its vertical while a marketplace
		// categorises it as an accessory (GOU-2233)
		data.setNature(data.getVertical() == null
				? verticalService.getNatureForCategories(data.getDatasourceCategories())
				: null);
	}

	/**
	 * Tells whether the EPREL record of a product, of the group of the vertical, names an EPREL category that the
	 * vertical admits ({@code excludedEprelCategories}): {@code TELEVISION} for tv, not {@code MONITOR}. A record
	 * without category says nothing (GOU-5623).
	 */
	@SuppressWarnings("deprecation")
	private boolean isFiledByEprel(final Product data, final VerticalConfig vertical) {
		return StringUtils.isNotBlank(data.getEprelDatas().getEprelCategory())
				&& verticalService.isConfirmedByEprel(vertical, data.getEprelDatas().getProductGroup(),
						eprelApplianceType(data), eprelCompartmentTypes(data))
				&& (vertical.getImpactScoreConfig() == null || ExclusionRules.excludedEprelCategory(data.getEprelDatas(),
						vertical.getImpactScoreConfig()) == null);
	}

	/**
	 * @param data the product
	 * @return the EPREL appliance type of the product ({@code COMBI},
	 *         {@code ONE_COMPARTMENT}...), else its device type ({@code TABLET},
	 *         {@code SMARTPHONE}, GOU-5916): no EPREL group has both. Null without
	 *         EPREL data or type
	 */
	static String eprelApplianceType(final Product data) {
		if (data.getEprelDatas() == null) {
			return null;
		}
		String applianceType = textAttribute(data.getEprelDatas(), "applianceType");
		return applianceType != null ? applianceType : eprelDeviceType(data.getEprelDatas());
	}

	/** The EPREL device type, in the group shared by the phones and the tablets, or null. */
	static String eprelDeviceType(final EprelProduct eprel) {
		return textAttribute(eprel, "deviceType");
	}

	private static String textAttribute(final EprelProduct eprel, final String key) {
		Object value = eprel.getCategorySpecificAttributes() == null ? null
				: eprel.getCategorySpecificAttributes().get(key);
		return value == null ? null : StringUtils.trimToNull(value.toString());
	}

	/**
	 * @param data the product
	 * @return the EPREL compartment types of the product
	 *         ({@code compartments[].compartmentType}: {@code WINE_STORAGE},
	 *         {@code PANTRY}...), plus {@code WINE_STORAGE} when
	 *         {@code wineStorageAppliance} is true: such an appliance only has wine
	 *         storage compartments (regulation (EU) 2019/2016). Null without EPREL
	 *         data or compartment type (GOU-3569)
	 */
	static List<String> eprelCompartmentTypes(final Product data) {
		if (data.getEprelDatas() == null || data.getEprelDatas().getCategorySpecificAttributes() == null) {
			return null;
		}
		Map<String, Object> attributes = data.getEprelDatas().getCategorySpecificAttributes();
		List<String> types = new ArrayList<>();
		if (attributes.get("compartments") instanceof Collection<?> compartments) {
			for (Object compartment : compartments) {
				if (compartment instanceof Map<?, ?> map && map.get("compartmentType") != null) {
					String type = StringUtils.trimToNull(map.get("compartmentType").toString());
					if (type != null) {
						types.add(type);
					}
				}
			}
		}
		Object wineStorage = attributes.get("wineStorageAppliance");
		if (wineStorage != null && Boolean.parseBoolean(wineStorage.toString().trim())) {
			types.add("WINE_STORAGE");
		}
		return types.isEmpty() ? null : types;
	}

}
