package org.open4goods.api.services.aggregation.services.realtime;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.resource.ImageIdentity;
import org.open4goods.api.services.resource.SourceImageCap;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;

/**
 * Consolidates media resources (images, PDFs, manuals, etc.) from incoming
 * {@link DataFragment}s into the product's resource set.
 *
 * <p>For each resource in the fragment:
 * <ul>
 *   <li>Sets the datasource name and computes a stable cache key.</li>
 *   <li>If a resource with the same URL already exists on the product, only its
 *       tags are updated (preserving previously fetched metadata). Same when the
 *       source sends an Awin image again under another {@code feedId}: the address
 *       in place stays ({@link ImageIdentity}).</li>
 *   <li>Otherwise the resource is added to the product.</li>
 * </ul>
 *
 * <p>The {@link #onProduct(Product, VerticalConfig)} hook removes any Icecat
 * resources that require authentication and therefore cannot be served anonymously,
 * the copies of an Awin image already in place under several {@code feedId},
 * and the new images of a source that already holds its maximum ({@link SourceImageCap}).
 */
public class MediaAggregationService extends AbstractAggregationService {

	private final SourceImageCap imageCap;

	/**
	 * @param logger   dedicated aggregation logger
	 * @param imageCap maximum number of images per product and per source
	 */
	public MediaAggregationService(final Logger logger, final SourceImageCap imageCap) {
		super(logger);
		this.imageCap = imageCap;
	}

	/**
	 * Merges the fragment's resources into the product, then removes protected
	 * Icecat URLs and the images above the cap of the source.
	 */
	@Override
	public void onDataFragment(final DataFragment input, final Product output,
			final VerticalConfig vConf) throws AggregationSkipException {

		// Before the search, so that the tags go to the copy that stays
		ImageIdentity.dropDuplicates(output);
		Map<String, Resource> sameSource = ImageIdentity.byKey(output, input.getDatasourceName());
		Map<String, Resource> existing = new HashMap<>();
		output.getResources().forEach(r -> existing.put(r.getUrl(), r));

		for (final Resource r : input.getResources()) {
			r.setDatasourceName(input.getDatasourceName());
			r.setCacheKey(IdHelper.generateResourceId(r.getUrl()));

			Resource old = existing.getOrDefault(r.getUrl(), sameSource.get(ImageIdentity.key(r.getUrl())));
			if (old != null) {
				// A merchant that sends an image of the brand keeps it once the brand is disabled (GOU-5536)
				if (Product.MANUFACTURER_DATASOURCE.equals(old.getDatasourceName())) {
					old.setDatasourceName(r.getDatasourceName());
				}
				old.setTags(r.getTags());
				old.setHardTags(r.getHardTags());
			} else {
				output.getResources().add(r);
			}
		}

		onProduct(output, vConf);
		imageCap.dropStalePending(output, input.getDatasourceName(),
				input.getResources().stream().map(Resource::getUrl).collect(Collectors.toSet()));
	}

	/**
	 * Removes protected Icecat URLs that cannot be fetched anonymously, the copies of an Awin image, and the images
	 * not downloaded yet of a source that already holds its maximum.
	 */
	@Override
	public void onProduct(final Product data, final VerticalConfig vConf) throws AggregationSkipException {
		data.getResources().removeIf(r -> isProtectedIcecatUrl(r.getUrl()));
		int copies = ImageIdentity.dropDuplicates(data);
		if (copies > 0) {
			dedicatedLogger.info("{} copies of Awin images removed from product {}", copies, data.getId());
		}
		int dropped = imageCap.dropPending(data);
		if (dropped > 0) {
			dedicatedLogger.info("{} new images left out of product {}, their source holds its maximum", dropped,
					data.getId());
		}
	}

	/**
	 * Returns {@code true} when the URL points to an Icecat resource that requires
	 * an authenticated session ({@code ?access} query parameter).
	 */
	private boolean isProtectedIcecatUrl(final String url) {
		if (url == null) {
			return false;
		}
		boolean protectedLink = url.contains("icecat.biz") && url.contains("?access");
		if (protectedLink) {
			dedicatedLogger.info("Removing icecat protected url : {}", url);
		}
		return protectedLink;
	}

}
