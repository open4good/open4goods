package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;

/**
 * Client names and User-Agents reduce to a closed list of families, versions to plain numbers; nothing else of
 * the raw value survives.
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
    void assistantsListedBeforeDirectoriesKeepTheirFamily() {
        McpClientNames withDirectories = names(List.of("claude", "chatgpt", "mistral", "gemini", "copilot", "cursor",
                "vscode", "codex", "registry", "mcpso", "mcpservers", "lobehub", "awesome", "docker", "raycast",
                "cline"));

        assertThat(withDirectories.family("cursor-vscode")).isEqualTo("cursor");
        assertThat(withDirectories.family("claude-ai")).isEqualTo("claude");
        assertThat(withDirectories.family("Cline")).isEqualTo("cline");
        assertThat(withDirectories.family("Raycast")).isEqualTo("raycast");
        assertThat(withDirectories.family("Mozilla/5.0 (X11; Linux x86_64)")).isEqualTo("other");
    }

    @Test
    void anythingElseIsOther() {
        assertThat(names.family(null)).isEqualTo("other");
        assertThat(names.family("  ")).isEqualTo("other");
        assertThat(names.family("Mozilla/5.0 (X11; Linux x86_64)")).isEqualTo("other");
        assertThat(names.family("assistant de Jean Dupont, 12 rue de Paris")).isEqualTo("other");
    }

    @Test
    void versionIsKeptOnlyWhenItIsPlainNumbers() {
        assertThat(McpClientNames.version("1")).isEqualTo("1");
        assertThat(McpClientNames.version("0.9.1")).isEqualTo("0.9.1");
        assertThat(McpClientNames.version("1.2.3.4")).isEqualTo("1.2.3.4");
        assertThat(McpClientNames.version("1.2.3.4.5")).isEqualTo("unknown");
        assertThat(McpClientNames.version("1.2.3-beta+4")).isEqualTo("unknown");
        assertThat(McpClientNames.version("Jean Dupont 1.0")).isEqualTo("unknown");
        assertThat(McpClientNames.version("1".repeat(40))).isEqualTo("unknown");
        assertThat(McpClientNames.version(null)).isEqualTo("unknown");
    }

    private static McpClientNames names() {
        return names(List.of("claude", "chatgpt", "mistral", "gemini", "copilot", "cursor", "vscode", "codex"));
    }

    private static McpClientNames names(List<String> knownClients) {
        McpServerProperties properties = new McpServerProperties();
        properties.setKnownClients(knownClients);
        return new McpClientNames(properties);
    }
}
