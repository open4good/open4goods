package org.open4goods.api.services.metriks.affiliation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.open4goods.services.contribution.model.AffiliationClickStats;
import org.open4goods.services.contribution.model.AffiliationClickStats.ClickCounts;
import org.open4goods.services.contribution.service.AffiliationClickStatsService;

/**
 * Test helpers of the Metriks affiliation clients: fake HTTP exchanges and recorded, anonymised responses
 * ({@code src/test/resources/metriks/affiliation}).
 */
final class AffiliationTestSupport {

    /** "Now" of the tests: 2026-10-22 10:00 in Europe/Paris, so 28d = [2026-09-24, 2026-10-21], 7d = [2026-10-15, 2026-10-21]. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-22T08:00:00Z"), AffiliationMetriksService.ZONE);

    private AffiliationTestSupport() {
    }

    /**
     * A click reader answering {@code stats} (or throwing {@code failure}) without Elasticsearch, recording the
     * requested bounds.
     */
    static final class FakeClickStats extends AffiliationClickStatsService {
        final List<long[]> calls = new ArrayList<>();
        /** Bounds {start, end} of every {@link #count} call. */
        final List<long[]> countCalls = new ArrayList<>();
        private final AffiliationClickStats stats;
        private final RuntimeException failure;
        private final RuntimeException countFailure;

        FakeClickStats(AffiliationClickStats stats, RuntimeException failure) {
            this(stats, failure, failure);
        }

        /**
         * @param countFailure thrown by {@link #count} only, {@link #read} answering {@code stats}
         */
        FakeClickStats(AffiliationClickStats stats, RuntimeException failure, RuntimeException countFailure) {
            super(null);
            this.stats = stats;
            this.failure = failure;
            this.countFailure = countFailure;
        }

        @Override
        public AffiliationClickStats read(long longStart, long shortStart, long end, int topMerchants,
                int topOrigins) {
            calls.add(new long[] {longStart, shortStart, end, topMerchants, topOrigins});
            if (failure != null) {
                throw failure;
            }
            return stats;
        }

        /** Answer of {@link #countByMerchant}, given the window bounds {start, end}; no click by default. */
        java.util.function.BiFunction<Long, Long, List<AffiliationClickStats.MerchantClicks>> merchantClicks =
                (start, end) -> List.of();

        @Override
        public List<AffiliationClickStats.MerchantClicks> countByMerchant(long start, long end) {
            if (countFailure != null) {
                throw countFailure;
            }
            return merchantClicks.apply(start, end);
        }

        /** Clicks of {@link #findByIds}, by id. */
        Map<String, org.open4goods.services.contribution.model.AffiliationClick> byId = Map.of();
        /** Ids asked to {@link #findByIds}. */
        final List<java.util.Collection<String>> idCalls = new ArrayList<>();
        /** Answer of {@link #countByOrigin}. */
        List<AffiliationClickStats.OriginClicks> originClicks = List.of();

        @Override
        public Map<String, org.open4goods.services.contribution.model.AffiliationClick> findByIds(
                java.util.Collection<String> ids) {
            idCalls.add(ids);
            if (countFailure != null) {
                throw countFailure;
            }
            Map<String, org.open4goods.services.contribution.model.AffiliationClick> found = new java.util.LinkedHashMap<>();
            ids.forEach(id -> {
                if (byId.containsKey(id)) {
                    found.put(id, byId.get(id));
                }
            });
            return found;
        }

        @Override
        public List<AffiliationClickStats.OriginClicks> countByOrigin(long start, long end) {
            if (countFailure != null) {
                throw countFailure;
            }
            return originClicks;
        }

        @Override
        public ClickCounts count(long start, long end) {
            countCalls.add(new long[] {start, end});
            if (countFailure != null) {
                throw countFailure;
            }
            // Previous windows: half of the current short / long figures, to tell them apart.
            boolean isShort = end - start < 10L * 24 * 3600 * 1000;
            Map<String, Long> source = isShort ? stats.clicksShort() : stats.clicksLong();
            Map<String, Long> half = new java.util.LinkedHashMap<>();
            source.forEach((key, value) -> half.put(key, value / 2));
            return new ClickCounts(half, (isShort ? stats.totalShort() : stats.totalLong()) / 2);
        }
    }

    /**
     * @return a click reader answering no click at all
     */
    static FakeClickStats noClicks() {
        Map<String, Long> zero = Map.of("awin", 0L, "effiliation", 0L, "other", 0L);
        return new FakeClickStats(new AffiliationClickStats(zero, zero, 0, 0, List.of(), List.of()), null);
    }

    /**
     * Answers a request with a response, or by throwing an {@link IOException}.
     */
    @FunctionalInterface
    interface Responder {
        HttpResponse<?> respond(HttpRequest request) throws IOException;
    }

    /**
     * A fake HTTP client recording every request it receives.
     */
    static final class FakeHttp {
        final List<HttpRequest> requests = new ArrayList<>();
        final HttpClient client;

        @SuppressWarnings("unchecked")
        FakeHttp(Responder responder) {
            client = mock(HttpClient.class);
            try {
                doAnswer(invocation -> {
                    HttpRequest request = invocation.getArgument(0);
                    requests.add(request);
                    return responder.respond(request);
                }).when(client).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
            } catch (IOException | InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @SuppressWarnings("unchecked")
    static HttpResponse<String> response(int status, String body) {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }

    /** A response whose body is read as bytes (clients that apply the encoding declared by the document). */
    @SuppressWarnings("unchecked")
    static HttpResponse<byte[]> bytes(int status, byte[] body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }

    /** {@link #bytes(int, byte[])} with a {@code Content-Type} header. */
    static HttpResponse<byte[]> bytes(int status, byte[] body, String contentType) {
        HttpResponse<byte[]> response = bytes(status, body);
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of("Content-Type", List.of(contentType)), (n, v) -> true));
        return response;
    }

    /** {@link #bytes(int, byte[])} of a UTF-8 text. */
    static HttpResponse<byte[]> bytes(int status, String body) {
        return bytes(status, body.getBytes(StandardCharsets.UTF_8));
    }

    static String fixture(String name) {
        try (InputStream in = AffiliationTestSupport.class.getResourceAsStream("/metriks/affiliation/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("Missing fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * @return the body of a request (form or JSON), read from its publisher
     */
    static String body(HttpRequest request) {
        return request.bodyPublisher().map(publisher -> {
            StringBuilder body = new StringBuilder();
            publisher.subscribe(new java.util.concurrent.Flow.Subscriber<java.nio.ByteBuffer>() {
                @Override
                public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) {
                    subscription.request(Long.MAX_VALUE);
                }

                @Override
                public void onNext(java.nio.ByteBuffer item) {
                    body.append(StandardCharsets.UTF_8.decode(item));
                }

                @Override
                public void onError(Throwable throwable) {
                    throw new IllegalStateException(throwable);
                }

                @Override
                public void onComplete() {
                    // nothing to do
                }
            });
            return body.toString();
        }).orElse("");
    }
}
