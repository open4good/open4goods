package org.open4goods.brand.service;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.brand.model.ProductRecall;
import org.open4goods.brand.model.RecallSource;
import org.open4goods.brand.service.BrandRecallService.RecallReader;
import org.open4goods.brand.service.BrandRecallService.SourcedRecall;

/**
 * Reads the Safety Gate alerts (EU rapid alert system for dangerous non-food products,
 * formerly RAPEX) from the XML weekly reports of the European Commission, in French:
 * the list of the weekly reports, then the {@code weeks} most recent reports it links to.
 * Published under CC0 1.0 (dataset {@code rapex-rapid-alert-system-non-food} on
 * data.europa.eu); a new report comes out every Friday.
 *
 * <p>The list is cached for {@code refreshInDays}. A published report does not change, so
 * each one is cached for {@link #REPORT_REFRESH_DAYS}: once the cache is warm, a refresh
 * downloads the list and the new report only. Reports are downloaded one after the other.
 * A report that cannot be read fails the whole load, so that the caller keeps its last
 * complete version.
 */
final class SafetyGateRecalls implements RecallReader {

    /** Cache duration of a published weekly report. */
    static final int REPORT_REFRESH_DAYS = 365;

    private static final DateTimeFormatter REPORT_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    private static final DateTimeFormatter ALERT_DATE = DateTimeFormatter.ofPattern("dd-MM-uuuu");
    private static final String LABEL_SEPARATOR = " – ";

    private final ResourceFetcher fetcher;
    private final String reportsUrl;
    private final int weeks;
    private final int refreshInDays;

    /**
     * Remote file, cached locally ({@code RemoteFileCachingService#getResource}).
     */
    @FunctionalInterface
    interface ResourceFetcher {

        /**
         * @return the cached file, which may not exist when the download failed without cached copy
         */
        File fetch(String url, Integer refreshInDays, String logLabel) throws Exception;
    }

    /**
     * Entry of the list of weekly reports.
     */
    record WeeklyReport(String reference, LocalDate date, String url) {
    }

    SafetyGateRecalls(ResourceFetcher fetcher, String reportsUrl, int weeks, int refreshInDays) {
        this.fetcher = fetcher;
        this.reportsUrl = reportsUrl;
        this.weeks = weeks;
        this.refreshInDays = refreshInDays;
    }

    @Override
    public List<SourcedRecall> read() throws Exception {
        List<WeeklyReport> reports = latestReports(
                records(cached(reportsUrl, refreshInDays, "Safety Gate weekly reports"), "weeklyReport"), weeks);
        List<SourcedRecall> recalls = new ArrayList<>();
        Set<String> references = new HashSet<>();
        for (WeeklyReport report : reports) {
            File file = cached(report.url(), REPORT_REFRESH_DAYS, "Safety Gate " + report.reference());
            Instant retrievedAt = Instant.ofEpochMilli(file.lastModified());
            for (Map<String, String> alert : records(file, "notifications")) {
                ProductRecall recall = toRecall(alert, retrievedAt);
                // An alert published again in a later report is kept once, from the most recent report
                if (recall == null || references.add(recall.reference())) {
                    recalls.add(new SourcedRecall(alert.get("brand"), recall));
                }
            }
        }
        return recalls;
    }

    private File cached(String url, int days, String label) throws Exception {
        File file = fetcher.fetch(url, days, label);
        if (file == null || !file.isFile()) {
            throw new FileNotFoundException("no cached copy of " + label);
        }
        return file;
    }

    /**
     * @return the {@code weeks} most recent weekly reports of the list, most recent first;
     *         entries without a reference, a date or a URL are skipped
     */
    static List<WeeklyReport> latestReports(List<Map<String, String>> entries, int weeks) {
        List<WeeklyReport> reports = new ArrayList<>();
        for (Map<String, String> entry : entries) {
            String reference = StringUtils.trimToNull(entry.get("reference"));
            String url = StringUtils.trimToNull(entry.get("URL"));
            if (reference == null || url == null) {
                continue;
            }
            try {
                reports.add(new WeeklyReport(reference, LocalDate.parse(entry.get("publicationDate").trim(),
                        REPORT_DATE), url));
            } catch (DateTimeParseException | NullPointerException e) {
                // Undated entry: skipped
            }
        }
        return reports.stream()
                .sorted(Comparator.comparing(WeeklyReport::date).reversed().thenComparing(WeeklyReport::reference))
                .limit(Math.max(weeks, 0))
                .toList();
    }

    /**
     * @return the alert, or {@code null} when its case number, date, product or link is missing
     */
    static ProductRecall toRecall(Map<String, String> alert, Instant retrievedAt) {
        String reference = StringUtils.trimToNull(alert.get("caseNumber"));
        String publishedAt = StringUtils.trimToNull(alert.get("publicationDate"));
        String url = StringUtils.trimToNull(alert.get("reference"));
        String label = Stream.of(alert.get("product"), alert.get("name"))
                .map(StringUtils::trimToNull)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.joining(LABEL_SEPARATOR));
        if (StringUtils.isAnyBlank(reference, publishedAt, url, label)) {
            return null;
        }
        LocalDate date;
        try {
            date = LocalDate.parse(publishedAt, ALERT_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
        return new ProductRecall(RecallSource.SAFETY_GATE, reference, date, label,
                StringUtils.trimToNull(alert.get("category")), StringUtils.trimToNull(alert.get("riskType")), url,
                retrievedAt);
    }

    /**
     * Reads the elements named {@code recordName} of an XML file as maps from the name of
     * their child elements to their text (CDATA included, empty for {@code xsi:nil}).
     * DTDs and external entities are disabled.
     */
    static List<Map<String, String>> records(File file, String recordName) throws Exception {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);

        List<Map<String, String>> records = new ArrayList<>();
        try (InputStream in = Files.newInputStream(file.toPath())) {
            XMLStreamReader reader = factory.createXMLStreamReader(in);
            try {
                Map<String, String> current = null;
                int recordDepth = -1;
                int depth = 0;
                String field = null;
                StringBuilder text = new StringBuilder();
                while (reader.hasNext()) {
                    switch (reader.next()) {
                        case XMLStreamConstants.START_ELEMENT -> {
                            depth++;
                            if (current == null && recordName.equals(reader.getLocalName())) {
                                current = new HashMap<>();
                                recordDepth = depth;
                            } else if (current != null && depth == recordDepth + 1) {
                                field = reader.getLocalName();
                                text.setLength(0);
                            }
                        }
                        case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                            if (field != null) {
                                text.append(reader.getText());
                            }
                        }
                        case XMLStreamConstants.END_ELEMENT -> {
                            if (current != null && depth == recordDepth + 1 && field != null) {
                                current.put(field, text.toString());
                                field = null;
                            } else if (current != null && depth == recordDepth) {
                                records.add(current);
                                current = null;
                            }
                            depth--;
                        }
                        default -> {
                            // Comments, processing instructions, whitespace outside fields
                        }
                    }
                }
            } finally {
                reader.close();
            }
        }
        return records;
    }
}
