package org.open4goods.mcpserver.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.stereotype.Service;

/**
 * Reduces what an MCP client says about itself (the {@code clientInfo.name} of {@code initialize}, the User-Agent
 * of a call) to a closed list of client families, for metrics and usage events.
 *
 * <p>Both values are chosen by the caller, so neither is ever sent nor logged as is: a family is one of
 * {@code mcp.known-clients} ({@code claude}, {@code chatgpt}...), {@value #INSPECTOR} for the MCP Inspector used in
 * tests, or {@value #OTHER}. A version is kept only when it is plain dot-separated numbers ({@code 1.2.3}).</p>
 */
@Service
public class McpClientNames {

    /** Family of an absent or unrecognised client. */
    public static final String OTHER = "other";

    /** Family of the MCP Inspector, so that test traffic can be told apart. */
    public static final String INSPECTOR = "inspector";

    /** Version of an absent or unreadable client version. */
    public static final String UNKNOWN_VERSION = "unknown";

    /** A version kept as is: one to four numbers of at most 6 digits, dot separated. */
    private static final Pattern VERSION = Pattern.compile("\\d{1,6}(\\.\\d{1,6}){0,3}");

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
     * @param rawVersion {@code clientInfo.version}, possibly {@code null}
     * @return the version when it is one to four dot-separated numbers ({@code 1.2.3}), else
     *         {@value #UNKNOWN_VERSION}: a free text never goes further
     */
    public static String version(String rawVersion) {
        return rawVersion != null && VERSION.matcher(rawVersion).matches() ? rawVersion : UNKNOWN_VERSION;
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
