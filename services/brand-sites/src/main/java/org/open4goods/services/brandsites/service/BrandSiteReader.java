package org.open4goods.services.brandsites.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.CategoryRule;
import org.open4goods.services.brandsites.model.BrandPageRecord;
import org.open4goods.services.brandsites.model.BrandReadReport;
import org.open4goods.services.brandsites.model.BrandSiteState;
import org.open4goods.services.brandsites.model.BrandSitemap;
import org.open4goods.services.brandsites.model.PageOutcome;
import org.open4goods.services.brandsites.model.PageRow;
import org.open4goods.services.brandsites.service.BrandHttpClient.Fetch;
import org.open4goods.services.brandsites.service.SessionStopException.Kind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import crawlercommons.sitemaps.AbstractSiteMap;
import crawlercommons.sitemaps.SiteMap;
import crawlercommons.sitemaps.SiteMapIndex;
import crawlercommons.sitemaps.SiteMapParser;
import crawlercommons.sitemaps.SiteMapURL;

/**
 * Reads the product pages of one brand into the {@link BrandSiteStore} (ADR 0028, sections 3 and 4). One call is
 * one session: robots.txt, the sitemap (read again each month), then the pages due, the pages of
 * {@link #BrandSiteReader priority references} first. The session keeps no cursor: an interrupted session goes on
 * with the next one, which skips the fresh pages.
 * <p>
 * A page is a product only with a valid GTIN and the reference of its address. A reading that loses the GTIN, the
 * category or every listed label never replaces a product already stored, and counts as poor. The reader stops
 * the brand for the session on a refusal of the site, and suspends it after three refused sessions in a row or
 * when more than {@value #POOR_LIMIT} of the last {@value #POOR_WINDOW} pages are poor.
 * <p>
 * Once the pages are read, the session downloads the missing images of the stored pages ({@link BrandImageDownloader}).
 * <p>
 * Calls are not safe from several threads: the api runs the sessions one by one.
 */
public class BrandSiteReader {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandSiteReader.class);

    /** A page is read again after this delay, plus 0 to 30 days given by its reference. */
    static final Duration PAGE_FRESHNESS = Duration.ofDays(180);
    static final int PAGE_SPREAD_DAYS = 31;
    /** The sitemap is read again after this delay. */
    static final Duration SITEMAP_FRESHNESS = Duration.ofDays(30);
    /** Refused sessions in a row that suspend the brand. */
    static final int MAX_REFUSED_SESSIONS = 3;
    static final int POOR_WINDOW = 50;
    static final int POOR_LIMIT = 10;
    private static final int MAX_CHILD_SITEMAPS = 100;

    private final BrandSiteCatalog catalog;
    private final BrandSiteStore store;
    private final BarcodeValidationService barcodes;
    private final Clock clock;
    private final HttpClient http;
    private final HostThrottle throttle = new HostThrottle();
    private final Function<String, Set<String>> priorityReferences;
    private final BrandImageDownloader images;
    private final Duration answerTimeout;
    private final PageExtractor extractor = new PageExtractor();

    /**
     * @param catalog the brand files
     * @param store the store
     * @param barcodes the GTIN check of the proof
     * @param clock the clock of the dates and of the freshness
     * @param http the JDK client, without redirects ({@link BrandHttpClient#defaultHttpClient()})
     * @param priorityReferences brand to the references read first (products with an offer)
     */
    public BrandSiteReader(BrandSiteCatalog catalog, BrandSiteStore store, BarcodeValidationService barcodes, Clock clock,
            HttpClient http, Function<String, Set<String>> priorityReferences) {
        this(catalog, store, barcodes, clock, http, priorityReferences, BrandImageTarget.NONE);
    }

    /**
     * @param catalog the brand files
     * @param store the store
     * @param barcodes the GTIN check of the proof
     * @param clock the clock of the dates and of the freshness
     * @param http the JDK client, without redirects ({@link BrandHttpClient#defaultHttpClient()})
     * @param priorityReferences brand to the references read first (products with an offer)
     * @param imageTarget the images wanted and where their files go
     */
    public BrandSiteReader(BrandSiteCatalog catalog, BrandSiteStore store, BarcodeValidationService barcodes, Clock clock,
            HttpClient http, Function<String, Set<String>> priorityReferences, BrandImageTarget imageTarget) {
        this(catalog, store, barcodes, clock, http, priorityReferences, imageTarget, BrandHttpClient.ANSWER_TIMEOUT);
    }

    /** For the tests: the longest answer accepted is given. */
    BrandSiteReader(BrandSiteCatalog catalog, BrandSiteStore store, BarcodeValidationService barcodes, Clock clock,
            HttpClient http, Function<String, Set<String>> priorityReferences, BrandImageTarget imageTarget,
            Duration answerTimeout) {
        this.catalog = catalog;
        this.store = store;
        this.barcodes = barcodes;
        this.clock = clock;
        this.http = http;
        this.priorityReferences = priorityReferences;
        this.images = new BrandImageDownloader(store, clock, http, throttle, imageTarget, answerTimeout);
        this.answerTimeout = answerTimeout;
    }

    /**
     * Runs one session of a brand.
     *
     * @param brand a brand of the catalog
     * @return the report of the session, also stored as {@code <brand>/_report.json}
     * @throws InterruptedException when the thread is interrupted; the session stays open, to be resumed
     */
    public BrandReadReport read(String brand) throws InterruptedException {
        List<BrandSite> sites = catalog.sites(brand);
        BrandSiteState state = store.state(brand);
        BrandReadReport report = new BrandReadReport();
        report.setBrand(brand);
        report.setStartedAt(clock.instant());
        report.setResumed(state.isInterrupted());
        if (state.isSuspended()) {
            report.setMode(BrandReadReport.Mode.SUSPENDED);
            report.setSuspended(true);
            report.setStopReason(state.getSuspendedReason());
            return finish(report, state, false);
        }
        state.setSessionStartedAt(report.getStartedAt());
        store.save(brand, state);
        boolean probe = state.isProbePending();
        report.setMode(probe ? BrandReadReport.Mode.PROBE : BrandReadReport.Mode.FULL);
        try {
            for (BrandSite site : sites) {
                BrandHttpClient client = new BrandHttpClient(site, http, throttle, answerTimeout);
                client.loadRobots();
                if (!probe) {
                    readSite(site, client, state, report);
                }
            }
            if (probe) {
                state.setProbePending(false);
            } else {
                state.setRefusedSessions(0);
                images.download(sites, state, report);
            }
        } catch (SessionStopException e) {
            report.setStopReason(e.getMessage());
            if (e.getKind() == Kind.REFUSED) {
                report.setRefused(true);
                state.setRefusedSessions(state.getRefusedSessions() + 1);
                state.setProbePending(true);
                if (state.getRefusedSessions() >= MAX_REFUSED_SESSIONS) {
                    suspend(state, report, MAX_REFUSED_SESSIONS + " refused sessions in a row, last: " + e.getMessage());
                }
            } else if (e.getKind() == Kind.BROKEN_READER) {
                suspend(state, report, e.getMessage());
            }
        } catch (InterruptedException e) {
            report.setStopReason("interrupted");
            finish(report, state, false);
            throw e;
        }
        return finish(report, state, true);
    }

    /**
     * Enables a suspended brand again: a person checked the site and the reader.
     *
     * @param brand a brand of the catalog
     * @return the state after the change
     */
    public BrandSiteState enableAgain(String brand) {
        catalog.sites(brand);
        BrandSiteState state = store.state(brand);
        state.setSuspended(false);
        state.setSuspendedReason(null);
        state.setSuspendedAt(null);
        state.setRefusedSessions(0);
        state.setRefusedImageSessions(0);
        state.setImageProbePending(false);
        state.setRecentPoorReadings(List.of());
        store.save(brand, state);
        LOGGER.warn("Brand site reader of {} enabled again by a person", brand);
        return state;
    }

    private BrandReadReport finish(BrandReadReport report, BrandSiteState state, boolean ended) {
        report.setEndedAt(clock.instant());
        if (ended) {
            state.setSessionEndedAt(report.getEndedAt());
        }
        store.save(report.getBrand(), state);
        store.save(report);
        LOGGER.info("Brand site session: {}", report.summary());
        return report;
    }

    private void suspend(BrandSiteState state, BrandReadReport report, String reason) {
        state.setSuspended(true);
        state.setSuspendedReason(reason);
        state.setSuspendedAt(clock.instant());
        report.setSuspended(true);
        LOGGER.warn("Brand site reader of {} suspended until a person enables it again: {}", report.getBrand(), reason);
    }

    private void readSite(BrandSite site, BrandHttpClient client, BrandSiteState state, BrandReadReport report)
            throws SessionStopException, InterruptedException {
        List<String> urls = sitemap(site, client);
        report.setSitemapUrls(report.getSitemapUrls() + urls.size());
        Map<String, Due> due = new LinkedHashMap<>();
        Instant now = clock.instant();
        for (String url : urls) {
            Optional<String> reference = site.reference(url);
            if (reference.isEmpty()) {
                report.setNonProductUrls(report.getNonProductUrls() + 1);
                continue;
            }
            if (due.containsKey(reference.get())) {
                continue;
            }
            CategoryRule rule = null;
            if (site.categoryFromUrl()) {
                String path = URI.create(url).getPath();
                rule = site.category(path).orElse(null);
                if (rule == null) {
                    BrandReadReport.increment(report.getOutOfScope(), path.substring(0, path.lastIndexOf('/') + 1));
                    continue;
                }
            }
            if (!isDue(store.page(site.brand(), reference.get()).orElse(null), now)) {
                report.setFresh(report.getFresh() + 1);
                continue;
            }
            due.put(reference.get(), new Due(url, reference.get(), rule));
        }
        Set<String> priority = priorityReferences.apply(site.brand());
        List<Due> work = new ArrayList<>(due.values());
        work.sort(Comparator.comparing((Due item) -> !priority.contains(item.reference())));
        report.setLeft(report.getLeft() + work.size());
        for (Due item : work) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
            readPage(site, client, item, state, report);
            report.setLeft(report.getLeft() - 1);
        }
    }

    /** Page addresses of the site: the stored sitemap when fresh, else the sitemaps read again. */
    private List<String> sitemap(BrandSite site, BrandHttpClient client) throws SessionStopException, InterruptedException {
        Optional<BrandSitemap> stored = store.sitemap(site.brand(), site.definition().id());
        if (stored.isPresent() && stored.get().readAt().plus(SITEMAP_FRESHNESS).isAfter(clock.instant())) {
            return stored.get().urls();
        }
        SiteMapParser parser = new SiteMapParser(false);
        Set<String> urls = new LinkedHashSet<>();
        List<URI> pending = new ArrayList<>(site.definition().sitemaps().stream().map(URI::create).toList());
        int read = 0;
        while (!pending.isEmpty() && read < MAX_CHILD_SITEMAPS) {
            URI uri = pending.removeFirst();
            read++;
            Fetch fetch = client.fetch(uri, target -> Optional.empty());
            if (fetch.response() == null || fetch.response().status() != 200) {
                throw new SessionStopException(Kind.ERROR, "sitemap " + uri + ": "
                        + (fetch.response() == null ? fetch.refusal() : "HTTP " + fetch.response().status()));
            }
            try {
                AbstractSiteMap parsed = parser.parseSiteMap(fetch.response().body(), fetch.finalUri().toURL());
                if (parsed instanceof SiteMapIndex index) {
                    index.getSitemaps().forEach(child -> pending.add(URI.create(child.getUrl().toString())));
                } else if (parsed instanceof SiteMap map) {
                    for (SiteMapURL entry : map.getSiteMapUrls()) {
                        urls.add(entry.getUrl().toString());
                    }
                }
            } catch (Exception e) {
                throw new SessionStopException(Kind.ERROR, "sitemap " + uri + " unreadable: " + e.getClass().getSimpleName());
            }
        }
        BrandSitemap sitemap = new BrandSitemap(clock.instant(), List.copyOf(urls));
        store.save(site.brand(), site.definition().id(), sitemap);
        return sitemap.urls();
    }

    private void readPage(BrandSite site, BrandHttpClient client, Due item, BrandSiteState state, BrandReadReport report)
            throws SessionStopException, InterruptedException {
        URI uri = URI.create(item.url());
        if (!client.isAllowed(uri)) {
            report.setRobotsForbidden(report.getRobotsForbidden() + 1);
            return;
        }
        report.setRequested(report.getRequested() + 1);
        Fetch fetch = client.fetch(uri, target -> site.reference(target.toString())
                .filter(other -> !other.equals(item.reference()))
                .map(other -> "redirect to another product: " + other));
        Optional<BrandPageRecord> stored = store.page(site.brand(), item.reference());
        Instant now = clock.instant();
        if (fetch.response() == null) {
            report.setRedirectsRefused(report.getRedirectsRefused() + 1);
            LOGGER.info("Brand site {}: {} refused, {}", site.brand(), item.url(), fetch.refusal());
            keepOrStore(site, item, stored, unproven(item, fetch.finalUri().toString(), null, 0, now), report);
            return;
        }
        int status = fetch.response().status();
        if (status == 404 || status == 410) {
            report.setGone(report.getGone() + 1);
            store.save(site.brand(), stored.map(page -> page.withOutcome(PageOutcome.GONE, status, now))
                    .orElseGet(() -> new BrandPageRecord(item.url(), fetch.finalUri().toString(), item.reference(), null,
                            null, null, List.of(), List.of(), now, now, null, PageOutcome.GONE, status)));
            return;
        }
        if (status != 200) {
            report.setServerErrors(report.getServerErrors() + 1);
            return;
        }
        String html = new String(fetch.response().body(), charset(fetch.response().contentType()));
        ExtractedPage page = extractor.extract(site, html, fetch.finalUri().toString());
        String gtin = gtin(page.gtin());
        if (gtin == null && isControlPage(site, html)) {
            throw new SessionStopException(Kind.REFUSED, "control page on " + item.url());
        }
        String category = site.categoryFromUrl() ? item.rule().match() : page.category();
        CategoryRule rule = site.categoryFromUrl() ? item.rule() : site.category(category).orElse(null);
        if (rule == null && (category != null || gtin != null)) {
            BrandReadReport.increment(report.getOutOfScope(), category == null ? "(none)" : category);
            keepOrStore(site, item, stored, new BrandPageRecord(item.url(), fetch.finalUri().toString(), item.reference(),
                    null, category, null, List.of(), List.of(), now, now, null, PageOutcome.OUT_OF_SCOPE, status), report);
            if (category == null) {
                // a product page that lost its category: the category mark may be broken
                recordPoor(state, true);
                checkPoor(state);
            }
            return;
        }
        long listed = page.rows().stream().filter(row -> site.target(row.label()).isPresent()).count();
        boolean poor = gtin == null || listed == 0;
        recordPoor(state, poor);
        boolean proven = gtin != null && item.reference().equals(BrandSiteText.reference(page.reference()));
        if (poor && stored.filter(p -> p.outcome() == PageOutcome.PRODUCT).isPresent()) {
            report.setKept(report.getKept() + 1);
        } else if (!proven) {
            report.setUnproven(report.getUnproven() + 1);
            keepOrStore(site, item, stored, unproven(item, fetch.finalUri().toString(), category, status, now), report);
        } else {
            report.setProducts(report.getProducts() + 1);
            Set<String> targets = new LinkedHashSet<>();
            for (PageRow row : page.rows()) {
                site.target(row.label()).ifPresentOrElse(targets::add,
                        () -> BrandReadReport.increment(report.getUnlistedLabels(), row.label()));
            }
            targets.forEach(target -> BrandReadReport.increment(report.getAttributes(), target));
            store.save(site.brand(), new BrandPageRecord(item.url(), fetch.finalUri().toString(), item.reference(), gtin,
                    category, rule.vertical(), page.rows(), page.images(), now, now, hash(gtin, page), PageOutcome.PRODUCT,
                    status));
        }
        checkPoor(state);
    }

    /**
     * A refused, unproven or out of scope reading never replaces a product: it is stored only when no product is.
     */
    private void keepOrStore(BrandSite site, Due item, Optional<BrandPageRecord> stored, BrandPageRecord reading,
            BrandReadReport report) {
        if (stored.filter(p -> p.outcome() == PageOutcome.PRODUCT).isPresent()) {
            report.setKept(report.getKept() + 1);
        } else {
            store.save(site.brand(), reading);
        }
    }

    private static BrandPageRecord unproven(Due item, String finalUrl, String category, int status, Instant now) {
        return new BrandPageRecord(item.url(), finalUrl, item.reference(), null, category, null, List.of(), List.of(), now,
                now, null, PageOutcome.UNPROVEN, status);
    }

    private static void recordPoor(BrandSiteState state, boolean poor) {
        List<Boolean> window = new ArrayList<>(state.getRecentPoorReadings());
        window.add(poor);
        while (window.size() > POOR_WINDOW) {
            window.removeFirst();
        }
        state.setRecentPoorReadings(window);
    }

    private static void checkPoor(BrandSiteState state) throws SessionStopException {
        long poor = state.getRecentPoorReadings().stream().filter(Boolean::booleanValue).count();
        if (poor > POOR_LIMIT) {
            state.setRecentPoorReadings(List.of());
            throw new SessionStopException(Kind.BROKEN_READER,
                    "broken reader: " + poor + " of the last " + POOR_WINDOW
                            + " pages lost the GTIN, the category or every label");
        }
    }

    /**
     * @param page a stored page, or null
     * @param now the current date
     * @return {@code true} when the page must be read: never read, or read more than 180 days ago plus a spread of
     *         0 to 30 days given by its reference
     */
    static boolean isDue(BrandPageRecord page, Instant now) {
        if (page == null || page.checkedAt() == null) {
            return true;
        }
        Duration spread = Duration.ofDays(Math.floorMod(page.reference().hashCode(), PAGE_SPREAD_DAYS));
        return !page.checkedAt().plus(PAGE_FRESHNESS).plus(spread).isAfter(now);
    }

    private String gtin(String raw) {
        if (raw == null) {
            return null;
        }
        String digits = raw.replaceAll("[\\s-]", "");
        if (!digits.matches("\\d{8,14}") || barcodes.verdict(digits) != BarcodeValidationService.Verdict.ACCEPTED) {
            return null;
        }
        return barcodes.sanitize(digits).getValue();
    }

    static boolean isControlPage(BrandSite site, String html) {
        Collection<String> markers = site.definition().controlPageMarkers();
        return markers != null && markers.stream().anyMatch(html::contains);
    }

    private static Charset charset(String contentType) {
        if (contentType != null) {
            for (String part : contentType.split(";")) {
                String value = part.strip();
                if (value.regionMatches(true, 0, "charset=", 0, 8)) {
                    try {
                        return Charset.forName(value.substring(8).replace("\"", "").strip());
                    } catch (IllegalArgumentException e) {
                        return StandardCharsets.UTF_8;
                    }
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static String hash(String gtin, ExtractedPage page) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(gtin.getBytes(StandardCharsets.UTF_8));
            for (PageRow row : page.rows()) {
                digest.update(("\n" + row.label() + "\t" + row.value()).getBytes(StandardCharsets.UTF_8));
            }
            for (String image : page.images()) {
                digest.update(("\n" + image).getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing", e);
        }
    }

    /** A page due in this session. */
    private record Due(String url, String reference, CategoryRule rule) {
    }
}
