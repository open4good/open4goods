package org.open4goods.mcpserver.config;

import java.io.IOException;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Answers 404 to the actuator on the internal listener ({@link InternalListenerConfig}): the actuator, metrics
 * included, stays on the loopback public port, which Caddy does not proxy beyond {@code /mcp}.
 *
 * <p>The internal listener binds the agents' network address; it serves the MCP endpoint only. The request is told
 * apart by the local port of the connection, and the path is the decoded servlet path, so an encoded
 * {@code /%61ctuator} is refused too.</p>
 */
@Component
@ConditionalOnProperty(prefix = "mcp.internal-listener", name = "enabled", havingValue = "true")
public class InternalListenerActuatorFilter extends OncePerRequestFilter {

    private final int internalPort;
    private final String actuatorPath;

    /**
     * @param properties   server settings ({@code mcp.internal-listener.port})
     * @param actuatorPath actuator base path
     */
    public InternalListenerActuatorFilter(McpServerProperties properties,
            @Value("${management.endpoints.web.base-path:/actuator}") String actuatorPath) {
        this.internalPort = properties.getInternalListener().getPort();
        this.actuatorPath = actuatorPath.endsWith("/") ? actuatorPath.substring(0, actuatorPath.length() - 1)
                : actuatorPath;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getLocalPort() != internalPort;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath() + (request.getPathInfo() == null ? "" : request.getPathInfo());
        if (path.equals(actuatorPath) || path.startsWith(actuatorPath + "/")) {
            response.setStatus(HttpStatus.NOT_FOUND.value());
            return;
        }
        chain.doFilter(request, response);
    }
}
