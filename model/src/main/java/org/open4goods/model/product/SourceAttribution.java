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
 */
public record SourceAttribution(String sourceRecordId, String recordUrl, Long sourceUpdatedAt, Long retrievedAt,
		String contentHash) {
}
