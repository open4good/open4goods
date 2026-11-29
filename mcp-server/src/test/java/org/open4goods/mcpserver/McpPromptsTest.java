package org.open4goods.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The prompts as an MCP client sees them over the stateless transport: announced in the capabilities, listed with
 * their French arguments, and each returning one user message that names the tools, the coverage rule, the used
 * offers and the affiliate links. A wrong argument is a French JSON-RPC error that names no Java class. front-api is
 * not needed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.rate-limit.requests-per-minute=10000", "mcp.rate-limit.global-requests-per-minute=10000",
                "mcp.front-api-url=http://127.0.0.1:1" })
@ExtendWith(OutputCaptureExtension.class)
class McpPromptsTest {

    private static final AtomicInteger IDS = new AtomicInteger();

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void thePromptsCapabilityIsAnnouncedWithRealPrompts() throws Exception {
        JsonNode init = request("initialize", Map.of("protocolVersion", "2025-06-18", "capabilities", Map.of(),
                "clientInfo", Map.of("name", "test", "version", "1.0"))).path("result");
        assertThat(init.path("capabilities").path("prompts").isObject()).isTrue();

        JsonNode prompts = request("prompts/list", Map.of()).path("result").path("prompts");
        Map<String, JsonNode> byName = new HashMap<>();
        prompts.forEach(prompt -> byName.put(prompt.path("name").asString(), prompt));

        assertThat(byName.keySet()).containsExactlyInAnyOrder("choisir-un-appareil-sobre", "comparer-avant-achat",
                "neuf-ou-reconditionne");
        byName.values().forEach(prompt -> {
            assertThat(prompt.path("title").asString()).isNotBlank();
            assertThat(prompt.path("description").asString()).isNotBlank();
        });
        assertThat(arguments(byName.get("choisir-un-appareil-sobre"))).containsExactly(
                Map.entry("categorie", true), Map.entry("budget", false), Map.entry("contraintes", false));
        assertThat(arguments(byName.get("comparer-avant-achat"))).containsExactly(
                Map.entry("produit1", true), Map.entry("produit2", true), Map.entry("produit3", false));
        assertThat(arguments(byName.get("neuf-ou-reconditionne"))).containsExactly(Map.entry("gtin", true));
    }

    @Test
    void eachPromptAsksForTheCoverageFirstTheUsedOffersAndTheAffiliateDisclosure() throws Exception {
        String choose = promptText("choisir-un-appareil-sobre", Map.of("categorie", "lave-linge", "budget", "600 €"));
        String compare = promptText("comparer-avant-achat", Map.of("produit1", "0684910432559",
                "produit2", "Bosch WGG244A9FR"));
        String used = promptText("neuf-ou-reconditionne", Map.of("gtin", " 0684910432559 "));

        assertThat(List.of(choose, compare, used)).allSatisfy(text -> assertThat(text)
                .contains("1. list_categories : catégories notées par Nudger. Hors de ces catégories, Nudger ne donne "
                        + "pas d'ImpactScore : n'en attribue aucun.")
                .contains("find_used_alternatives")
                .contains("lien affilié"));
        assertThat(choose).startsWith("Je cherche un appareil : lave-linge. Budget : 600 €. Contraintes : aucune.")
                .contains("search_products");
        assertThat(compare).startsWith("Compare ces produits : 0684910432559 ; Bosch WGG244A9FR.")
                .contains("compare_products");
        assertThat(used).startsWith("Pour le produit de GTIN 0684910432559,").contains("price_advice");
    }

    @Test
    void aWrongArgumentIsAFrenchErrorWithoutJavaDetails(CapturedOutput output) throws Exception {
        String marker = "MARQUEUR-TEXTE-UTILISATEUR";
        JsonNode missing = request("prompts/get", Map.of("name", "choisir-un-appareil-sobre",
                "arguments", Map.of("budget", "600 €")));
        JsonNode badGtin = request("prompts/get", Map.of("name", "neuf-ou-reconditionne",
                "arguments", Map.of("gtin", marker)));
        JsonNode tooLong = request("prompts/get", Map.of("name", "comparer-avant-achat",
                "arguments", Map.of("produit1", marker + "x".repeat(300), "produit2", "B")));

        assertThat(missing.path("error").path("message").asString()).isEqualTo("categorie est obligatoire.");
        assertThat(badGtin.path("error").path("message").asString())
                .isEqualTo("gtin invalide : 8 à 14 chiffres attendus.");
        assertThat(tooLong.path("error").path("message").asString())
                .isEqualTo("produit1 est trop long : 200 caractères au plus.");
        assertThat(List.of(missing, badGtin, tooLong)).allSatisfy(answer -> {
            assertThat(answer.has("result")).isFalse();
            assertThat(answer.path("error").path("code").asInt()).isEqualTo(-32602);
            assertThat(answer.toString()).doesNotContain("org.open4goods").doesNotContain("Exception")
                    .doesNotContain(marker);
        });
        assertThat(output.getAll()).doesNotContain(marker);
    }

    private static Map<String, Boolean> arguments(JsonNode prompt) {
        Map<String, Boolean> arguments = new java.util.LinkedHashMap<>();
        prompt.path("arguments").forEach(argument -> arguments.put(argument.path("name").asString(),
                argument.path("required").asBoolean()));
        return arguments;
    }

    private String promptText(String name, Map<String, String> arguments) throws Exception {
        JsonNode result = request("prompts/get", Map.of("name", name, "arguments", arguments)).path("result");
        assertThat(result.path("messages")).hasSize(1);
        assertThat(result.path("messages").path(0).path("role").asString()).isEqualTo("user");
        return result.path("messages").path(0).path("content").path("text").asString();
    }

    private JsonNode request(String method, Map<String, Object> params) throws Exception {
        Map<String, Object> body = Map.of("jsonrpc", "2.0", "id", IDS.incrementAndGet(), "method", method,
                "params", params);
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(body)))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return jsonMapper.readTree(response.body());
    }
}
