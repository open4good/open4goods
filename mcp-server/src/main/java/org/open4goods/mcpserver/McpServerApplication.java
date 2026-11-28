package org.open4goods.mcpserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cache.annotation.EnableCaching;

/**
 * Entry point of the Nudger MCP server.
 *
 * <p>The server exposes read-only, eco-oriented product tools to AI agents over the stateless
 * streamable HTTP transport. It holds no data of its own: every tool reads the front-api JSON
 * contract with the shared frontend token (ADR 0022).</p>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableCaching
public class McpServerApplication {

    /**
     * Starts the application.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(McpServerApplication.class, args);
    }
}
