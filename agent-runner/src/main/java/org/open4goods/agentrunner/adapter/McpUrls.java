package org.open4goods.agentrunner.adapter;

import java.net.URI;

/**
 * Validation of MCP endpoints received in a run request.
 */
final class McpUrls {

    private McpUrls() {
    }

    /**
     * @param url candidate endpoint
     * @throws AgentRunException when it is not an absolute http(s) URL
     */
    static void requireHttp(String url) throws AgentRunException {
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || !"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme())) {
                throw new AgentRunException("MCP url must be an absolute http(s) URL");
            }
        } catch (IllegalArgumentException e) {
            throw new AgentRunException("MCP url is not valid");
        }
    }
}
