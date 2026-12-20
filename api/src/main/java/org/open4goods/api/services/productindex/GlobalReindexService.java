package org.open4goods.api.services.productindex;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.stereotype.Service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.mapping.DynamicMapping;

/**
 * Clean reindex of the global products index (ADR 0026, section 6, lot 6b), run by Ops.
 * <ul>
 * <li>At api startup, with {@value ProductIndexWriter#REINDEX_TARGET_PROPERTY} set, creates the new global index with
 * {@code product-settings.json} and the lean mapping, the alias {@value ProductIndexWriter#NEXT_GLOBAL_ALIAS} over it,
 * which the {@link ProductIndexWriter} writes too, and {@value ProductIndexWriter#REPLAY_INDEX}, where it records the
 * ids to replay after the copy.</li>
 * </ul>
 * The lean mapping is {@code product-mappings.json} overlaid with {@code product-mappings-lean.json}: {@code scores},
 * {@code attributes.indexed} and the legacy root objects of the production index are {@code enabled: false}.
 */
@Service
public class GlobalReindexService implements ApplicationRunner {

	private static final Logger LOGGER = LoggerFactory.getLogger(GlobalReindexService.class);

	private final ElasticsearchOperations operations;

	private final ElasticsearchClient client;

	/** Concrete name of the new global index, blank: no reindex */
	private final String target;

	/** {@code index.codec} of the new global index, blank: the default */
	private final String codec;

	public GlobalReindexService(ElasticsearchOperations operations, ElasticsearchClient client,
			@Value("${" + ProductIndexWriter.REINDEX_TARGET_PROPERTY + ":}") String target,
			@Value("${product-index.reindex-codec:}") String codec) {
		this.operations = operations;
		this.client = client;
		this.target = target;
		this.codec = codec;
	}

	@Override
	public void run(ApplicationArguments args) {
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

	/** Creates the new global index, its alias and the replay index, each when absent; a failure is logged. */
	public void createTarget() {
		IndexOperations products = operations.indexOps(Product.class);
		try {
			if (!client.indices().exists(r -> r.index(target)).value()) {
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
}
