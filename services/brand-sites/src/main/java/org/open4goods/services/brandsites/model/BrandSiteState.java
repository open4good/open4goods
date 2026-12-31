package org.open4goods.services.brandsites.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * State of one brand reader, {@code <brand>/_state.json}. It holds no cursor: the work left is always the sitemap
 * minus the fresh pages (ADR 0028, section 4).
 */
public class BrandSiteState {

    private int refusedSessions;
    private boolean probePending;
    private boolean suspended;
    private String suspendedReason;
    private Instant suspendedAt;
    private Instant sessionStartedAt;
    private Instant sessionEndedAt;
    private int refusedImageSessions;
    private boolean imageProbePending;
    private List<Boolean> recentPoorReadings = new ArrayList<>();

    /** @return the number of refused sessions in a row */
    public int getRefusedSessions() {
        return refusedSessions;
    }

    public void setRefusedSessions(int refusedSessions) {
        this.refusedSessions = refusedSessions;
    }

    /** @return {@code true} when the next session reads robots.txt alone, after a refused session */
    public boolean isProbePending() {
        return probePending;
    }

    public void setProbePending(boolean probePending) {
        this.probePending = probePending;
    }

    /** @return {@code true} when the brand stays stopped until a person enables it again */
    public boolean isSuspended() {
        return suspended;
    }

    public void setSuspended(boolean suspended) {
        this.suspended = suspended;
    }

    public String getSuspendedReason() {
        return suspendedReason;
    }

    public void setSuspendedReason(String suspendedReason) {
        this.suspendedReason = suspendedReason;
    }

    public Instant getSuspendedAt() {
        return suspendedAt;
    }

    public void setSuspendedAt(Instant suspendedAt) {
        this.suspendedAt = suspendedAt;
    }

    public Instant getSessionStartedAt() {
        return sessionStartedAt;
    }

    public void setSessionStartedAt(Instant sessionStartedAt) {
        this.sessionStartedAt = sessionStartedAt;
    }

    public Instant getSessionEndedAt() {
        return sessionEndedAt;
    }

    public void setSessionEndedAt(Instant sessionEndedAt) {
        this.sessionEndedAt = sessionEndedAt;
    }

    /**
     * @return the number of sessions in a row in which an image host refused the reader; at the limit, no image is
     *         asked until a person enables the brand again. The pages are read all the same.
     */
    public int getRefusedImageSessions() {
        return refusedImageSessions;
    }

    public void setRefusedImageSessions(int refusedImageSessions) {
        this.refusedImageSessions = refusedImageSessions;
    }

    /** @return {@code true} when the next session reads only robots.txt on the image hosts, after a refusal */
    public boolean isImageProbePending() {
        return imageProbePending;
    }

    public void setImageProbePending(boolean imageProbePending) {
        this.imageProbePending = imageProbePending;
    }

    /**
     * @return for the last pages answered 200 in scope or without category, {@code true} when the reading lost the
     *         GTIN, the category or every label
     */
    public List<Boolean> getRecentPoorReadings() {
        return recentPoorReadings;
    }

    public void setRecentPoorReadings(List<Boolean> recentPoorReadings) {
        this.recentPoorReadings = recentPoorReadings == null ? new ArrayList<>() : new ArrayList<>(recentPoorReadings);
    }

    /** @return {@code true} when a session started and did not end: the api stopped during the reading */
    public boolean isInterrupted() {
        return sessionStartedAt != null && (sessionEndedAt == null || sessionEndedAt.isBefore(sessionStartedAt));
    }
}
