package org.open4goods.services.remotefilecaching.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for {@code RemoteFileCachingService}.
 */
@Component
@ConfigurationProperties(prefix = "remote-file-caching")
public class RemoteFileCachingProperties {

    /** Connection timeout in milliseconds. */
    private int connectionTimeout = 30000;

    /** Read timeout in milliseconds. */
    private int readTimeout = 30000;

    /** Attempts at most of a download to a work file (feeds, reference datasets), at least 1; 1 never tries again. */
    private int downloadAttempts = 3;

    /** Pause before the second attempt, positive; a value without unit is in milliseconds. */
    private Duration firstRetryPause = Duration.ofSeconds(30);

    /** Pause before the third attempt and each later one, positive; a value without unit is in milliseconds. */
    private Duration nextRetryPause = Duration.ofMinutes(2);

    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public int getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(int readTimeout) {
        this.readTimeout = readTimeout;
    }

    public int getDownloadAttempts() {
        return downloadAttempts;
    }

    public void setDownloadAttempts(int downloadAttempts) {
        if (downloadAttempts < 1) {
            throw new IllegalArgumentException("remote-file-caching.download-attempts must be at least 1");
        }
        this.downloadAttempts = downloadAttempts;
    }

    public Duration getFirstRetryPause() {
        return firstRetryPause;
    }

    public void setFirstRetryPause(Duration firstRetryPause) {
        this.firstRetryPause = positive(firstRetryPause, "first-retry-pause");
    }

    public Duration getNextRetryPause() {
        return nextRetryPause;
    }

    public void setNextRetryPause(Duration nextRetryPause) {
        this.nextRetryPause = positive(nextRetryPause, "next-retry-pause");
    }

    private static Duration positive(Duration pause, String key) {
        if (pause == null || !pause.isPositive()) {
            throw new IllegalArgumentException("remote-file-caching." + key + " must be positive");
        }
        return pause;
    }
}
