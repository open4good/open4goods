package org.open4goods.api.services.resource;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceTag;
import org.open4goods.model.resource.ResourceType;

/**
 * Recognises an Awin image sent again under another address (GOU-5712): the {@code feedId} parameter of
 * {@code images2.productserve.com} changes between two reads of a feed, and Awin ignores it when it serves the file.
 *
 * <p>The address already on the product stays, never the newest one: the cache key, the public path of the image and
 * the cover all derive from it. {@code Resource.equals} still compares the whole address.
 */
public final class ImageIdentity {

	/** An address of the Awin image host: what comes before its parameters, then its parameters. */
	private static final Pattern AWIN_IMAGE = Pattern.compile("(https?://images2\\.productserve\\.com/?\\?)(.+)",
			Pattern.CASE_INSENSITIVE);

	private static final String FEED_ID = "feedId=";

	private ImageIdentity() {
	}

	/**
	 * Key shared by the addresses of one image.
	 *
	 * @param url address of a resource, may be null
	 * @return the address without its {@code feedId} for an Awin image, every other parameter kept in its order, the
	 *         signature {@code k} included; any other address unchanged
	 */
	public static String key(String url) {
		Matcher awin = AWIN_IMAGE.matcher(StringUtils.defaultString(url));
		if (!awin.matches()) {
			return url;
		}
		String others = Arrays.stream(awin.group(2).split("&")).filter(parameter -> !parameter.startsWith(FEED_ID))
				.collect(Collectors.joining("&"));
		// Nothing left to tell two images apart
		return others.isEmpty() ? url : awin.group(1) + others;
	}

	/**
	 * Images that a source holds, by key, to find the one it sends again under another address.
	 *
	 * @param product product to inspect, without duplicates ({@link #dropDuplicates})
	 * @param source  source of the images
	 * @return its resources by key, without those left out ({@code evicted})
	 */
	public static Map<String, Resource> byKey(Product product, String source) {
		return product.getResources().stream().filter(ImageIdentity::hasSource)
				.filter(r -> r.getDatasourceName().equals(source))
				.collect(Collectors.toMap(r -> key(r.getUrl()), Function.identity(), (first, second) -> first));
	}

	/**
	 * Leaves one image per key and per source. Kept first: the cover, an analysed image, one with an embedding, a
	 * {@code PRIMARY} one, then the oldest. An analysed image goes before a {@code PRIMARY} one never downloaded: no
	 * completion reads a product without vertical or offer, and {@link SourceImageCap#dropPending} may remove a pending
	 * image: both would be lost. An image without embedding would stay alone in its group: the clustering reads only the
	 * embedding, and an image already processed is not analysed again.
	 * The {@code PRIMARY} mark of a copy removed goes to the one that stays, in the same field: the election of the cover
	 * and the cap of the source read it. Resources without source or left out ({@code evicted}) are not touched, and no
	 * file is deleted.
	 *
	 * @param product product to clean
	 * @return number of images removed
	 */
	public static int dropDuplicates(Product product) {
		record SourceKey(String source, String key) {
		}
		// An address of another host is its own key, and the set holds it once
		Map<SourceKey, List<Resource>> images = product.getResources().stream().filter(ImageIdentity::hasSource)
				.collect(Collectors.groupingBy(r -> new SourceKey(r.getDatasourceName(), key(r.getUrl()))));
		Set<Resource> dropped = Collections.newSetFromMap(new IdentityHashMap<>());
		for (List<Resource> copies : images.values()) {
			if (copies.size() > 1) {
				List<Resource> ranked = copies.stream().sorted(keptFirst(product.getCoverImagePath())).toList();
				ranked.stream().skip(1).forEach(copy -> {
					keepPrimary(copy, ranked.getFirst());
					dropped.add(copy);
				});
			}
		}
		if (!dropped.isEmpty()) {
			product.getResources().removeIf(dropped::contains);
		}
		return dropped.size();
	}

	private static void keepPrimary(Resource removed, Resource kept) {
		if (removed.getHardTags() != null && removed.getHardTags().contains(ResourceTag.PRIMARY)) {
			kept.setHardTags(with(kept.getHardTags(), ResourceTag.PRIMARY));
		}
		if (removed.getTags() != null && removed.getTags().contains(ResourceTag.PRIMARY.name())) {
			kept.setTags(with(kept.getTags(), ResourceTag.PRIMARY.name()));
		}
	}

	private static <T> Set<T> with(Set<T> tags, T tag) {
		Set<T> result = tags == null ? new HashSet<>() : new HashSet<>(tags);
		result.add(tag);
		return result;
	}

	private static boolean hasSource(Resource resource) {
		return !resource.isEvicted() && StringUtils.isNotBlank(resource.getDatasourceName());
	}

	private static boolean hasEmbedding(Resource resource) {
		return resource.getImageInfo() != null && ArrayUtils.isNotEmpty(resource.getImageInfo().getEmbedding());
	}

	private static Comparator<Resource> keptFirst(String cover) {
		// The path of a resource never downloaded cannot be computed: its type is unknown
		return Comparator.comparing((Resource r) -> r.getResourceType() == null || !r.path().equals(cover))
				.thenComparing(r -> r.getResourceType() != ResourceType.IMAGE)
				.thenComparing(r -> !hasEmbedding(r))
				.thenComparing(r -> !SourceImageCap.isDeclaredPrimary(r))
				.thenComparing(r -> r.getTimeStamp() == null ? Long.MAX_VALUE : r.getTimeStamp())
				.thenComparing(Resource::getUrl);
	}
}
