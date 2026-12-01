package org.open4goods.services.referencedatasets.provider;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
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
     *         it is the key of {@code reference-datasets.<id>.*} and the datasource name
     */
    String id();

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
