package org.open4goods.services.referencedatasets.provider;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MappingIterator;
import tools.jackson.databind.json.JsonMapper;

/**
 * TCO Certified notebooks (plan 17, GOU-4168): the {@code certificates.json} file of the TCO Product Finder, one
 * {@link ReferenceRecord} per notebook certificate ({@code N...}); displays ({@code D}) and desktops ({@code C}) are
 * counted as {@value #REJECTED_NOT_NOTEBOOK}. No GTIN: the projection links the record by family ({@code match: FAMILY},
 * P0-12).
 * <ul>
 * <li>{@code models}: the {@code model_name} as one value, and each {@code sales_name}. Split on its commas
 * ({@code CX5403CMA, CB5403CMA, ...}), the model name makes 50 of the 1 001 notebook certificates of 09/12/2026
 * ambiguous instead of 13 (GOU-3861).</li>
 * <li>{@code brand}: the file has none, the first word of the first sales name ({@code HP}, {@code ThinkPad}); the
 * projection reads the brand of a series name.</li>
 * <li>Attributes: {@value #GENERATION}, read in the number ({@code N92...} 9, {@code N10...} 10, no field of its own),
 * and {@value #VALID_UNTIL}, the {@code expiry_date} when written.</li>
 * </ul>
 * An archived certificate stays an active record: it still tells the generation of the notebooks certified while it was
 * valid. {@link #familyPrecedence()} prefers an active certificate, then the higher generation, then the most recent.
 */
@Component
public class TcoCertifiedProvider implements ReferenceDatasetProvider {

    /** Identifier of the source. */
    public static final String ID = "tco-certified";

    /** The certificates file, read by the Product Finder application (verified 2026-12-07). */
    public static final URI CERTIFICATES = URI.create("https://tcocertified.com/product-finder-app/storage/certificates.json");

    /** Public page of the registry, the record URL: the Product Finder has no page per certificate. */
    public static final String PORTAL = "https://tcocertified.com/product-finder/";

    /** Generation of the certificate, 9 or 10. */
    public static final String GENERATION = "TCO_CERTIFIED_GENERATION";

    /** Expiry date of the certificate, ISO-8601 as written by the source. */
    public static final String VALID_UNTIL = "TCO_CERTIFIED_VALID_UNTIL";

    /** Payload key of the certificate status as written ({@code Active}, {@code Archived}). */
    public static final String STATUS = "status";

    /** Payload key of the certification date, ISO-8601 as written. */
    public static final String CERTIFIED_ON = "certifiedOn";

    /** Rejection reason of a display or desktop certificate. */
    public static final String REJECTED_NOT_NOTEBOOK = "NOT_NOTEBOOK";

    /** Vertical of the records. */
    static final String VERTICAL = "laptop";

    /** Notebook certificate: generation, then the two digits of the year ({@code N92...}, {@code N1025...}). */
    private static final Pattern NOTEBOOK = Pattern.compile("N([0-9]+?)2[0-9]{7}");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<URI> resolveDownloadUrls() {
        return List.of(CERTIFICATES);
    }

    /**
     * @param source the certificates file, or a folder whose regular files each hold one
     */
    @Override
    public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
        List<ReferenceRecord> records = new ArrayList<>();
        List<Path> files;
        if (Files.isDirectory(source)) {
            try (Stream<Path> list = Files.list(source)) {
                files = list.filter(Files::isRegularFile).sorted().toList();
            }
        } else {
            files = List.of(source);
        }
        for (Path file : files) {
            try (MappingIterator<JsonNode> rows = MAPPER.readerFor(JsonNode.class).readValues(file)) {
                while (rows.hasNext()) {
                    report.lineRead();
                    ReferenceRecord record = record(rows.next());
                    if (record == null) {
                        report.reject(REJECTED_NOT_NOTEBOOK);
                    } else {
                        records.add(record);
                    }
                }
            }
        }
        return records.stream();
    }

    /** The record of a notebook certificate, {@code null} for another product type. */
    static ReferenceRecord record(JsonNode row) {
        String number = text(row, "number");
        Matcher notebook = NOTEBOOK.matcher(number);
        if (!notebook.matches()) {
            return null;
        }
        List<String> salesNames = row.path("sales_name").valueStream().map(name -> name.asString("").strip())
                .filter(StringUtils::isNotBlank).toList();
        Set<String> models = new LinkedHashSet<>(salesNames);
        String modelName = text(row, "model_name");
        if (!modelName.isEmpty()) {
            models.add(modelName);
        }
        String brand = salesNames.isEmpty() ? null : salesNames.getFirst().split("\\s+")[0];
        Map<String, String> attributes = new HashMap<>();
        attributes.put(GENERATION, notebook.group(1));
        putIfPresent(attributes, VALID_UNTIL, text(row, "expiry_date"));
        Map<String, Object> payload = new HashMap<>();
        putIfPresent(payload, STATUS, text(row, "status"));
        String certifiedOn = text(row, "certified_on");
        putIfPresent(payload, CERTIFIED_ON, certifiedOn);
        return new ReferenceRecord(number, Set.of(), brand, models, VERTICAL, attributes, payload, PORTAL,
                date(certifiedOn), RecordState.ACTIVE);
    }

    /** Active first, then the higher generation, then the most recent certification. */
    @Override
    public Comparator<ReferenceRecord> familyPrecedence() {
        return Comparator.<ReferenceRecord, Boolean>comparing(r -> "ACTIVE".equalsIgnoreCase((String) r.payload().get(STATUS)))
                .thenComparing(r -> Integer.parseInt(r.attributes().get(GENERATION)))
                .thenComparing(r -> (String) r.payload().getOrDefault(CERTIFIED_ON, ""))
                .reversed();
    }

    /** A missing value stays missing: an empty text is not written. */
    private static void putIfPresent(Map<String, ? super String> map, String key, String value) {
        if (!value.isEmpty()) {
            map.put(key, value);
        }
    }

    private static Instant date(String value) {
        try {
            return value.isEmpty() ? null : LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(JsonNode row, String field) {
        return row.path(field).asString("").strip();
    }
}
