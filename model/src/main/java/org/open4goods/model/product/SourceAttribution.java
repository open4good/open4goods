package org.open4goods.model.product;

/**
 * The record of a reference source a product was enriched from (P0-5, GOU-3302): which record, where to read it and
 * how fresh it is. Held by {@link Product#getSourceAttributions()}, keyed by datasource name.
 * <p>
 * Only the reference projection writes it. The licence and the attribution text belong to the source
 * ({@code DataSourceProperties}), not to the record. Instants are epoch milliseconds, the convention of the product
 * document ({@code lastChange}, {@code impactScoreMeta.scoredAt}). A field the source does not publish stays
 * {@code null}: nothing is guessed.
 * </p>
 *
 * @param sourceRecordId  identifier of the record at the source (for example the GTIN or the line identifier of a
 *                        data.gouv.fr file)
 * @param recordUrl       public URL of the record, or of the dataset when the source has no page per record;
 *                        {@code null} when unknown
 * @param sourceUpdatedAt last update of the record as stated by the source, epoch milliseconds; {@code null} when the
 *                        source does not state it
 * @param retrievedAt     when Nudger read the record, epoch milliseconds
 * @param contentHash     hash of the projected content, used to skip unchanged records
 * @param scope           what the record describes: this product ({@link Scope#SKU}) or its family
 *                        ({@link Scope#FAMILY}, P0-12); {@code null}, as in the documents written before the field,
 *                        reads {@link Scope#SKU}
 */
public record SourceAttribution(String sourceRecordId, String recordUrl, Long sourceUpdatedAt, Long retrievedAt,
		String contentHash, Scope scope) {

	/** What the record of the source describes. */
	public enum Scope {
		/** The product itself, attached by GTIN or by brand and model. */
		SKU,
		/**
		 * The family of the product, attached by family key (P0-12, {@code docs/datasources/integration/README.md}):
		 * a laptop registry record covers several configurations.
		 */
		FAMILY
	}

	/** Canonical constructor: a missing scope is {@link Scope#SKU}. */
	public SourceAttribution {
		scope = scope == null ? Scope.SKU : scope;
	}

	/**
	 * An attribution of {@link Scope#SKU} scope, the scope of every attribution written before P0-12.
	 *
	 * @param sourceRecordId  identifier of the record at the source
	 * @param recordUrl       public URL of the record, {@code null} when unknown
	 * @param sourceUpdatedAt last update of the record as stated by the source, {@code null} when not stated
	 * @param retrievedAt     when Nudger read the record
	 * @param contentHash     hash of the projected content
	 */
	public SourceAttribution(String sourceRecordId, String recordUrl, Long sourceUpdatedAt, Long retrievedAt,
			String contentHash) {
		this(sourceRecordId, recordUrl, sourceUpdatedAt, retrievedAt, contentHash, Scope.SKU);
	}
}
