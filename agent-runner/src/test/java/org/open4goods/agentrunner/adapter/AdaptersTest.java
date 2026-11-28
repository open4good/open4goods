package org.open4goods.agentrunner.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.agentrunner.adapter.AgentAdapter.Invocation;
import org.open4goods.agentrunner.adapter.AgentAdapter.Outcome;
import org.open4goods.agentrunner.adapter.AgentAdapter.RunContext;
import org.open4goods.agentrunner.config.RunnerProperties;
import org.open4goods.agentrunner.dto.McpServerSpec;
import org.open4goods.agentrunner.dto.Provider;
import org.open4goods.agentrunner.dto.RunRequest;
import org.open4goods.agentrunner.service.ProcessExecutor;

import tools.jackson.databind.json.JsonMapper;

/**
 * Adapters against a fake CLI that emits the typical outputs.
 */
class AdaptersTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private final ProcessExecutor executor = new ProcessExecutor();

    @TempDir
    Path tmp;

    private RunnerProperties props(Path claude, Path codex) {
        return new RunnerProperties("t", 2, 10, null, null, null, tmp,
                0, new RunnerProperties.Cli(claude.toString(), "claude-key"),
                new RunnerProperties.Cli(codex.toString(), "codex-key"));
    }

    private RunRequest request(Provider provider) {
        return new RunRequest("article", provider, "m", "le prompt", MAPPER.readTree("{\"type\":\"object\"}"),
                Map.of("nudger", new McpServerSpec("http://mcp.internal:8090/mcp", Map.of("X-Key", "v"))),
                new java.math.BigDecimal("1.5"), 5, 30);
    }

    private RunContext context() throws Exception {
        return new RunContext(Files.createDirectories(tmp.resolve("home")), Files.createDirectories(tmp.resolve("work")));
    }

    private Outcome run(AgentAdapter adapter, RunRequest request, RunContext ctx, Duration timeout) throws Exception {
        Invocation inv = adapter.prepare(request, ctx);
        ProcessExecutor.Execution e = executor.execute(inv.command(), inv.env(), inv.stdin(), ctx.home(),
                ctx.workDir(), timeout, 1_000_000);
        assertThat(e.timedOut()).isFalse();
        return adapter.parse(e.output(), ctx);
    }

    private ClaudeCodeAdapter claude(String body) throws Exception {
        Path cli = FakeCli.script(tmp, "claude", body);
        return new ClaudeCodeAdapter(props(cli, cli), MAPPER);
    }

    private CodexAdapter codex(String body) throws Exception {
        Path cli = FakeCli.script(tmp, "codex", body);
        return new CodexAdapter(props(cli, cli), MAPPER);
    }

    @Test
    void claudeSuccessReadsStructuredOutputAndCost() throws Exception {
        ClaudeCodeAdapter adapter = claude("cat >/dev/null\necho '{\"type\":\"result\",\"is_error\":false,"
                + "\"structured_output\":{\"title\":\"t\"},\"total_cost_usd\":0.42,\"usage\":{\"output_tokens\":7}}'");
        Outcome out = run(adapter, request(Provider.CLAUDE_CODE), context(), Duration.ofSeconds(10));
        assertThat(out.result().path("title").asString()).isEqualTo("t");
        assertThat(out.costUsd()).isEqualByComparingTo("0.42");
        assertThat(out.usage().path("output_tokens").asInt()).isEqualTo(7);
    }

    @Test
    void claudeCommandHasIsolationFlagsAndMcpConfig() throws Exception {
        ClaudeCodeAdapter adapter = claude("true");
        RunContext ctx = context();
        Invocation inv = adapter.prepare(request(Provider.CLAUDE_CODE), ctx);
        assertThat(inv.command()).contains("-p", "--bare", "--strict-mcp-config", "--tools", "WebSearch,WebFetch",
                "--permission-mode", "dontAsk", "--allowedTools", "mcp__nudger__*", "--max-budget-usd", "1.5",
                "--max-turns", "5");
        assertThat(inv.command()).doesNotContain("le prompt");
        assertThat(inv.stdin()).isEqualTo("le prompt");
        assertThat(inv.env()).containsOnlyKeys("ANTHROPIC_API_KEY");
        assertThat(Files.readString(ctx.workDir().resolve("mcp.json"))).contains("\"mcpServers\"", "mcp.internal");
    }

    @Test
    void claudeMissingSchemaOutputFails() throws Exception {
        ClaudeCodeAdapter adapter = claude("cat >/dev/null\necho '{\"type\":\"result\",\"is_error\":false,\"result\":\"texte\"}'");
        assertThatThrownBy(() -> run(adapter, request(Provider.CLAUDE_CODE), context(), Duration.ofSeconds(10)))
                .isInstanceOf(AgentRunException.class).hasMessageContaining("structured_output");
    }

    @Test
    void claudeMcpServerErrorFails() throws Exception {
        ClaudeCodeAdapter adapter = claude("cat >/dev/null\necho '{\"type\":\"result\",\"is_error\":false,"
                + "\"structured_output\":{\"a\":1},\"mcp_server_errors\":[{\"name\":\"nudger\"}]}'");
        assertThatThrownBy(() -> run(adapter, request(Provider.CLAUDE_CODE), context(), Duration.ofSeconds(10)))
                .isInstanceOf(AgentRunException.class).hasMessageContaining("MCP");
    }

    @Test
    void claudeEnvironmentIsEmptiedExceptProviderKey() throws Exception {
        ClaudeCodeAdapter adapter = claude("cat >/dev/null\nE=$(env | sort | tr '\\n' ' ')\n"
                + "echo \"{\\\"type\\\":\\\"result\\\",\\\"structured_output\\\":{\\\"env\\\":\\\"$E\\\"}}\"");
        RunContext ctx = context();
        String env = run(adapter, request(Provider.CLAUDE_CODE), ctx, Duration.ofSeconds(10))
                .result().path("env").asString();
        assertThat(env).contains("ANTHROPIC_API_KEY=claude-key", "HOME=" + ctx.home());
        assertThat(env).doesNotContain("JAVA_HOME", "MAVEN", "USER=", "CODEX_API_KEY");
    }

    @Test
    void timeoutKillsTheProcess() throws Exception {
        ClaudeCodeAdapter adapter = claude("sleep 30");
        RunContext ctx = context();
        Invocation inv = adapter.prepare(request(Provider.CLAUDE_CODE), ctx);
        long start = System.nanoTime();
        ProcessExecutor.Execution e = executor.execute(inv.command(), inv.env(), inv.stdin(), ctx.home(),
                ctx.workDir(), Duration.ofSeconds(1), 1000);
        assertThat(e.timedOut()).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(15));
    }

    @Test
    void claudeWithoutKeyFails() throws Exception {
        Path cli = FakeCli.script(tmp, "claude", "true");
        RunnerProperties p = new RunnerProperties("t", 2, 10, null, null, null, tmp, 0,
                new RunnerProperties.Cli(cli.toString(), ""), null);
        assertThatThrownBy(() -> new ClaudeCodeAdapter(p, MAPPER).prepare(request(Provider.CLAUDE_CODE), context()))
                .isInstanceOf(AgentRunException.class);
    }

    @Test
    void codexSuccessReadsOutputFileAndJsonlUsage() throws Exception {
        CodexAdapter adapter = codex("cat >/dev/null\n"
                + "while [ $# -gt 0 ]; do [ \"$1\" = \"-o\" ] && OUT=$2; shift; done\n"
                + "echo '{\"title\":\"c\"}' > \"$OUT\"\n"
                + "echo '{\"type\":\"turn.completed\",\"usage\":{\"input_tokens\":10,\"cached_input_tokens\":2,\"output_tokens\":5}}'");
        Outcome out = run(adapter, request(Provider.CODEX), context(), Duration.ofSeconds(10));
        assertThat(out.result().path("title").asString()).isEqualTo("c");
        assertThat(out.usage().path("input_tokens").asLong()).isEqualTo(10);
        assertThat(out.costUsd()).isNull();
    }

    @Test
    void codexCommandDisablesShellAndPassesMcpAsConfig() throws Exception {
        CodexAdapter adapter = codex("true");
        Invocation inv = adapter.prepare(request(Provider.CODEX), context());
        List<String> c = inv.command();
        assertThat(c).contains("exec", "--json", "--ephemeral", "--skip-git-repo-check", "--ignore-user-config",
                "--ignore-rules", "features.shell_tool=false", "approval_policy=\"never\"", "web_search=\"live\"",
                "mcp_servers.nudger.url=\"http://mcp.internal:8090/mcp\"",
                "mcp_servers.nudger.http_headers={ \"X-Key\" = \"v\" }");
        assertThat(c.get(c.size() - 1)).isEqualTo("-");
        assertThat(inv.env()).containsOnlyKeys("CODEX_API_KEY", "CODEX_HOME");
    }

    @Test
    void codexMissingResultFileFails() throws Exception {
        CodexAdapter adapter = codex("cat >/dev/null\necho '{\"type\":\"turn.completed\",\"usage\":{}}'");
        assertThatThrownBy(() -> run(adapter, request(Provider.CODEX), context(), Duration.ofSeconds(10)))
                .isInstanceOf(AgentRunException.class).hasMessageContaining("no final message");
    }

    @Test
    void codexErrorEventFails() throws Exception {
        CodexAdapter adapter = codex("cat >/dev/null\necho '{\"type\":\"turn.failed\",\"error\":{\"message\":\"boom\"}}'\nexit 1");
        assertThatThrownBy(() -> run(adapter, request(Provider.CODEX), context(), Duration.ofSeconds(10)))
                .isInstanceOf(AgentRunException.class).hasMessageContaining("boom");
    }

    @Test
    void nonHttpMcpUrlIsRejected() throws Exception {
        CodexAdapter adapter = codex("true");
        RunRequest bad = new RunRequest("x", Provider.CODEX, null, "p", MAPPER.readTree("{}"),
                Map.of("n", new McpServerSpec("file:///etc/passwd", null)), null, null, null);
        assertThatThrownBy(() -> adapter.prepare(bad, context())).isInstanceOf(AgentRunException.class);
    }
}
