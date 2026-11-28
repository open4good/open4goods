package org.open4goods.mcpserver.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.stereotype.Service;

/**
 * Reduces what an MCP client says about itself (the {@code clientInfo.name} of {@code initialize}, the User-Agent
 * of a call) to a closed list of client families, for metrics and usage events.
 *
 * <p>Both values are chosen by the caller, so neither is ever sent nor logged as is: a family is one of
 * {@code mcp.known-clients} ({@code claude}, {@code chatgpt}...), {@value #INSPECTOR} for the MCP Inspector used in
 * tests, or {@value #OTHER}. The version keeps letters, digits and {@code .+-} only, at most
 * {@value #MAX_VERSION_LENGTH} characters.</p>
 */
@Service
public class McpClientNames {

    /** Family of an absent or unrecognised client. */
    public static final String OTHER = "other";

    /** Family of the MCP Inspector, so that test traffic can be told apart. */
    public static final String INSPECTOR = "inspector";

    /** Version of an absent or unreadable client version. */
    public static final String UNKNOWN_VERSION = "unknown";

    static final int MAX_VERSION_LENGTH = 32;

    /** Names that do not contain their family slug, looked up last (compacted: lower case, letters and digits). */
    private static final Map<String, String> ALIASES = aliases();

    private final List<String> families;

    /**
     * @param properties server settings holding {@code mcp.known-clients}
     */
    public McpClientNames(McpServerProperties properties) {
        List<String> known = new ArrayList<>();
        properties.getKnownClients().stream()
                .map(McpClientNames::compact)
                .filter(slug -> !slug.isEmpty())
                .forEach(known::add);
        known.add(INSPECTOR);
        this.families = List.copyOf(known);
    }

    /**
     * @param rawName {@code clientInfo.name} or User-Agent, possibly {@code null}
     * @return a known family or {@value #OTHER}; never the raw value
     */
    public String family(String rawName) {
        if (rawName == null) {
            return OTHER;
        }
        String name = compact(rawName.length() > 256 ? rawName.substring(0, 256) : rawName);
        if (name.isEmpty()) {
            return OTHER;
        }
        // Configured order: "cursor-vscode" (Cursor's clientInfo name) is cursor, not vscode.
        return families.stream().filter(name::contains).findFirst()
                .or(() -> ALIASES.entrySet().stream().filter(alias -> name.contains(alias.getKey()))
                        .map(Map.Entry::getValue).findFirst())
                .orElse(OTHER);
    }

    /**
     * @return every value {@link #family(String)} can return
     */
    public Set<String> families() {
        Set<String> all = new LinkedHashSet<>(families);
        all.addAll(ALIASES.values());
        all.add(OTHER);
        return Set.copyOf(all);
    }

    /**
     * @param rawVersion {@code clientInfo.version}, possibly {@code null}
     * @return the version reduced to letters, digits and {@code .+-}, or {@value #UNKNOWN_VERSION}
     */
    public static String version(String rawVersion) {
        if (rawVersion == null) {
            return UNKNOWN_VERSION;
        }
        StringBuilder version = new StringBuilder();
        for (int i = 0; i < rawVersion.length() && version.length() < MAX_VERSION_LENGTH; i++) {
            char c = rawVersion.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '.' || c == '+'
                    || c == '-') {
                version.append(c);
            }
        }
        return version.isEmpty() ? UNKNOWN_VERSION : version.toString();
    }

    private static String compact(String value) {
        StringBuilder compact = new StringBuilder();
        for (char c : value.toLowerCase(Locale.ROOT).toCharArray()) {
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')) {
                compact.append(c);
            }
        }
        return compact.toString();
    }

    private static Map<String, String> aliases() {
        Map<String, String> aliases = new LinkedHashMap<>();
        aliases.put("anthropic", "claude");
        aliases.put("openai", "chatgpt");
        aliases.put("lechat", "mistral");
        aliases.put("visualstudiocode", "vscode");
        return aliases;
    }
}
