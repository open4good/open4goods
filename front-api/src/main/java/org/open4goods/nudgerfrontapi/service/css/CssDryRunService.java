package org.open4goods.nudgerfrontapi.service.css;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;

import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService.MerchantDomain;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.google.protobuf.util.JsonFormat;
import com.google.shopping.css.v1.CssProductInput;

/**
 * CSS dry run (GOU-2080): evaluates every product of every enabled vertical and writes, in
 * {@code front.css.output-directory}, one NDJSON file per vertical (one {@link CssProductInput} per line, protobuf
 * {@code JsonFormat}) and the report ({@code report.json}, {@code report.md}). Runs on demand, at startup
 * ({@link CssDryRunStartupRunner}) or on {@code front.css.dry-run-cron} (GOU-4497), never two at a time.
 * <p>
 * Nothing is sent to Google: no CSS client is created.
 * </p>
 */
@Service
@ConditionalOnProperty(prefix = "front.css", name = "enabled", havingValue = "true")
public class CssDryRunService {

    private static final Logger LOGGER = LoggerFactory.getLogger(CssDryRunService.class);
    private static final String REPORT_FILE = "report.json";
    /** Present while the last run failed (GOU-4496), deleted by the next run that ends. */
    static final String FAILURE_FILE = "report-failure.json";
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private final ProductRepository productRepository;
    private final VerticalsConfigService verticalsConfigService;
    private final MerchantDomainsService merchantDomainsService;
    private final CssEligibilityService eligibilityService;
    private final CssProductInputMapper mapper;
    private final CssProperties properties;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicReference<CssDryRunReport> last = new AtomicReference<>();

    /**
     * @param productRepository      product index
     * @param verticalsConfigService vertical configurations
     * @param merchantDomainsService merchant domain rules
     * @param eligibilityService     eligibility rules
     * @param mapper                 product to CssProductInput mapping
     * @param properties             CSS settings
     */
    @Autowired
    public CssDryRunService(ProductRepository productRepository, VerticalsConfigService verticalsConfigService,
            MerchantDomainsService merchantDomainsService, CssEligibilityService eligibilityService,
            CssProductInputMapper mapper, CssProperties properties) {
        this(productRepository, verticalsConfigService, merchantDomainsService, eligibilityService, mapper,
                properties, Clock.systemUTC());
    }

    CssDryRunService(ProductRepository productRepository, VerticalsConfigService verticalsConfigService,
            MerchantDomainsService merchantDomainsService, CssEligibilityService eligibilityService,
            CssProductInputMapper mapper, CssProperties properties, Clock clock) {
        this.productRepository = productRepository;
        this.verticalsConfigService = verticalsConfigService;
        this.merchantDomainsService = merchantDomainsService;
        this.eligibilityService = eligibilityService;
        this.mapper = mapper;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * @return true while a run is in progress
     */
    public boolean isRunning() {
        return running.get();
    }

    /**
     * @return the report of the last completed run, or null when none since startup
     */
    public CssDryRunReport lastReport() {
        return last.get();
    }

    /**
     * Reads the last report written in {@code front.css.output-directory}, whatever the run that wrote it (survives a
     * restart). Never starts a run.
     *
     * @return the report (aggregates only), empty with a WARN log when the file is missing or unreadable
     */
    public Optional<CssDryRunReport> persistedReport() {
        return Optional.ofNullable(readPersistedReport().report());
    }

    /**
     * Same read as {@link #persistedReport()}, telling a missing report (no run yet) from an unreadable one (a
     * failure), for {@code GET /api/metriks/css} (GOU-4498). Never throws, never starts a run; logs a WARN when the
     * report is missing or unreadable.
     *
     * @return the outcome, with the report only when {@link PersistedReport.State#PRESENT}
     */
    public PersistedReport readPersistedReport() {
        Path file = Path.of(properties.getOutputDirectory()).resolve(REPORT_FILE);
        if (!Files.isRegularFile(file)) {
            LOGGER.warn("CSS dry run report {} not found", file);
            return PersistedReport.ABSENT;
        }
        try {
            CssDryRunReport report = JSON.readValue(file.toFile(), CssDryRunReport.class);
            if (report == null || report.generatedAt() == null || report.verticals() == null) {
                LOGGER.warn("CSS dry run report {} incomplete, ignored", file);
                return PersistedReport.UNREADABLE;
            }
            if (Files.exists(file.resolveSibling(FAILURE_FILE))) {
                LOGGER.warn("CSS dry run report {} followed by a failed run", file);
                return new PersistedReport(PersistedReport.State.FAILED, report);
            }
            return new PersistedReport(PersistedReport.State.PRESENT, report);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("CSS dry run report {} unreadable: {}", file, e.getMessage());
            return PersistedReport.UNREADABLE;
        }
    }

    /**
     * Outcome of {@link #readPersistedReport()}.
     *
     * @param state  whether the report is present, missing or unreadable
     * @param report the report when {@link State#PRESENT} or {@link State#FAILED}, null otherwise
     */
    public record PersistedReport(State state, CssDryRunReport report) {

        static final PersistedReport ABSENT = new PersistedReport(State.ABSENT, null);
        static final PersistedReport UNREADABLE = new PersistedReport(State.UNREADABLE, null);

        /** Outcome of the read. */
        public enum State {
            /** The report was read. */
            PRESENT,
            /** No report file: no dry run has completed in the output directory yet. */
            ABSENT,
            /** The file exists but cannot be read or is incomplete: a failure. */
            UNREADABLE,
            /** The report was read, but the run after it failed (GOU-4496): its figures are no longer current. */
            FAILED
        }
    }

    /**
     * Scheduled entry point ({@code front.css.dry-run-cron}, disabled by default): same path as the admin endpoint,
     * skipped when a run is in progress.
     */
    @Scheduled(cron = "${front.css.dry-run-cron:-}")
    public void scheduledRun() {
        if (start()) {
            LOGGER.info("Scheduled CSS dry run started");
        } else {
            LOGGER.warn("Scheduled CSS dry run skipped: a run is already in progress");
        }
    }

    /**
     * Starts a run in a dedicated thread.
     *
     * @return false when a run is already in progress
     */
    public boolean start() {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        Thread thread = new Thread(() -> {
            try {
                run();
            } catch (Exception e) {
                LOGGER.error("CSS dry run failed", e);
            } finally {
                running.set(false);
            }
        }, "css-dry-run");
        thread.setDaemon(true);
        thread.start();
        return true;
    }

    /**
     * Runs synchronously: files are written, then the report is kept as the last one.
     *
     * @return the report
     * @throws IOException when the output directory cannot be written
     */
    public CssDryRunReport run() throws IOException {
        Path directory = Path.of(properties.getOutputDirectory());
        Files.createDirectories(directory);
        // NDJSON files written aside, then moved once every vertical is read: a failed run leaves the previous
        // report and its files as they were (GOU-4496)
        Map<Path, Path> written = new LinkedHashMap<>();
        try {
            Function<String, MerchantDomain> resolver = merchantDomainsService.domainResolver();
            Map<String, CssDryRunReport.VerticalReport> verticals = new TreeMap<>();
            for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault(true)) {
                Path tmp = directory.resolve(vertical.getId() + ".ndjson.tmp");
                written.put(tmp, directory.resolve(vertical.getId() + ".ndjson"));
                verticals.put(vertical.getId(), runVertical(vertical, resolver, tmp));
            }
            CssDryRunReport report = new CssDryRunReport(clock.instant().toString(), verticals);
            for (Map.Entry<Path, Path> file : written.entrySet()) {
                Files.move(file.getKey(), file.getValue(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            }
            // Atomic replacement: a concurrent persistedReport() reads the previous report or the new one, never half
            Path tmp = directory.resolve(REPORT_FILE + ".tmp");
            JSON.writeValue(tmp.toFile(), report);
            Files.move(tmp, directory.resolve(REPORT_FILE), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            Files.writeString(directory.resolve("report.md"), report.toMarkdown(), StandardCharsets.UTF_8);
            Files.deleteIfExists(directory.resolve(FAILURE_FILE));
            last.set(report);
            LOGGER.warn("CSS dry run: {} eligible / {} examined, files in {}", report.eligible(), report.examined(),
                    directory);
            return report;
        } catch (IOException | RuntimeException e) {
            for (Path tmp : written.keySet()) {
                Files.deleteIfExists(tmp);
            }
            // The previous report stays, marked as followed by a failed run: never shown "ok" again (GOU-4496)
            Map<String, String> failure = new LinkedHashMap<>();
            failure.put("failedAt", clock.instant().toString());
            failure.put("cause", e.getClass().getSimpleName());
            JSON.writeValue(directory.resolve(FAILURE_FILE).toFile(), failure);
            LOGGER.warn("CSS dry run failed ({}), previous report kept and marked as failed", e.toString());
            throw e;
        }
    }

    private CssDryRunReport.VerticalReport runVertical(VerticalConfig vertical,
            Function<String, MerchantDomain> resolver, Path file) throws IOException {
        long examined = 0;
        long eligible = 0;
        CssDryRunReport.ImageReport images = CssDryRunReport.ImageReport.NONE;
        CssHeadlineStock headlineStock = CssHeadlineStock.NONE;
        Map<String, Long> unconfirmedBySource = new TreeMap<>();
        Map<String, CssHeadlineDelivery> deliveryBySource = new TreeMap<>();
        Map<CssExclusionReason, Long> exclusions = new EnumMap<>(CssExclusionReason.class);
        JsonFormat.Printer printer = JsonFormat.printer().omittingInsignificantWhitespace();
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8); Stream<Product> products = productRepository.getProductsMatchingVerticalId(vertical)) {
            for (var it = products.iterator(); it.hasNext();) {
                Product product = it.next();
                examined++;
                CssEligibility result = eligibilityService.evaluate(product, vertical, resolver);
                if (result.stockMeasured()) {
                    AggregatedPrice headline = result.headlineOffer();
                    headlineStock = headlineStock.plus(headline.getStockStatus());
                    if (headline.getStockStatus() != InStock.INSTOCK) {
                        unconfirmedBySource.merge(headline.getDatasourceName(), 1L, Long::sum);
                    }
                }
                if (result.deliveryMeasured()) {
                    CssHeadlineDelivery.count(deliveryBySource, result.headlineOffer());
                }
                if (result.eligible()) {
                    out.write(printer.print(mapper.map(product, vertical)));
                    out.newLine();
                    eligible++;
                    images = images.plus(eligibilityService.addedText(product));
                } else {
                    result.reasons().forEach(r -> exclusions.merge(r, 1L, Long::sum));
                }
            }
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        return new CssDryRunReport.VerticalReport(examined, eligible, exclusions, images, headlineStock,
                unconfirmedBySource, deliveryBySource);
    }
}
