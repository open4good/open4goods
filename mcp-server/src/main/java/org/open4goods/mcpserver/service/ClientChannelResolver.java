package org.open4goods.mcpserver.service;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.stereotype.Service;

/**
 * Turns the {@code client} query parameter of the MCP install URL into the channel recorded with
 * affiliation clicks ({@code from=/mcp/<channel>}).
 *
 * <p>The stateless transport carries no MCP {@code clientInfo} per call, so each client gets its
 * own install URL ({@code https://.../mcp?client=claude}). Only the slugs of
 * {@code mcp.known-clients} are kept, anything else becomes {@value #UNKNOWN_CLIENT}: the value
 * ends up in a click index, it must stay a closed list.</p>
 */
@Service
public class ClientChannelResolver {

    /** Key of the channel in the MCP transport context. */
    public static final String CONTEXT_KEY = "nudger.client";

    /** Channel of an absent or unknown client. */
    public static final String UNKNOWN_CLIENT = "autre";

    private final Set<String> knownClients;

    /**
     * @param properties server settings holding {@code mcp.known-clients}
     */
    public ClientChannelResolver(McpServerProperties properties) {
        this.knownClients = properties.getKnownClients().stream()
                .map(client -> client.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * @param rawClient value of the {@code client} query parameter, possibly {@code null}
     * @return a known client slug, or {@value #UNKNOWN_CLIENT}
     */
    public String resolve(String rawClient) {
        if (rawClient == null) {
            return UNKNOWN_CLIENT;
        }
        String client = rawClient.trim().toLowerCase(Locale.ROOT);
        return knownClients.contains(client) ? client : UNKNOWN_CLIENT;
    }
}
