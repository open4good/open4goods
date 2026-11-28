package org.open4goods.mcpserver.config;

import org.open4goods.mcpserver.service.McpUsageRecorder;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import io.modelcontextprotocol.spec.McpStatelessServerTransport;

/**
 * Puts {@link ObservedServerTransport} between the MCP server and the WebMVC stateless transport.
 *
 * <p>The server takes the primary {@link McpStatelessServerTransport}, the decorator; the HTTP routes still come from
 * the {@link WebMvcStatelessServerTransport} bean ({@link McpTransportConfig}), which the decorator delegates to.</p>
 */
@Configuration
public class McpUsageConfig {

    /**
     * @param transport the WebMVC stateless transport
     * @param recorder  usage metrics and events
     * @return the transport the MCP server uses
     */
    @Bean
    @Primary
    public McpStatelessServerTransport observedServerTransport(WebMvcStatelessServerTransport transport,
            McpUsageRecorder recorder) {
        return new ObservedServerTransport(transport, recorder);
    }
}
