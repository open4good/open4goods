package org.open4goods.services.brandsites.model;

import java.time.Instant;
import java.util.List;

/**
 * One product page in the store, {@code <root-folder>/brand-sites/<brand>/<reference>.json} (ADR 0028, section 4).
 * It holds the raw rows and no presentation text: no name, no description, no price.
 *
 * @param url the address read
 * @param finalUrl the address after the redirects
 * @param reference the reference of the address
 * @param gtin the GTIN of the page, for a {@link PageOutcome#PRODUCT}
 * @param category the category of the page
 * @param vertical the vertical of the category, when it is kept
 * @param rows the table rows, in page order
 * @param images the image addresses, in page order
 * @param readAt the date of the reading that wrote the values
 * @param checkedAt the date of the last request to the page
 * @param contentHash SHA-256 of the GTIN, the rows and the images
 * @param outcome the outcome of the last reading
 * @param httpStatus the HTTP status of the last reading
 */
public record BrandPageRecord(String url, String finalUrl, String reference, String gtin, String category,
        String vertical, List<PageRow> rows, List<String> images, Instant readAt, Instant checkedAt,
        String contentHash, PageOutcome outcome, int httpStatus) {

    /**
     * @param outcome the new outcome
     * @param httpStatus the new HTTP status
     * @param checkedAt the date of the request
     * @return this record with the values kept and a new outcome
     */
    public BrandPageRecord withOutcome(PageOutcome outcome, int httpStatus, Instant checkedAt) {
        return new BrandPageRecord(url, finalUrl, reference, gtin, category, vertical, rows, images, readAt, checkedAt,
                contentHash, outcome, httpStatus);
    }
}
