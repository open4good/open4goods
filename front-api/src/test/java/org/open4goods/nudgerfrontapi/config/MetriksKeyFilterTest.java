package org.open4goods.nudgerfrontapi.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.RolesConstants;
import org.open4goods.model.constants.UrlConstants;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Unit tests of {@link MetriksKeyFilter} (GOU-4498), on raw requests that Spring Security's firewall would otherwise
 * reject before the filter: the strict path pattern relative to the context path, the configured key (absent or blank:
 * no key accepted), the exact comparison, the header-only source and the {@code ROLE_METRIKS}-only identity.
 */
class MetriksKeyFilterTest {

    private static final String KEY = "metriks-key";

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void grantsOnlyTheMetriksAuthorityForTheKeyOnAMetriksPath() throws Exception {
        Authentication authentication = authenticate(KEY, "/api/metriks/css", "", KEY);

        assertThat(authentication).isNotNull();
        assertThat(authentication.getName()).isEqualTo(MetriksKeyFilter.PRINCIPAL);
        assertThat(authentication.getCredentials()).isNull();
        assertThat(authentication.getAuthorities()).extracting("authority")
                .containsExactly(RolesConstants.ROLE_METRIKS);
    }

    @Test
    void acceptsTheKeySurroundedBySpaces() throws Exception {
        assertThat(authenticate(KEY, "/api/metriks/css", "", " " + KEY + " ")).isNotNull();
    }

    @Test
    void checksTheMetriksPathWithoutTheContextPath() throws Exception {
        assertThat(authenticate(KEY, "/ctx/api/metriks/css", "/ctx", KEY)).isNotNull();
        assertThat(authenticate(KEY, "/api/metriks/css", "/ctx", KEY)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "/", "/admin/css", "/admin/css/dry-run", "/products/fields/sortable", "/actuator/health",
            "/api/metriks", "/api/metriks/", "/api/metriks/css/", "/api/metriksX", "/api/metriksX/css",
            "/api/metriks/../admin", "/api/metriks/../admin/css/dry-run", "/api/metriks/./css",
            "/api/metriks/%2e%2e/admin", "/api/metriks/c%73s", "/api/metriks//css", "/api/metriks/css;jsessionid=x",
            "/api/metriks;x/css", "/x/api/metriks/css", "/API/metriks/css" })
    void ignoresTheKeyOutsideTheMetriksPaths(String path) throws Exception {
        assertThat(authenticate(KEY, path, "", KEY)).as(path).isNull();
    }

    @Test
    void trimsTheConfiguredKeyToo() throws Exception {
        // A secret rendered with a trailing line break or spaces still matches the raw key the collector sends
        assertThat(authenticate(KEY + "\n", "/api/metriks/css", "", KEY)).isNotNull();
        assertThat(authenticate(" " + KEY + " ", "/api/metriks/css", "", KEY)).isNotNull();
        assertThat(authenticate(" " + KEY + " ", "/api/metriks/css", "", " " + KEY)).isNotNull();
        assertThat(authenticate(" " + KEY + " ", "/api/metriks/css", "", KEY + "x")).isNull();
    }

    @Test
    void aKeyOfControlCharactersMatchesNothing() throws Exception {
        // trim() removes them: compared after the trim, "" must never equal ""
        assertThat(MetriksKeyFilter.matches("\u0007", "\u0001")).isFalse();
        assertThat(MetriksKeyFilter.matches("\u0001", "\u0001")).isFalse();
        assertThat(MetriksKeyFilter.matches("", "\u0001")).isFalse();
        assertThat(authenticate("\u0001", "/api/metriks/css", "", "\u0007")).isNull();
        assertThat(authenticate("\u0001\u001b", "/api/metriks/css", "", "\u0008")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " ", "\t", " \n ", "\u0001", "\u0000\u001b", "\u2003" })
    void acceptsNoKeyWhenNoneIsConfigured(String configured) throws Exception {
        assertThat(authenticate(null, "/api/metriks/css", "", KEY)).isNull();
        assertThat(authenticate(configured, "/api/metriks/css", "", KEY)).isNull();
        assertThat(authenticate(configured, "/api/metriks/css", "", configured)).isNull();
    }

    @Test
    void ignoresAPrefixOrAnExtensionOfTheKey() throws Exception {
        assertThat(authenticate(KEY, "/api/metriks/css", "", "metriks-ke")).isNull();
        assertThat(authenticate(KEY, "/api/metriks/css", "", KEY + "-x")).isNull();
        assertThat(authenticate(KEY, "/api/metriks/css", "", "Bearer " + KEY)).isNull();
        assertThat(authenticate(KEY, "/api/metriks/css", "", null)).isNull();
    }

    @Test
    void ignoresTheKeyInAQueryParameter() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/metriks/css");
        request.addParameter(UrlConstants.APIKEY_PARAMETER, KEY);

        assertThat(filter(KEY, request)).isNull();
    }

    @Test
    void replacesAnExistingIdentityWithTheMetriksRoleAlone() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "shared-token-user", null, List.of(new SimpleGrantedAuthority(RolesConstants.ROLE_FRONTEND))));
        MockHttpServletRequest request = request("/api/metriks/css", "", KEY);

        assertThat(filter(KEY, request).getAuthorities()).extracting("authority")
                .containsExactly(RolesConstants.ROLE_METRIKS);
    }

    @Test
    void keepsAnExistingIdentityWhenTheKeyDoesNotMatch() throws Exception {
        Authentication frontend = UsernamePasswordAuthenticationToken.authenticated("shared-token-user", null,
                List.of(new SimpleGrantedAuthority(RolesConstants.ROLE_FRONTEND)));
        SecurityContextHolder.getContext().setAuthentication(frontend);

        assertThat(filter(KEY, request("/api/metriks/css", "", "other"))).isSameAs(frontend);
    }

    /** Runs the filter on a fresh context for a request presenting {@code presented} in the header. */
    private static Authentication authenticate(String configured, String requestUri, String contextPath,
            String presented) throws Exception {
        SecurityContextHolder.clearContext();
        return filter(configured, request(requestUri, contextPath, presented));
    }

    private static MockHttpServletRequest request(String requestUri, String contextPath, String presented) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", requestUri);
        request.setContextPath(contextPath);
        if (presented != null) {
            request.addHeader(UrlConstants.APIKEY_PARAMETER, presented);
        }
        return request;
    }

    private static Authentication filter(String configured, MockHttpServletRequest request) throws Exception {
        SecurityProperties properties = new SecurityProperties();
        properties.setMetriksKey(configured);
        MockFilterChain chain = new MockFilterChain();

        new MetriksKeyFilter(properties).doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).as("the chain always continues").isSameAs(request);
        return SecurityContextHolder.getContext().getAuthentication();
    }
}
