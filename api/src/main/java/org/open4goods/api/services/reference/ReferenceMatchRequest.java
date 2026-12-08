package org.open4goods.api.services.reference;

import java.util.Set;

/**
 * Identifiers of a source record, as read by its provider, given to {@link ReferenceMatcher#matchGtin},
 * {@link ReferenceMatcher#matchBrandModel} and {@link ReferenceMatcher#matchFamily}.
 *
 * @param gtins    GTINs of the record, empty when it has none
 * @param brand    raw brand, resolved at matching by the resolver of the {@link ReferenceMatcher.VerticalCatalogue}
 * @param models   raw model candidates
 * @param vertical vertical the category of the source maps to, {@code null} when the record is outside the verticals
 *                 (recalls, labels) or its category is unknown: such a record matches by GTIN only, without category
 *                 check
 */
public record ReferenceMatchRequest(Set<String> gtins, String brand, Set<String> models, String vertical) {

	/** Copies the sets, {@code null} read as empty. */
	public ReferenceMatchRequest {
		gtins = gtins == null ? Set.of() : Set.copyOf(gtins);
		models = models == null ? Set.of() : Set.copyOf(models);
	}
}
