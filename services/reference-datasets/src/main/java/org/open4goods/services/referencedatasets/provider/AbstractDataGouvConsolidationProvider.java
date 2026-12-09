package org.open4goods.services.referencedatasets.provider;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.service.ReferenceGtinService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MappingIterator;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.csv.CsvMapper;
import tools.jackson.dataformat.csv.CsvSchema;

/**
 * Common base of the data.gouv.fr consolidated files of the French product indices (durability,
 * repairability), plan 02 section 5.1: they share about 160 columns (identity, producer, dates,
 * URL, data.gouv provenance, spare parts).
 * <p>
 * The base resolves the stable URL of the consolidated resource, downloads it through
 * {@link RemoteFileCachingService}, reads the CSV with Jackson {@link CsvMapper}, cleans the cells,
 * keeps the most recent line per model, validates the GTIN through {@link ReferenceGtinService}
 * and resolves the producer with a table of brand aliases and own-brand retailers. A subclass
 * declares its datasets, its category table, its record identifier and its attributes; the
 * tables are read once, at first use, so they may depend on the subclass's own fields.
 */
public abstract class AbstractDataGouvConsolidationProvider implements ReferenceDatasetProvider {

    private static final Logger LOGGER = LoggerFactory.getLogger(AbstractDataGouvConsolidationProvider.class);

    /** Root of the data.gouv.fr API. */
    public static final String DATA_GOUV_API = "https://www.data.gouv.fr/api/1/";

    /** Rejection reason of a line whose {@code categorie_produit} maps to no vertical. */
    public static final String REJECTED_UNKNOWN_CATEGORY = "UNKNOWN_CATEGORY";

    /** Rejection reason of a line without {@code id_modele}. */
    public static final String REJECTED_MISSING_MODEL_ID = "MISSING_MODEL_ID";

    /** Count of a score outside [0, 10], not emitted (the rest of the record is). */
    public static final String REJECTED_SCORE_OUT_OF_RANGE = "SCORE_OUT_OF_RANGE";

    /** Count of a score that is not a number, not emitted (the rest of the record is). */
    public static final String REJECTED_INVALID_SCORE = "INVALID_SCORE";

    /** Title prefix of the resource holding the latest schema version, used when the resource id changed. */
    static final String LATEST_CONSOLIDATION_TITLE = "Consolidation de la dernière version";

    protected static final String COL_ID_MODELE = "id_modele";
    protected static final String COL_NOM_MODELE = "nom_modele";
    protected static final String COL_CATEGORIE = "categorie_produit";
    protected static final String COL_METTEUR = "nom_metteur_sur_le_marche";
    protected static final String COL_DATE_CALCUL = "date_calcul";
    protected static final String COL_URL_NOTATION = "url_tableau_detail_notation";
    protected static final String COL_LAST_MODIFIED = "last_modified";
    protected static final String COL_ID_UNIQUE = "id_unique";
    protected static final String COL_DATASET_ID = "datagouv_dataset_id";
    protected static final String COL_RESOURCE_ID = "datagouv_resource_id";
    protected static final String COL_ORGANIZATION = "datagouv_organization_or_owner";
    protected static final String SPARE_PARTS_YEARS_PREFIX = "nb_annees_disponibilite_piece_detachee_";
    protected static final String SPARE_PART_NAME_PREFIX = "nom_piece_detachee_";
    /** Spare parts cell of a listed part that the producer does not supply (GOU-4078). */
    static final String SPARE_PART_NOT_AVAILABLE = "Non disponible";
    /**
     * Name fragments (lower case, no accent) of optional parts: a "Non disponible" cell on such a
     * part means the model has none, so it is ignored like a blank cell (GOU-4078). On the cached
     * files of 2026-12-09, "Sources d'alimentation externes" carries 1 457 of the TV "Non
     * disponible" cells (most TV have an internal power supply) and "Logiciels et micrologiciels"
     * 1 497 of the washing machine ones (not a physical part). No other part is exempted without
     * evidence: a "Non disponible" on any other part, or on an unnamed part, still makes the
     * minimum unknown.
     */
    static final List<String> OPTIONAL_SPARE_PARTS = List.of(
            "alimentation externe", "alimentations externes", "logiciel");

    /** Common producer names to the brand they sell under. Keys are written raw, matched normalised. */
    private static final Map<String, String> COMMON_BRAND_ALIASES = Map.ofEntries(
            Map.entry("Sony France. succursale de Sony. Europe B.V.", "SONY"),
            Map.entry("Panasonic Marketing Europe GmbH", "PANASONIC"),
            Map.entry("HAIER FRANCE", "HAIER"),
            Map.entry("Changhong Europe Electric s.r.o", "CHANGHONG"),
            Map.entry("Metz Display Polska Sp. z o.o.", "METZ"),
            Map.entry("Xiaomi Technology Netherlands B.V", "XIAOMI"),
            Map.entry("Miele & Cie. KG", "MIELE"),
            Map.entry("Schulthess Maschinen AG", "SCHULTHESS"),
            Map.entry("TCL Home Appliances (Hefei) Co..Ltd", "TCL"));

    /** Retailers that publish for several own brands: their name is not a usable brand. */
    private static final Set<String> COMMON_RETAILERS = Set.of(
            "ELECTRO DEPOT",
            "SOURCING & CREATION",
            "SOURCING_ET_CREATION");

    private static final Pattern WHITESPACES = Pattern.compile("\\s+");
    private static final Pattern NUMERIC_CODE = Pattern.compile("\\d{8,14}");
    /** Article number before the model: {@code 10019426_HI32T01HD-EL}, {@code 31021068 - THASN276TM7-S}. */
    private static final Pattern NUMERIC_PREFIX = Pattern.compile("^(\\d+_|\\d{6,} - )");
    /**
     * Article number or code after the model: {@code WEG 885 WCS - 12738480},
     * {@code MTWE71484WFR_869991643680}, {@code LLV44W code 8012095}, {@code LT610-L2b_code modele 8011220}.
     */
    private static final Pattern NUMERIC_SUFFIX = Pattern.compile("( - \\d{6,}|_\\d{6,}|[ _]code( modele)? \\d{6,})$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FR_SUFFIX = Pattern.compile("_FR$", Pattern.CASE_INSENSITIVE);
    private static final Pattern YEARS = Pattern.compile("(>|<)?\\s*(\\d+)");
    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^A-Z0-9]+");

    private final RemoteFileCachingService remoteFileCachingService;
    private final ReferenceGtinService gtinService;
    private final CsvMapper csvMapper = CsvMapper.builder().build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    /** Normalised lookup tables, built at first use: the constructor calls no overridable method. */
    private volatile Tables tables;

    /**
     * @param remoteFileCachingService downloads the consolidated files
     * @param gtinService              shared GTIN filter
     */
    protected AbstractDataGouvConsolidationProvider(RemoteFileCachingService remoteFileCachingService,
            ReferenceGtinService gtinService) {
        this.remoteFileCachingService = remoteFileCachingService;
        this.gtinService = Objects.requireNonNull(gtinService, "gtinService");
    }

    /**
     * Brand aliases, retailers and verticals, keyed by {@link #brandKey}.
     *
     * @param brandAliases common and source producer names to their brand
     * @param retailers    common and source own-brand retailers
     * @param verticals    {@code categorie_produit} to target vertical
     */
    private record Tables(Map<String, String> brandAliases, Set<String> retailers, Map<String, String> verticals) {
    }

    /**
     * Builds the tables from {@link #brandAliases()}, {@link #retailers()} and {@link #categories()}
     * at first use and keeps them. Two threads may both build them on first use; the result is the
     * same.
     */
    private Tables tables() {
        Tables current = tables;
        if (current == null) {
            Map<String, String> aliases = new HashMap<>();
            COMMON_BRAND_ALIASES.forEach((raw, brand) -> aliases.put(brandKey(raw), brand));
            brandAliases().forEach((raw, brand) -> aliases.put(brandKey(raw), brand));
            Set<String> retailerKeys = new LinkedHashSet<>();
            COMMON_RETAILERS.forEach(raw -> retailerKeys.add(brandKey(raw)));
            retailers().forEach(raw -> retailerKeys.add(brandKey(raw)));
            Map<String, String> verticalKeys = new HashMap<>();
            categories().forEach((category, vertical) -> verticalKeys.put(brandKey(category), vertical));
            current = new Tables(Map.copyOf(aliases), Set.copyOf(retailerKeys), Map.copyOf(verticalKeys));
            tables = current;
        }
        return current;
    }

    /**
     * A consolidated dataset of data.gouv.fr.
     *
     * @param datasetId  identifier of the consolidated dataset
     * @param resourceId identifier of the resource "Consolidation de la dernière version à date du
     *                   schéma", stable since data.gouv updates it in place
     * @param schemaName name of the schema, e.g. {@code etalab/indice-durabilite-televiseur}, used
     *                   to find the resource again when its identifier changed
     * @param vertical   target vertical of the lines of this dataset, used for the page fallback of
     *                   {@link #recordUrl}; {@code null} when the file holds several categories and
     *                   the subclass overrides that fallback
     */
    public record DataGouvDataset(String datasetId, String resourceId, String schemaName, String vertical) {

        /** @return the stable download URL of the resource */
        public URI stableUrl() {
            return stableUrl(resourceId);
        }

        /** @return the public page of the consolidated dataset */
        public String pageUrl() {
            return "https://www.data.gouv.fr/datasets/" + datasetId;
        }

        static URI stableUrl(String resourceId) {
            return URI.create(DATA_GOUV_API + "datasets/r/" + resourceId);
        }
    }

    /** @return the consolidated datasets read by this source */
    protected abstract List<DataGouvDataset> datasets();

    /**
     * @return {@code categorie_produit} value to target vertical; keys are matched without case,
     *         accent or punctuation
     */
    protected abstract Map<String, String> categories();

    /**
     * @param row  kept line, cleaned
     * @param gtin validated GTIN, {@code null} when the line has none
     * @return the stable identifier of the record in its source
     */
    protected abstract String sourceRecordId(Map<String, String> row, String gtin);

    /**
     * Maps the cleaned line to attributes, normalised names to raw values; never puts a missing
     * value. {@link #score} and {@link #minSparePartsYears} are the common helpers.
     *
     * @param row    kept line, cleaned
     * @param report counters of the run
     * @return the attributes of the record
     */
    protected abstract Map<String, String> attributes(Map<String, String> row, ReferenceImportReport report);

    /** @return producer names specific to the source and their brand, added to the common table */
    protected Map<String, String> brandAliases() {
        return Map.of();
    }

    /** @return own-brand retailers specific to the source, added to the common table */
    protected Set<String> retailers() {
        return Set.of();
    }

    /**
     * Resolves the stable URL of each consolidated resource. The dataset API confirms the resource
     * still exists; when it does not, the latest consolidation is chosen by schema name and title.
     * When the API cannot be reached, the stable URL is kept: it never moves while the resource lives.
     *
     * @throws IOException when the API answers but lists no consolidated resource for the schema
     */
    @Override
    public List<URI> resolveDownloadUrls() throws IOException {
        List<URI> urls = new ArrayList<>();
        for (DataGouvDataset dataset : datasets()) {
            urls.add(resolveDownloadUrl(dataset));
        }
        return urls;
    }

    URI resolveDownloadUrl(DataGouvDataset dataset) throws IOException {
        JsonNode resources;
        try {
            resources = jsonMapper.readTree(fetchDataset(dataset.datasetId())).path("resources");
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("{}: dataset {} unreadable on data.gouv.fr ({}), keeping the stable URL of resource {}",
                    id(), dataset.datasetId(), e.getMessage(), dataset.resourceId());
            return dataset.stableUrl();
        }
        String fallback = null;
        for (JsonNode resource : resources) {
            String resourceId = resource.path("id").asString("");
            if (dataset.resourceId().equals(resourceId)) {
                return dataset.stableUrl();
            }
            if (fallback == null
                    && dataset.schemaName().equals(resource.path("schema").path("name").asString(""))
                    && resource.path("title").asString("").startsWith(LATEST_CONSOLIDATION_TITLE)) {
                fallback = resourceId;
            }
        }
        if (StringUtils.isBlank(fallback)) {
            throw new IOException(id() + ": no consolidated resource of schema " + dataset.schemaName()
                    + " in dataset " + dataset.datasetId());
        }
        LOGGER.warn("{}: resource {} gone from dataset {}, using {}; update the provider",
                id(), dataset.resourceId(), dataset.datasetId(), fallback);
        return DataGouvDataset.stableUrl(fallback);
    }

    /**
     * @param datasetId data.gouv dataset identifier
     * @return the JSON of {@code GET /api/1/datasets/{id}/}
     * @throws IOException when the API cannot be read
     */
    protected String fetchDataset(String datasetId) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(DATA_GOUV_API + "datasets/" + datasetId + "/"))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    /**
     * Downloads every resolved file into {@code directory}, through {@link RemoteFileCachingService},
     * ready for {@link #read(Path, ReferenceImportReport)}.
     *
     * @param directory working directory of the run, created when missing
     * @return {@code directory}
     * @throws IOException when a URL cannot be resolved or downloaded
     */
    public Path download(Path directory) throws IOException {
        Objects.requireNonNull(remoteFileCachingService, "remoteFileCachingService");
        Files.createDirectories(directory);
        List<URI> urls = resolveDownloadUrls();
        for (int i = 0; i < urls.size(); i++) {
            File file = remoteFileCachingService.downloadToTmpFile(urls.get(i).toString(), id() + "-" + i);
            Files.move(file.toPath(), directory.resolve(id() + "-" + i + ".csv"), StandardCopyOption.REPLACE_EXISTING);
        }
        return directory;
    }

    /**
     * Reads one consolidated file, or every {@code .csv} of a directory. The files are read as a
     * stream, line by line; to keep, per vertical and model, the most recent line
     * ({@code date_calcul}, then {@code last_modified}), the kept line of each key stays in memory
     * until the end of the files, so this index is bounded by the number of models, not of lines
     * (ADR 0021, amendment of 2026-11-15). Records are then built lazily, which fills the GTIN
     * counters.
     */
    @Override
    public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
        Map<String, Map<String, String>> kept = new LinkedHashMap<>();
        for (Path file : csvFiles(source)) {
            readFile(file, report, kept);
        }
        return kept.values().stream().map(row -> toRecord(row, report));
    }

    private static List<Path> csvFiles(Path source) throws IOException {
        if (!Files.isDirectory(source)) {
            return List.of(source);
        }
        try (Stream<Path> files = Files.list(source)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".csv")).sorted().toList();
        }
    }

    private void readFile(Path file, ReferenceImportReport report, Map<String, Map<String, String>> kept) {
        CsvSchema schema = CsvSchema.emptySchema().withHeader().withColumnSeparator(',').withQuoteChar('"');
        try (MappingIterator<Map<String, String>> lines = csvMapper.readerFor(Map.class).with(schema)
                .readValues(file.toFile())) {
            while (lines.hasNext()) {
                Map<String, String> row = cleanRow(lines.next());
                report.lineRead();
                String vertical = vertical(row.get(COL_CATEGORIE));
                String key = retainKey(row, vertical, report);
                if (key == null) {
                    continue;
                }
                if (vertical == null) {
                    row.remove(COL_CATEGORIE);
                } else {
                    row.put(COL_CATEGORIE, vertical);
                }
                kept.merge(key, row, (previous, current) -> {
                    report.duplicateArbitrated();
                    return isMoreRecent(current, previous) ? current : previous;
                });
            }
        }
    }

    /**
     * Key under which a line is deduplicated, the most recent line of a key being kept
     * ({@link #isMoreRecent}). By default, a line needs a target vertical and an {@code id_modele},
     * and is keyed by both.
     *
     * @param row      cleaned line
     * @param vertical target vertical of its {@code categorie_produit}, {@code null} when none
     * @param report   counters of the run, where a rejected line is counted with its reason
     * @return the key, {@code null} to reject the line
     */
    protected String retainKey(Map<String, String> row, String vertical, ReferenceImportReport report) {
        if (vertical == null) {
            report.reject(REJECTED_UNKNOWN_CATEGORY);
            return null;
        }
        String modelId = row.get(COL_ID_MODELE);
        if (modelId == null) {
            report.reject(REJECTED_MISSING_MODEL_ID);
            return null;
        }
        return vertical + '|' + modelId;
    }

    /** @return the GTIN form of {@code code}, {@code null} when it is none; nothing is counted */
    protected String acceptedGtin(String code) {
        return gtinService.accepted(code);
    }

    private String vertical(String category) {
        if (category == null) {
            return null;
        }
        return tables().verticals().get(brandKey(category));
    }

    /**
     * Whether {@code candidate} replaces {@code current} under the same key: the most recent
     * {@code date_calcul} (day precision), then the most recent {@code last_modified}.
     *
     * @param candidate line read last
     * @param current   line kept so far
     * @return {@code true} to keep {@code candidate}
     */
    protected boolean isMoreRecent(Map<String, String> candidate, Map<String, String> current) {
        int byComputation = compareComputationDates(candidate, current);
        if (byComputation != 0) {
            return byComputation > 0;
        }
        return compareLastModified(candidate, current) > 0;
    }

    /**
     * ISO dates compare as text, cut to the day: some producers publish {@code 2026-05-26 00:00:00}.
     * A missing date is older than any date.
     */
    protected static int compareComputationDates(Map<String, String> a, Map<String, String> b) {
        return StringUtils.compare(StringUtils.left(a.get(COL_DATE_CALCUL), 10),
                StringUtils.left(b.get(COL_DATE_CALCUL), 10), false);
    }

    /** ISO timestamps compare as text; a missing one is older than any. */
    protected static int compareLastModified(Map<String, String> a, Map<String, String> b) {
        return StringUtils.compare(a.get(COL_LAST_MODIFIED), b.get(COL_LAST_MODIFIED), false);
    }

    private ReferenceRecord toRecord(Map<String, String> row, ReferenceImportReport report) {
        String modelId = row.get(COL_ID_MODELE);
        Set<String> gtins = NUMERIC_CODE.matcher(modelId).matches()
                ? gtinService.normalize(List.of(modelId), report)
                : Set.of();
        String gtin = gtins.isEmpty() ? null : gtins.iterator().next();

        // Rule 1 and 2 of plan 01 section 3: a numeric code with a wrong check digit is no model reference
        Set<String> models = new LinkedHashSet<>();
        if (!NUMERIC_CODE.matcher(modelId).matches()) {
            addModel(models, modelId);
        }
        addModel(models, row.get(COL_NOM_MODELE));

        Map<String, Object> payload = new LinkedHashMap<>();
        for (String column : List.of(COL_ID_UNIQUE, COL_DATE_CALCUL, COL_DATASET_ID, COL_RESOURCE_ID, COL_ORGANIZATION)) {
            String value = row.get(column);
            if (value != null) {
                payload.put(column, value);
            }
        }

        return new ReferenceRecord(
                sourceRecordId(row, gtin),
                gtins,
                brand(row.get(COL_METTEUR)),
                models,
                row.get(COL_CATEGORIE),
                attributes(row, report),
                payload,
                recordUrl(row),
                sourceUpdatedAt(row.get(COL_LAST_MODIFIED)),
                null);
    }

    /**
     * @return {@code url_tableau_detail_notation}, else the page of the producer's dataset, else the
     *         page of the consolidated dataset of the line's vertical
     */
    protected String recordUrl(Map<String, String> row) {
        String url = httpUrl(row.get(COL_URL_NOTATION));
        if (url != null) {
            return url;
        }
        String producerPage = producerDatasetPage(row);
        if (producerPage != null) {
            return producerPage;
        }
        String vertical = row.get(COL_CATEGORIE);
        return datasets().stream()
                .filter(dataset -> dataset.vertical().equals(vertical))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No dataset for vertical " + vertical))
                .pageUrl();
    }

    /** @return {@code value} when it is an HTTP(S) URL, else {@code null} */
    protected static String httpUrl(String value) {
        return value != null && (value.startsWith("https://") || value.startsWith("http://")) ? value : null;
    }

    /** @return the data.gouv page of the producer's dataset of the line, {@code null} when unknown */
    protected static String producerDatasetPage(Map<String, String> row) {
        String producerDataset = row.get(COL_DATASET_ID);
        return producerDataset != null && producerDataset.matches("[0-9a-f]{24}")
                ? "https://www.data.gouv.fr/datasets/" + producerDataset
                : null;
    }

    private static Instant sourceUpdatedAt(String lastModified) {
        if (lastModified == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(lastModified).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Resolves the producer name: own-brand retailers give no brand, known company names give
     * their brand, any other name is kept as published and resolved at projection time.
     *
     * @param producer cleaned {@code nom_metteur_sur_le_marche}
     * @return the brand, {@code null} when unusable
     */
    protected String brand(String producer) {
        if (producer == null) {
            return null;
        }
        if (isRetailer(producer)) {
            return null;
        }
        return tables().brandAliases().getOrDefault(brandKey(producer), producer);
    }

    /**
     * @param producer cleaned {@code nom_metteur_sur_le_marche}
     * @return whether the producer is a retailer of the common or source table
     */
    protected boolean isRetailer(String producer) {
        return producer != null && tables().retailers().contains(brandKey(producer));
    }

    /**
     * Parses a score on 10. A value outside [0, 10] or not a number is logged, counted in the
     * report and not emitted.
     *
     * @param row    cleaned line
     * @param column score column
     * @param report counters of the run
     * @return the score as published, empty when missing or rejected
     */
    protected Optional<String> score(Map<String, String> row, String column, ReferenceImportReport report) {
        String raw = row.get(column);
        if (raw == null) {
            return Optional.empty();
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw.replace(',', '.'));
        } catch (NumberFormatException e) {
            LOGGER.warn("{}: {} of model {} is not a number: '{}'", id(), column, row.get(COL_ID_MODELE), raw);
            report.reject(REJECTED_INVALID_SCORE);
            return Optional.empty();
        }
        if (value.signum() < 0 || value.compareTo(BigDecimal.TEN) > 0) {
            LOGGER.warn("{}: {} of model {} outside [0, 10]: {}", id(), column, row.get(COL_ID_MODELE), raw);
            report.reject(REJECTED_SCORE_OUT_OF_RANGE);
            return Optional.empty();
        }
        return Optional.of(value.toPlainString());
    }

    /**
     * Minimum of the spare parts availability durations of the line, in years: the duration
     * guaranteed for every listed part. {@code >11} counts as 11 and blanks (part absent from the
     * model) are ignored. A {@code <7} class or a "Non disponible" part (listed part that the
     * producer does not supply, case-insensitive, GOU-4078) gives no usable minimum, so nothing is
     * emitted. A "Non disponible" cell whose part name ({@code nom_piece_detachee_<suffix>}) is one
     * of the {@link #OPTIONAL_SPARE_PARTS} is ignored like a blank.
     *
     * @param row cleaned line
     * @return the minimum, empty when no duration is usable
     */
    protected static Optional<String> minSparePartsYears(Map<String, String> row) {
        Integer min = null;
        for (Map.Entry<String, String> cell : row.entrySet()) {
            if (!cell.getKey().startsWith(SPARE_PARTS_YEARS_PREFIX) || cell.getValue() == null) {
                continue;
            }
            if (SPARE_PART_NOT_AVAILABLE.equalsIgnoreCase(cell.getValue().trim())) {
                String suffix = cell.getKey().substring(SPARE_PARTS_YEARS_PREFIX.length());
                if (isOptionalSparePart(row.get(SPARE_PART_NAME_PREFIX + suffix))) {
                    continue;
                }
                return Optional.empty();
            }
            var matcher = YEARS.matcher(cell.getValue());
            if (!matcher.matches()) {
                continue;
            }
            if ("<".equals(matcher.group(1))) {
                return Optional.empty();
            }
            int years = Integer.parseInt(matcher.group(2));
            min = min == null ? years : Math.min(min, years);
        }
        return Optional.ofNullable(min).map(String::valueOf);
    }

    /**
     * Whether a spare part name designates an optional part (see {@link #OPTIONAL_SPARE_PARTS}),
     * compared without case nor accent, by inclusion.
     *
     * @param name part name, may be {@code null}
     * @return {@code false} when the name is blank
     */
    static boolean isOptionalSparePart(String name) {
        if (StringUtils.isBlank(name)) {
            return false;
        }
        String folded = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return OPTIONAL_SPARE_PARTS.stream().anyMatch(folded::contains);
    }

    private static void addModel(Set<String> models, String raw) {
        String model = cleanModel(raw);
        if (model != null) {
            models.add(model);
        }
    }

    /**
     * Cleans a model reference: article number before ({@code 10019426_}, {@code 31021068 - }) or
     * after ({@code  - 12738480}, {@code _869991643680}) the model, suffix {@code _FR}.
     *
     * @param raw cleaned cell
     * @return the model, {@code null} when blank
     */
    static String cleanModel(String raw) {
        if (raw == null) {
            return null;
        }
        String model = NUMERIC_PREFIX.matcher(raw).replaceFirst("");
        model = NUMERIC_SUFFIX.matcher(model).replaceFirst("");
        model = FR_SUFFIX.matcher(model).replaceFirst("").trim();
        return model.isEmpty() ? null : model;
    }

    private static Map<String, String> cleanRow(Map<String, String> raw) {
        Map<String, String> row = new HashMap<>();
        raw.forEach((column, value) -> {
            String cleaned = cleanCell(value);
            if (cleaned != null) {
                row.put(column, cleaned);
            }
        });
        return row;
    }

    /**
     * Cleans a cell: {@code ŕ} (an {@code à} read as Windows-1250 by some producers) back to
     * {@code à}, tabs and repeated spaces to one space, trimmed.
     *
     * @param value raw cell
     * @return the cleaned value, {@code null} when blank
     */
    static String cleanCell(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = WHITESPACES.matcher(value.replace('ŕ', 'à')).replaceAll(" ").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** Upper case, no accent, punctuation and spaces folded: "Miele & Cie. KG" and "MIELE CIE KG" match. */
    static String brandKey(String value) {
        String ascii = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return NON_ALPHANUMERIC.matcher(ascii.toUpperCase(Locale.ROOT)).replaceAll(" ").trim();
    }
}
