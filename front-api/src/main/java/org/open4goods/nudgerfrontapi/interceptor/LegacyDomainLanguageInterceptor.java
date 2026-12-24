package org.open4goods.nudgerfrontapi.interceptor;

import org.open4goods.model.localization.Edition;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Accepts the former {@code domainLanguage=fr} parameter, which is the default edition, until every client sends
 * {@code edition} (ADR 0025). Any other former value is refused: answering in French would be a silent fallback.
 */
public class LegacyDomainLanguageInterceptor implements HandlerInterceptor {

    static final String LEGACY_PARAMETER = "domainLanguage";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String legacy = request.getParameter(LEGACY_PARAMETER);
        if (legacy != null && request.getParameter("edition") == null
                && !Edition.DEFAULT.language().equalsIgnoreCase(legacy)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "domainLanguage only accepts 'fr'; use the edition parameter");
        }
        return true;
    }
}
