package org.open4goods.nudgerfrontapi.dto.product;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A source contributing to the product, with the attribution it states (GOU-2302).
 * <p>
 * Listed once per product in {@link ProductDatasourcesDto#sources()}; the attribute sourcing
 * ({@link ProductSourcedAttributeDto#datasourceName()}) references it by {@link #name()} instead of repeating it.
 * The licence fields are {@code null} when the source does not state them: they are never guessed. The record fields
 * ({@code recordUrl}, {@code sourceUpdatedAt}, {@code retrievedAt}) come from {@code Product.sourceAttributions}
 * (P0-5, GOU-3302) and are {@code null} when the product holds no attribution for the source.
 * </p>
 *
 * @param name        datasource name, the key used by {@code datasourceCodes} and the attribute sourcing
 * @param portalUrl   portal URL of the source, or {@code null} when unknown
 * @param license     licence under which the source's data is reused, or {@code null} when not stated
 * @param licenseUrl  URL of the licence text, or {@code null} when not stated
 * @param attribution     text crediting the source, or {@code null} when not stated
 * @param recordUrl       URL of the record the product was enriched from, or {@code null} when unknown
 * @param sourceUpdatedAt last update of that record as stated by the source, epoch milliseconds, or {@code null}
 * @param retrievedAt     when Nudger read that record, epoch milliseconds, or {@code null}
 */
public record ProductSourceDto(
        @Schema(description = "Datasource name, as used by datasourceCodes and by the attribute sourcing datasourceName",
                example = "fr-indice-durabilite")
        String name,
        @Schema(description = "Portal URL of the source, absent when unknown", format = "uri", nullable = true,
                example = "https://www.data.gouv.fr/fr/datasets/indice-de-durabilite/")
        String portalUrl,
        @Schema(description = "Licence under which the data of the source is reused, absent when the source does not "
                + "state one", nullable = true, example = "Licence Ouverte 2.0")
        String license,
        @Schema(description = "URL of the licence text, absent when the source does not state one", format = "uri",
                nullable = true, example = "https://www.etalab.gouv.fr/licence-ouverte-open-licence/")
        String licenseUrl,
        @Schema(description = "Text crediting the source, absent when the source does not state one", nullable = true,
                example = "Producteurs, via data.gouv.fr")
        String attribution,
        @Schema(description = "URL of the record of the source this product was enriched from, absent when unknown",
                format = "uri", nullable = true,
                example = "https://www.data.gouv.fr/fr/datasets/indice-de-durabilite/")
        String recordUrl,
        @Schema(description = "Last update of that record as stated by the source, epoch milliseconds, absent when "
                + "the source does not state it", nullable = true, example = "1764460800000")
        Long sourceUpdatedAt,
        @Schema(description = "When Nudger read that record, epoch milliseconds, absent without record",
                nullable = true, example = "1764547200000")
        Long retrievedAt
) {

    /**
     * A source without record attribution.
     *
     * @param name        datasource name
     * @param portalUrl   portal URL of the source, or {@code null}
     * @param license     licence, or {@code null}
     * @param licenseUrl  URL of the licence text, or {@code null}
     * @param attribution text crediting the source, or {@code null}
     */
    public ProductSourceDto(String name, String portalUrl, String license, String licenseUrl, String attribution) {
        this(name, portalUrl, license, licenseUrl, attribution, null, null, null);
    }
}
