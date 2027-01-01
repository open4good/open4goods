package org.open4goods.model.product;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.SameProductProof.Words;

/**
 * Tells whether a page sells a bundle: the appliance of the vertical together with another one (GOU-5910). The titles
 * are read as the same product proof reads them ({@link SameProductProof#readTitle}).
 */
public final class ProductBundles {

	private ProductBundles() {
	}

	/**
	 * Whether strictly more than half of the distinct offer titles of a page sell a bundle. Titles that differ only by
	 * case, accents or spaces count once, as for the titles that take a page out of a vertical. A title sells a bundle when it names another appliance, or when a
	 * {@code +} or {@code ET} adds another model right after the model of the page, as the product or its EPREL record
	 * gives it: the product one may hold the whole title ({@code FOUR ÉLECTRIQUE EH 6326 W+KCT 6705 I}).
	 *
	 * @param product the page
	 * @param terms   words that name another appliance in a title of the vertical; empty or {@code null}: no bundle
	 * @return {@code true} for a bundle
	 */
	public static boolean isBundle(Product product, Collection<String> terms) {
		if (terms == null || terms.isEmpty() || product.getOfferNames() == null) {
			return false;
		}
		List<List<String>> words = terms.stream().filter(StringUtils::isNotBlank).map(term -> Words.of(term).words())
				.filter(term -> !term.isEmpty()).toList();
		List<String> models = Stream
				.of(product.model(), product.getEprelDatas() == null ? null : product.getEprelDatas().getModelIdentifier())
				.filter(Objects::nonNull).map(model -> Words.of(model).kept()).distinct().toList();
		Map<String, Boolean> titles = new HashMap<>();
		for (String title : product.getOfferNames()) {
			if (StringUtils.isBlank(title)) {
				continue;
			}
			titles.computeIfAbsent(IdHelper.getCategoryName(title),
					key -> SameProductProof.readTitle(title, null, words).bundle()
							|| models.stream().anyMatch(model -> SameProductProof.readTitle(title, model, words).bundle()));
		}
		return 2 * titles.values().stream().filter(Boolean::booleanValue).count() > titles.size();
	}
}
