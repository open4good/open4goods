package org.open4goods.services.brandsites.model;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

/**
 * Report of one reading session of a brand, {@code <brand>/_report.json} and one log line (ADR 0028, section 4):
 * pages read, proven, gone, out of scope, refusals and attributes found.
 */
public class BrandReadReport {

    /** Kind of session. */
    public enum Mode {
        /** Robots.txt, sitemap and the pages due. */
        FULL,
        /** Robots.txt alone, after a refused session. */
        PROBE,
        /** Nothing read: the brand is suspended. */
        SUSPENDED
    }

    private String brand;
    private Mode mode = Mode.FULL;
    private Instant startedAt;
    private Instant endedAt;
    private boolean resumed;
    private int sitemapUrls;
    private int nonProductUrls;
    private int fresh;
    private int requested;
    private int products;
    private int gone;
    private int unproven;
    private int kept;
    private int robotsForbidden;
    private int redirectsRefused;
    private int serverErrors;
    private int left;
    private boolean refused;
    private String stopReason;
    private boolean suspended;
    private int imagesDownloaded;
    private int imagesFailed;
    private int imageServerErrors;
    private int imagesLeft;
    private long imageBytes;
    private String imageStopReason;
    private final Map<String, Integer> outOfScope = new TreeMap<>();
    private final Map<String, Integer> attributes = new TreeMap<>();
    private final Map<String, Integer> unlistedLabels = new TreeMap<>();

    /**
     * Adds one to a counter of a map.
     *
     * @param counters the map
     * @param key the key
     */
    public static void increment(Map<String, Integer> counters, String key) {
        counters.merge(key == null ? "" : key, 1, Integer::sum);
    }

    /** @return one log line with the main counters */
    public String summary() {
        return "brand=" + brand + " mode=" + mode + " resumed=" + resumed + " sitemap=" + sitemapUrls + " fresh="
                + fresh + " requested=" + requested + " products=" + products + " gone=" + gone + " outOfScope="
                + outOfScope.values().stream().mapToInt(Integer::intValue).sum() + " unproven=" + unproven + " kept="
                + kept + " robotsForbidden=" + robotsForbidden + " redirectsRefused=" + redirectsRefused
                + " serverErrors=" + serverErrors + " left=" + left + " refused=" + refused + " stop=" + stopReason
                + " suspended=" + suspended + " images=" + imagesDownloaded + " imageMB="
                + imageBytes / (1024 * 1024) + " imagesFailed=" + imagesFailed + " imageServerErrors="
                + imageServerErrors + " imagesLeft=" + imagesLeft + " imageStop="
                + imageStopReason + " attributes=" + attributes;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(Instant endedAt) {
        this.endedAt = endedAt;
    }

    /** @return {@code true} when the previous session of the brand was interrupted */
    public boolean isResumed() {
        return resumed;
    }

    public void setResumed(boolean resumed) {
        this.resumed = resumed;
    }

    public int getSitemapUrls() {
        return sitemapUrls;
    }

    public void setSitemapUrls(int sitemapUrls) {
        this.sitemapUrls = sitemapUrls;
    }

    public int getNonProductUrls() {
        return nonProductUrls;
    }

    public void setNonProductUrls(int nonProductUrls) {
        this.nonProductUrls = nonProductUrls;
    }

    /** @return the product pages not requested because their reading is fresh */
    public int getFresh() {
        return fresh;
    }

    public void setFresh(int fresh) {
        this.fresh = fresh;
    }

    /** @return the product pages requested in this session */
    public int getRequested() {
        return requested;
    }

    public void setRequested(int requested) {
        this.requested = requested;
    }

    /** @return the pages proven and stored as products */
    public int getProducts() {
        return products;
    }

    public void setProducts(int products) {
        this.products = products;
    }

    public int getGone() {
        return gone;
    }

    public void setGone(int gone) {
        this.gone = gone;
    }

    public int getUnproven() {
        return unproven;
    }

    public void setUnproven(int unproven) {
        this.unproven = unproven;
    }

    /** @return the poor readings that did not replace a good one */
    public int getKept() {
        return kept;
    }

    public void setKept(int kept) {
        this.kept = kept;
    }

    public int getRobotsForbidden() {
        return robotsForbidden;
    }

    public void setRobotsForbidden(int robotsForbidden) {
        this.robotsForbidden = robotsForbidden;
    }

    public int getRedirectsRefused() {
        return redirectsRefused;
    }

    public void setRedirectsRefused(int redirectsRefused) {
        this.redirectsRefused = redirectsRefused;
    }

    public int getServerErrors() {
        return serverErrors;
    }

    public void setServerErrors(int serverErrors) {
        this.serverErrors = serverErrors;
    }

    /** @return the product pages due and not read when the session ended */
    public int getLeft() {
        return left;
    }

    public void setLeft(int left) {
        this.left = left;
    }

    /** @return {@code true} when the site refused the session (401, 403, 429, 503, cut, control page) */
    public boolean isRefused() {
        return refused;
    }

    public void setRefused(boolean refused) {
        this.refused = refused;
    }

    public String getStopReason() {
        return stopReason;
    }

    public void setStopReason(String stopReason) {
        this.stopReason = stopReason;
    }

    public boolean isSuspended() {
        return suspended;
    }

    public void setSuspended(boolean suspended) {
        this.suspended = suspended;
    }

    /** @return the images downloaded in this session */
    public int getImagesDownloaded() {
        return imagesDownloaded;
    }

    public void setImagesDownloaded(int imagesDownloaded) {
        this.imagesDownloaded = imagesDownloaded;
    }

    /** @return the images asked in this session that gave no usable file */
    public int getImagesFailed() {
        return imagesFailed;
    }

    public void setImagesFailed(int imagesFailed) {
        this.imagesFailed = imagesFailed;
    }

    /** @return the images answered by a 5xx in this session, asked again in the next one */
    public int getImageServerErrors() {
        return imageServerErrors;
    }

    public void setImageServerErrors(int imageServerErrors) {
        this.imageServerErrors = imageServerErrors;
    }

    /** @return the images missing and not asked when the session ended */
    public int getImagesLeft() {
        return imagesLeft;
    }

    public void setImagesLeft(int imagesLeft) {
        this.imagesLeft = imagesLeft;
    }

    /** @return the size of the images downloaded in this session */
    public long getImageBytes() {
        return imageBytes;
    }

    public void setImageBytes(long imageBytes) {
        this.imageBytes = imageBytes;
    }

    /** @return why the images stopped before their end, null otherwise; the reading of the pages is not concerned */
    public String getImageStopReason() {
        return imageStopReason;
    }

    public void setImageStopReason(String imageStopReason) {
        this.imageStopReason = imageStopReason;
    }

    /** @return category to the number of pages out of scope */
    public Map<String, Integer> getOutOfScope() {
        return outOfScope;
    }

    /** @return catalog key or display name to the number of pages read in this session that hold it */
    public Map<String, Integer> getAttributes() {
        return attributes;
    }

    /** @return label not listed to the number of pages read in this session that hold it */
    public Map<String, Integer> getUnlistedLabels() {
        return unlistedLabels;
    }
}
