package org.open4goods.services.productrepository.impactscore;

import java.util.List;
import java.util.Optional;

import org.open4goods.model.impactscore.ImpactScoreHistory;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;

/**
 * Elasticsearch storage of the {@link ImpactScoreHistory} of the products (index
 * {@value ImpactScoreHistory#INDEX_NAME}, one document per GTIN). Written by the api, read by front-api. The index is
 * derived from the daily files of the ImpactScore history and can be dropped at any time.
 */
public class ImpactScoreHistoryRepository {

	/** Documents per bulk request: a few MB at most after years of weekly points. */
	private static final int BULK_SIZE = 500;

	private final ElasticsearchOperations operations;

	public ImpactScoreHistoryRepository(ElasticsearchOperations operations) {
		this.operations = operations;
	}

	/**
	 * Stores histories, creating the index on first use and replacing the documents of the same GTIN.
	 *
	 * @param histories the histories
	 */
	public void saveAll(List<ImpactScoreHistory> histories) {
		if (histories.isEmpty()) {
			return;
		}
		IndexOperations index = operations.indexOps(ImpactScoreHistory.class);
		if (!index.exists()) {
			index.createWithMapping();
		}
		for (int from = 0; from < histories.size(); from += BULK_SIZE) {
			operations.save(histories.subList(from, Math.min(from + BULK_SIZE, histories.size())));
		}
		index.refresh();
	}

	/** Drops the index and all its documents, before a full rebuild. */
	public void deleteAll() {
		IndexOperations index = operations.indexOps(ImpactScoreHistory.class);
		if (index.exists()) {
			index.delete();
		}
	}

	/**
	 * History of a product.
	 *
	 * @param gtin barcode of the product
	 * @return the history, empty when the product was never rated or the index does not exist yet
	 */
	public Optional<ImpactScoreHistory> findByGtin(long gtin) {
		if (!operations.indexOps(ImpactScoreHistory.class).exists()) {
			return Optional.empty();
		}
		return Optional.ofNullable(operations.get(Long.toString(gtin), ImpactScoreHistory.class));
	}
}
