package org.open4goods.services.feedservice.service;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.remotefilecaching.service.DownloadCancellation;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;

/**
 * File of the next feed URL, downloaded by its own thread while a {@link FeedIndexingWorker} processes the current file
 * (GOU-5247). A gzip file is decompressed as well. A zip file is not: all zip files are extracted into one shared
 * folder, where the file being processed may be.
 *
 * <p>It ends either handed over to the worker ({@link #await()}), who deletes the file, or discarded
 * ({@link #discard()}), which deletes it.
 */
final class NextFeedFile {

	private final DataSourceProperties datasource;
	private final String url;
	private final DownloadCancellation cancellation = new DownloadCancellation();
	private final FutureTask<Ready> download;

	/** Start of the download (epoch ms): the date of the picture of the feed the file gives. */
	private final long startedAt = System.currentTimeMillis();

	NextFeedFile(DataSourceProperties datasource, String url, String safeName, RemoteFileCachingService remoteFileCachingService) {
		this.datasource = datasource;
		this.url = url;
		this.download = new FutureTask<>(() -> download(safeName, remoteFileCachingService));
	}

	/**
	 * Starts the download in a daemon thread: a silent server never keeps the JVM alive.
	 */
	void start() {
		Thread.ofPlatform().daemon().name("feed-download-ahead").start(download);
	}

	private Ready download(String safeName, RemoteFileCachingService remoteFileCachingService) throws IOException {
		long start = System.nanoTime();
		File file = remoteFileCachingService.downloadToTmpFile(url, safeName, cancellation);
		CsvDataSourceProperties config = datasource.getCsvDatasource();
		boolean decompressed = false;
		IOException decompressionFailure = null;
		// An empty file is a download failure, told by the worker
		if (config.getGzip() && file.length() > 0) {
			try {
				file = remoteFileCachingService.decompressGzipAndDeleteSource(file, cancellation);
				decompressed = true;
			} catch (IOException e) {
				decompressionFailure = e;
			}
		}
		return new Ready(file, decompressed, decompressionFailure, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
	}

	/**
	 * @return true when this is the file of this URL of this datasource instance
	 */
	boolean isFor(DataSourceProperties otherDatasource, String otherUrl) {
		return datasource == otherDatasource && url.equals(otherUrl);
	}

	/**
	 * @return true when this is a file of this datasource instance
	 */
	boolean isOf(DataSourceProperties otherDatasource) {
		return datasource == otherDatasource;
	}

	long startedAt() {
		return startedAt;
	}

	/**
	 * Waits for the end of the download and hands the file over to the caller, who deletes it.
	 *
	 * @throws Exception the download failure, or an {@link IOException} when the file was discarded meanwhile
	 */
	Ready await() throws Exception {
		Ready ready;
		try {
			ready = download.get();
		} catch (InterruptedException e) {
			discard();
			Thread.currentThread().interrupt();
			throw e;
		} catch (ExecutionException e) {
			// An Error may leave the file of the download: nobody else knows it
			discard();
			if (e.getCause() instanceof Error error) {
				throw error;
			}
			throw e.getCause() instanceof Exception cause ? cause : e;
		}
		if (!cancellation.handOver()) {
			throw new IOException("Download cancelled");
		}
		return ready;
	}

	/**
	 * Stops the download and deletes its file, without waiting for the download thread. Does nothing on a file already
	 * handed over.
	 */
	void discard() {
		cancellation.cancel();
	}

	/**
	 * A downloaded file.
	 *
	 * @param file                 the file, decompressed when {@code decompressed}
	 * @param decompressed         true when the downloaded file was gzip and is decompressed
	 * @param decompressionFailure why the gzip file, left as downloaded, cannot be decompressed; {@code null} otherwise
	 * @param downloadMs           duration of the download and of the decompression
	 */
	record Ready(File file, boolean decompressed, IOException decompressionFailure, long downloadMs) {
	}
}
