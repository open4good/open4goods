package org.open4goods.nudgerfrontapi.interceptor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Interceptor logging request entry/exit and publishing simple metrics.
 */
@Component
public class LoggingInterceptor implements HandlerInterceptor {

    private static final Logger LOG = LoggerFactory.getLogger(LoggingInterceptor.class);

    private static final String TRACKING_PREFIX = "/questions/suivi/";


    public LoggingInterceptor() {
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String uri = loggableUri(request);
        String ip = request.getRemoteAddr();
        String user = resolveUser();
        LOG.info("Entering endpoint={} ip={} user={}", uri, ip, user);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        String uri = loggableUri(request);
        String ip = request.getRemoteAddr();
        String user = resolveUser();
        int status = response.getStatus();
        if (status >= 500) {
            LOG.error("Exiting endpoint={} status={} ip={} user={}", uri, status, ip, user);
        } else if (status >= 400) {
            LOG.warn("Exiting endpoint={} status={} ip={} user={}", uri, status, ip, user);
        } else {
            LOG.info("Exiting endpoint={} status={} ip={} user={}", uri, status, ip, user);
        }
    }

    /**
     * Request path to log: the visitor tracking token of {@code /questions/suivi/{token}} is a secret and is masked.
     */
    static String loggableUri(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri != null && uri.startsWith(TRACKING_PREFIX)) {
            int end = uri.indexOf('/', TRACKING_PREFIX.length());
            return TRACKING_PREFIX + "***" + (end < 0 ? "" : uri.substring(end));
        }
        return uri;
    }

    private String resolveUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken token) {
            Object subject = token.getToken().getClaims().get("sub");
            if (subject != null) {
                return subject.toString();
            }
        }
        return "anonymous";
    }
}

