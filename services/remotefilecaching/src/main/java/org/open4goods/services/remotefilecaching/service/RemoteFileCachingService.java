package org.open4goods.services.remotefilecaching.service;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.exceptions.TechnicalException;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.services.remotefilecaching.config.CacheResourceConfig;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.exception.ZipException;


/**
 * This service is in charge of periodicaly download and make availlable remote files. It also allows to unzip / untar
 * <p>
 * Cached files are named after the SHA-256 of their URL (see {@link #cacheFileName(String)}): remote URLs can carry
 * credentials (API keys as path segments or query values), which must not show up in a directory listing. Copies
 * left under the former URL-derived name are adopted on first access (see {@link #resolveCacheFile(String, String)}).
 * @author goulven
 */
public class RemoteFileCachingService {


	/** Thread-safe: resources may be requested from background loaders. */
	private final Map<String,CacheResourceConfig> configs = new ConcurrentHashMap<>();

	/** Negative cache: URL to the time (ms) of its last failed retrieval. */
	private final Map<String,Long> failures = new ConcurrentHashMap<>();

	/** Time during which a failed URL is not downloaded again (a request-driven caller would retry on each call). */
	static final Duration NEGATIVE_CACHE_TTL = Duration.ofMinutes(5);

	private static final Logger logger = LoggerFactory.getLogger(RemoteFileCachingService.class);

        private static final int BUFFER_SIZE = 2048;

        /** Prefix of the file a resource is downloaded to before it replaces the cached copy. */
        private static final String TMP_PREFIX = "tmp-";

        /** Replaces whatever part of a URL is not logged. */
        private static final String REDACTED = "<redacted>";

        /** HTTP status code quoted by {@link java.net.HttpURLConnection} failures. */
        private static final Pattern HTTP_STATUS = Pattern.compile("HTTP response code: (\\d{3})");

        private final int connectionTimeout;
        private final int readTimeout;

        /** Attempts of {@link #downloadToTmpFile}, and the pauses before the second one and before each later one. */
        private final int downloadAttempts;
        private final Duration firstRetryPause;
        private final Duration nextRetryPause;

        /**
         * Downloads in a row that used up their attempts on one host before its next ones get a single attempt
         * (GOU-5870): the pauses outlast a short failure, but must not add up from file to file during a long one.
         */
        static final int EXHAUSTED_DOWNLOADS_LIMIT = 5;

        /** Host to its downloads in a row that used up their attempts; absent once the host answers. */
        private final Map<String, Integer> exhaustedDownloads = new ConcurrentHashMap<>();

        /** HTTP 429, missing from {@link HttpURLConnection}. */
        private static final int TOO_MANY_REQUESTS = 429;

        /** Characters of the SHA-256 kept by {@link #loggableFeedUrl(String)}. */
        private static final int FEED_URL_HASH_LENGTH = 12;

	private final String resourceFolder;

	/**
	 * Folder of the feed work files ({@link #downloadToTmpFile}, {@link #decompressGzipAndDeleteSource}).
	 * A JVM stopped while a feed is parsed never runs the caller's cleanup, so files older than
	 * {@link #STALE_TMP_FILE_AGE} are swept here at startup.
	 */
	private final File tmpFolder;

	/** Age above which a feed work file is considered left over by a stopped JVM. */
	static final Duration STALE_TMP_FILE_AGE = Duration.ofDays(2);
	
	private final HttpClient httpClient;


        public RemoteFileCachingService(final String resourceFolder) {
                this(resourceFolder, new RemoteFileCachingProperties());
        }

        public RemoteFileCachingService(final String resourceFolder, RemoteFileCachingProperties properties) {
                this(resourceFolder, properties, new File(System.getProperty("java.io.tmpdir"), "open4goods-feeds"));
        }

        /**
         * Creates the service with an explicit feed work folder (tests: the default one is shared by the host users).
         */
        public RemoteFileCachingService(final String resourceFolder, RemoteFileCachingProperties properties, File tmpFolder) {
                super();
                this.resourceFolder = resourceFolder;
                this.connectionTimeout = properties.getConnectionTimeout();
                this.readTimeout = properties.getReadTimeout();
                this.downloadAttempts = properties.getDownloadAttempts();
                this.firstRetryPause = properties.getFirstRetryPause();
                this.nextRetryPause = properties.getNextRetryPause();
                this.httpClient = httpClient(connectionTimeout);
                this.tmpFolder = tmpFolder;
                final File rFolder = new File(resourceFolder);
                rFolder.mkdirs();
                tmpFolder.mkdirs();
                sweepStaleTmpFiles(tmpFolder, STALE_TMP_FILE_AGE);
        }

        /**
         * Deletes the regular files of {@code folder} last modified more than {@code maxAge} ago.
         * Several JVMs of a host share the folder: a younger file may belong to a running feed and is kept.
         *
         * @param folder the feed work folder
         * @param maxAge age above which a file is deleted
         * @return the number of deleted files
         */
        static int sweepStaleTmpFiles(File folder, Duration maxAge) {
                File[] files = folder.listFiles(File::isFile);
                if (files == null) {
                        return 0;
                }
                long threshold = System.currentTimeMillis() - maxAge.toMillis();
                int deleted = 0;
                long bytes = 0;
                for (File file : files) {
                        long length = file.length();
                        if (file.lastModified() < threshold && file.delete()) {
                                deleted++;
                                bytes += length;
                        }
                }
                if (deleted > 0) {
                        logger.warn("Deleted {} stale feed work files ({}) from {}", deleted,
                                        FileUtils.byteCountToDisplaySize(bytes), folder.getAbsolutePath());
                }
                return deleted;
        }


	public void cacheResource(final CacheResourceConfig resourceConfig) {
		configs.put(resourceConfig.getUrl(), resourceConfig);
	}


	public File getResource(final String url, Integer refreshInDays) throws InvalidParameterException, IOException {
		return getResource(url, refreshInDays, null);
	}

	/**
	 * Returns the cached copy of a remote resource, downloading it when missing or older than
	 * {@code refreshInDays}.
	 *
	 * @param url remote resource URL
	 * @param refreshInDays cache TTL, in days
	 * @param logLabel label written in diagnostic logs instead of the URL; {@code null} to log only the scheme,
	 *        host and port of the URL. Either way the log line also carries the cache file name
	 * @return the cached file, which may not exist when the resource could never be retrieved
	 */
	public File getResource(final String url, Integer refreshInDays, String logLabel) throws InvalidParameterException, IOException {
		return getResource(url, refreshInDays, logLabel, true);
	}

	/**
	 * Same as {@link #getResource(String, Integer)} for a resource the caller can do without (logo, icon...):
	 * a failed retrieval is logged as a warning even when no copy exists.
	 *
	 * @param url remote resource URL
	 * @param refreshInDays cache TTL, in days
	 * @return the cached file, which may not exist when the resource could never be retrieved
	 */
	public File getOptionalResource(final String url, Integer refreshInDays) throws InvalidParameterException, IOException {
		return getResource(url, refreshInDays, null, false);
	}

	private File getResource(final String url, Integer refreshInDays, String logLabel, boolean critical) throws InvalidParameterException, IOException {

		File resource = resolveCacheFile(resourceFolder, url);

		CacheResourceConfig conf = configs.get(url);
		if (null == conf) {
			conf = new CacheResourceConfig();
			conf.setRefreshInDays(refreshInDays);
			conf.setUrl(url);
			conf.setLogLabel(logLabel);
			configs.put(url, conf);
			logger.info("No cache config for resource {}, caching with default config", loggableResource(conf));
		}

		boolean missing = !resource.exists();
		boolean outdated = !missing && (System.currentTimeMillis() - resource.lastModified()) > TimeUnit.DAYS.toMillis(conf.getRefreshInDays());
		if (!missing && !outdated) {
			return resource;
		}

		Long failedAt = failures.get(url);
		if (failedAt != null) {
			if (System.currentTimeMillis() - failedAt < NEGATIVE_CACHE_TTL.toMillis()) {
				logger.debug("Resource {} failed recently, not retrieved again", loggableResource(conf));
				return resource;
			}
			failures.remove(url);
		}

		try {
			if (missing) {
				logger.info("Resource {} does not exist, will download it", loggableResource(conf));
			} else {
				logger.warn("Resource {} is outdated, will replace it", loggableResource(conf));
			}
			resource = retrieve(conf);
		} catch (final Exception e) {
			failures.put(url, System.currentTimeMillis());
			// No stacktrace: the cause is summarised by its class and, for a download, the HTTP status
			String cause = e.getClass().getSimpleName() + (e.getCause() != null ? ": " + e.getCause().getMessage() : "");
			if (missing && critical) {
				logger.error("Resource {} cannot be retrieved and has no cached copy ({})", loggableResource(conf), cause);
			} else {
				logger.warn("Resource {} cannot be retrieved, {} ({})", loggableResource(conf),
						missing ? "no cached copy" : "keeping the cached copy", cause);
			}
		}

		return resource;

	}



	/**
	 * Returns the cached copy of a remote resource as it is, whatever its age, without downloading anything.
	 *
	 * @param url remote resource URL
	 * @return the cached file, which may not exist
	 */
	public File cachedCopy(final String url) {
		return resolveCacheFile(resourceFolder, url);
	}

	/**
	 * Reads the content of a downloaded resource, and accepts it by returning normally.
	 *
	 * @param <T> what the content is read into
	 */
	@FunctionalInterface
	public interface ContentReader<T> {

		/**
		 * @param content the whole resource, in UTF-8
		 * @return the resource read, handed back to the caller
		 * @throws Exception to refuse the content
		 */
		T read(String content) throws Exception;
	}

	/**
	 * Downloads a text resource whatever the age of its cached copy, and replaces that copy only once {@code reader}
	 * has accepted the new content. When the download fails or the content is refused, the cached copy is left as it is
	 * and nothing else remains in the cache folder. Each call downloads to a file of its own, so that services sharing
	 * a cache folder never write into each other's download.
	 *
	 * @param url remote resource URL
	 * @param reader reads the content, or throws to refuse it
	 * @return what {@code reader} returned
	 * @throws Exception the download failure, or the exception of {@code reader}
	 */
	public <T> T refresh(final String url, final ContentReader<T> reader) throws Exception {
		File cacheFile = cachedCopy(url);
		// Same folder as the cached copy, for an atomic rename
		File tmpFile = File.createTempFile(TMP_PREFIX + cacheFile.getName() + "-", null, new File(resourceFolder));
		try {
			download(url, tmpFile);
			T accepted = reader.read(Files.readString(tmpFile.toPath()));
			Files.move(tmpFile.toPath(), cacheFile.toPath(), StandardCopyOption.ATOMIC_MOVE);
			return accepted;
		} finally {
			FileUtils.deleteQuietly(tmpFile);
		}
	}

	public File retrieve(final CacheResourceConfig conf) throws TechnicalException {

		try {
			String cacheFileName = cacheFileName(conf.getUrl());
			File tmpFile = new File(resourceFolder+File.separator+TMP_PREFIX+cacheFileName);
			File destFile = new File(resourceFolder+File.separator+cacheFileName);

			tmpFile = download(conf.getUrl(), tmpFile, loggableResource(conf));



			if (conf.getUnzip()) {
				destFile = unzip(tmpFile,destFile,conf.getExtractedFileName());
			} else {
				tmpFile.renameTo(destFile);
			}

			FileUtils.deleteQuietly(tmpFile);
			// A fresh copy now exists under the hashed name: drop the one named after the URL, if still there.
			deleteLegacyCacheFiles(resourceFolder, conf.getUrl());
			
			return destFile;
		} catch (TechnicalException e) {
			throw e;
		} catch (Exception e) {
			throw new TechnicalException("Error retrieving resource",e);
		}
	}

	
	
	 /**
     * Decompresses a GZIP file to the specified output file.
     * Utilizes a buffer for efficient reading and writing.
     * <p>
     * On failure (truncated or not gzip input, full disk), the partial output is deleted and the error
     * is thrown: it used to be logged only, so callers parsed a truncated feed or cached a truncated file.
     *
     * @param gzipFile The GZIP file to decompress.
     * @param newFile  The file to write the decompressed data to.
     * @throws IOException if the decompression fails; {@code newFile} is deleted
     */
    public void decompressGzipFile(File gzipFile, File newFile) throws IOException {
        // Using try-with-resources to ensure streams are closed automatically
        try (FileInputStream fis = new FileInputStream(gzipFile);
             GZIPInputStream gis = new GZIPInputStream(fis);
             FileOutputStream fos = new FileOutputStream(newFile)) {

            byte[] buffer = new byte[BUFFER_SIZE];
            int len;
            // Read from GZIPInputStream and write to FileOutputStream
            while ((len = gis.read(buffer)) != -1) {
                fos.write(buffer, 0, len);
            }

            logger.info("Successfully decompressed {} to {}", gzipFile.getAbsolutePath(), newFile.getAbsolutePath());

        } catch (IOException e) {
            FileUtils.deleteQuietly(newFile);
            throw new IOException("Error while decompressing GZIP file " + gzipFile.getName(), e);
        }
    }

    /**
     * Downloads a file from the given URL to a temporary file with a specified safe name. A download that fails for a
     * passing reason is tried again (see {@link #downloadToTmpFile(String, String, DownloadCancellation)}): this call can
     * then last several minutes, so never make it from an HTTP request thread. Interrupting the thread ends the pause.
     *
     * @param url      The URL of the file to download.
     * @param safeName A safe name to use as part of the temporary file name.
     * @return The temporary file where the content has been downloaded, to be deleted by the caller.
     * @throws IOException If an I/O error occurs during file download or creation; the message never quotes
     *         the URL (see {@link #redactedCause(Exception)}).
     */
    public File downloadToTmpFile(String url, String safeName) throws IOException {
        return downloadWithRetries(url, safeName, new DownloadCancellation());
    }

	/**
	 * Decompresses a downloaded gzip feed into a new work file of the feed work folder, then deletes the source.
	 *
	 * @param destFile the downloaded gzip file
	 * @return the decompressed file, to be deleted by the caller
	 * @throws IOException if the decompression fails; the source is then left to the caller and no output remains
	 */
	public File decompressGzipAndDeleteSource(File destFile) throws IOException {
		// Recreated if removed while the JVM runs (manual or tmpfiles cleanup)
		tmpFolder.mkdirs();
		File tmpFile = File.createTempFile("gzip", ".csv", tmpFolder);
		decompressGzipFile(destFile, tmpFile);
		try {
			Files.delete(destFile.toPath());
		} catch (IOException e) {
			FileUtils.deleteQuietly(tmpFile);
			throw e;
		}
		return tmpFile;
	}

    /**
     * Same as {@link #downloadToTmpFile(String, String)}, for a download that another thread can stop (GOU-5247).
     * <p>
     * Up to {@link RemoteFileCachingProperties#getDownloadAttempts()} attempts, each in a new file, with a pause between
     * them (GOU-5870). Only a passing failure is tried again: timeout, connection refused or cut (even in the middle of
     * the file), unknown host, HTTP 429 and 5xx. After {@value #EXHAUSTED_DOWNLOADS_LIMIT} downloads in a row that used
     * up their attempts on one host, its next ones get a single attempt until it answers.
     *
     * @param url          The URL of the file to download.
     * @param safeName     A safe name to use as part of the temporary file name.
     * @param cancellation Stops the download, or the pause before its next attempt, and deletes its file.
     * @return The temporary file, which {@code cancellation} deletes until it is handed over.
     * @throws IOException If the last attempt fails or the download is cancelled, without the URL; no file remains.
     */
    public File downloadToTmpFile(String url, String safeName, DownloadCancellation cancellation) throws IOException {
        return downloadWithRetries(url, safeName, cancellation);
    }

    private File downloadWithRetries(String url, String safeName, DownloadCancellation cancellation) throws IOException {
        // Local files (used for debug) are read in place
        if (!url.startsWith("http")) {
            return new File(url);
        }
        String host = host(url);
        int attempts = exhaustedDownloads.getOrDefault(host, 0) >= EXHAUSTED_DOWNLOADS_LIMIT ? 1 : downloadAttempts;
        for (int attempt = 1;; attempt++) {
            cancellation.check();
            // Recreated if removed while the JVM runs (manual or tmpfiles cleanup)
            tmpFolder.mkdirs();
            File destFile = File.createTempFile("csv", IdHelper.normalizeFileName(safeName) + ".csv", tmpFolder);
            cancellation.track(destFile);
            logger.info("Downloading '{}' from '{}' to '{}'", safeName, loggableFeedUrl(url), destFile.getAbsolutePath());
            try {
                transfer(url, destFile, cancellation);
                // A cancelled download tells nothing about its host
                cancellation.check();
                hostAnswered(host);
                logger.info("File successfully downloaded to '{}'", destFile.getAbsolutePath());
                return destFile;
            } catch (Exception e) {
                // Before the pause: nothing stays on the disk meanwhile
                cancellation.delete(destFile);
                cancellation.check();
                AttemptFailure attemptFailure = e instanceof AttemptFailure known ? known : null;
                // JDK messages quote the URL, which can carry the API key of the feed
                IOException failure = redactedCause(attemptFailure == null ? e : attemptFailure.failure);
                if (attemptFailure == null || !attemptFailure.passing) {
                    if (attemptFailure != null && attemptFailure.answered) {
                        hostAnswered(host);
                    }
                    throw failure;
                }
                if (attempt >= attempts) {
                    attemptsUsedUp(host);
                    throw failure;
                }
                Duration pause = attempt == 1 ? firstRetryPause : nextRetryPause;
                logger.warn("Download of '{}' from '{}' failed ({}): attempt {} of {} in {} ms", safeName,
                        loggableFeedUrl(url), failure.getMessage(), attempt + 1, attempts, pause.toMillis());
                cancellation.pause(pause);
            }
        }
    }

    /** Host of a URL, empty when the URL is not valid: its download then fails without telling anything of a host. */
    private static String host(String url) {
        try {
            return new URL(url).getHost().toLowerCase(Locale.ROOT);
        } catch (MalformedURLException e) {
            // Its message quotes the URL
            return "";
        }
    }

    private void attemptsUsedUp(String host) {
        if (exhaustedDownloads.merge(host, 1, Integer::sum) == EXHAUSTED_DOWNLOADS_LIMIT) {
            logger.warn("{} downloads in a row used up their attempts on host '{}': a single attempt for its next ones, "
                    + "until it answers", EXHAUSTED_DOWNLOADS_LIMIT, host);
        }
    }

    private void hostAnswered(String host) {
        Integer exhausted = exhaustedDownloads.remove(host);
        if (exhausted != null && exhausted >= EXHAUSTED_DOWNLOADS_LIMIT) {
            logger.info("Host '{}' answers again: up to {} attempts for its next downloads", host, downloadAttempts);
        }
    }

    /**
     * Makes one attempt at a download.
     *
     * @throws AttemptFailure if the download, or the writing of its file, fails
     */
    private void transfer(String url, File destFile, DownloadCancellation cancellation) throws IOException {
        URLConnection connection = new URL(url).openConnection();
        connection.setConnectTimeout(connectionTimeout);
        connection.setReadTimeout(readTimeout);
        int status = 0;
        ResponseBody body = null;
        try {
            if (connection instanceof HttpURLConnection http) {
                status = http.getResponseCode();
            }
            // Throws on an HTTP error
            InputStream content = connection.getInputStream();
            // With a transfer encoding (chunks), the announced length is not the one of the body: HTTP ignores it
            boolean encoded = connection.getHeaderField("Transfer-Encoding") != null;
            body = new ResponseBody(content, encoded ? -1 : connection.getContentLengthLong());
            try (InputStream in = body) {
                cancellation.copy(in, destFile);
            }
        } catch (IOException e) {
            boolean passing = status == TOO_MANY_REQUESTS || status >= HttpURLConnection.HTTP_INTERNAL_ERROR
                    || (body != null && body.cut) || isNetworkFailure(e);
            throw new AttemptFailure(e, passing, status > 0);
        } finally {
            if (connection instanceof HttpURLConnection http) {
                http.disconnect();
            }
        }
    }

    /**
     * Whether a timeout, a refused or cut connection or an unknown host is behind a failure. TLS wraps them; a refused
     * certificate has none of these causes.
     */
    static boolean isNetworkFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException || cause instanceof SocketException
                    || cause instanceof UnknownHostException || cause instanceof EOFException) {
                return true;
            }
        }
        return false;
    }

    /** Failure of an attempt at a download. */
    private static final class AttemptFailure extends IOException {

        private static final long serialVersionUID = 1L;

        private final IOException failure;
        /** True when a later attempt may succeed. */
        private final boolean passing;
        /** True when the server gave an HTTP status. */
        private final boolean answered;

        AttemptFailure(IOException failure, boolean passing, boolean answered) {
            super(failure);
            this.failure = failure;
            this.passing = passing;
            this.answered = answered;
        }
    }

    /**
     * Body of an answer, which tells a cut transfer from a file that cannot be written. Some versions of the JDK (21)
     * give the end of a connection cut before the announced length as the normal end of the file: here it is a failure.
     */
    private static final class ResponseBody extends FilterInputStream {

        /** Announced length, -1 when unknown. */
        private final long length;
        private long received;
        private boolean cut;

        ResponseBody(InputStream in, long length) {
            super(in);
            this.length = length;
        }

        @Override
        public int read(byte[] buffer, int offset, int max) throws IOException {
            int count;
            try {
                count = super.read(buffer, offset, max);
            } catch (IOException e) {
                cut = true;
                throw e;
            }
            if (count > 0) {
                received += count;
            } else if (count < 0 && received < length) {
                cut = true;
                throw new EOFException("Connection cut after " + received + " of " + length + " bytes");
            }
            return count;
        }
    }

	/**
	 * Same as {@link #decompressGzipAndDeleteSource(File)}, for a file got by
	 * {@link #downloadToTmpFile(String, String, DownloadCancellation)}.
	 *
	 * @param source       the downloaded gzip file
	 * @param cancellation stops the decompression and deletes both files
	 * @return the decompressed file, which {@code cancellation} deletes until it is handed over
	 * @throws IOException if the decompression fails or is cancelled; only the source can then remain
	 */
	public File decompressGzipAndDeleteSource(File source, DownloadCancellation cancellation) throws IOException {
		cancellation.check();
		tmpFolder.mkdirs();
		File tmpFile = File.createTempFile("gzip", ".csv", tmpFolder);
		cancellation.track(tmpFile);
		try (InputStream in = new GZIPInputStream(new FileInputStream(source))) {
			cancellation.copy(in, tmpFile);
		} catch (IOException e) {
			cancellation.delete(tmpFile);
			throw new IOException("Error while decompressing GZIP file " + source.getName(), e);
		}
		cancellation.delete(source);
		return tmpFile;
	}

	public File unzipFileAndDeleteSource(File sourceFile) throws IOException {
		String targetFolder = sourceFile.getParent() + File.separator + "unzipped";
		logger.info("Unzipping CSV data from {} to {}", sourceFile.getAbsolutePath(), targetFolder);
		new File(targetFolder).mkdirs();

		try (ZipFile zipFile = new ZipFile(sourceFile)) {
			zipFile.extractAll(targetFolder);
		} catch (ZipException e) {
			logger.error("Error extracting CSV data", e);
			throw e;
		}

		FileUtils.deleteQuietly(sourceFile);
		File zipedDestFolder = new File(targetFolder);

		if (zipedDestFolder.list().length > 1) {
			logger.error("Multiple files in {}, cannot operate", sourceFile.getAbsolutePath());
			throw new IOException("Multiple files in zip archive");
		}

		return zipedDestFolder.listFiles()[0];
	}

    
    
    

	private File unzip(final File tmpFile, final File destFile, String fileToKeep) throws ZipException {
		final ZipFile zipFile = new ZipFile(tmpFile);
		//		File zipedDestFile = File.createTempFile("csv_zipped", dsProperties.getName());

		final String targetFolder = tmpFile.getParent() + File.separator+  "unziped";

		logger.info("Unzipping CSV data from {} to {}", tmpFile.getAbsolutePath(), targetFolder);

		new File(targetFolder).mkdirs();
		zipFile.extractAll(targetFolder);

		final File zipedDestFolder = new File(targetFolder);
		File res = null;


		if (zipedDestFolder.list().length > 1) {

			for (final File child : zipedDestFolder.listFiles()) {
				if (null != fileToKeep && child.getName().equals(fileToKeep)) {
					res = child;
					break;
				}
			}
		} else {
			res = zipedDestFolder.listFiles()[0];
		}

		if (null == res) {
			logger.warn("No result files in zip extraction, of ultiple and no extractedfilename in config");
		} else {
			res.renameTo(destFile);
		}

		IOUtils.closeQuietly(zipFile);
		destFile.setLastModified(System.currentTimeMillis());
		return destFile;

	}

	/**
	 * @param url
	 * @param tmpFile
	 * @return
	 * @throws TechnicalException
	 */
	public File download(final String url,final File tmpFile) throws TechnicalException {
		return download(url, tmpFile, loggableUrl(url));
	}

	private File download(final String url, final File tmpFile, final String logLabel) throws TechnicalException {
		try {
			logger.info("Downloading resource from {} to {}", logLabel, tmpFile);
			FileUtils.copyURLToFile(new URL(url), tmpFile, connectionTimeout, readTimeout);
			return tmpFile;
		} catch (Exception e) {
			throw new TechnicalException("Cannot download resource " + logLabel, redactedCause(e));
		}
	}

	/**
	 * Returns the name of the file caching {@code url}: the hexadecimal SHA-256 of the full URL. No fragment of the
	 * URL is kept, so credentials it carries never appear in the cache folder, and distinct URLs never share a file.
	 *
	 * @param url remote resource URL
	 * @return 64 lowercase hexadecimal characters
	 */
	public static String cacheFileName(final String url) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(url.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			// SHA-256 is mandatory on every Java platform
			throw new IllegalStateException("SHA-256 is not available", e);
		}
	}

	/**
	 * Returns the file caching {@code url} in {@code folder}, named by {@link #cacheFileName(String)}.
	 * <p>
	 * Cached files used to be named after the URL itself ({@link IdHelper#getHashedName(String)}), which
	 * exposed API keys in the folder listing. When no hashed copy exists yet, a copy left under that former name is
	 * moved to the hashed name, keeping its modification date so the refresh period still applies; a leftover
	 * former temporary file is deleted.
	 *
	 * @param folder cache folder
	 * @param url remote resource URL
	 * @return the cache file, which may not exist
	 */
	public static File resolveCacheFile(final String folder, final String url) {
		File cacheFile = new File(folder + File.separator + cacheFileName(url));
		if (!cacheFile.exists()) {
			File legacyFile = legacyCacheFile(folder, url);
			if (legacyFile.isFile() && !legacyFile.renameTo(cacheFile)) {
				logger.warn("Cannot move a cached copy named after its URL to {}", cacheFile.getName());
			}
		}
		deleteLegacyCacheFiles(folder, url);
		return cacheFile;
	}

	/**
	 * Deletes the files named after {@code url} that the former naming scheme left in {@code folder}.
	 *
	 * @param folder cache folder
	 * @param url remote resource URL
	 */
	private static void deleteLegacyCacheFiles(final String folder, final String url) {
		File legacyFile = legacyCacheFile(folder, url);
		File legacyTmpFile = new File(folder + File.separator + TMP_PREFIX + legacyFile.getName());
		for (File file : new File[] {legacyFile, legacyTmpFile}) {
			if (file.isFile()) {
				FileUtils.deleteQuietly(file);
			}
		}
	}

	private static File legacyCacheFile(final String folder, final String url) {
		return new File(folder + File.separator + IdHelper.getHashedName(url));
	}

	/**
	 * Returns how a cached resource appears in diagnostic logs: its log label when set, otherwise the redacted URL
	 * of {@link #loggableUrl(String)}, followed by the cache file name so that the line can be matched to the file.
	 *
	 * @param conf cached resource configuration
	 * @return text safe to log
	 */
	static String loggableResource(CacheResourceConfig conf) {
		String label = conf.getLogLabel() != null ? conf.getLogLabel() : loggableUrl(conf.getUrl());
		return label + " [" + cacheFileName(conf.getUrl()) + "]";
	}

	/**
	 * Reduces a URL to its scheme, host and port before diagnostic logging: remote resource URLs can carry
	 * credentials as path segments (Effinity, Awin), query values (MaxMind, signed URLs) or user information.
	 *
	 * @param url remote resource URL
	 * @return redacted URL, or {@code null} when no URL was supplied
	 */
	public static String loggableUrl(String url) {
		if (url == null) {
			return null;
		}
		URI uri;
		try {
			uri = URI.create(url);
		} catch (IllegalArgumentException e) {
			return REDACTED;
		}
		if (uri.getScheme() == null || uri.getHost() == null) {
			return REDACTED;
		}
		StringBuilder ret = new StringBuilder(uri.getScheme()).append("://").append(uri.getHost());
		if (uri.getPort() >= 0) {
			ret.append(':').append(uri.getPort());
		}
		boolean hasPath = uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath());
		if (hasPath || uri.getRawQuery() != null || uri.getRawFragment() != null) {
			ret.append('/').append(REDACTED);
		}
		return ret.toString();
	}

	/**
	 * Returns how a feed URL appears in logs and health details: {@link #loggableUrl(String)}, followed by the first
	 * characters of the SHA-256 of the URL, so that two feeds of the same host stay distinguishable.
	 *
	 * @param url feed URL
	 * @return text safe to log, or {@code null} when no URL was supplied
	 */
	public static String loggableFeedUrl(String url) {
		return url == null ? null : loggableUrl(url) + " #" + cacheFileName(url).substring(0, FEED_URL_HASH_LENGTH);
	}

	/**
	 * Rebuilds a download failure without its message: JDK messages quote the URL or the path it points to (for
	 * example {@code Server returned HTTP response code: 403 for URL: ...}), and the exception ends up in caller logs.
	 * Only the HTTP status code, when the message gives one, is kept.
	 *
	 * @param e download failure
	 * @return an exception carrying the class name, the HTTP status code and the stack trace of {@code e}, without
	 *         cause
	 */
	static IOException redactedCause(final Exception e) {
		StringBuilder message = new StringBuilder(e.getClass().getName());
		Matcher status = e.getMessage() == null ? null : HTTP_STATUS.matcher(e.getMessage());
		if (status != null && status.find()) {
			message.append(" (HTTP ").append(status.group(1)).append(')');
		}
		IOException redacted = new IOException(message.toString());
		redacted.setStackTrace(e.getStackTrace());
		return redacted;
	}
	
	
	/**
	 * Downloads the answer of a POST request without body, written to {@code dest} as it is received. Redirects are
	 * refused rather than followed: the JDK client would send the credentials to whatever host they point to.
	 *
	 * @param user     user of the basic authentication, {@code null} for none
	 * @param password password of the basic authentication, {@code null} for none
	 * @param url      remote resource URL
	 * @param dest     file to write, replaced when it exists and deleted when the download fails
	 * @throws IOException if the server does not answer with a 2xx status, sends nothing during the read timeout or
	 *         cuts the transfer; the message never quotes the URL (see {@link #redactedCause(Exception)})
	 */
	public void downloadTo( String user, String password, String url, File dest ) throws IOException {
		try {
			// Accept, Content-Type and User-Agent are those HttpURLConnection sent
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
					.header("Accept", "*/*")
					.header("Content-Type", "application/x-www-form-urlencoded")
					.header("User-Agent", "Java/" + System.getProperty("java.version"))
					.POST(HttpRequest.BodyPublishers.noBody());
			if (user != null && password != null) {
				request.header("Authorization", "Basic "
						+ Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8)));
			}
			HttpResponse<Path> response = awaitDownload(httpClient.sendAsync(request.build(), info -> isSuccess(info.statusCode())
					? HttpResponse.BodySubscribers.ofFile(dest.toPath(), StandardOpenOption.CREATE,
							StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
					: HttpResponse.BodySubscribers.replacing(null)), dest);
			if (!isSuccess(response.statusCode())) {
				throw new IOException("Server returned HTTP response code: " + response.statusCode());
			}
		} catch (Exception e) {
			FileUtils.deleteQuietly(dest);
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			Exception cause = e instanceof ExecutionException && e.getCause() instanceof Exception real ? real : e;
			throw new IOException("Cannot download resource " + loggableUrl(url), redactedCause(cause));
		}
	}

	private static boolean isSuccess(int status) {
		return status >= 200 && status < 300;
	}

	/**
	 * Waits for a download as long as {@code dest} grows. The timeout of {@link HttpRequest} stops at the response
	 * headers, so a server that goes silent in the middle of the body would block the caller for ever.
	 */
	private HttpResponse<Path> awaitDownload(CompletableFuture<HttpResponse<Path>> download, File dest)
			throws InterruptedException, ExecutionException, TimeoutException {
		// As for HttpURLConnection, 0 means no timeout
		long silence = readTimeout > 0 ? readTimeout : Long.MAX_VALUE;
		long received = 0;
		try {
			while (true) {
				try {
					return download.get(silence, TimeUnit.MILLISECONDS);
				} catch (TimeoutException e) {
					long length = dest.length();
					if (length == received) {
						throw e;
					}
					received = length;
				}
			}
		} finally {
			// No effect once completed; otherwise closes the connection
			download.cancel(true);
		}
	}

	private static HttpClient httpClient(int connectionTimeout) {
		HttpClient.Builder builder = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.followRedirects(HttpClient.Redirect.NEVER);
		if (connectionTimeout > 0) {
			builder.connectTimeout(Duration.ofMillis(connectionTimeout));
		}
		return builder.build();
	}

}
