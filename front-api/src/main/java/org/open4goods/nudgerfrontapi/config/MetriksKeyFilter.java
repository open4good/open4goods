package org.open4goods.nudgerfrontapi.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.regex.Pattern;

import org.open4goods.model.RolesConstants;
import org.open4goods.model.constants.UrlConstants;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Authenticates the Metriks workflow with its dedicated key (GOU-4498), as api does since GOU-1412.
 * <ul>
 * <li>The key is read from the {@code Authorization} header only, raw (no {@code Bearer } scheme). A query
 * parameter is never read: a key in a URL ends up in access logs.</li>
 * <li>It is compared in constant time with {@code front.security.metriks-key}; an absent or blank configured key
 * matches nothing.</li>
 * <li>It grants {@code ROLE_METRIKS} alone, in a new security context that is never saved to a session, and only on
 * a {@link #METRIKS_KEY_PATH} path: anywhere else it authenticates nothing and the call stays anonymous.</li>
 * </ul>
 * Built by {@link WebSecurityConfig} inside the security filter chain; not a bean, so Spring Boot does not register
 * it a second time as a servlet filter. It logs nothing: neither the presented nor the configured key may reach a
 * log.
 */
final class MetriksKeyFilter extends OncePerRequestFilter {

    /** Name of the principal of a request authenticated by the Metriks key; never the key itself. */
    static final String PRINCIPAL = "metriks-key";

    /**
     * The paths, relative to the context path, where the Metriks key authenticates: {@code /api/metriks/} then literal
     * segments. No dot segment, encoded character, matrix parameter or empty segment, so the path checked here is the
     * one Spring MVC routes ({@code /api/metriksX}, {@code /api/metriks/../admin} do not match).
     */
    static final Pattern METRIKS_KEY_PATH = Pattern.compile("/api/metriks(?:/[A-Za-z0-9_-]+)+");

    private final SecurityProperties securityProperties;

    /**
     * @param securityProperties holds {@code front.security.metriks-key}, read on each request
     */
    MetriksKeyFilter(SecurityProperties securityProperties) {
        this.securityProperties = securityProperties;
    }

    /**
     * Replaces the security context with a {@code ROLE_METRIKS}-only authentication when the request presents the
     * configured key on a Metriks path; otherwise leaves the request untouched.
     *
     * @param request     the request
     * @param response    the response
     * @param filterChain the rest of the chain, always called
     * @throws ServletException from the rest of the chain
     * @throws IOException      from the rest of the chain
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (isMetriksPath(request) && matches(request.getHeader(UrlConstants.APIKEY_PARAMETER),
                securityProperties.getMetriksKey())) {
            UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                    PRINCIPAL, null, List.of(new SimpleGrantedAuthority(RolesConstants.ROLE_METRIKS)));
            // A new context, never one loaded from a session nor set by another filter: the key grants its role alone.
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
        }
        filterChain.doFilter(request, response);
    }

    /**
     * Constant-time comparison of a presented token with the configured key. The loop of
     * {@link MessageDigest#isEqual(byte[], byte[])} runs over the presented bytes, so its time does not reveal the
     * configured key's length.
     *
     * @param presented the raw header value, may be null
     * @param key       the configured key, may be null
     * @return true only when the trimmed presented value equals the trimmed key and neither is blank once trimmed
     *         (both sides trimmed: a space or a line break left in the secret store does not lock the collector out;
     *         checked after the trim, which also removes control characters, so such a key never matches an empty
     *         value)
     */
    static boolean matches(String presented, String key) {
        if (key == null || presented == null) {
            return false;
        }
        String trimmedKey = key.trim();
        String trimmedPresented = presented.trim();
        if (trimmedKey.isBlank() || trimmedPresented.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(trimmedPresented.getBytes(StandardCharsets.UTF_8),
                trimmedKey.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Whether the request path, without the context path, is a Metriks endpoint path ({@link #METRIKS_KEY_PATH}).
     *
     * @param request the request
     * @return true when the raw request URI, context path removed, matches the strict pattern
     */
    static boolean isMetriksPath(HttpServletRequest request) {
        String requestUri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (requestUri == null || contextPath == null || !requestUri.startsWith(contextPath)) {
            return false;
        }
        return METRIKS_KEY_PATH.matcher(requestUri.substring(contextPath.length())).matches();
    }
}
