package org.open4goods.api.services.impactscore;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads the pages a proposal cites and the legal status of the EU texts in the register of the Publications
 * Office of the EU (public SPARQL endpoint, CELEX number), for {@link ProposalChecker}.
 */
public class HttpEvidence implements ProposalChecker.Evidence {

    private static final Logger LOGGER = LoggerFactory.getLogger(HttpEvidence.class);

    static final String SPARQL_ENDPOINT = "https://publications.europa.eu/webapi/rdf/sparql";
    static final String CELEX_REPOSITORY = "http://publications.europa.eu/resource/celex/";
    private static final int MAX_REDIRECTS = 5;
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    private static final int MAX_BYTES = 20 * 1024 * 1024;
    private static final Pattern SCRIPTS = Pattern.compile("(?is)<(script|style|noscript)[^>]*>.*?</\\1>");
    private static final Pattern TAGS = Pattern.compile("(?s)<[^>]+>");

    /** Tells whether an address may be called. */
    @FunctionalInterface
    interface AddressRule {
        boolean allows(URI uri) throws IOException;
    }

    private final String celexRepository;
    private final AddressRule rule;
    // Redirects are followed by hand: each address is checked before it is called
    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private final ObjectMapper mapper = new ObjectMapper();

    public HttpEvidence() {
        this(CELEX_REPOSITORY, HttpEvidence::isPublic);
    }

    HttpEvidence(String celexRepository, AddressRule rule) {
        this.celexRepository = celexRepository;
        this.rule = rule;
    }

    /**
     * {@inheritDoc} EUR-Lex answers robots with a challenge page (HTTP 202), so an EU text is read from the public
     * repository of the Publications Office, in French and in English. When the Office fails for one of them, the
     * text is unavailable for now: a quote may be in the language that did not answer, and EUR-Lex cannot tell.
     */
    @Override
    public ProposalChecker.Page fetch(String url) {
        String celex = ProposalChecker.celexOf(url);
        if (celex != null) {
            StringBuilder text = new StringBuilder();
            for (String language : List.of("fra", "eng")) {
                ProposalChecker.Page page = get(celexRepository + celex, language);
                if (page.status() == 0 || page.status() == 429 || page.status() >= 500) {
                    throw new IllegalStateException("Office des publications indisponible, HTTP " + page.status());
                }
                if (page.status() == 200) {
                    text.append(page.text()).append('\n');
                }
            }
            if (!text.isEmpty()) {
                return new ProposalChecker.Page(200, text.toString());
            }
        }
        return get(url, "fr,en;q=0.8");
    }

    private ProposalChecker.Page get(String url, String language) {
        try {
            URI uri = URI.create(url.trim());
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (!rule.allows(uri)) {
                    LOGGER.warn("Cited page {} leads to {}, not a public web page", url, uri);
                    return new ProposalChecker.Page(0, "");
                }
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(30))
                        .header("User-Agent", "Mozilla/5.0 (compatible; open4goods-proposal-check)")
                        .header("Accept",
                                "application/xhtml+xml,text/html,application/pdf;q=0.9,text/plain;q=0.9,*/*;q=0.5")
                        .header("Accept-Language", language)
                        .GET().build();
                HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream in = response.body()) {
                    Optional<String> location = response.headers().firstValue("Location");
                    if (!REDIRECTS.contains(response.statusCode()) || location.isEmpty()) {
                        return new ProposalChecker.Page(response.statusCode(),
                                response.statusCode() < 400 ? text(in.readNBytes(MAX_BYTES)) : "");
                    }
                    uri = uri.resolve(location.get().trim());
                }
            }
            LOGGER.info("Cited page {} redirects more than {} times", url, MAX_REDIRECTS);
            return new ProposalChecker.Page(0, "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (HttpTimeoutException e) {
            throw new IllegalStateException("timeout", e);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.info("Cited page {} does not answer: {}", url, e.getMessage());
            return new ProposalChecker.Page(0, "");
        }
    }

    /** A model wrote the address: only a public http(s) host is called, never the server's own network. */
    static boolean isPublic(URI uri) throws IOException {
        if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme())
                || "https".equalsIgnoreCase(uri.getScheme()))) {
            return false;
        }
        for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
            if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                    || address.isAnyLocalAddress() || isUniqueLocal(address)) {
                return false;
            }
        }
        return true;
    }

    /** IPv6 private addresses, {@code fc00::/7}, which the JDK does not report as site local. */
    private static boolean isUniqueLocal(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
    }

    /**
     * @param body a page body
     * @return its readable text: the PDF text, or the HTML without scripts, tags and the common entities
     */
    static String text(byte[] body) {
        if (body.length > 4 && body[0] == '%' && body[1] == 'P' && body[2] == 'D' && body[3] == 'F') {
            try (PDDocument document = Loader.loadPDF(body)) {
                return new PDFTextStripper().getText(document);
            } catch (IOException e) {
                LOGGER.info("Unreadable PDF: {}", e.getMessage());
                return "";
            }
        }
        String html = new String(body, StandardCharsets.UTF_8);
        String text = TAGS.matcher(SCRIPTS.matcher(html).replaceAll(" ")).replaceAll(" ");
        return org.apache.commons.text.StringEscapeUtils.unescapeHtml4(text);
    }

    @Override
    public Optional<Boolean> inForce(String celex) {
        if (!celex.matches("[0-9A-Z()]+")) {
            return Optional.empty();
        }
        // A recommendation has no in-force flag: its repeal is the link from the repealing act
        String query = "PREFIX cdm: <http://publications.europa.eu/ontology/cdm#> "
                + "PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> SELECT ?inForce ?repealedBy "
                + "WHERE { ?work cdm:resource_legal_id_celex \"" + celex + "\"^^xsd:string . "
                + "OPTIONAL { ?work cdm:resource_legal_in-force ?inForce } "
                + "OPTIONAL { ?repealedBy cdm:resource_legal_repeals_resource_legal ?work } }";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(SPARQL_ENDPOINT + "?query="
                    + URLEncoder.encode(query, StandardCharsets.UTF_8)))
                    .timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/sparql-results+json")
                    .GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 300) {
                throw new IllegalStateException("EU register answered HTTP " + response.statusCode());
            }
            return parseInForce(mapper.readTree(response.body()));
        } catch (IOException e) {
            throw new IllegalStateException("EU register unreachable: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("EU register call interrupted", e);
        }
    }

    /**
     * @param results SPARQL JSON results with the {@code inForce} and {@code repealedBy} variables
     * @return empty without any work; false when an act repeals it or its in-force flag is false; true otherwise
     */
    static Optional<Boolean> parseInForce(JsonNode results) {
        JsonNode bindings = results.path("results").path("bindings");
        if (!bindings.isArray() || bindings.isEmpty()) {
            return Optional.empty();
        }
        for (JsonNode binding : bindings) {
            String inForce = binding.path("inForce").path("value").asText("");
            if (binding.has("repealedBy") || inForce.equals("0") || inForce.equalsIgnoreCase("false")) {
                return Optional.of(false);
            }
        }
        return Optional.of(true);
    }
}
