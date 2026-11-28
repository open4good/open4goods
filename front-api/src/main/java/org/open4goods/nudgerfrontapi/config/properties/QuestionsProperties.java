package org.open4goods.nudgerfrontapi.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of the visitor questions feature (ADR 0023), {@code front.questions.*}.
 * The feature is disabled by default: every endpoint answers 404 until {@link #enabled} is {@code true} (beta only,
 * through {@code open4goods-config}).
 */
@ConfigurationProperties(prefix = "front.questions")
public class QuestionsProperties {

    /** Feature flag, {@code false} by default. */
    private boolean enabled = false;

    /** Questions accepted per IP over a rolling 24 hours. */
    private int dailyLimitPerIp = 3;

    /** Secret salt mixed into the IP hash that backs the daily quota. Empty means an unsalted hash. */
    private String ipSalt = "";

    /** Minimum length of a submitted question. */
    private int minQuestionLength = 10;

    /** Maximum length of a submitted question. */
    private int maxQuestionLength = 500;

    /** Maximum number of published questions suggested before a submission. */
    private int similarLimit = 5;

    /** Public site base URL used in notification emails. */
    private String publicBaseUrl = "https://nudger.fr";

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getDailyLimitPerIp() {
        return dailyLimitPerIp;
    }

    public void setDailyLimitPerIp(int dailyLimitPerIp) {
        this.dailyLimitPerIp = dailyLimitPerIp;
    }

    public String getIpSalt() {
        return ipSalt;
    }

    public void setIpSalt(String ipSalt) {
        this.ipSalt = ipSalt;
    }

    public int getMinQuestionLength() {
        return minQuestionLength;
    }

    public void setMinQuestionLength(int minQuestionLength) {
        this.minQuestionLength = minQuestionLength;
    }

    public int getMaxQuestionLength() {
        return maxQuestionLength;
    }

    public void setMaxQuestionLength(int maxQuestionLength) {
        this.maxQuestionLength = maxQuestionLength;
    }

    public int getSimilarLimit() {
        return similarLimit;
    }

    public void setSimilarLimit(int similarLimit) {
        this.similarLimit = similarLimit;
    }
}
