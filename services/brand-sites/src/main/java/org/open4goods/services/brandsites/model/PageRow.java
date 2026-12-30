package org.open4goods.services.brandsites.model;

/**
 * One row of the specification table of a page, as read.
 *
 * @param label the label, spaces collapsed
 * @param value the value, spaces collapsed
 */
public record PageRow(String label, String value) {
}
