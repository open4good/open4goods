package org.open4goods.services.remotefilecaching.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import javax.net.ssl.SSLHandshakeException;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.exceptions.TechnicalException;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.services.remotefilecaching.config.CacheResourceConfig;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

/**
 * Tests cache file naming and diagnostic URL handling for remote resource caching.
 */
class RemoteFileCachingServiceTest {

    private static final String SECRET = "secret-key";

    @TempDir
    Path tempDir;

    /**
     * Ensures the cache file name is a SHA-256 that keeps no fragment of a URL carrying a key.
     */
    @Test
    void namesCacheFilesAfterTheSha256OfTheUrl() {
        String name = RemoteFileCachingService.cacheFileName("https://api.effinity.fr/apiv3/" + SECRET + "/publisher/programs?page=1");

        assertThat(name).matches("[0-9a-f]{64}");
        assertThat(name).doesNotContain(SECRET).doesNotContain("secretkey").doesNotContain("effinity");
        // SHA-256 of "abc", from FIPS 180-2
        assertThat(RemoteFileCachingService.cacheFileName("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    /**
     * Ensures a downloaded resource is stored under its hashed name, and that nothing in the cache folder or in
     * the logs reveals the key carried by its URL.
     */
    @Test
    void cachesAResourceWithoutExposingTheKeyOfItsUrl() throws Exception {
        String url = remoteUrl("apiv3/" + SECRET + "/feed.json", "v1");
        ListAppender<ILoggingEvent> appender = captureLogs();
        File cached;
        try {
            cached = newService().getResource(url, 1);
        } finally {
            releaseLogs(appender);
        }

        assertThat(cached).hasName(RemoteFileCachingService.cacheFileName(url)).hasContent("v1");
        assertThat(cacheFolder().toFile().list()).containsExactly(cached.getName());
        assertThat(appender.list).isNotEmpty();
        assertThat(appender.list).allSatisfy(event -> assertThat(event.getFormattedMessage())
                .doesNotContain(SECRET)
                .doesNotContain("secretkey"));
    }

    /**
     * Ensures distinct URLs get distinct files, and that a cached copy is reused until its refresh period ends.
     */
    @Test
    void reusesTheCachedCopyUntilItsRefreshPeriodEnds() throws Exception {
        String url = remoteUrl("a/feed.csv", "v1");
        String otherUrl = remoteUrl("b/feed.csv", "other");
        RemoteFileCachingService service = newService();

        File cached = service.getResource(url, 1);
        File other = service.getResource(otherUrl, 1);
        assertThat(other).isNotEqualTo(cached).hasContent("other");

        // Within the refresh period: the remote change is not seen
        writeRemote("a/feed.csv", "v2");
        assertThat(service.getResource(url, 1)).isEqualTo(cached).hasContent("v1");

        // Past the refresh period: the resource is downloaded again
        assertThat(cached.setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2))).isTrue();
        assertThat(service.getResource(url, 1)).isEqualTo(cached).hasContent("v2");
    }

    /**
     * Ensures a refresh period counted in years does not overflow: the stale cache fallback of callers relies on it.
     */
    @Test
    void keepsACopyForAVeryLongRefreshPeriod() throws Exception {
        String url = remoteUrl("long/feed.csv", "v1");
        File cached = newService().getResource(url, Integer.MAX_VALUE);
        assertThat(cached.setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(400))).isTrue();
        writeRemote("long/feed.csv", "v2");

        assertThat(newService().getResource(url, Integer.MAX_VALUE)).hasContent("v1");
    }

    @Test
    void refreshReplacesTheCachedCopyOnlyOnceTheContentIsAccepted() throws Exception {
        RemoteFileCachingService service = newService();
        String url = remoteUrl("referential.json", "v1");
        assertThat(service.cachedCopy(url)).doesNotExist();
        Path cached = service.getResource(url, 1).toPath();
        assertThat(service.cachedCopy(url).toPath()).isEqualTo(cached);

        writeRemote("referential.json", "v2");
        Throwable refused = catchThrowable(() -> service.refresh(url, content -> {
            throw new IllegalArgumentException("refused " + content);
        }));
        assertThat(refused).hasMessage("refused v2");
        assertThat(cached).hasContent("v1");

        // Two services sharing the folder: the second one downloads while the first one reads its own content
        String read = service.refresh(url, first -> {
            writeRemote("referential.json", "v3");
            return first + service.refresh(url, second -> second);
        });
        assertThat(read).isEqualTo("v2v3");
        assertThat(cached).hasContent("v2");

        Files.delete(tempDir.resolve("remote").resolve("referential.json"));
        assertThat(catchThrowable(() -> service.refresh(url, content -> content)))
                .isInstanceOf(TechnicalException.class);
        assertThat(cached).hasContent("v2");
        try (var files = Files.list(cacheFolder())) {
            assertThat(files).containsExactly(cached);
        }
    }

    /**
     * Ensures a copy left under the former URL-derived name is moved to the hashed name, keeping its age, instead of
     * being downloaded again or left behind.
     */
    @Test
    void adoptsACopyNamedAfterItsUrl() throws Exception {
        String url = remoteUrl("apiv3/" + SECRET + "/legacy.json", "remote");
        Files.createDirectories(cacheFolder());
        Path legacy = cacheFolder().resolve(IdHelper.getHashedName(url));
        Files.writeString(legacy, "legacy");
        Path legacyTmp = cacheFolder().resolve("tmp-" + IdHelper.getHashedName(url));
        Files.writeString(legacyTmp, "partial");

        File cached = newService().getResource(url, 1);

        assertThat(cached).hasName(RemoteFileCachingService.cacheFileName(url)).hasContent("legacy");
        assertThat(cacheFolder().toFile().list()).containsExactly(cached.getName());
    }

    /**
     * Ensures a former URL-derived copy past its refresh period is replaced by a fresh download, then removed.
     */
    @Test
    void refreshesAnOutdatedCopyNamedAfterItsUrl() throws Exception {
        String url = remoteUrl("old/feed.csv", "remote");
        Files.createDirectories(cacheFolder());
        Path legacy = cacheFolder().resolve(IdHelper.getHashedName(url));
        Files.writeString(legacy, "legacy");
        assertThat(legacy.toFile().setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(3))).isTrue();

        File cached = newService().getResource(url, 1);

        assertThat(cached).hasContent("remote");
        assertThat(cacheFolder().toFile().list()).containsExactly(cached.getName());
    }

    /**
     * Ensures a former URL-derived copy is removed once {@code retrieve} downloads the resource.
     */
    @Test
    void retrieveRemovesTheCopyNamedAfterTheUrl() throws Exception {
        String url = remoteUrl("retrieve/catalog.csv", "remote");
        Files.createDirectories(cacheFolder());
        Files.writeString(cacheFolder().resolve(IdHelper.getHashedName(url)), "legacy");
        CacheResourceConfig conf = new CacheResourceConfig();
        conf.setUrl(url);

        File cached = newService().retrieve(conf);

        assertThat(cached).hasName(RemoteFileCachingService.cacheFileName(url)).hasContent("remote");
        assertThat(cacheFolder().toFile().list()).containsExactly(cached.getName());
    }

    /**
     * Ensures a failed download raises an exception that quotes neither the URL nor its key, cause included.
     */
    @Test
    void failedDownloadsDoNotQuoteTheUrl() {
        CacheResourceConfig conf = new CacheResourceConfig();
        conf.setUrl(tempDir.resolve("remote/apiv3/" + SECRET + "/missing.json").toUri().toString());

        Throwable thrown = catchThrowable(() -> newService().retrieve(conf));

        assertThat(thrown).isNotNull();
        StringWriter trace = new StringWriter();
        thrown.printStackTrace(new PrintWriter(trace));
        assertThat(trace.toString()).doesNotContain(SECRET).contains(FileNotFoundException.class.getName());
    }

    /**
     * Ensures a failed feed download raises an exception that quotes neither the URL nor its key: the JDK reports an
     * HTTP 404 with a {@link FileNotFoundException} whose message is the URL.
     */
    @Test
    void failedTmpDownloadsDoNotQuoteTheUrl() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/apiv3/" + SECRET + "/feed.csv";

            Throwable thrown = catchThrowable(() -> newService().downloadToTmpFile(url, "feed"));

            assertThat(thrown).isInstanceOf(IOException.class);
            StringWriter trace = new StringWriter();
            thrown.printStackTrace(new PrintWriter(trace));
            assertThat(trace.toString()).doesNotContain(SECRET).contains(FileNotFoundException.class.getName());
        } finally {
            server.stop(0);
        }
    }

    /**
     * Ensures the HTTP status code of a failure survives the redaction of its message.
     */
    @Test
    void redactedFailuresKeepTheHttpStatusCode() {
        IOException redacted = RemoteFileCachingService.redactedCause(new IOException(
                "Server returned HTTP response code: 403 for URL: https://api.example.test/apiv3/" + SECRET + "/x"));

        assertThat(redacted).hasMessage("java.io.IOException (HTTP 403)").hasNoCause();
    }

    /**
     * Ensures path segments and query values, which can contain credentials, never reach logs.
     */
    @Test
    void redactsPathAndQueryFromDiagnosticUrls() {
        assertThat(RemoteFileCachingService.loggableUrl(
                "https://example.test/apiv3/" + SECRET + "/resource.json?accessToken=secret&signature=also-secret"))
                .isEqualTo("https://example.test/<redacted>");
        assertThat(RemoteFileCachingService.loggableUrl("https://user:password@example.test:8443/resource"))
                .isEqualTo("https://example.test:8443/<redacted>");
        assertThat(RemoteFileCachingService.loggableUrl("https://example.test/")).isEqualTo("https://example.test");
        assertThat(RemoteFileCachingService.loggableUrl("not a url")).isEqualTo("<redacted>");
        assertThat(RemoteFileCachingService.loggableUrl(null)).isNull();
    }

    /**
     * Ensures a URL carrying a secret as a path segment is replaced by its log label, including when the download
     * fails, and that the line names the cache file.
     */
    @Test
    void logsTheLabelInsteadOfAUrlCarryingASecretInItsPath() throws Exception {
        // Port 1 is never listening: the download fails and the failure is logged.
        String url = "http://127.0.0.1:1/apiv3/path-secret-value/resource?page=1";
        ListAppender<ILoggingEvent> appender = captureLogs();
        try {
            newService().getResource(url, 1, "http://127.0.0.1:1/apiv3/{apikey}/resource");
        } finally {
            releaseLogs(appender);
        }

        assertThat(appender.list).isNotEmpty();
        assertThat(appender.list).allSatisfy(event -> assertThat(event.getFormattedMessage())
                .doesNotContain("path-secret-value")
                .doesNotContain("pathsecretvalue"));
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains("{apikey}")
                .contains(RemoteFileCachingService.cacheFileName(url)));
    }

    /**
     * Ensures a gzip feed is decompressed into the work folder and its download deleted.
     */
    @Test
    void decompressesGzipFeedsIntoTheWorkFolder() throws IOException {
        Path gzip = gzip(tempDir.resolve("feed.csv.gz"), "ean;name\n1;tv\n");

        File csv = newService().decompressGzipAndDeleteSource(gzip.toFile());

        assertThat(csv.toPath().getParent()).isEqualTo(workFolder());
        assertThat(Files.readString(csv.toPath())).isEqualTo("ean;name\n1;tv\n");
        assertThat(gzip).doesNotExist();
    }

    /**
     * Ensures a truncated gzip feed fails loudly and leaves no partial output behind (GOU-1155: the error was
     * logged only, the truncated output parsed, and gzip work files piled up in /tmp).
     */
    @Test
    void truncatedGzipFeedsFailAndLeaveNoWorkFile() throws IOException {
        Path gzip = gzip(tempDir.resolve("feed.csv.gz"), "ean;name\n".repeat(10_000));
        byte[] bytes = Files.readAllBytes(gzip);
        Files.write(gzip, java.util.Arrays.copyOf(bytes, bytes.length / 2));
        RemoteFileCachingService service = newService();

        Throwable thrown = catchThrowable(() -> service.decompressGzipAndDeleteSource(gzip.toFile()));

        assertThat(thrown).isInstanceOf(IOException.class);
        assertThat(workFolder()).isEmptyDirectory();
        // Left to the caller, which deletes its download in any case
        assertThat(gzip).exists();
    }

    /**
     * Ensures startup removes the work files a stopped JVM left behind, but not those of a feed still running.
     */
    @Test
    void startupSweepsStaleWorkFilesOnly() throws IOException {
        Files.createDirectories(workFolder());
        Path stale = Files.writeString(workFolder().resolve("gzip123.csv"), "left by a stopped JVM");
        Path young = Files.writeString(workFolder().resolve("gzip456.csv"), "feed in progress");
        stale.toFile().setLastModified(System.currentTimeMillis()
                - RemoteFileCachingService.STALE_TMP_FILE_AGE.toMillis() - TimeUnit.HOURS.toMillis(1));

        newService();

        assertThat(stale).doesNotExist();
        assertThat(young).exists();
    }

    /**
     * Ensures a local feed path is read in place, without creating a work file.
     */
    @Test
    void localFeedsAreReadInPlace() throws IOException {
        Path local = writeRemote("local.csv", "ean;name");
        RemoteFileCachingService service = newService();

        assertThat(service.downloadToTmpFile(local.toString(), "local")).isEqualTo(local.toFile());
        assertThat(workFolder()).isEmptyDirectory();
    }

    /**
     * Ensures a failed download is not retried at once (negative cache), is an ERROR without a cached copy for a
     * critical resource, a WARN for an optional one or when a stale copy is kept, and never carries a stacktrace.
     */
    @Test
    void failedResourcesAreNotRetriedAndLogAtTheRightLevel() throws Exception {
        String missing = tempDir.resolve("remote/absent.png").toUri().toString();
        String optional = tempDir.resolve("remote/absent-logo.png").toUri().toString();
        RemoteFileCachingService service = newService();

        ListAppender<ILoggingEvent> appender = captureLogs();
        try {
            assertThat(service.getResource(missing, 1)).doesNotExist();
            assertThat(service.getResource(missing, 1)).doesNotExist();
            assertThat(service.getOptionalResource(optional, 1)).doesNotExist();
        } finally {
            releaseLogs(appender);
        }

        assertThat(appender.list).filteredOn(e -> e.getLevel() == ch.qos.logback.classic.Level.ERROR).hasSize(1);
        assertThat(appender.list).filteredOn(e -> e.getLevel() == ch.qos.logback.classic.Level.WARN)
                .hasSize(1).allSatisfy(e -> assertThat(e.getFormattedMessage()).contains("no cached copy"));
        assertThat(appender.list).allSatisfy(e -> assertThat(e.getThrowableProxy()).isNull());
        // Not downloaded again: the second call did not log a download attempt
        assertThat(appender.list).filteredOn(e -> e.getFormattedMessage().contains("will download")).hasSize(2);

        // A stale copy is kept, with a WARN only
        String stale = remoteUrl("stale.csv", "v1");
        File cached = service.getResource(stale, 1);
        assertThat(cached.setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2))).isTrue();
        Files.delete(tempDir.resolve("remote/stale.csv"));
        appender = captureLogs();
        try {
            assertThat(service.getResource(stale, 1)).isEqualTo(cached).hasContent("v1");
        } finally {
            releaseLogs(appender);
        }
        assertThat(appender.list).noneMatch(e -> e.getLevel() == ch.qos.logback.classic.Level.ERROR);
        assertThat(appender.list).anyMatch(e -> e.getFormattedMessage().contains("keeping the cached copy"));
    }

    private RemoteFileCachingService newService() {
        return new RemoteFileCachingService(cacheFolder().toString(), new RemoteFileCachingProperties(), workFolder().toFile());
    }

    private Path workFolder() {
        return tempDir.resolve("work");
    }

    private static Path gzip(Path target, String content) throws IOException {
        try (var out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(target))) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return target;
    }

    private Path cacheFolder() {
        return tempDir.resolve("cache");
    }

    /**
     * Writes a "remote" resource under the temporary folder and returns its {@code file:} URL, which the service
     * downloads like an HTTP one.
     */
    private String remoteUrl(String relativePath, String content) throws IOException {
        return writeRemote(relativePath, content).toUri().toString();
    }

    private Path writeRemote(String relativePath, String content) throws IOException {
        Path remote = tempDir.resolve("remote").resolve(relativePath);
        Files.createDirectories(remote.getParent());
        return Files.writeString(remote, content, StandardCharsets.UTF_8);
    }

    private static ListAppender<ILoggingEvent> captureLogs() {
        Logger logger = (Logger) LoggerFactory.getLogger(RemoteFileCachingService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static void releaseLogs(ListAppender<ILoggingEvent> appender) {
        ((Logger) LoggerFactory.getLogger(RemoteFileCachingService.class)).detachAppender(appender);
    }

    /**
     * GOU-5247: cancelling a download deletes its file at once, although the server is silent, and the download that
     * goes on afterwards does not create it again.
     */
    @Test
    void aCancelledDownloadLeavesNoFile() throws Exception {
        CountDownLatch released = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var out = exchange.getResponseBody()) {
                out.write("first".getBytes(StandardCharsets.UTF_8));
                out.flush();
                released.await(10, TimeUnit.SECONDS);
                out.write("second".getBytes(StandardCharsets.UTF_8));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            File folder = tempDir.resolve("feeds").toFile();
            RemoteFileCachingService service = new RemoteFileCachingService(tempDir.resolve("cache").toString(),
                    new RemoteFileCachingProperties(), folder);
            DownloadCancellation cancellation = new DownloadCancellation();
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/feed.csv?key=" + SECRET;
            FutureTask<File> download = new FutureTask<>(() -> service.downloadToTmpFile(url, "shop", cancellation));
            Thread.ofPlatform().daemon().start(download);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while ((folder.listFiles().length == 0 || folder.listFiles()[0].length() == 0) && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertThat(folder.listFiles()).hasSize(1);

            cancellation.cancel();
            assertThat(folder.listFiles()).isEmpty();
            assertThat(download.isDone()).isFalse();

            released.countDown();
            Throwable failure = catchThrowable(() -> download.get(10, TimeUnit.SECONDS));
            assertThat(failure).hasCauseInstanceOf(IOException.class);
            assertThat(failure.toString()).doesNotContain(SECRET);
            assertThat(folder.listFiles()).isEmpty();
            assertThat(cancellation.handOver()).isFalse();
            assertThat(catchThrowable(() -> service.downloadToTmpFile(url, "shop", cancellation)))
                    .isInstanceOf(IOException.class);
            assertThat(folder.listFiles()).isEmpty();
        } finally {
            released.countDown();
            server.stop(0);
        }
    }

    /** Answers of a server whose connection is cut or goes silent, then the whole file. */
    static Stream<Arguments> passingFailures() {
        String announced = "HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\npartial";
        return Stream.of(
                Arguments.of("silent before its answer", new Answer("", true), "SocketTimeoutException"),
                Arguments.of("silent in the middle of the file", new Answer(announced, true), "SocketTimeoutException"),
                Arguments.of("cut before the announced length", new Answer(announced, false),
                        // Told by the service, or by the JDK in its recent versions
                        "EOFException|IOException"),
                Arguments.of("cut in a chunk", new Answer("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n64\r\npartial",
                        false), "IOException"),
                Arguments.of("too many requests", new Answer("HTTP/1.1 429 Too Many Requests\r\nContent-Length: 0\r\n\r\n", false),
                        "IOException \\(HTTP 429\\)"),
                Arguments.of("unavailable", UNAVAILABLE, "IOException \\(HTTP 503\\)"))
                .flatMap(failure -> Stream.of(true, false).map(cancellable -> Arguments.of(failure.get()[0],
                        failure.get()[1], failure.get()[2], cancellable)));
    }

    /**
     * GOU-5870: both variants try a passing failure again from an empty file, and tell it in one WARN without the URL.
     */
    @ParameterizedTest(name = "{0}, cancellable: {3}")
    @MethodSource("passingFailures")
    void aPassingFailureIsTriedAgainFromAnEmptyFile(String name, Answer failure, String cause, boolean cancellable)
            throws Exception {
        List<Long> sizes = new CopyOnWriteArrayList<>();
        ListAppender<ILoggingEvent> appender = captureLogs();
        try (ScriptedServer server = new ScriptedServer(() -> {
            for (File file : workFolder().toFile().listFiles()) {
                sizes.add(file.length());
            }
        }, failure, FEED)) {
            RemoteFileCachingProperties properties = retries(3, Duration.ofMillis(5), Duration.ofMillis(7));
            if (failure.silent()) {
                properties.setReadTimeout(1000);
            }
            File file = download(service(properties), server.url(), cancellable);

            assertThat(file).hasContent("ean;name");
            assertThat(workFolder().toFile().listFiles()).containsExactly(file);
            // One empty file at each of the two requests
            assertThat(sizes).containsExactly(0L, 0L);
            assertThat(warnings(appender)).singleElement().asString()
                    .contains("'shop'", RemoteFileCachingService.loggableFeedUrl(server.url()), "attempt 2 of 3 in 5 ms")
                    .containsPattern("\\(java\\.(io|net)\\.(" + cause + ")\\)");
            assertThat(appender.list).noneMatch(event -> event.getFormattedMessage().contains(SECRET));
        } finally {
            releaseLogs(appender);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void theLastAttemptFailsAsASingleOneDid(boolean cancellable) throws Exception {
        ListAppender<ILoggingEvent> appender = captureLogs();
        try (ScriptedServer server = new ScriptedServer(() -> { }, UNAVAILABLE)) {
            assertThat(catchThrowable(() -> download(retryingService(3, Duration.ofMillis(5), Duration.ofMillis(7)),
                    server.url(), cancellable))).isInstanceOf(IOException.class).hasNoCause()
                    .hasMessage("java.io.IOException (HTTP 503)");
            assertThat(server.requests).hasValue(3);
            assertThat(workFolder()).isEmptyDirectory();
            assertThat(warnings(appender)).hasSize(2);
            assertThat(warnings(appender).getFirst()).contains("attempt 2 of 3 in 5 ms");
            assertThat(warnings(appender).getLast()).contains("attempt 3 of 3 in 7 ms");

            assertThat(catchThrowable(() -> download(retryingService(1, Duration.ofHours(1), Duration.ofHours(1)),
                    server.url(), cancellable))).hasMessage("java.io.IOException (HTTP 503)");
            assertThat(server.requests).hasValue(4);
        } finally {
            releaseLogs(appender);
        }
    }

    /** The port of a server that has stopped: nothing listens on it. */
    @Test
    void aRefusedConnectionIsTriedAgain() throws Exception {
        String url;
        try (ScriptedServer stopped = new ScriptedServer(() -> { }, FEED)) {
            url = stopped.url();
        }
        ListAppender<ILoggingEvent> appender = captureLogs();
        try {
            assertThat(catchThrowable(() -> download(retryingService(3, Duration.ofMillis(5), Duration.ofMillis(7)), url, true)))
                    .hasMessage("java.net.ConnectException");
        } finally {
            releaseLogs(appender);
        }
        assertThat(warnings(appender)).hasSize(2).allMatch(line -> line.contains("(java.net.ConnectException)"));
        assertThat(workFolder()).isEmptyDirectory();
    }

    /** HTTP ignores the announced length of a chunked answer: a wrong one is not a cut transfer. */
    @Test
    void theAnnouncedLengthOfAChunkedAnswerIsIgnored() throws Exception {
        try (ScriptedServer server = new ScriptedServer(() -> { }, new Answer("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n8\r\nean;name\r\n0\r\n\r\n", false))) {
            assertThat(download(retryingService(1, Duration.ofMillis(5), Duration.ofMillis(5)), server.url(), true))
                    .hasContent("ean;name");
            assertThat(server.requests).hasValue(1);
        }
    }

    /**
     * After five downloads that used up their attempts, a host gets one attempt per download until it answers, with a
     * file or with a 404. Another host keeps its attempts.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void aHostThatStaysDownGetsASingleAttemptUntilItAnswers(boolean answersWithTheFile) throws Exception {
        List<Answer> answers = new ArrayList<>(Collections.nCopies(13, UNAVAILABLE));
        answers.add(answersWithTheFile ? FEED : new Answer("HTTP/1.1 404 No\r\nContent-Length: 0\r\n\r\n", false));
        answers.add(UNAVAILABLE);
        RemoteFileCachingService service = retryingService(2, Duration.ofMillis(1), Duration.ofMillis(1));
        ListAppender<ILoggingEvent> appender = captureLogs();
        try (ScriptedServer server = new ScriptedServer(() -> { }, answers.toArray(Answer[]::new))) {
            for (int download = 1; download <= 5; download++) {
                assertThat(hostWarnings(appender)).isEmpty();
                assertThat(requestsOf(server, service, server.url(), new DownloadCancellation())).isEqualTo(2);
            }
            assertThat(hostWarnings(appender)).singleElement().asString().contains("'127.0.0.1'").doesNotContain("feed.csv");

            assertThat(requestsOf(server, service, server.url(), new DownloadCancellation())).isEqualTo(1);
            String otherHost = server.url().replace("127.0.0.1", "localhost");
            assertThat(requestsOf(server, service, otherHost, new DownloadCancellation())).isEqualTo(2);

            // The host answers: its next download gets its two attempts back
            assertThat(requestsOf(server, service, server.url(), new DownloadCancellation())).isEqualTo(1);
            assertThat(requestsOf(server, service, server.url(), new DownloadCancellation())).isEqualTo(2);
            assertThat(hostWarnings(appender)).hasSize(1);
            assertThat(appender.list).filteredOn(event -> event.getFormattedMessage().startsWith("Host '127.0.0.1' answers again"))
                    .hasSize(1);
            assertThat(appender.list).noneMatch(event -> event.getFormattedMessage().contains(SECRET));
        } finally {
            releaseLogs(appender);
        }
    }

    /** Cancelled while the server gives the file, a download is neither the fifth failure nor an answer of the host. */
    @Test
    void aCancelledDownloadTellsNothingAboutItsHost() throws Exception {
        List<Answer> answers = new ArrayList<>(Collections.nCopies(8, UNAVAILABLE));
        answers.add(FEED);
        answers.add(UNAVAILABLE);
        DownloadCancellation cancelled = new DownloadCancellation();
        AtomicBoolean cancelling = new AtomicBoolean();
        RemoteFileCachingService service = retryingService(2, Duration.ofMillis(1), Duration.ofMillis(1));
        try (ScriptedServer server = new ScriptedServer(() -> {
            if (cancelling.get()) {
                cancelled.cancel();
            }
        }, answers.toArray(Answer[]::new))) {
            for (int download = 1; download <= 4; download++) {
                assertThat(requestsOf(server, service, server.url(), new DownloadCancellation())).isEqualTo(2);
            }
            cancelling.set(true);
            assertThat(requestsOf(server, service, server.url(), cancelled)).isEqualTo(1);

            // The fifth failure still has its two attempts, the next one a single attempt
            assertThat(requestsOf(server, service, server.url(), new DownloadCancellation())).isEqualTo(2);
            assertThat(requestsOf(server, service, server.url(), new DownloadCancellation())).isEqualTo(1);
        }
    }

    /** @return the requests a download made, whether it succeeds or not */
    private static int requestsOf(ScriptedServer server, RemoteFileCachingService service, String url,
            DownloadCancellation cancellation) {
        int before = server.requests.get();
        catchThrowable(() -> service.downloadToTmpFile(url, "shop", cancellation));
        return server.requests.get() - before;
    }

    private static List<String> hostWarnings(ListAppender<ILoggingEvent> appender) {
        return warnings(appender).stream().filter(line -> line.contains("downloads in a row")).toList();
    }

    /** A pause of one hour: a new attempt would never end the test. */
    @ParameterizedTest
    @CsvSource({ "404,java.io.FileNotFoundException", "403,java.io.IOException (HTTP 403)", "408,java.io.IOException (HTTP 408)" })
    @Timeout(20)
    void otherHttpErrorsAreNotTriedAgain(int status, String message) throws Exception {
        RemoteFileCachingService service = retryingService(3, Duration.ofHours(1), Duration.ofHours(1));
        try (ScriptedServer server = new ScriptedServer(() -> { },
                new Answer("HTTP/1.1 " + status + " No\r\nContent-Length: 0\r\n\r\n", false))) {
            for (boolean cancellable : new boolean[] { true, false }) {
                assertThat(catchThrowable(() -> download(service, server.url(), cancellable))).hasMessage(message);
            }
            assertThat(server.requests).hasValue(2);
            assertThat(workFolder()).isEmptyDirectory();
        }
    }

    /** The file is not at fault on the server: here it is removed before the answer is written. */
    @Test
    @Timeout(20)
    void aFileThatCannotBeWrittenIsNotTriedAgain() throws Exception {
        try (ScriptedServer server = new ScriptedServer(() -> FileUtils.cleanDirectory(workFolder().toFile()), FEED)) {
            assertThat(catchThrowable(() -> download(retryingService(3, Duration.ofHours(1), Duration.ofHours(1)),
                    server.url(), true))).hasMessage("java.nio.file.NoSuchFileException");
            assertThat(server.requests).hasValue(1);
        }
    }

    /** A TLS failure is passing when the network is behind it, not when the certificate is refused. */
    @Test
    void networkFailuresAreRecognisedBehindTls() {
        assertThat(List.of(new ConnectException("refused"), new SocketException("reset"), new UnknownHostException("host"),
                new SSLHandshakeException("timeout").initCause(new SocketTimeoutException()),
                new SSLHandshakeException("terminated").initCause(new EOFException())))
                .allMatch(RemoteFileCachingService::isNetworkFailure);
        assertThat(List.of(new SSLHandshakeException("PKIX").initCause(new CertificateException()),
                new IOException("No space left on device"))).noneMatch(RemoteFileCachingService::isNetworkFailure);
    }

    /** GOU-5870: cancelling, or interrupting the thread, ends the pause at once, without file nor new attempt. */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void thePauseEndsAtOnceWhenTheDownloadIsStopped(boolean cancel) throws Exception {
        RemoteFileCachingService service = retryingService(3, Duration.ofHours(1), Duration.ofHours(1));
        DownloadCancellation cancellation = new DownloadCancellation();
        AtomicBoolean interrupted = new AtomicBoolean();
        ListAppender<ILoggingEvent> appender = captureLogs();
        try (ScriptedServer server = new ScriptedServer(() -> { }, UNAVAILABLE)) {
            FutureTask<Throwable> download = new FutureTask<>(() -> {
                Throwable failure = catchThrowable(() -> {
                    if (cancel) {
                        service.downloadToTmpFile(server.url(), "shop", cancellation);
                    } else {
                        service.downloadToTmpFile(server.url(), "shop");
                    }
                });
                interrupted.set(Thread.currentThread().isInterrupted());
                return failure;
            });
            Thread thread = Thread.ofPlatform().daemon().start(download);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (thread.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertThat(warnings(appender)).hasSize(1);
            assertThat(download.isDone()).isFalse();
            // Nothing on the disk during the pause
            assertThat(workFolder()).isEmptyDirectory();

            if (cancel) {
                cancellation.cancel();
            } else {
                thread.interrupt();
            }

            assertThat(download.get(5, TimeUnit.SECONDS)).isInstanceOf(IOException.class);
            assertThat(interrupted.get()).isEqualTo(!cancel);
            assertThat(server.requests).hasValue(1);
            assertThat(warnings(appender)).hasSize(1);
            assertThat(workFolder()).isEmptyDirectory();
        } finally {
            releaseLogs(appender);
        }
    }

    @Test
    void attemptsAndPausesAreBounded() {
        RemoteFileCachingProperties properties = new RemoteFileCachingProperties();
        assertThat(catchThrowable(() -> properties.setDownloadAttempts(0))).hasMessageContaining("download-attempts");
        assertThat(catchThrowable(() -> properties.setFirstRetryPause(Duration.ZERO))).hasMessageContaining("first-retry-pause");
        assertThat(catchThrowable(() -> properties.setNextRetryPause(Duration.ofSeconds(-1)))).hasMessageContaining("next-retry-pause");
        assertThat(properties.getDownloadAttempts()).isEqualTo(3);
        assertThat(properties.getFirstRetryPause()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.getNextRetryPause()).isEqualTo(Duration.ofMinutes(2));
    }

    private RemoteFileCachingService retryingService(int attempts, Duration firstPause, Duration nextPause) {
        return service(retries(attempts, firstPause, nextPause));
    }

    private RemoteFileCachingService service(RemoteFileCachingProperties properties) {
        return new RemoteFileCachingService(cacheFolder().toString(), properties, workFolder().toFile());
    }

    private static RemoteFileCachingProperties retries(int attempts, Duration firstPause, Duration nextPause) {
        RemoteFileCachingProperties properties = new RemoteFileCachingProperties();
        properties.setDownloadAttempts(attempts);
        properties.setFirstRetryPause(firstPause);
        properties.setNextRetryPause(nextPause);
        return properties;
    }

    private static File download(RemoteFileCachingService service, String url, boolean cancellable) throws IOException {
        return cancellable ? service.downloadToTmpFile(url, "shop", new DownloadCancellation())
                : service.downloadToTmpFile(url, "shop");
    }

    private static List<String> warnings(ListAppender<ILoggingEvent> appender) {
        return List.copyOf(appender.list).stream().filter(event -> event.getLevel() == ch.qos.logback.classic.Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static final Answer UNAVAILABLE = new Answer("HTTP/1.1 503 Unavailable\r\nContent-Length: 0\r\n\r\n", false);
    private static final Answer FEED = new Answer("HTTP/1.1 200 OK\r\nContent-Length: 8\r\n\r\nean;name", false);

    /**
     * What a server sends before it closes the connection.
     *
     * @param silent true to keep the connection open, without sending anything more
     */
    private record Answer(String bytes, boolean silent) {
    }

    @FunctionalInterface
    private interface OnRequest {
        void run() throws IOException;
    }

    /** Gives its answers in order, one per connection, then the last one again. {@link HttpServer} cannot cut a chunk. */
    private static final class ScriptedServer implements AutoCloseable {

        private final ServerSocket socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        private final AtomicInteger requests = new AtomicInteger();
        private final CountDownLatch closed = new CountDownLatch(1);

        ScriptedServer(OnRequest onRequest, Answer... answers) throws IOException {
            Thread.ofPlatform().daemon().start(() -> {
                while (!socket.isClosed()) {
                    try {
                        Socket connection = socket.accept();
                        Answer answer = answers[Math.min(requests.getAndIncrement(), answers.length - 1)];
                        Thread.ofPlatform().daemon().start(() -> answer(connection, onRequest, answer));
                    } catch (IOException e) {
                        return;
                    }
                }
            });
        }

        private void answer(Socket connection, OnRequest onRequest, Answer answer) {
            try (connection) {
                var request = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
                while (!request.readLine().isEmpty()) {
                    // Headers
                }
                onRequest.run();
                connection.getOutputStream().write(answer.bytes().getBytes(StandardCharsets.UTF_8));
                connection.getOutputStream().flush();
                if (answer.silent()) {
                    await(closed);
                }
            } catch (IOException e) {
                // The client left
            }
        }

        String url() {
            return "http://127.0.0.1:" + socket.getLocalPort() + "/feed.csv?key=" + SECRET;
        }

        @Override
        public void close() throws IOException {
            closed.countDown();
            socket.close();
        }
    }

    /**
     * Ensures {@code downloadTo} writes the answer as it is received (the first block is on disk while the server
     * still holds the rest) and keeps the request its server knows: a POST with basic authentication.
     */
    @Test
    void downloadToWritesTheAnswerAsItIsReceived() throws Exception {
        CountDownLatch released = new CountDownLatch(1);
        List<String> requests = new CopyOnWriteArrayList<>();
        HttpServer server = startServer(exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getProtocol() + " "
                    + exchange.getRequestHeaders().getFirst("Authorization") + " "
                    + exchange.getRequestHeaders().getFirst("Content-Type"));
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write("first".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            await(released);
            exchange.getResponseBody().write("second".getBytes(StandardCharsets.UTF_8));
        });
        try {
            // Longer than the answer: nothing of the former content may remain
            Path dest = Files.writeString(tempDir.resolve("dest"), "former content, longer than the answer");
            FutureTask<Void> download = new FutureTask<>(() -> {
                newService().downloadTo("user", "pwd", serverUrl(server), dest.toFile());
                return null;
            });
            Thread.ofPlatform().daemon().start(download);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!"first".equals(Files.readString(dest)) && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertThat(dest).hasContent("first");
            assertThat(download.isDone()).isFalse();

            released.countDown();
            download.get(10, TimeUnit.SECONDS);
            assertThat(dest).hasContent("firstsecond");
            assertThat(requests).containsExactly("POST HTTP/1.1 Basic dXNlcjpwd2Q= application/x-www-form-urlencoded");
        } finally {
            released.countDown();
            server.stop(0);
        }
    }

    /**
     * Ensures {@code downloadTo} neither follows a redirect, which would hand the credentials to its target, nor takes
     * the body of the redirect for the file.
     */
    @Test
    void downloadToRefusesRedirects() throws Exception {
        AtomicInteger targetCalls = new AtomicInteger();
        HttpServer target = startServer(exchange -> {
            targetCalls.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
        });
        HttpServer server = startServer(exchange -> {
            exchange.getResponseHeaders().set("Location", serverUrl(target));
            exchange.sendResponseHeaders(302, 5);
            exchange.getResponseBody().write("moved".getBytes(StandardCharsets.UTF_8));
        });
        try {
            assertDownloadToFails(server, new RemoteFileCachingProperties(), "HTTP 302");
            assertThat(targetCalls).hasValue(0);
        } finally {
            server.stop(0);
            target.stop(0);
        }
    }

    /**
     * Ensures {@code downloadTo} fails without leaving a file nor quoting the URL on an HTTP error, a transfer cut
     * before its end and a server that goes silent in the middle of the body.
     */
    @Test
    void downloadToFailuresLeaveNoFile() throws Exception {
        CountDownLatch released = new CountDownLatch(1);
        HttpServer refusing = startServer(exchange -> {
            exchange.sendResponseHeaders(403, 6);
            exchange.getResponseBody().write("denied".getBytes(StandardCharsets.UTF_8));
        });
        HttpServer cutting = startServer(exchange -> {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write("partial".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
        });
        HttpServer silent = startServer(exchange -> {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write("partial".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            await(released);
        });
        try {
            assertDownloadToFails(refusing, new RemoteFileCachingProperties(), "HTTP 403");
            assertDownloadToFails(cutting, new RemoteFileCachingProperties(), "IOException");
            RemoteFileCachingProperties impatient = new RemoteFileCachingProperties();
            impatient.setReadTimeout(200);
            assertDownloadToFails(silent, impatient, "TimeoutException");
        } finally {
            released.countDown();
            refusing.stop(0);
            cutting.stop(0);
            silent.stop(0);
        }
    }

    private void assertDownloadToFails(HttpServer server, RemoteFileCachingProperties properties, String cause) {
        Path dest = tempDir.resolve("dest");
        RemoteFileCachingService service = new RemoteFileCachingService(cacheFolder().toString(), properties, workFolder().toFile());

        Throwable thrown = catchThrowable(() -> service.downloadTo("user", "pwd", serverUrl(server) + SECRET, dest.toFile()));

        assertThat(thrown).isInstanceOf(IOException.class);
        assertThat(thrown.getCause()).hasMessageContaining(cause);
        StringWriter trace = new StringWriter();
        thrown.printStackTrace(new PrintWriter(trace));
        assertThat(trace.toString()).doesNotContain(SECRET);
        assertThat(dest).doesNotExist();
    }

    private static HttpServer startServer(HttpHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                handler.handle(exchange);
            }
        });
        server.start();
        return server;
    }

    private static String serverUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
