package org.open4goods.services.opendata.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Manifest of one dataset, published alone ({@code gtin-manifest.json}, {@code isbn-manifest.json}, GOU-2239) and as an
 * entry of {@link OpenDataManifest}.
 *
 * @param schemaVersion version of the manifest contract ({@link OpenDataManifest#SCHEMA_VERSION})
 * @param id            dataset identifier ({@code gtin}, {@code isbn})
 * @param file          public object name of the zip
 * @param url           public download URL, absent when no public base URL is configured
 * @param format        media type of the file
 * @param license       SPDX identifier of the licence of the data
 * @param bytes         size of the zip in bytes
 * @param sha256        lowercase hexadecimal SHA-256 of the zip
 * @param rows          data rows of the CSV (header excluded)
 * @param indexCount    products of the matching barcode types in the index at the start of the pass
 * @param generatedAt   end of the writing of this dataset, ISO 8601 UTC
 * @param columns       CSV columns, in file order, with their fill rate
 * @param datasetVersion version of the columns of this dataset (optional, GOU-2745), from {@code 1}, incremented
 *                      when a column is appended ({@code OpenDataService.DATASET_VERSIONS}). Not the {@code schemaVersion} of the manifest.
 * @param sample        public object name of the CSV sample (header and the first 20 rows), absent when none
 * @param impactScore   methodology and scale of the ImpactScore the file holds (optional, GOU-5828): only for an impact
 *                      dataset whose vertical is in version 3, absent otherwise
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DatasetManifest(
        int schemaVersion,
        String id,
        String file,
        String url,
        String format,
        String license,
        long bytes,
        String sha256,
        long rows,
        long indexCount,
        String generatedAt,
        List<ColumnManifest> columns,
        Integer datasetVersion, String sample, ImpactScoreManifest impactScore) {

    /** Media type of a dataset: one UTF-8 CSV in a zip. */
    public static final String FORMAT = "text/csv+zip";

    /**
     * Dataset whose file holds no ImpactScore.
     */
    public DatasetManifest(int schemaVersion, String id, String file, String url, String format, String license, long bytes,
            String sha256, long rows, long indexCount, String generatedAt, List<ColumnManifest> columns,
            Integer datasetVersion, String sample) {
        this(schemaVersion, id, file, url, format, license, bytes, sha256, rows, indexCount, generatedAt, columns,
                datasetVersion, sample, null);
    }
}
