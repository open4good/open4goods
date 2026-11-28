package org.open4goods.mcpserver.config;

import java.net.InetAddress;

import org.apache.catalina.connector.Connector;
import org.apache.coyote.AbstractProtocol;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Adds a second Tomcat connector, the internal listener, when {@code mcp.internal-listener.enabled} is true.
 *
 * <p>It serves the same application, so the same {@code /mcp} endpoint and tools, on
 * {@code mcp.internal-listener.address}:{@code mcp.internal-listener.port}. {@link RateLimitFilter} does not
 * throttle the requests it receives: it is meant for internal agents (the Question pages agent, ADR 0023) that
 * reach it through a firewall rule, never through Caddy. The public listener ({@code server.port}) keeps its
 * limits. Both share the front-api bulkhead of {@code FrontApiClient}.</p>
 */
@Configuration
@ConditionalOnProperty(prefix = "mcp.internal-listener", name = "enabled", havingValue = "true")
public class InternalListenerConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(InternalListenerConfig.class);

    /**
     * @param properties server settings ({@code mcp.internal-listener.*})
     * @return the customizer adding the internal connector to the embedded Tomcat
     */
    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> internalListenerCustomizer(
            McpServerProperties properties) {
        McpServerProperties.InternalListener listener = properties.getInternalListener();
        int port = listener.getPort();
        InetAddress address = address(listener.getAddress());
        return factory -> {
            if (port <= 0 || port > 65535) {
                throw new IllegalStateException("mcp.internal-listener.port must be a fixed port between 1 and 65535");
            }
            if (port == factory.getPort()) {
                throw new IllegalStateException("mcp.internal-listener.port must differ from server.port");
            }
            Connector connector = new Connector(factory.getProtocol());
            // A port that cannot be bound fails the startup instead of leaving the agents without server.
            connector.setThrowOnFailure(true);
            connector.setPort(port);
            if (connector.getProtocolHandler() instanceof AbstractProtocol<?> protocol) {
                protocol.setAddress(address);
            }
            factory.addAdditionalConnectors(connector);
            LOGGER.info("MCP internal listener, not throttled, on {}:{}", address.getHostAddress(), port);
        };
    }

    private static InetAddress address(String value) {
        // A literal only: the bind address never triggers a DNS lookup.
        InetAddress address = ClientIpResolver.literal(value);
        if (address == null) {
            throw new IllegalStateException("mcp.internal-listener.address must be an IP address literal");
        }
        return address;
    }
}
