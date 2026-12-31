package org.open4goods.services.prompt.service.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.services.prompt.config.GenAiServiceType;
import org.open4goods.services.prompt.config.PromptOptions;
import org.open4goods.services.prompt.config.RetrievalMode;

/**
 * The Claude provider through the host CLI (GOU-5819): command line, answer and evidence of the stream-json output.
 */
class ClaudeCliProviderTest {

    private static final String STREAM = String.join("\n",
            "{\"type\":\"system\",\"subtype\":\"init\",\"model\":\"claude-opus-5-6\"}",
            "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"name\":\"WebSearch\","
                    + "\"input\":{\"query\":\"réfrigérateur consommation annuelle\"}}]}}",
            "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"name\":\"WebFetch\","
                    + "\"input\":{\"url\":\"https://eur-lex.europa.eu/eli/reg_del/2019/2016/oj\",\"prompt\":\"x\"}}]}}",
            "{\"type\":\"assistant\",\"message\":{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":\"ok\"}]}}",
            "{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":false,\"result\":\"texte\","
                    + "\"structured_output\":{\"criteria\":[]},\"total_cost_usd\":0.42,"
                    + "\"modelUsage\":{\"claude-haiku-5-5\":{\"inputTokens\":100,\"outputTokens\":30},"
                    + "\"claude-opus-5-6\":{\"inputTokens\":5,\"cacheReadInputTokens\":20,"
                    + "\"cacheCreationInputTokens\":300,\"outputTokens\":4200}}}");

    private static ProviderRequest request(boolean webSearch) {
        PromptOptions options = new PromptOptions();
        options.setModel("claude-opus-5-6");
        return new ProviderRequest("impactscore-generation", "system", "user prompt", options,
                RetrievalMode.MODEL_WEB_SEARCH, "{\"type\":\"object\"}", webSearch, Map.of());
    }

    @Test
    void commandAllowsOnlyTheWebToolsAndSendsThePromptOnStdin() throws Exception {
        List<List<String>> commands = new ArrayList<>();
        List<String> inputs = new ArrayList<>();
        ClaudeCliProvider provider = new ClaudeCliProvider("/home/x/.local/bin/claude", Duration.ofMinutes(1), 2.0,
                (command, stdin, timeout) -> {
                    commands.add(command);
                    inputs.add(stdin);
                    return STREAM;
                });

        ProviderResult result = provider.generateText(request(true));

        assertThat(commands.get(0)).containsSubsequence("/home/x/.local/bin/claude", "-p", "--output-format",
                "stream-json", "--model", "claude-opus-5-6", "--no-session-persistence", "--strict-mcp-config",
                "--safe-mode", "--tools", "WebSearch,WebFetch", "--allowedTools", "WebSearch,WebFetch", "--system-prompt", "system",
                "--json-schema", "{\"type\":\"object\"}", "--max-budget-usd", "2.0");
        assertThat(commands.get(0)).doesNotContain("user prompt");
        assertThat(inputs).containsExactly("user prompt");
        assertThat(result.getProvider()).isEqualTo(GenAiServiceType.CLAUDE_CLI);
        assertThat(result.getContent()).isEqualTo("{\"criteria\":[]}");
    }

    @Test
    void withoutWebSearchNoToolIsAvailable() {
        ClaudeCliProvider provider = new ClaudeCliProvider(null, null, null, (c, s, t) -> STREAM);

        List<String> command = provider.buildCommand(request(false), "claude-opus-5-6");

        assertThat(command.get(0)).isEqualTo("claude");
        assertThat(command).containsSubsequence("--tools", "").doesNotContain("--allowedTools", "--max-budget-usd");
    }

    @Test
    void resultKeepsTheAnsweringModelTheSearchesThePagesAndTheCost() {
        ProviderResult result = new ClaudeCliProvider(null, null, null, (c, s, t) -> STREAM).parse(STREAM,
                "claude-opus-5-6");

        assertThat(result.getMetadata())
                .containsEntry(ProviderResult.META_RESPONSE_MODEL, "claude-opus-5-6")
                .containsEntry(ProviderResult.META_FINISH_REASON, "end_turn")
                .containsEntry(ProviderResult.META_TRUNCATED, false)
                .containsEntry(ProviderResult.META_SEARCH_QUERIES, List.of("réfrigérateur consommation annuelle"))
                .containsEntry("fetchedPages", List.of("https://eur-lex.europa.eu/eli/reg_del/2019/2016/oj"))
                .containsEntry(ProviderResult.META_COST_USD, 0.42);
    }

    @Test
    void answerCutByTheTokenLimitIsFlagged() {
        String cut = "{\"type\":\"assistant\",\"message\":{\"stop_reason\":\"max_tokens\",\"content\":[]}}\n"
                + "{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":false,\"result\":\"{\\\"criteria\\\":[\"}";

        ProviderResult result = new ClaudeCliProvider(null, null, null, (c, s, t) -> cut).parse(cut, "claude-opus-5-6");

        assertThat(result.getMetadata()).containsEntry(ProviderResult.META_TRUNCATED, true);
        assertThat(result.getContent()).isEqualTo("{\"criteria\":[");
    }

    @Test
    void cliErrorFailsTheRun() {
        String error = "{\"type\":\"result\",\"subtype\":\"error_during_execution\",\"is_error\":true,"
                + "\"result\":\"Invalid API key · Please run /login\"}";
        ClaudeCliProvider provider = new ClaudeCliProvider(null, null, null, (c, s, t) -> error);

        assertThatThrownBy(() -> provider.generateText(request(true))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("error_during_execution");
        assertThatThrownBy(() -> provider.parse("not json\n", "m")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no result line");
    }

    @Test
    void usageSumsEveryModelOfTheRun() {
        ProviderResult result = new ClaudeCliProvider(null, null, null, (c, s, t) -> STREAM).parse(STREAM,
                "claude-opus-5-6");

        // The CLI does not give the reasoning tokens; without its own count, the searches seen are counted
        assertThat(result.getMetadata()).containsEntry(ProviderResult.META_USAGE,
                new ProviderUsage(100 + 5 + 20 + 300, 30 + 4200, null, 1));
    }

    @Test
    void runStoppedByItsBudgetTellsWhatItCost() {
        String stopped = "{\"type\":\"result\",\"subtype\":\"error_max_budget_usd\",\"is_error\":true,"
                + "\"total_cost_usd\":2.01}";
        ClaudeCliProvider provider = new ClaudeCliProvider(null, null, null, (c, s, t) -> stopped);

        assertThatThrownBy(() -> provider.generateText(request(true)))
                .hasMessageContaining("error_max_budget_usd").hasMessageContaining("2.01 USD");
    }

    @Test
    void cliStartsInAnEmptyFolderRemovedAfterwards(@TempDir Path bin) throws Exception {
        Path cli = bin.resolve("claude");
        Files.writeString(cli, """
                #!/bin/sh
                cat > /dev/null
                echo "{\\"type\\":\\"result\\",\\"result\\":\\"$(pwd) $(ls -A | wc -l)\\"}"
                """);
        Files.setPosixFilePermissions(cli, PosixFilePermissions.fromString("rwx------"));

        String[] answer = new ClaudeCliProvider(cli.toString(), Duration.ofSeconds(30), null)
                .generateText(request(true)).getContent().trim().split("\\s+");

        assertThat(answer[1]).isEqualTo("0");
        assertThat(Path.of(answer[0])).isNotEqualTo(Path.of("").toAbsolutePath()).doesNotExist();
    }
}
