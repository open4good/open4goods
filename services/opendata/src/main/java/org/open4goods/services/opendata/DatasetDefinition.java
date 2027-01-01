package org.open4goods.services.opendata;

import java.io.File;
import java.util.List;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.open4goods.services.opendata.model.ColumnManifest;
import org.open4goods.services.opendata.model.ImpactScaleFile;
import org.open4goods.services.opendata.model.ImpactScoreManifest;
import org.open4goods.model.product.Product;

/**
 * One dataset of a generation pass.
 *
 * @param id             dataset identifier, used in the manifests ({@code gtin}, {@code isbn})
 * @param filename       name of the CSV entry inside the zip
 * @param zipFile        zip written by the pass, in the temporary folder
 * @param finalZipFile   published zip, replaced atomically at the end of a successful pass
 * @param manifestFile   published manifest of this dataset
 * @param publicFilename public object name of the zip ({@code data.nudger.fr/{name}})
 * @param header         CSV header
 * @param selector       tells whether a product is a row of this dataset (a product may belong to several datasets)
 * @param indexCount     products this dataset should hold in the index, counted at the start of the pass
 * @param columnDocs     unit, label and source of the columns, empty when the dataset does not describe them
 * @param rowMapper      conversion of a product into a CSV row of {@code header.length} cells
 * @param impactScore    what the manifest says of the ImpactScore of the file, read once the rows are written; gives
 *                       {@code null} for a dataset without ImpactScore
 * @param scale          scale file published with the dataset, {@code null} for a dataset without ImpactScore
 */
public record DatasetDefinition(
            String id,
            String filename,
            File zipFile,
            File finalZipFile,
            File manifestFile,
            String publicFilename,
            String[] header,
            Predicate<Product> selector,
            LongSupplier indexCount,
            List<ColumnManifest> columnDocs,
            Function<Product, String[]> rowMapper,
            Supplier<ImpactScoreManifest> impactScore,
            ImpactScaleFile scale) {

    /**
     * Dataset without ImpactScore.
     */
    public DatasetDefinition(String id, String filename, File zipFile, File finalZipFile, File manifestFile,
            String publicFilename, String[] header, Predicate<Product> selector, LongSupplier indexCount,
            List<ColumnManifest> columnDocs, Function<Product, String[]> rowMapper) {
        this(id, filename, zipFile, finalZipFile, manifestFile, publicFilename, header, selector, indexCount, columnDocs,
                rowMapper, () -> null, null);
    }

    /** Number of data rows of the sample published with each dataset. */
    public static final int SAMPLE_ROWS = 20;

    /**
     * @return public object name of the sample CSV ({@code gtin-open-data-sample.csv}), null for a dataset without CSV
     *         of its own (the global impact archive)
     */
    public String sampleFilename() {
        if (header.length == 0 || publicFilename == null) {
            return null;
        }
        return publicFilename.replaceFirst("\\.zip$", "") + "-sample.csv";
    }

    /**
     * @return public object name of the scale file ({@code impact-oven-scale.json}), null for a dataset without
     *         ImpactScore
     */
    public String scaleFilename() {
        return scale == null ? null : finalScaleFile().getName();
    }

    /**
     * @return where the scale file is published next to the manifest, whether the dataset has one or not: a vertical
     *         that leaves version 3 leaves a file there
     */
    public File finalScaleFile() {
        return new File(manifestFile.getParentFile(), publicFilename.replaceFirst("\\.zip$", "") + "-scale.json");
    }

    /**
     * @return the sample file next to the published manifest, null when the dataset has no sample
     */
    public File finalSampleFile() {
        String name = sampleFilename();
        return name == null ? null : new File(manifestFile.getParentFile(), name);
    }
}
