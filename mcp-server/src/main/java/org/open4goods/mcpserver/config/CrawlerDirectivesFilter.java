package org.open4goods.mcpserver.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Keeps search engines away from the MCP server (GOU-3656): Google crawled the install URLs ({@code /mcp?client=…})
 * and listed their 405 as errors.
 *
 * <p>Every response carries {@code X-Robots-Tag: noindex, nofollow}, throttled ones included. {@code GET} or
 * {@code HEAD /robots.txt} (decoded servlet path) answers {@code Disallow: /} here, before {@link RateLimitFilter}:
 * crawlers fetch it often, and it must count in no quota.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CrawlerDirectivesFilter extends OncePerRequestFilter {

    static final String ROBOTS_PATH = "/robots.txt";
    static final String ROBOTS_TXT = "User-agent: *\nDisallow: /\n";
    static final String X_ROBOTS_TAG = "X-Robots-Tag";
    static final String NOINDEX = "noindex, nofollow";

    private static final byte[] ROBOTS_BYTES = ROBOTS_TXT.getBytes(StandardCharsets.UTF_8);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader(X_ROBOTS_TAG, NOINDEX);
        if (isRobots(request)) {
            response.setContentType(MediaType.TEXT_PLAIN_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentLength(ROBOTS_BYTES.length);
            if (!HttpMethod.HEAD.matches(request.getMethod())) {
                response.getOutputStream().write(ROBOTS_BYTES);
            }
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isRobots(HttpServletRequest request) {
        String path = request.getServletPath() + (request.getPathInfo() == null ? "" : request.getPathInfo());
        return ROBOTS_PATH.equals(path)
                && (HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod()));
    }
}
