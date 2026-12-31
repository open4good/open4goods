package org.open4goods.api.services.imagetext;

import java.io.File;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.open4goods.api.services.backfill.BackfillChange;
import org.open4goods.api.services.backfill.BackfillOperation;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.resource.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Sets {@code resources.imageInfo.addedText} on the images already in the index (GOU-4567), from their cached file. The
 * products are not aggregated again and no other field is written, so neither the cover nor the image groups can change
 * on the site. An image that already has a verdict is skipped: the run can be started again.
 */
public class AddedTextBackfillOperation implements BackfillOperation {

	private static final Logger logger = LoggerFactory.getLogger(AddedTextBackfillOperation.class);

	/** Name of the operation, in the endpoint and the status. */
	public static final String NAME = "image-text";

	/** Sets the verdicts of the images that have none yet, matched by cache key: the resources may have changed since. */
	static final String SCRIPT = "boolean changed = false; "
			+ "if (ctx._source.resources != null) { for (r in ctx._source.resources) { "
			+ "if (r.imageInfo != null && r.imageInfo.addedText == null && r.cacheKey != null "
			+ "&& params.verdicts.containsKey(r.cacheKey)) { "
			+ "r.imageInfo.addedText = params.verdicts[r.cacheKey]; changed = true; } } } "
			+ "if (!changed) { ctx.op = 'noop'; }";

	private static final int MAX_PARALLELISM = 8;

	private final AddedTextDetector detector;
	private final ResourceService resourceService;
	private final List<String> verticals;
	private final boolean dryRun;
	private final ThreadPoolExecutor executor;

	/**
	 * @param detector        detector of added text, enabled
	 * @param resourceService cached files
	 * @param verticals       verticals to scan
	 * @param dryRun          true to only count the images to analyse, without running the models
	 * @param parallelism     images analysed at the same time, 1 to 8
	 * @throws IllegalArgumentException when the detector is disabled, no vertical is given or the parallelism is out of
	 *                                  range
	 */
	public AddedTextBackfillOperation(AddedTextDetector detector, ResourceService resourceService,
			List<String> verticals, boolean dryRun, int parallelism) {
		if (!detector.isEnabled()) {
			throw new IllegalArgumentException("image-text.enabled is false");
		}
		if (verticals.isEmpty()) {
			throw new IllegalArgumentException("at least one vertical is required");
		}
		if (parallelism < 1 || parallelism > MAX_PARALLELISM) {
			throw new IllegalArgumentException("parallelism must be between 1 and " + MAX_PARALLELISM);
		}
		this.detector = detector;
		this.resourceService = resourceService;
		this.verticals = verticals.stream().sorted().toList();
		this.dryRun = dryRun;
		// Its threads end by themselves once idle: an operation has no end callback
		this.executor = new ThreadPoolExecutor(parallelism, parallelism, 10, TimeUnit.SECONDS,
				new LinkedBlockingQueue<>(), Thread.ofPlatform().daemon().name("image-text-", 0).factory());
		this.executor.allowCoreThreadTimeOut(true);
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public Query query() {
		return Query.of(q -> q.bool(b -> b
				.filter(f -> f.terms(t -> t.field("vertical")
						.terms(v -> v.value(verticals.stream().map(FieldValue::of).toList()))))
				.filter(f -> f.range(r -> r.number(n -> n.field("offersCount").gt(0d))))));
	}

	@Override
	public List<String> sourceFields() {
		return List.of("vertical", "resources.cacheKey", "resources.evicted", "resources.processed",
				"resources.resourceType", "resources.imageInfo.width", "resources.imageInfo.addedText");
	}

	@Override
	public Optional<BackfillChange> plan(String id, Map<String, Object> source) {
		if (!(source.get("vertical") instanceof String vertical)
				|| !(source.get("resources") instanceof Collection<?> resources)) {
			return Optional.empty();
		}
		List<String> cacheKeys = resources.stream().map(AddedTextBackfillOperation::cacheKeyToAnalyse)
				.filter(Objects::nonNull).distinct().toList();
		if (cacheKeys.isEmpty()) {
			return Optional.empty();
		}
		if (dryRun) {
			return Optional.of(new BackfillChange(SCRIPT, Map.of("verdicts", Map.of()), null,
					cacheKeys.stream().map(key -> "toAnalyse").toList()));
		}
		Map<String, CompletableFuture<Boolean>> running = new LinkedHashMap<>();
		cacheKeys.forEach(
				key -> running.put(key, CompletableFuture.supplyAsync(() -> verdict(id, key, vertical), executor)));
		Map<String, Boolean> verdicts = new LinkedHashMap<>();
		running.forEach((key, verdict) -> {
			Boolean value = verdict.join();
			if (value != null) {
				verdicts.put(key, value);
			}
		});
		if (verdicts.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new BackfillChange(SCRIPT, Map.of("verdicts", verdicts), null,
				verdicts.values().stream().map(v -> "addedText=" + v).toList()));
	}

	/** @return the cache key of an image without verdict, null for any other resource */
	private static String cacheKeyToAnalyse(Object resource) {
		if (!(resource instanceof Map<?, ?> r) || !(r.get("imageInfo") instanceof Map<?, ?> info)
				|| info.get("addedText") != null || Boolean.TRUE.equals(r.get("evicted"))
				|| !Boolean.TRUE.equals(r.get("processed")) || !"IMAGE".equals(r.get("resourceType"))) {
			return null;
		}
		return r.get("cacheKey") instanceof String key && !key.isBlank() ? key : null;
	}

	private Boolean verdict(String id, String cacheKey, String vertical) {
		try {
			Resource resource = new Resource();
			resource.setCacheKey(cacheKey);
			File file = resourceService.getCacheFile(resource);
			if (!file.isFile()) {
				return null;
			}
			Boolean verdict = detector.detect(file, vertical);
			if (verdict == null) {
				throw new IllegalStateException("image text models unavailable");
			}
			return verdict;
		} catch (IllegalStateException e) {
			// Models missing or api shutting down: the run fails on this page, a resumed run reads it again
			throw e;
		} catch (Exception e) {
			logger.warn("Cannot look for added text in image {} of {}: {}", cacheKey, id, e.getMessage());
			return null;
		}
	}

	/** Never restored: the verdicts are recomputable. The Google CSS input and the choice of a brand cover read them. */
	@Override
	public String restoreScript() {
		return null;
	}

	@Override
	public Map<String, Object> parameters() {
		return Map.of("verticals", verticals);
	}
}
