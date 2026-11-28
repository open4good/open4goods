package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.open4goods.api.config.yml.QuestionsOrchestratorProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;


/**
 * HTTP implementation of {@link AgentRunnerClient} for the {@code agent-runner} service. Never logs the prompt, the
 * schema or the provider output.
 */
public class HttpAgentRunnerClient implements AgentRunnerClient {

    private final RestClient client;
    private final String provider;

    /**
     * @param properties orchestrator settings (runner URL, token, provider)
     */
    public HttpAgentRunnerClient(QuestionsOrchestratorProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.client = RestClient.builder().baseUrl(properties.getRunnerUrl()).requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + properties.getRunnerToken()).build();
        this.provider = properties.getProvider();
    }

    @Override
    public String submit(RunSpec spec) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runType", spec.runType());
        body.put("provider", provider);
        body.put("model", spec.model());
        body.put("prompt", spec.prompt());
        body.put("jsonSchema", spec.jsonSchema());
        body.put("mcpServers", spec.mcpServers());
        if (spec.maxBudgetUsd() != null) {
            body.put("maxBudgetUsd", spec.maxBudgetUsd());
        }
        body.put("timeoutSeconds", spec.timeoutSeconds());
        try {
            JsonNode answer = client.post().uri("/runs").contentType(MediaType.APPLICATION_JSON).body(body).retrieve()
                    .body(JsonNode.class);
            if (answer == null || !answer.hasNonNull("runId")) {
                throw new AgentRunnerException("Runner answered without runId");
            }
            return answer.get("runId").asText();
        } catch (RestClientResponseException e) {
            throw new AgentRunnerException("Runner refused the run: HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new AgentRunnerException("Runner unreachable", e);
        }
    }

    @Override
    public RunOutcome get(String runId) {
        try {
            JsonNode view = client.get().uri("/runs/{id}", runId).retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                    }).body(JsonNode.class);
            if (view == null || !view.hasNonNull("status")) {
                return new RunOutcome(RunState.UNKNOWN, null, null, null);
            }
            RunState state = switch (view.get("status").asText()) {
                case "SUCCEEDED" -> RunState.SUCCEEDED;
                case "FAILED" -> RunState.FAILED;
                case "TIMED_OUT" -> RunState.TIMED_OUT;
                default -> RunState.PENDING;
            };
            BigDecimal cost = view.hasNonNull("costUsd") ? view.get("costUsd").decimalValue() : null;
            return new RunOutcome(state, view.get("result"), cost, view.hasNonNull("error") ? view.get("error").asText() : null);
        } catch (RestClientResponseException e) {
            throw new AgentRunnerException("Runner status failed: HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new AgentRunnerException("Runner unreachable", e);
        }
    }
}
