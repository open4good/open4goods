package org.open4goods.services.brandsites.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import org.open4goods.services.brandsites.model.BrandImageFailures;
import org.open4goods.services.brandsites.model.BrandPageRecord;
import org.open4goods.services.brandsites.model.BrandReadReport;
import org.open4goods.services.brandsites.model.BrandSiteState;
import org.open4goods.services.brandsites.model.PageOutcome;
import org.open4goods.services.brandsites.service.BrandHttpClient.Fetch;
import org.open4goods.services.brandsites.service.SessionStopException.Kind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Downloads the images of the stored pages at the end of a session (ADR 0028, section 8), with the rules of
 * {@link BrandHttpClient}: the hosts of {@code image-hosts} only, robots.txt, one request per second and per host, stop
 * at the first refusal. The files go where the application reads its images, which then never asks a brand host.
 * <p>
 * It goes through the store, not through the pages read in the session: a page stored earlier gets its images too. An
 * image whose file exists is not asked again, one that failed is asked again after {@link #RETRY_DELAY}. A refusal of an
 * image host stops the images alone; after three sessions in a row, a person enables them again.
 */
class BrandImageDownloader {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandImageDownloader.class);

    /** Images asked in one session, about 50 minutes at one per second: the next brand waits for the end of this one. */
    static final int MAX_PER_SESSION = 3000;

    /** Delay before an image that gave no usable file is asked again. */
    static final Duration RETRY_DELAY = Duration.ofDays(30);

    private static final Set<String> CONTENT_TYPES = Set.of("image/webp", "image/png", "image/jpeg", "image/jpg",
            "image/gif");

    private final BrandSiteStore store;
    private final Clock clock;
    private final HttpClient http;
    private final HostThrottle throttle;
    private final BrandImageTarget target;

    BrandImageDownloader(BrandSiteStore store, Clock clock, HttpClient http, HostThrottle throttle,
            BrandImageTarget target) {
        this.store = store;
        this.clock = clock;
        this.http = http;
        this.throttle = throttle;
        this.target = target;
    }

    /**
     * @param sites the sites of the brand
     * @param state the state of the reader, updated with the refusals of the image hosts
     * @param report the report of the session, filled with the images
     * @throws InterruptedException when the thread is interrupted
     */
    void download(List<BrandSite> sites, BrandSiteState state, BrandReadReport report) throws InterruptedException {
        if (state.getRefusedImageSessions() >= BrandSiteReader.MAX_REFUSED_SESSIONS) {
            report.setImageStopReason("images suspended after " + state.getRefusedImageSessions()
                    + " refused sessions in a row");
            return;
        }
        String brand = report.getBrand();
        Instant now = clock.instant();
        Map<String, Instant> failures = new HashMap<>(store.imageFailures(brand).failedAt());
        failures.values().removeIf(failedAt -> !failedAt.plus(RETRY_DELAY).isAfter(now));
        try {
            for (BrandSite site : sites) {
                Set<String> missing = missing(site, failures);
                if (!missing.isEmpty()) {
                    download(site, missing, failures, state, report);
                }
            }
        } catch (SessionStopException e) {
            if (e.getKind() == Kind.REFUSED) {
                state.setRefusedImageSessions(state.getRefusedImageSessions() + 1);
                state.setImageProbePending(true);
            }
            report.setImageStopReason(e.getMessage());
            LOGGER.warn("Brand site {}: images stopped, {}", brand, e.getMessage());
        } finally {
            store.save(brand, new BrandImageFailures(failures));
        }
    }

    /** The images wanted that have no file and did not fail lately, page by page. */
    private Set<String> missing(BrandSite site, Map<String, Instant> failures) {
        Set<String> missing = new LinkedHashSet<>();
        if (site.imageOrigins().isEmpty()) {
            return missing;
        }
        Predicate<String> wanted = target.wanted(site.brand());
        store.pages(site.brand(), unreadable -> { })
                .filter(page -> page.outcome() == PageOutcome.PRODUCT && site.reference(page.url()).isPresent())
                .filter(page -> wanted.test(page.reference()))
                .sorted(Comparator.comparing(BrandPageRecord::reference))
                .flatMap(page -> site.images(page.images()).stream())
                .filter(url -> !failures.containsKey(url) && !Files.exists(target.file(url)))
                .forEach(missing::add);
        return missing;
    }

    private void download(BrandSite site, Set<String> missing, Map<String, Instant> failures, BrandSiteState state,
            BrandReadReport report) throws SessionStopException, InterruptedException {
        int left = report.getImagesLeft() + missing.size();
        report.setImagesLeft(left);
        BrandHttpClient client = BrandHttpClient.forImages(site, http, throttle);
        client.loadRobots();
        if (state.isImageProbePending()) {
            // as for the pages: after a refusal, one session of robots.txt alone
            state.setImageProbePending(false);
            report.setImageStopReason("robots.txt alone after a refusal");
            return;
        }
        for (String url : missing) {
            if (report.getImagesDownloaded() + report.getImagesFailed() >= MAX_PER_SESSION) {
                report.setImageStopReason("limit of " + MAX_PER_SESSION + " images per session");
                break;
            }
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
            download(site, client, url, failures, report);
            report.setImagesLeft(--left);
        }
        state.setRefusedImageSessions(0);
    }

    private void download(BrandSite site, BrandHttpClient client, String url, Map<String, Instant> failures,
            BrandReadReport report) throws SessionStopException, InterruptedException {
        Fetch fetch = client.fetch(URI.create(url), hop -> Optional.empty());
        String failure = failure(fetch);
        if (failure == null) {
            write(target.file(url), fetch.response().body());
            report.setImagesDownloaded(report.getImagesDownloaded() + 1);
            report.setImageBytes(report.getImageBytes() + fetch.response().body().length);
            return;
        }
        if (fetch.response() != null && fetch.response().status() == 200
                && BrandSiteReader.isControlPage(site, new String(fetch.response().body(), StandardCharsets.UTF_8))) {
            throw new SessionStopException(Kind.REFUSED, "control page on " + url);
        }
        LOGGER.info("Brand site {}: image {} left out, {}", site.brand(), url, failure);
        failures.put(url, clock.instant());
        report.setImagesFailed(report.getImagesFailed() + 1);
    }

    /** @return why the answer is not a usable image, null when it is one */
    private static String failure(Fetch fetch) {
        if (fetch.response() == null) {
            return fetch.refusal();
        }
        if (fetch.response().status() != 200) {
            return "HTTP " + fetch.response().status();
        }
        String header = fetch.response().contentType();
        String type = header == null ? "" : header.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        if (!CONTENT_TYPES.contains(type)) {
            return "content type '" + type + "'";
        }
        int size = fetch.response().body().length;
        return size == 0 ? "empty" : size > BrandHttpClient.MAX_IMAGE_BYTES ? "above " + BrandHttpClient.MAX_IMAGE_BYTES
                + " bytes" : null;
    }

    /**
     * Written aside then renamed: a stop of the api never leaves half an image. The file keeps the default rights, not
     * those of {@code createTempFile}: another application serves it.
     */
    private static void write(Path file, byte[] body) throws SessionStopException {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("." + file.getFileName() + ".tmp");
            try {
                Files.write(tmp, body);
                try {
                    Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new SessionStopException(Kind.ERROR, "cannot write " + file + ": " + e.getMessage());
        }
    }
}
