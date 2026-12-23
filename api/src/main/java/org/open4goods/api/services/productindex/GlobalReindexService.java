package org.open4goods.api.services.productindex;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;

import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.stereotype.Service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.mapping.DynamicMapping;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.mget.MultiGetResponseItem;
import co.elastic.clients.elasticsearch.core.search.Hit;

/**
 * Clean reindex of the global products index (ADR 0026, section 6, lot 6), run by Ops with
 * docs/operations/product-index-reindex.md.
 * <ul>
 * <li>At api startup, with {@value ProductIndexWriter#REINDEX_TARGET_PROPERTY} set, creates the new global index with
 * {@code product-settings.json} and the lean mapping, the alias {@value ProductIndexWriter#NEXT_GLOBAL_ALIAS} over it,
 * which the {@link ProductIndexWriter} writes too, and {@value ProductIndexWriter#REPLAY_INDEX}, where it records the
 * ids to replay after the copy. A new index created by an earlier startup is given the lean mapping again, so that a
 * field added by a release since (GOU-4802, {@code price.offerFeedKeys}) does not make its {@code strict} mapping
 * refuse every double write and stop the copy.</li>
 * <li>After the copy, {@link #replay()} copies each recorded id again from the global index, or deletes it from the
 * new one when the global index no longer holds it.</li>
 * </ul>
 * The lean mapping does not index the scores nor the indexed attributes: the searches on them need the index of each
 * vertical. While a configured vertical is missing from {@value ProductIndexWriter#VERTICAL_INDEXES_PROPERTY}, the
 * startup logs an ERROR naming it and creates nothing (GOU-4938).
 * <p>
 * The lean mapping is {@code product-mappings.json} overlaid with {@code product-mappings-lean.json}: {@code scores},
 * {@code attributes.indexed} and the legacy root objects of the production index are {@code enabled: false}.
 */
@Service
public class GlobalReindexService implements SmartInitializingSingleton {

	/** Ids replayed per page */
	static final int PAGE_SIZE = 200;

	private static final Logger LOGGER = LoggerFactory.getLogger(GlobalReindexService.class);

	private final ElasticsearchOperations operations;

	private final ElasticsearchClient client;

	/** Concrete name of the new global index, blank: no reindex */
	private final String target;

	/** {@code index.codec} of the new global index, blank: the default */
	private final String codec;

	/** Verticals written to their own index */
	private final List<String> verticalIndexes;

	private final VerticalsConfigService verticalsConfigService;

	private final AtomicBoolean replaying = new AtomicBoolean();

	/**
	 * Counts of a replay.
	 *
	 * @param copied ids copied again from the global index
	 * @param deleted ids deleted from the new global index
	 * @param kept records written again meanwhile, replayed by the next page
	 */
	public record Replay(int copied, int deleted, int kept) {
	}

	public GlobalReindexService(ElasticsearchOperations operations, ElasticsearchClient client,
			@Value("${" + ProductIndexWriter.REINDEX_TARGET_PROPERTY + ":}") String target,
			@Value("${product-index.reindex-codec:}") String codec,
			@Value("${" + ProductIndexWriter.VERTICAL_INDEXES_PROPERTY + ":}") List<String> verticalIndexes,
			VerticalsConfigService verticalsConfigService) {
		this.operations = operations;
		this.client = client;
		this.target = target;
		this.codec = codec;
		this.verticalIndexes = verticalIndexes;
		this.verticalsConfigService = verticalsConfigService;
	}

	/**
	 * Runs {@link #createTarget()} once every singleton is created, before the web server starts and before the
	 * {@code @Scheduled} tasks are registered (on {@code ContextRefreshedEvent}): no product is written before the new
	 * index has its mapping and its alias (GOU-4802). An {@code ApplicationRunner} runs after the web server has
	 * started, when a pushed fragment or a batch triggered by hand can already write.
	 */
	@Override
	public void afterSingletonsInstantiated() {
		if (!target.isBlank()) {
			createTarget();
		}
	}

	/**
	 * @param mapping {@code product-mappings.json}
	 * @return the lean global mapping
	 */
	public static Document leanMapping(Document mapping) {
		try {
			String overlay = new ClassPathResource("product-mappings-lean.json").getContentAsString(StandardCharsets.UTF_8);
			merge(mapping, Document.parse(overlay));
			return mapping;
		} catch (IOException e) {
			throw new UncheckedIOException("product-mappings-lean.json not read", e);
		}
	}

	/** A map of the overlay with a {@code type} replaces the base definition; another map is merged into it. */
	@SuppressWarnings("unchecked")
	private static void merge(Map<String, Object> base, Map<String, Object> overlay) {
		overlay.forEach((key, value) -> {
			if (value instanceof Map<?, ?> child && !child.containsKey("type") && base.get(key) instanceof Map<?, ?> into) {
				merge((Map<String, Object>) into, (Map<String, Object>) child);
			} else {
				base.put(key, value);
			}
		});
	}

	/**
	 * @param mapping the mapping of a concrete index
	 * @return true when it is lean: {@code scores} is not enabled
	 */
	public static boolean isLean(Map<String, Object> mapping) {
		return mapping.get("properties") instanceof Map<?, ?> properties
				&& properties.get("scores") instanceof Map<?, ?> scores && Boolean.FALSE.equals(scores.get("enabled"));
	}

	/**
	 * @param verticalIndexes verticals written to their own index
	 * @param verticals the configured verticals
	 * @return the configured verticals without an index of their own, sorted
	 */
	public static Set<String> verticalsWithoutIndex(Collection<String> verticalIndexes, Collection<String> verticals) {
		Set<String> missing = new TreeSet<>(verticals);
		missing.removeAll(verticalIndexes);
		return missing;
	}

	/**
	 * Creates the new global index, its alias and the replay index, each when absent; a failure is logged. A new index
	 * that exists already is given the lean mapping again ({@link #putLeanMapping}). Does nothing but log an ERROR
	 * while a configured vertical has no index of its own, or when no vertical is configured.
	 */
	public void createTarget() {
		List<String> verticals = verticalsConfigService.getConfigsWithoutDefault().stream().map(VerticalConfig::getId)
				.toList();
		Set<String> missing = verticalsWithoutIndex(verticalIndexes, verticals);
		if (verticals.isEmpty() || !missing.isEmpty()) {
			LOGGER.error("Clean reindex refused: verticals {} of the {} configured are missing from {}, their filters and"
					+ " sorts on scores would break on the lean index {}. Nothing created nor changed; complete the list"
					+ " or remove {}, then restart the api (docs/operations/product-index-reindex.md)", missing,
					verticals.size(), ProductIndexWriter.VERTICAL_INDEXES_PROPERTY, target,
					ProductIndexWriter.REINDEX_TARGET_PROPERTY);
			return;
		}
		IndexOperations products = operations.indexOps(Product.class);
		try {
			if (client.indices().exists(r -> r.index(target)).value()) {
				putLeanMapping(products);
			} else {
				Settings settings = products.createSettings();
				if (!codec.isBlank()) {
					settings.put("index.codec", codec);
				}
				Document mapping = leanMapping(products.createMapping());
				client.indices().create(r -> r.index(target)
						.settings(s -> s.withJson(new StringReader(settings.toJson())))
						.mappings(m -> m.withJson(new StringReader(mapping.toJson()))));
				LOGGER.info("Clean reindex: index {} created with the lean mapping", target);
			}
			if (!client.indices().existsAlias(r -> r.name(ProductIndexWriter.NEXT_GLOBAL_ALIAS)).value()) {
				client.indices().putAlias(r -> r.index(target).name(ProductIndexWriter.NEXT_GLOBAL_ALIAS));
			}
			if (!client.indices().exists(r -> r.index(ProductIndexWriter.REPLAY_INDEX)).value()) {
				client.indices().create(r -> r.index(ProductIndexWriter.REPLAY_INDEX)
						.settings(s -> s.numberOfShards("1").numberOfReplicas("0"))
						.mappings(m -> m.dynamic(DynamicMapping.Strict)
								.properties("at", p -> p.date(d -> d.format("epoch_millis")))));
			}
			LOGGER.warn("Clean reindex: product writes go to {} too ({}), alias {} on {}", target,
					ProductIndexWriter.REINDEX_TARGET_PROPERTY, ProductIndexWriter.NEXT_GLOBAL_ALIAS,
					client.indices().getAlias(r -> r.name(ProductIndexWriter.NEXT_GLOBAL_ALIAS)).aliases().keySet());
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Clean reindex: index {} or alias {} not created, writes to it are refused (require_alias)",
					target, ProductIndexWriter.NEXT_GLOBAL_ALIAS, e);
		}
	}

	/**
	 * Puts the lean mapping on the new index that exists already, as {@code ProductIndexMappingRunner} does on a lean
	 * global index: a field added to {@code product-mappings.json} since its creation is added, the others are
	 * unchanged. A new index that is not lean is left as is. A failure is logged and the alias is still put.
	 */
	private void putLeanMapping(IndexOperations products) {
		try {
			IndexOperations existing = operations.indexOps(IndexCoordinates.of(target));
			if (!isLean(existing.getMapping())) {
				LOGGER.warn("Clean reindex: index {} exists but is not lean, its mapping is left as is: add the new"
						+ " fields of this release by hand", target);
				return;
			}
			if (!existing.putMapping(leanMapping(products.createMapping()))) {
				throw new IllegalStateException("put mapping not acknowledged");
			}
			LOGGER.info("Clean reindex: lean mapping put on the existing index {}", target);
		} catch (RuntimeException e) {
			LOGGER.error("Clean reindex: lean mapping not put on the existing index {}: products carrying a field it"
					+ " does not map are refused there; put it by hand (docs/operations/product-index-reindex.md)",
					target, e);
		}
	}

	/**
	 * Starts {@link #replay()} in the background.
	 *
	 * @return false when no reindex is configured or a replay is running
	 */
	public boolean startReplay() {
		if (target.isBlank() || !replaying.compareAndSet(false, true)) {
			return false;
		}
		Thread.ofVirtual().name("product-index-replay").start(() -> {
			try {
				replay();
			} catch (IOException | RuntimeException e) {
				LOGGER.error("Clean reindex: replay failed, the remaining ids stay in {}: run it again",
						ProductIndexWriter.REPLAY_INDEX, e);
			} finally {
				replaying.set(false);
			}
		});
		return true;
	}

	/**
	 * Replays every id of {@value ProductIndexWriter#REPLAY_INDEX} on {@value ProductIndexWriter#NEXT_GLOBAL_ALIAS},
	 * {@value #PAGE_SIZE} per page: the product of the global index replaces the copied one, or the copied one is
	 * deleted when the global index no longer holds it. A record is deleted only when unchanged since it was read
	 * ({@code if_seq_no}), so an id recorded again meanwhile is replayed again. Runs before the switch of the alias.
	 *
	 * @return the counts, also logged
	 * @throws IOException when Elasticsearch cannot be reached; the remaining ids stay recorded
	 */
	@SuppressWarnings("rawtypes")
	public Replay replay() throws IOException {
		String global = operations.getIndexCoordinatesFor(Product.class).getIndexName();
		String next = ProductIndexWriter.NEXT_GLOBAL_ALIAS;
		if (!client.indices().existsAlias(r -> r.name(next)).value()) {
			// A delete would create an index named after the alias
			throw new IllegalStateException("alias " + next + " absent: nothing to replay to");
		}
		int copied = 0;
		int deleted = 0;
		int kept = 0;
		while (true) {
			client.indices().refresh(r -> r.index(ProductIndexWriter.REPLAY_INDEX));
			List<Hit<Map>> records = client.search(s -> s.index(ProductIndexWriter.REPLAY_INDEX).size(PAGE_SIZE)
					.seqNoPrimaryTerm(true).source(src -> src.fetch(false)), Map.class).hits().hits();
			if (records.isEmpty()) {
				break;
			}
			List<String> ids = records.stream().map(Hit::id).toList();
			List<BulkOperation> replays = new ArrayList<>();
			for (MultiGetResponseItem<Map> item : client.mget(m -> m.index(global).ids(ids), Map.class).docs()) {
				if (item.isFailure()) {
					throw new IllegalStateException("product " + item.failure().id() + " not read from " + global + ": "
							+ item.failure().error().reason());
				}
				String id = item.result().id();
				if (item.result().found()) {
					Map source = item.result().source();
					replays.add(BulkOperation.of(b -> b.index(i -> i.index(next).id(id).document(source).requireAlias(true))));
					copied++;
				} else {
					replays.add(BulkOperation.of(b -> b.delete(d -> d.index(next).id(id))));
					deleted++;
				}
			}
			requireNoError(client.bulk(b -> b.operations(replays)), next);
			List<BulkOperation> done = records.stream().map(r -> BulkOperation.of(b -> b.delete(d -> d
					.index(ProductIndexWriter.REPLAY_INDEX).id(r.id()).ifSeqNo(r.seqNo()).ifPrimaryTerm(r.primaryTerm()))))
					.toList();
			for (BulkResponseItem item : client.bulk(b -> b.operations(done)).items()) {
				if (item.status() == 409) {
					kept++;
				} else if (item.error() != null) {
					throw new IllegalStateException("record " + item.id() + " not deleted: " + item.error().reason());
				}
			}
		}
		Replay replay = new Replay(copied, deleted, kept);
		LOGGER.info("Clean reindex: replay done from {} to {}: {} copied again, {} deleted, {} recorded again meanwhile",
				global, next, copied, deleted, kept);
		return replay;
	}

	private static void requireNoError(BulkResponse response, String index) {
		if (response.errors()) {
			throw new IllegalStateException("replay refused by " + index + ": " + response.items().stream()
					.filter(i -> i.error() != null).map(i -> i.id() + " " + i.error().reason()).limit(10).toList());
		}
	}
}
