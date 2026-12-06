package org.open4goods.brand.model;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A product recall attached to a brand of the referential, as published by its
 * source. No score, rating or severity is derived from it: the texts are the
 * source's own.
 *
 * @param source open-data source of the recall
 * @param reference identifier of the recall at its source (RappelConso: fiche number)
 * @param date publication date of the recall
 * @param productLabel recalled product, as titled by the source
 * @param productCategory product category given by the source, or {@code null}
 * @param risk risks stated by the source, verbatim (RappelConso separates them with {@code |}), or {@code null}
 * @param url public page of the recall at its source
 * @param retrievedAt when the source file holding this recall was downloaded
 */
public record ProductRecall(RecallSource source, String reference, LocalDate date, String productLabel,
        String productCategory, String risk, String url, Instant retrievedAt) {
}
