package org.open4goods.model.attribute;

import org.open4goods.model.vertical.matrix.SourceConfidence;

/**
 * Where the elected value of an indexed attribute comes from (GOU-3941, ADR 0024 "Per-value provenance"). Stored in
 * {@code attributes.indexed.<KEY>.provenance}, kept in {@code _source} and never searched. A field that is not known
 * stays {@code null}: nothing is guessed, in particular no confidence when the matrix does not list the source.
 *
 * @param sourceClass     source class in the matrix notation: {@code ICECAT}, {@code MERCHANT}, {@code REGISTRY:<id>}
 * @param datasource      contributing datasource ({@code icecat.biz}, {@code amazon.fr}, {@code fr-indice-reparabilite})
 * @param path            field read at the source: Icecat feature name, registry column, merchant field
 * @param icecatFeatureId Icecat feature the value was read from, on an {@code ICECAT} value only
 * @param date            date of the source, epoch milliseconds; {@code null} when the source gives none
 * @param confidence      confidence the matrix declares for this source and attribute; {@code null} when none
 */
public record ValueProvenance(String sourceClass, String datasource, String path, Integer icecatFeatureId, Long date,
		SourceConfidence confidence) {
}
