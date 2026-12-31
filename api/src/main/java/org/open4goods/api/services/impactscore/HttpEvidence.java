package org.open4goods.api.services.impactscore;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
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
    private static final int MAX_BYTES = 20 * 1024 * 1024;
    private static final Pattern SCRIPTS = Pattern.compile("(?is)<(script|style|noscript)[^>]*>.*?</\\1>");
    private static final Pattern TAGS = Pattern.compile("(?s)<[^>]+>");

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public ProposalChecker.Page fetch(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url.trim()))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "Mozilla/5.0 (compatible; open4goods-proposal-check)")
                    .header("Accept", "text/html,application/xhtml+xml,application/pdf,text/plain;q=0.9,*/*;q=0.5")
                    .GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            byte[] body;
            try (InputStream in = response.body()) {
                body = in.readNBytes(MAX_BYTES);
            }
            return new ProposalChecker.Page(response.statusCode(), response.statusCode() < 400 ? text(body) : "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ProposalChecker.Page(0, "");
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.info("Cited page {} does not answer: {}", url, e.getMessage());
            return new ProposalChecker.Page(0, "");
        }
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
        String query = "PREFIX cdm: <http://publications.europa.eu/ontology/cdm#> SELECT ?inForce ?repealedBy "
                + "WHERE { ?work cdm:resource_legal_id_celex ?c . FILTER(str(?c) = \"" + celex + "\") "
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
