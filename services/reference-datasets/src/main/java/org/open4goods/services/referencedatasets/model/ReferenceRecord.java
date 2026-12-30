package org.open4goods.services.referencedatasets.model;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Neutral record emitted by a {@code ReferenceDatasetProvider}, whatever the source format
 * (ADR 0021, {@code docs/datasources/integration/README.md} section 3.2).
 * <p>
 * A missing value stays missing: collections are empty, never filled with zeros, and maps
 * carry no {@code null} value.
 *
 * @param sourceRecordId  stable identifier of the record in its source, required
 * @param gtins           GTINs normalised by {@code BarcodeValidationService}, empty when the record has none
 * @param brand           raw brand, resolved at projection time, may be {@code null}
 * @param models          raw model candidates
 * @param category        source category or target vertical of the record, used by the matcher's
 *                        category check, may be {@code null}
 * @param attributes      raw source attribute name to raw value
 * @param payload         business block that is not an attribute (recall, observed price...)
 * @param recordUrl       public page of the record, may be {@code null}
 * @param sourceUpdatedAt update date declared by the source, may be {@code null}
 * @param state           state of the record in its source, {@link RecordState#ACTIVE} when {@code null}
 * @param retrievedAt     when the record was read at its publisher, for a source read ahead of the pass;
 *                        {@code null}, the default, is the date of the pass. Not part of the content hash: reading
 *                        the same content again changes nothing
 */
public record ReferenceRecord(
        String sourceRecordId,
        Set<String> gtins,
        String brand,
        Set<String> models,
        String category,
        Map<String, String> attributes,
        Map<String, Object> payload,
        String recordUrl,
        Instant sourceUpdatedAt,
        RecordState state,
        Instant retrievedAt) {

    /** A record read by the pass itself. */
    public ReferenceRecord(String sourceRecordId, Set<String> gtins, String brand, Set<String> models, String category,
            Map<String, String> attributes, Map<String, Object> payload, String recordUrl, Instant sourceUpdatedAt,
            RecordState state) {
        this(sourceRecordId, gtins, brand, models, category, attributes, payload, recordUrl, sourceUpdatedAt, state,
                null);
    }

    public ReferenceRecord {
        Objects.requireNonNull(sourceRecordId, "sourceRecordId");
        if (sourceRecordId.isBlank()) {
            throw new IllegalArgumentException("sourceRecordId must not be blank");
        }
        gtins = gtins == null ? Set.of() : Set.copyOf(gtins);
        models = models == null ? Set.of() : Set.copyOf(models);
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
        payload = payload == null ? Map.of() : Map.copyOf(payload);
        state = state == null ? RecordState.ACTIVE : state;
    }
}
