package org.open4goods.services.feedservice.config;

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

    private int concurrentFetcherTask = 1;

    private int workerPauseDurationMs = 4000;

    /**
     * Downloads the next feed file while the current one is processed, one file ahead at most (GOU-5247). With several
     * workers, only between the URLs of one datasource.
     */
    private boolean downloadAhead;

    public PresumedStock getPresumedStock() {
        return presumedStock;
    }

    public void setPresumedStock(PresumedStock presumedStock) {
        this.presumedStock = presumedStock;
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
}
