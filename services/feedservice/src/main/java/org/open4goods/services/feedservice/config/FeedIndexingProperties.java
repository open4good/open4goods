package org.open4goods.services.feedservice.config;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Runtime options for CSV feed indexing.
 */
@ConfigurationProperties(prefix = "feed.indexation")
public class FeedIndexingProperties {

    /** What a feed whose stock column was constant at its previous read does to its in-stock offers (GOU-5306). */
    public enum PresumedStock {
        /** Nothing: the offers stay in stock. */
        OFF,
        /** The offers stay in stock, each read logs how many would become presumed. */
        DRY_RUN,
        /** The offers become {@link org.open4goods.model.product.InStock#PRESUMED}. */
        ON
    }

    /** Mode of the presumed stock: {@code off}, {@code dry-run} or {@code on}. */
    private PresumedStock presumedStock = PresumedStock.OFF;

    /** What the registry of the feed lines read (GOU-5704, ADR 0030) does. */
    public enum LineRegistry {
        /** Nothing: no fingerprint computed, no file written. */
        OFF,
        /** Each line read is fingerprinted and recorded, each pass is measured; the offers are sent as with {@link #OFF}. */
        MEASURE,
        /**
         * Lines out of our categories unchanged since the last read are not sent again, and the registry decides when
         * their offers go (GOU-5708).
         */
        ON
    }

    /** Mode of the feed line registry: {@code off}, {@code measure} or {@code on}. */
    private LineRegistry lineRegistry = LineRegistry.OFF;

    private int concurrentFetcherTask = 1;

    private int workerPauseDurationMs = 4000;

    /**
     * Downloads the next feed file while the current one is processed, one file ahead at most (GOU-5247). With several
     * workers, only between the URLs of one datasource.
     */
    private boolean downloadAhead;

    /** Feeds read again between two feed passes when their network imported them again (GOU-5439). */
    private Reread reread = new Reread();

    /** Full feed pass cut by a stop of the api, resumed at the next start (GOU-5539). */
    private ResumePass resumePass = new ResumePass();

    public PresumedStock getPresumedStock() {
        return presumedStock;
    }

    public void setPresumedStock(PresumedStock presumedStock) {
        this.presumedStock = presumedStock;
    }

    public LineRegistry getLineRegistry() {
        return lineRegistry;
    }

    public void setLineRegistry(LineRegistry lineRegistry) {
        this.lineRegistry = lineRegistry;
    }

    public int getConcurrentFetcherTask() {
        return concurrentFetcherTask;
    }

    public void setConcurrentFetcherTask(int concurrentFetcherTask) {
        this.concurrentFetcherTask = concurrentFetcherTask;
    }

    public int getWorkerPauseDurationMs() {
        return workerPauseDurationMs;
    }

    public void setWorkerPauseDurationMs(int workerPauseDurationMs) {
        this.workerPauseDurationMs = workerPauseDurationMs;
    }

    public boolean isDownloadAhead() {
        return downloadAhead;
    }

    public void setDownloadAhead(boolean downloadAhead) {
        this.downloadAhead = downloadAhead;
    }

    public Reread getReread() {
        return reread;
    }

    public void setReread(Reread reread) {
        this.reread = reread;
    }

    public ResumePass getResumePass() {
        return resumePass;
    }

    public void setResumePass(ResumePass resumePass) {
        this.resumePass = resumePass;
    }

    /**
     * Resume of the last full feed pass when the api starts (GOU-5539), off by default.
     */
    public static class ResumePass {

        /** Queues the feeds the pass had not finished, with its original start. */
        private boolean enabled;

        /** A pass started longer ago is not resumed: the next one is near. */
        private Duration maxAge = Duration.ofHours(16);

        /** Resumes of one pass, so that a feed that stops the api does not stop it for ever. */
        private int maxResumes = 3;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Duration getMaxAge() {
            return maxAge;
        }

        public void setMaxAge(Duration maxAge) {
            this.maxAge = maxAge;
        }

        public int getMaxResumes() {
            return maxResumes;
        }

        public void setMaxResumes(int maxResumes) {
            this.maxResumes = maxResumes;
        }
    }

    /**
     * Rereading of a few Awin feeds between two feed passes (GOU-5439), off without feed or without cron.
     */
    public static class Reread {

        /** Cron of the slots, Paris time; {@code -} for none. */
        private String cron = "-";

        /** Awin {@code Feed ID} of the feeds, read in this order. */
        private Set<String> feedIds = new LinkedHashSet<>();

        public String getCron() {
            return cron;
        }

        public void setCron(String cron) {
            this.cron = cron;
        }

        public Set<String> getFeedIds() {
            return feedIds;
        }

        public void setFeedIds(Set<String> feedIds) {
            this.feedIds = feedIds;
        }
    }
}
