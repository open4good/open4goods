package org.open4goods.mcpserver.config;

import java.util.Map;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.service.ClientChannelResolver;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.fasterxml.jackson.annotation.JsonValue;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse.JSONRPCError;
import tools.jackson.databind.json.JsonMapper;

/**
 * Replaces the auto-configured stateless WebMVC transport to put the MCP client channel in the
 * transport context of every call (see {@link ClientChannelResolver}), with whether it came through the internal
 * listener ({@link #INTERNAL_CONTEXT_KEY}), and to validate the {@code Origin} header
 * ({@link OriginValidator}, {@code mcp.allowed-origins}).
 */
@Configuration
public class McpTransportConfig {

    /** Query parameter of the install URL naming the MCP client. */
    public static final String CLIENT_PARAMETER = "client";

    /** Key of the transport context: whether the request came through the internal listener (a {@link Boolean}). */
    public static final String INTERNAL_CONTEXT_KEY = "nudger.internal";

    /**
     * @param jsonMapper     Boot JSON mapper
     * @param httpProperties {@code spring.ai.mcp.server.streamable-http.*} settings (endpoint path)
     * @param resolver       client channel resolver
     * @param properties     server settings ({@code mcp.allowed-origins}, {@code mcp.internal-listener.*})
     * @return the stateless transport, same endpoint as the auto-configured one
     */
    @Bean
    public WebMvcStatelessServerTransport webMvcStatelessServerTransport(JsonMapper jsonMapper,
            McpServerStreamableHttpProperties httpProperties, ClientChannelResolver resolver,
            McpServerProperties properties) {
        McpServerProperties.InternalListener internalListener = properties.getInternalListener();
        int internalPort = internalListener.isEnabled() ? internalListener.getPort() : -1;
        return WebMvcStatelessServerTransport.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .messageEndpoint(httpProperties.getMcpEndpoint())
                .securityValidator(new OriginValidator(properties.getAllowedOrigins()))
                // The local port is the connector's, never a header: an internal call cannot be faked from outside.
                .contextExtractor(request -> McpTransportContext.create(Map.of(
                        ClientChannelResolver.CONTEXT_KEY, resolver.resolve(request.param(CLIENT_PARAMETER).orElse(null)),
                        INTERNAL_CONTEXT_KEY, internalPort > 0 && request.servletRequest().getLocalPort() == internalPort)))
                .build();
    }

    /**
     * Stopgap for spring-ai#6855 and java-sdk#955: on a malformed body, a JSON-RPC batch or a message without
     * {@code method}, {@code WebMvcStatelessServerTransport.handlePost} hands an {@link McpError} to
     * {@code ServerResponse.body()}. Spring MVC writes it with its JSON converter, built on the Boot
     * {@link JsonMapper}, as a bean: stack trace, class names and JVM version included. The mix-in writes the JSON-RPC
     * error object only ({@code {"code":-32600,"message":"Invalid message format"}}). Drop it once the transport
     * builds a JSON-RPC response itself.
     *
     * @return the customizer of the Boot JSON mapper
     */
    @Bean
    public JsonMapperBuilderCustomizer mcpErrorMixIn() {
        return builder -> builder.addMixIn(McpError.class, McpErrorMixIn.class);
    }

    /** Serializes an {@link McpError} as its JSON-RPC error object. */
    abstract static class McpErrorMixIn {

        @JsonValue
        abstract JSONRPCError getJsonRpcError();
    }
}
