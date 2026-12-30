package org.open4goods.model.product;

import org.open4goods.model.attribute.ValueProvenance;

/**
 * Value of an attribute that a joined page lacks, copied from a twin (ADR 0027, section 5). Stored under
 * {@code modelGroup.twinAttributes.<KEY>}, chosen by {@link TwinAttributes}, for display only.
 *
 * @param gtin         GTIN of the page the value belongs to
 * @param value        value elected on that page
 * @param numericValue its numeric reading, {@code null} when it has none
 * @param provenance   where that page has the value from
 */
public record TwinAttribute(String gtin, String value, Double numericValue, ValueProvenance provenance) {
}
