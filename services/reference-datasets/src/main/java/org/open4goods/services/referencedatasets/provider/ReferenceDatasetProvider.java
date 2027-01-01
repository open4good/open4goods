package org.open4goods.services.referencedatasets.provider;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;

/**
 * Reads one reference dataset and emits neutral {@link ReferenceRecord}s (ADR 0021). One
 * implementation per source; the module owns download, parsing and the state snapshot, the
 * projection onto products lives in {@code api}.
 * <p>
 * A provider validates its codes with {@code BarcodeValidationService}, through
 * {@code ReferenceGtinService}, and never filters them itself.
 */
public interface ReferenceDatasetProvider {

    /**
     * @return stable kebab-case identifier of the source, e.g. {@code fr-indice-durabilite};
     *         it is the key of {@code reference-datasets.<id>.*} and, by default, the datasource name
     */
    String id();

    /**
     * Name the values of the source carry on a product: datasource of the attributes, key of the attribution and of
     * {@code datasourceCodes}. Several sources share it when they are one source for a reader (the brand sites,
     * ADR 0028, section 5): each then {@link #owns} its records.
     *
     * @return the datasource name, {@link #id()} by default
     */
    default String datasourceName() {
        return id();
    }

    /**
     * @param sourceRecordId identifier of a record attributed to {@link #datasourceName()} on a product
     * @return whether the record comes from this source, always by default
     */
    default boolean owns(String sourceRecordId) {
        return true;
    }

    /**
     * @return whether the pass of the disabled source removes its values from the products (ADR 0028, section 5);
     *         by default they stay until a manual purge
     */
    default boolean retractsWhenDisabled() {
        return false;
    }

    /**
     * @return whether {@code project} may hold {@code RESOURCES} for this source, which then emits
     *         {@link ReferenceRecord#images()}; the brand sites only (ADR 0028, section 5), never by default
     */
    default boolean emitsImages() {
        return false;
    }

    /**
     * Resolves the files to download for the current run, which the caller fetches through
     * {@code RemoteFileCachingService}. May return thousands of URLs (one per weekly report).
     *
     * @return the URLs to download, empty for a provider that pages through an API in {@link #read}
     * @throws IOException when the source catalogue cannot be read
     */
    List<URI> resolveDownloadUrls() throws IOException;

    /**
     * Streams the records of the source. The caller closes the stream, which must release the
     * underlying files or connections ({@link Stream#onClose(Runnable)}).
     *
     * @param source downloaded file, or working directory when the source spans several files
     * @param report counters of the run: lines read, rejections by reason, valid GTINs,
     *               arbitrated duplicates
     * @return the records, one per {@link ReferenceRecord#sourceRecordId()}
     * @throws IOException when the source cannot be opened
     */
    Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException;

    /**
     * Order of the records that name the same family ({@code match: FAMILY}, P0-12): a product linked by several
     * records takes the first in this order. Records that tie and carry different attributes leave it without value.
     *
     * @return the order, first preferred; {@code null}, the default, makes every record tie
     */
    default Comparator<ReferenceRecord> familyPrecedence() {
        return null;
    }

    /**
     * Record that a product of the EPREL model rule takes when no record names its model, nor a name near it
     * ({@code reference-datasets.<id>.eprel-model}, GOU-5621): what the absence of the product in the source means.
     *
     * @param category vertical of the product
     * @return the record, {@code null}, the default, when the absence means nothing and the product keeps no value
     */
    default ReferenceRecord absenceRecord(String category) {
        return null;
    }

    /**
     * Streams the records of the source without keeping its counters.
     *
     * @param source downloaded file, or working directory
     * @return the records
     * @throws IOException when the source cannot be opened
     * @see #read(Path, ReferenceImportReport)
     */
    default Stream<ReferenceRecord> read(Path source) throws IOException {
        return read(source, new ReferenceImportReport(id()));
    }
}
