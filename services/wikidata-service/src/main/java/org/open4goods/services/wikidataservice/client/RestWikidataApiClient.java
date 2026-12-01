package org.open4goods.services.wikidataservice.client;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

import org.open4goods.services.wikidataservice.config.WikidataServiceProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.ObjectMapper;

/**
 * Spring {@link RestClient}-based implementation of {@link WikidataApiClient}.
 *
 * <p>Respects the Wikidata data-access policy:
 * <ul>
 *   <li>Sends an identifiable {@code User-Agent} on every request.</li>
 *   <li>Handles HTTP 429 by honouring the {@code Retry-After} header before reporting the call as failed.</li>
 *   <li>Applies the configured connect and read timeouts: a stalled SPARQL query no longer blocks the
 *       batch thread until the gateway answers 502 (GOU-3232).</li>
 *   <li>Caps the SPARQL queries in flight at {@code wikidata.sparql-max-concurrent-queries}, across all threads:
 *       WDQS accepts 5 parallel queries per client, while the batch completion runs up to 10 threads (GOU-3242).
 *       A thread waits for a free slot; the slot is held until the answer, a 429 back-off included.</li>
 * </ul>
 *
 * <p>An answer that Wikidata could not give (5xx, timeout, I/O error, 429, unreadable body) raises a
 * {@link WikidataUnavailableException}; a 2xx answer without result, or another 4xx, is an empty result.
 *
 * @see <a href="https://www.wikidata.org/wiki/Wikidata:Data_access">Wikidata data access policy</a>
 */
public class RestWikidataApiClient implements WikidataApiClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(RestWikidataApiClient.class);
    private static final int MAX_RETRY_AFTER_SECONDS = 60;

    private final RestClient restClient;
    private final WikidataServiceProperties properties;
    private final ObjectMapper objectMapper;
    /** Slots of SPARQL queries in flight, shared by every thread using this client (GOU-3242). */
    private final Semaphore sparqlSlots;

    public RestWikidataApiClient(WikidataServiceProperties properties) {
        this.properties = properties;
        this.objectMapper = new ObjectMapper();
        this.sparqlSlots = new Semaphore(Math.max(1, properties.getSparqlMaxConcurrentQueries()), true);
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, properties.getUserAgent())
                .defaultHeader(HttpHeaders.ACCEPT, "application/json")
                .build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> getEntity(String qId, List<String> languages) {
        if (qId == null || qId.isBlank()) {
            return Collections.emptyMap();
        }
        // Values are encoded: a raw '|' is illegal in a URI and made every entity fetch fail (GOU-3242).
        String url = properties.getRestApiBase()
                + "?action=wbgetentities"
                + "&ids=" + encode(qId)
                + "&languages=" + encode(String.join("|", languages))
                + "&props=" + encode("labels|aliases|descriptions|claims|sitelinks")
                + "&sitefilter=" + encode(buildSitefilter(languages))
                + "&format=json";

        try {
            String body = fetch(url);
            if (body == null) {
                return Collections.emptyMap();
            }
            Map<String, Object> root = objectMapper.readValue(body, Map.class);
            Map<String, Object> entities = (Map<String, Object>) root.get("entities");
            if (entities == null || !entities.containsKey(qId)) {
                return Collections.emptyMap();
            }
            Object entity = entities.get(qId);
            if (entity instanceof Map<?, ?> entityMap) {
                return (Map<String, Object>) entityMap;
            }
        } catch (WikidataUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new WikidataUnavailableException("Unreadable Wikidata entity " + qId + ": " + e.getMessage(), e);
        }
        return Collections.emptyMap();
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> getEntityClaims(String qId, List<String> languages) {
        Map<String, Object> entity = getEntity(qId, languages);
        if (entity.isEmpty()) {
            return Collections.emptyMap();
        }
        Object claims = entity.get("claims");
        if (claims instanceof Map<?, ?> claimsMap) {
            return (Map<String, Object>) claimsMap;
        }
        return Collections.emptyMap();
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<Map<String, String>> sparqlSelect(String sparql) {
        try {
            String url = properties.getSparqlEndpoint() + "?query=" + encode(sparql) + "&format=json";

            String body = fetchSparql(url);
            if (body == null) {
                return Collections.emptyList();
            }
            Map<String, Object> root = objectMapper.readValue(body, Map.class);
            Map<String, Object> results = (Map<String, Object>) root.get("results");
            if (results == null) {
                return Collections.emptyList();
            }
            List<Map<String, Object>> bindings = (List<Map<String, Object>>) results.get("bindings");
            if (bindings == null) {
                return Collections.emptyList();
            }

            List<Map<String, String>> rows = new ArrayList<>();
            for (Map<String, Object> binding : bindings) {
                Map<String, String> row = new java.util.HashMap<>();
                for (Map.Entry<String, Object> entry : binding.entrySet()) {
                    if (entry.getValue() instanceof Map<?, ?> valueMap) {
                        Object val = valueMap.get("value");
                        if (val != null) {
                            row.put(entry.getKey(), val.toString());
                        }
                    }
                }
                rows.add(row);
            }
            return rows;
        } catch (WikidataUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new WikidataUnavailableException("Unreadable SPARQL result: " + e.getMessage(), e);
        }
    }

    /**
     * Fetches a SPARQL URL once a slot is free, so that at most {@code wikidata.sparql-max-concurrent-queries}
     * queries are in flight (GOU-3242).
     *
     * @param url the SPARQL URL
     * @return response body as string, or null on a 4xx answer other than 429
     * @throws WikidataUnavailableException on 5xx, 429, timeout, I/O error, or interruption while waiting
     */
    private String fetchSparql(String url) {
        try {
            sparqlSlots.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WikidataUnavailableException("Interrupted while waiting for a SPARQL slot", e);
        }
        try {
            return fetch(url);
        } finally {
            sparqlSlots.release();
        }
    }

    /**
     * Fetches the given URL.
     *
     * @param url the URL to fetch
     * @return response body as string, or null on a 4xx answer other than 429
     * @throws WikidataUnavailableException on 5xx, 429, timeout or I/O error
     */
    private String fetch(String url) {
        try {
            return restClient.get()
                    .uri(URI.create(url))
                    .retrieve()
                    .onStatus(status -> status.value() == 429, (req, resp) -> {
                        handleRateLimitResponse(resp.getHeaders());
                        throw new WikidataUnavailableException("Wikidata rate-limit (429)");
                    })
                    .body(String.class);
        } catch (WikidataUnavailableException e) {
            throw e;
        } catch (HttpClientErrorException e) {
            LOGGER.warn("Wikidata 4xx response {} for {}", e.getStatusCode(), url);
            return null;
        } catch (RestClientResponseException e) {
            LOGGER.warn("HTTP fetch failed for {}: {}", url, e.getStatusCode());
            throw new WikidataUnavailableException("HTTP fetch failed: " + e.getStatusCode(), e);
        } catch (RestClientException e) {
            LOGGER.warn("HTTP fetch failed for {}: {}", url, e.getMessage());
            throw new WikidataUnavailableException("HTTP fetch failed: " + e.getMessage(), e);
        }
    }

    private void handleRateLimitResponse(HttpHeaders headers) {
        String retryAfter = headers.getFirst("Retry-After");
        int waitSeconds = MAX_RETRY_AFTER_SECONDS;
        if (retryAfter != null) {
            try {
                waitSeconds = Math.min(Integer.parseInt(retryAfter.trim()), MAX_RETRY_AFTER_SECONDS);
            } catch (NumberFormatException ignored) {
            }
        }
        LOGGER.warn("Wikidata rate-limit (429). Waiting {} seconds before retry.", waitSeconds);
        try {
            Thread.sleep(Duration.ofSeconds(waitSeconds).toMillis());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private String buildSitefilter(List<String> languages) {
        List<String> wikis = new ArrayList<>();
        for (String lang : languages) {
            wikis.add(lang + "wiki");
        }
        return String.join("|", wikis);
    }
}
