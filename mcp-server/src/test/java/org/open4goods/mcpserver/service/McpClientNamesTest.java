package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;

/**
 * Client names and User-Agents reduce to a closed list of families; nothing of the raw value survives.
 */
class McpClientNamesTest {

    private final McpClientNames names = names();

    @Test
    void knownClientsAndAliasesGiveTheirFamily() {
        assertThat(names.family("claude-ai")).isEqualTo("claude");
        assertThat(names.family("Claude-User/1.0; +Claude-User@anthropic.com")).isEqualTo("claude");
        assertThat(names.family("openai-mcp")).isEqualTo("chatgpt");
        assertThat(names.family("openai-codex")).isEqualTo("codex");
        assertThat(names.family("cursor-vscode")).isEqualTo("cursor");
        assertThat(names.family("Visual Studio Code")).isEqualTo("vscode");
        assertThat(names.family("Le Chat")).isEqualTo("mistral");
        assertThat(names.family("mcp-inspector")).isEqualTo("inspector");
    }

    @Test
    void anythingElseIsOther() {
        assertThat(names.family(null)).isEqualTo("other");
        assertThat(names.family("  ")).isEqualTo("other");
        assertThat(names.family("Mozilla/5.0 (X11; Linux x86_64)")).isEqualTo("other");
        assertThat(names.family("assistant de Jean Dupont, 12 rue de Paris")).isEqualTo("other");
    }

    @Test
    void familiesAreAClosedList() {
        List<String> samples = List.of("claude-ai", "openai-mcp", "x", "Visual Studio Code", "Le Chat", "gemini-cli",
                "GitHub Copilot", "mcp-inspector", "python-httpx/0.27");
        assertThat(samples.stream().map(names::family)).allMatch(names.families()::contains);
    }

    @Test
    void versionKeepsSafeCharactersOnly() {
        assertThat(McpClientNames.version("1.2.3-beta+4")).isEqualTo("1.2.3-beta+4");
        assertThat(McpClientNames.version("<script>1.0</script>")).isEqualTo("script1.0script");
        assertThat(McpClientNames.version("9".repeat(100))).hasSize(32);
        assertThat(McpClientNames.version(null)).isEqualTo("unknown");
        assertThat(McpClientNames.version("é ü")).isEqualTo("unknown");
    }

    private static McpClientNames names() {
        McpServerProperties properties = new McpServerProperties();
        properties.setKnownClients(List.of("claude", "chatgpt", "mistral", "gemini", "copilot", "cursor", "vscode",
                "codex"));
        return new McpClientNames(properties);
    }
}
