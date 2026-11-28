package org.open4goods.mcpserver.config;

import java.util.Map;

import org.open4goods.mcpserver.service.ClientChannelResolver;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Replaces the auto-configured stateless WebMVC transport to put the MCP client channel in the
 * transport context of every call (see {@link ClientChannelResolver}).
 */
@Configuration
public class McpTransportConfig {

    /** Query parameter of the install URL naming the MCP client. */
    public static final String CLIENT_PARAMETER = "client";

    /**
     * @param jsonMapper     Boot JSON mapper
     * @param httpProperties {@code spring.ai.mcp.server.streamable-http.*} settings (endpoint path)
     * @param resolver       client channel resolver
     * @return the stateless transport, same endpoint as the auto-configured one
     */
    @Bean
    public WebMvcStatelessServerTransport webMvcStatelessServerTransport(JsonMapper jsonMapper,
            McpServerStreamableHttpProperties httpProperties, ClientChannelResolver resolver) {
        return WebMvcStatelessServerTransport.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .messageEndpoint(httpProperties.getMcpEndpoint())
                .contextExtractor(request -> McpTransportContext.create(Map.of(ClientChannelResolver.CONTEXT_KEY,
                        resolver.resolve(request.param(CLIENT_PARAMETER).orElse(null)))))
                .build();
    }
}
