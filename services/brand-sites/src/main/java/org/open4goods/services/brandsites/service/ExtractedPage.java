package org.open4goods.services.brandsites.service;

import java.util.List;

import org.open4goods.services.brandsites.model.PageRow;

/**
 * The values read on one product page, before the proof.
 *
 * @param gtin the GTIN text, or null
 * @param reference the reference text, or null
 * @param category the category text, or null (for a site that reads the category from the address)
 * @param rows the table rows, in page order, without the texts over 200 characters
 * @param images the image addresses, in page order
 */
public record ExtractedPage(String gtin, String reference, String category, List<PageRow> rows, List<String> images) {
}
