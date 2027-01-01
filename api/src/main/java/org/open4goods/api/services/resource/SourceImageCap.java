package org.open4goods.api.services.resource;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.ResourceCompletionConfig;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceTag;
import org.open4goods.model.resource.ResourceType;

/**
 * Bounds the images one source keeps on a product (GOU-5019): a merchant whose image URLs change at each feed read
 * otherwise adds the same pictures again and again, each with its embedding.
 *
 * <p>Two steps share the same definition of "an image of this source":
 * <ul>
 *   <li>the completion ({@link #trim}) chooses which images stay, once their size and their group are known, and
 *       leaves exactly the cap;</li>
 *   <li>the ingestion ({@link #dropPending}) takes no new image for a source that already holds the cap in analysed
 *       images. A URL left out by the completion is therefore neither added back, downloaded nor analysed again, and
 *       no list of the URLs left out is stored. Exception: when a later completion evicts an image of the source, as a
 *       duplicate file for instance, a slot is free, and the next fragment enters whole before being sorted again.</li>
 * </ul>
 *
 * <p>Resources without source, and those known to be a document or a video, are never counted nor removed: by their
 * type once downloaded, before that by the tag their source gave them or the extension of their URL. A document that
 * has neither is taken for an image until its download, so a full source does not bring it in. No file is deleted from
 * the disk.
 */
public final class SourceImageCap {

	/** URL endings that are not images: the type of a resource is unknown until it is downloaded. */
	private static final Set<String> OTHER_EXTENSIONS = Set.of("pdf", "mp4", "mpeg", "mpg", "ogg", "ogv", "webm", "mov",
			"avi", "wmv", "3gp", "3g2", "html", "htm");

	/** Tags of the resources declared as documents, whatever their format. */
	private static final Set<ResourceTag> DOCUMENT_TAGS = Set.of(ResourceTag.MANUAL, ResourceTag.LEAFLET,
			ResourceTag.PRODUCT_SHEET, ResourceTag.INFORMATION_SHEET, ResourceTag.REPAIRABILITY_SHEET,
			ResourceTag.ENERGY_LABEL);

	/** The largest image first, then the most recently analysed; the URL makes the order total. */
	private static final Comparator<Resource> LARGEST_THEN_NEWEST = Comparator.comparingLong(SourceImageCap::pixels)
			.thenComparingLong(r -> r.getTimeStamp() == null ? 0L : r.getTimeStamp()).reversed()
			.thenComparing(Resource::getUrl);

	private final int max;

	/**
	 * @param max images kept per product and per source, at least 1
	 */
	public SourceImageCap(int max) {
		if (max < 1) {
			throw new IllegalArgumentException("The image cap per source must be at least 1, got " + max);
		}
		this.max = max;
	}

	/**
	 * @param properties API configuration
	 * @return the configured cap, or the default one when there is no resource completion configuration
	 */
	public static SourceImageCap from(ApiProperties properties) {
		return new SourceImageCap(Optional.ofNullable(properties.getResourceCompletionConfig())
				.orElseGet(ResourceCompletionConfig::new).getMaxImagesPerSource());
	}

	/** @return true when a source holds more analysed images than the cap */
	public boolean isExceeded(Product product) {
		return analysedBySource(product).values().stream().anyMatch(images -> images.size() > max);
	}

	/** @return true when a source holds the cap or more in analysed images: it takes no new image */
	public boolean isReached(Product product) {
		return !fullSources(product).isEmpty();
	}

	/**
	 * Tells whether the source of an image declares it as the main one. The completions of Icecat and Wikidata write
	 * {@code PRIMARY} in the tags, those of Amazon and of the URL templates in the hard tags.
	 *
	 * @param image image to inspect
	 * @return true when one of the two fields holds {@code PRIMARY}
	 */
	public static boolean isDeclaredPrimary(Resource image) {
		return hasTag(image, ResourceTag.PRIMARY);
	}

	/**
	 * Removes the images waiting for their first download that belong to a source already full of analysed images. An
	 * image declared {@code PRIMARY} still enters while the source holds none, and {@link #trim} then goes back to the
	 * cap. Not beyond: a source that marks all its images, or changes the URL of its main one at each read, would have
	 * some of them analysed then left out at each pass.
	 *
	 * @return number of images removed
	 */
	public int dropPending(Product product) {
		Set<String> full = fullSources(product);
		if (full.isEmpty()) {
			return 0;
		}
		Set<String> withPrimary = product.getResources().stream()
				.filter(r -> isAnalysedImage(r) && isDeclaredPrimary(r))
				.map(Resource::getDatasourceName).collect(Collectors.toSet());
		return removeAll(product, r -> isPendingImage(r) && full.contains(r.getDatasourceName())
				&& (!isDeclaredPrimary(r) || withPrimary.contains(r.getDatasourceName())));
	}

	/**
	 * Bounds the images never downloaded, for the products that no completion reads (without vertical or offer): above
	 * the cap, those the source no longer sends leave first. The images of the last fragment always stay: only the
	 * completion can choose between them. An image sent again under another address is still sent
	 * ({@link ImageIdentity}).
	 *
	 * @param source   source of the fragment just merged
	 * @param sentUrls URLs of this fragment
	 * @return number of images removed
	 */
	public int dropStalePending(Product product, String source, Set<String> sentUrls) {
		List<Resource> images = product.getResources().stream()
				.filter(r -> isAnalysedImage(r) || isPendingImage(r))
				.filter(r -> r.getDatasourceName().equals(source))
				.toList();
		if (images.size() <= max) {
			return 0;
		}
		Set<String> sentKeys = sentUrls.stream().map(ImageIdentity::key).collect(Collectors.toSet());
		Set<String> stale = images.stream()
				.filter(SourceImageCap::isPendingImage)
				.map(Resource::getUrl)
				.filter(url -> !sentKeys.contains(ImageIdentity.key(url)))
				.sorted()
				.limit(images.size() - max)
				.collect(Collectors.toSet());
		return stale.isEmpty() ? 0 : removeAll(product, r -> stale.contains(r.getUrl()));
	}

	/**
	 * Leaves at most the cap in analysed images to each source, the groups being already assigned. Kept first: the
	 * cover, the {@code PRIMARY} images and those of the URL templates, the best image of each group, then the others
	 * in the order of the groups (the main one first, so that it stays the main one).
	 *
	 * @param cover        image used as cover, may be null
	 * @param templateUrls URLs of the configured templates: one left out would be added back by each completion
	 * @return number of images removed
	 */
	public int trim(Product product, Resource cover, Collection<String> templateUrls) {
		Set<String> dropped = new HashSet<>();
		for (List<Resource> images : analysedBySource(product).values()) {
			if (images.size() > max) {
				ranked(images, cover, templateUrls).stream().skip(max).map(Resource::getUrl).forEach(dropped::add);
			}
		}
		return dropped.isEmpty() ? 0 : removeAll(product, r -> dropped.contains(r.getUrl()));
	}

	private static List<Resource> ranked(List<Resource> images, Resource cover, Collection<String> templateUrls) {
		record Candidate(Resource image, int precedence, int group, int rankInGroup) {
		}
		Map<Integer, Integer> seenByGroup = new HashMap<>();
		List<Candidate> candidates = new ArrayList<>();
		for (Resource image : images.stream().sorted(LARGEST_THEN_NEWEST).toList()) {
			int group = image.getGroup() == null ? Integer.MAX_VALUE : image.getGroup();
			int rankInGroup = seenByGroup.merge(group, 1, Integer::sum) - 1;
			int precedence;
			if (image.equals(cover)) {
				precedence = 0;
			} else if (isDeclaredPrimary(image) || templateUrls.contains(image.getUrl())) {
				precedence = 1;
			} else {
				precedence = rankInGroup == 0 ? 2 : 3;
			}
			candidates.add(new Candidate(image, precedence, group, rankInGroup));
		}
		return candidates.stream()
				.sorted(Comparator.comparingInt(Candidate::precedence).thenComparingInt(Candidate::group)
						.thenComparingInt(Candidate::rankInGroup))
				.map(Candidate::image)
				.toList();
	}

	private Set<String> fullSources(Product product) {
		return analysedBySource(product).entrySet().stream().filter(e -> e.getValue().size() >= max)
				.map(Map.Entry::getKey).collect(Collectors.toSet());
	}

	private static Map<String, List<Resource>> analysedBySource(Product product) {
		return product.getResources().stream().filter(SourceImageCap::isAnalysedImage)
				.collect(Collectors.groupingBy(Resource::getDatasourceName));
	}

	private static int removeAll(Product product, Predicate<Resource> condition) {
		int before = product.getResources().size();
		product.getResources().removeIf(condition);
		return before - product.getResources().size();
	}

	private static boolean isAnalysedImage(Resource resource) {
		return isCandidate(resource) && resource.getResourceType() == ResourceType.IMAGE;
	}

	private static boolean isPendingImage(Resource resource) {
		return isCandidate(resource) && !resource.isProcessed() && resource.getResourceType() == null
				&& !OTHER_EXTENSIONS.contains(extension(resource.getUrl()));
	}

	private static boolean isCandidate(Resource resource) {
		return !resource.isEvicted() && StringUtils.isNotBlank(resource.getDatasourceName())
				&& DOCUMENT_TAGS.stream().noneMatch(tag -> hasTag(resource, tag));
	}

	private static boolean hasTag(Resource resource, ResourceTag tag) {
		return resource.getHardTags() != null && resource.getHardTags().contains(tag)
				|| resource.getTags() != null && resource.getTags().contains(tag.name());
	}

	private static String extension(String url) {
		String path;
		try {
			path = URI.create(url).getPath();
		} catch (IllegalArgumentException e) {
			path = StringUtils.substringBefore(url, "?");
		}
		String name = StringUtils.substringAfterLast(StringUtils.defaultString(path), "/");
		return StringUtils.substringAfterLast(name, ".").toLowerCase(Locale.ROOT);
	}

	private static long pixels(Resource resource) {
		ImageInfo info = resource.getImageInfo();
		return info == null || info.getHeight() == null || info.getWidth() == null ? 0L
				: (long) info.getHeight() * info.getWidth();
	}
}
