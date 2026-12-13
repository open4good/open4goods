package org.open4goods.services.referencedatasets.provider;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
 * ENERGY STAR certified computers V9 (plan 14 section 11, GOU-4169): the Socrata JSON of {@code rxdj-2c88}, one
 * {@link ReferenceRecord} per laptop model ({@code pd_id}) of the four laptop types; desktops, tablets and thin clients
 * are counted as {@value #REJECTED_NOT_LAPTOP}. No usable GTIN: the projection links the record by family
 * ({@code match: FAMILY}, P0-12).
 * <ul>
 * <li>{@code models}: {@code model_name}, {@code model_number} and the processor brand, as written. Dell writes its
 * regulatory model in the name and its commercial name in the number, HP the reverse. Never
 * {@code additional_model_information}: it cites other families and regional codes.</li>
 * <li>Attribute {@value #TEC}: the typical energy consumption of the model, kWh per year, as written. A row without a
 * positive TEC is counted as {@value #REJECTED_NO_TEC}: a missing value is not zero.</li>
 * <li>Attribute {@value #SPEC_VERSION}: {@value #VERSION}, the version of the ENERGY STAR computer specification the
 * model is certified to; the dataset holds version 9 only and has no version field (GOU-4171).</li>
 * </ul>
 * No {@link #familyPrecedence()}: the rows of one family ({@code X1605V} 15.4, {@code X1605VAP} 13.4) are distinct
 * models, none outranks the other.
 */
@Component
public class EnergyStarComputersProvider implements ReferenceDatasetProvider {

    /** Identifier of the source; {@code energy-star} is the appliance dataset of plan 14 sections 1 to 10. */
    public static final String ID = "energy-star-computers";

    /** The dataset, in one request: 1 850 rows on 2026-12-12, the default Socrata page is 1 000. */
    public static final URI DATASET = URI.create("https://data.energystar.gov/resource/rxdj-2c88.json?$limit=50000");

    /** Public page of the dataset, the record URL: the product finder page of a model is not verified. */
    public static final String PORTAL = "https://data.energystar.gov/d/rxdj-2c88";

    /** Typical energy consumption, kWh per year, ENERGY STAR version 9 test procedure. */
    public static final String TEC = "ENERGY_STAR_TEC_KWH";

    /** Version of the ENERGY STAR computer specification of the record, read as {@code ENERGY_STAR_CERTIFIED}. */
    public static final String SPEC_VERSION = "ENERGY_STAR_SPEC_VERSION";

    /** The specification version of every row of {@code rxdj-2c88}, "ENERGY STAR Certified Computers V9.0". */
    public static final String VERSION = "9";

    /** Payload key of the ENERGY STAR type as written ({@code Notebook}, {@code Mobile Workstation}). */
    public static final String TYPE = "type";

    /** Rejection reason of a row of another computer type. */
    public static final String REJECTED_NOT_LAPTOP = "NOT_LAPTOP";

    /** Rejection reason of a laptop row without a positive TEC. */
    public static final String REJECTED_NO_TEC = "NO_TEC";

    /** Vertical of the records. */
    static final String VERTICAL = "laptop";

    /** The ENERGY STAR types of a laptop, upper case. */
    static final Set<String> LAPTOP_TYPES = Set.of("NOTEBOOK", "TWO-IN-ONE NOTEBOOK", "RUGGEDIZED NOTEBOOK",
            "MOBILE WORKSTATION");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<URI> resolveDownloadUrls() {
        return List.of(DATASET);
    }

    /**
     * @param source the dataset file, a JSON array, or a folder whose regular files each hold one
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
                    JsonNode row = rows.next();
                    if (!LAPTOP_TYPES.contains(text(row, "type").toUpperCase(Locale.ROOT))) {
                        report.reject(REJECTED_NOT_LAPTOP);
                        continue;
                    }
                    ReferenceRecord record = record(row);
                    if (record == null) {
                        report.reject(REJECTED_NO_TEC);
                    } else {
                        records.add(record);
                    }
                }
            }
        }
        return records.stream();
    }

    /** The record of a laptop row, {@code null} without a positive TEC. */
    static ReferenceRecord record(JsonNode row) {
        String tec = text(row, "tec_of_model_kwh");
        if (!isPositive(tec)) {
            return null;
        }
        Set<String> models = new LinkedHashSet<>();
        Stream.of("model_name", "model_number", "processor_brand").map(field -> text(row, field))
                .filter(StringUtils::isNotBlank).forEach(models::add);
        Map<String, Object> payload = new HashMap<>();
        payload.put(TYPE, text(row, "type"));
        return new ReferenceRecord(text(row, "pd_id"), Set.of(), StringUtils.trimToNull(text(row, "brand_name")), models,
                VERTICAL, Map.of(TEC, tec, SPEC_VERSION, VERSION), payload, PORTAL, date(text(row, "date_certified")),
                RecordState.ACTIVE);
    }

    private static boolean isPositive(String value) {
        try {
            return !value.isEmpty() && new BigDecimal(value).signum() > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** A Socrata floating timestamp ({@code 2025-06-24T00:00:00.000}), read as UTC. */
    private static Instant date(String value) {
        try {
            return value.isEmpty() ? null : LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(JsonNode row, String field) {
        return row.path(field).asString("").strip();
    }
}
