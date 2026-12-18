package org.open4goods.nudgerfrontapi.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.model.RolesConstants;
import org.open4goods.model.constants.UrlConstants;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.open4goods.nudgerfrontapi.controller.advice.GlobalExceptionHandler;
import org.open4goods.nudgerfrontapi.controller.api.CssDryRunController;
import org.open4goods.nudgerfrontapi.controller.api.MetriksController;
import org.open4goods.nudgerfrontapi.service.css.CssDryRunService;
import org.open4goods.nudgerfrontapi.service.css.CssDryRunService.PersistedReport;
import org.open4goods.nudgerfrontapi.service.css.CssMetriksService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * HTTP-level tests of the Metriks key of front-api (GOU-4498) through the real {@link WebSecurityConfig} chain: real
 * {@link MetriksKeyFilter}, {@link SharedTokenFilter}, JWT resource server, URL rules and method security, the real
 * {@link MetriksController} ({@code GET /api/metriks/css}, its CSS sources mocked: the events are tested by
 * {@code CssMetriksServiceTest}), the real {@link CssDryRunController} for {@code /admin/css} and the real
 * {@link GlobalExceptionHandler}, which turns a {@code @PreAuthorize} refusal into a 403 as in production. The context
 * holds only these beans: no Elasticsearch, no scheduler, no network.
 * <p>
 * Path strictness ({@code /api/metriksX}, {@code //}, {@code ;}, context path) and the {@code ROLE_METRIKS}-only
 * identity are covered by {@link MetriksKeyFilterTest}: here, Spring Security's firewall rejects {@code ..} and
 * encoded dots before the filter.
 */
@SpringJUnitWebConfig(MetriksKeySecurityTest.SecurityTestConfig.class)
@TestPropertySource(properties = {
        "front.security.enabled=true",
        "front.security.jwt-secret=" + MetriksKeySecurityTest.JWT_SECRET,
        "front.security.shared-token=" + MetriksKeySecurityTest.SHARED_TOKEN,
        "front.security.metriks-key=" + MetriksKeySecurityTest.METRIKS_KEY,
        "front.css.enabled=true"
})
class MetriksKeySecurityTest {

    static final String JWT_SECRET = "0123456789012345678901234567890123456789012345678901234567890123";
    static final String SHARED_TOKEN = "test-shared-token";
    static final String METRIKS_KEY = "test-metriks-key";

    private static final String METRIKS_CSS = "/api/metriks/css";
    /** Under the Metriks URL rule, but mapped to no controller: shows what the URL rule alone allows. */
    private static final String METRIKS_UNMAPPED = "/api/metriks/unmapped";
    private static final String ADMIN_CSS = "/admin/css/dry-run";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void noKeyIsUnauthorized() throws Exception {
        mockMvc.perform(get(METRIKS_CSS)).andExpect(status().isUnauthorized());
    }

    @Test
    void metriksKeyOpensMetriksCssWithoutSession() throws Exception {
        MvcResult result = mockMvc.perform(get(METRIKS_CSS).header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.schemaVersion").value("2.0"))
                .andExpect(jsonPath("$.events[0].id").value("css.eligibility.eligible"))
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    void metriksKeyReplacesTheSharedTokenIdentity() throws Exception {
        // The shared token alone gets 403 (below): the 200 shows the key replaced its ROLE_FRONTEND identity.
        mockMvc.perform(get(METRIKS_CSS)
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                .andExpect(status().isOk());
    }

    @Test
    void wrongOrBearerKeyIsUnauthorized() throws Exception {
        mockMvc.perform(get(METRIKS_CSS).header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY + "x"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(METRIKS_CSS).header(UrlConstants.APIKEY_PARAMETER, "Bearer " + METRIKS_KEY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void metriksKeyAsAQueryParameterIsIgnored() throws Exception {
        mockMvc.perform(get(METRIKS_CSS).param(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sharedTokenDoesNotOpenTheMetriksPaths() throws Exception {
        mockMvc.perform(get(METRIKS_CSS).header("X-Shared-Token", SHARED_TOKEN))
                .andExpect(status().isForbidden());
        // No controller there, so no @PreAuthorize: only the /api/metriks/** URL rule refuses the shared token.
        mockMvc.perform(get(METRIKS_UNMAPPED).header("X-Shared-Token", SHARED_TOKEN))
                .andExpect(status().isForbidden());
    }

    @Test
    void siteEditorDoesNotOpenTheMetriksPaths() throws Exception {
        mockMvc.perform(get(METRIKS_CSS).with(jwt().authorities(new SimpleGrantedAuthority(RolesConstants.ROLE_EDITOR))))
                .andExpect(status().isForbidden());
    }

    @Test
    void metriksKeyDoesNotOpenAdminCss() throws Exception {
        mockMvc.perform(get(ADMIN_CSS).header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/css").header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                .andExpect(status().isUnauthorized());
        // The route exists and the site editor opens it: the 401 above is the key being refused, not a missing route.
        mockMvc.perform(get(ADMIN_CSS).with(jwt().authorities(new SimpleGrantedAuthority(RolesConstants.ROLE_EDITOR))))
                .andExpect(status().isNoContent());
    }

    @Test
    void metriksRoleIsForbiddenOnAdminCss() throws Exception {
        // Even an identity holding ROLE_METRIKS outside the Metriks paths does not pass the site editor rule.
        Authentication metriks = UsernamePasswordAuthenticationToken.authenticated(MetriksKeyFilter.PRINCIPAL, null,
                List.of(new SimpleGrantedAuthority(RolesConstants.ROLE_METRIKS)));
        mockMvc.perform(get(ADMIN_CSS).with(authentication(metriks))).andExpect(status().isForbidden());
    }

    @Test
    void metriksKeyOnADotDotPathIsRejected() throws Exception {
        // URI.create keeps the raw path; Spring Security's firewall answers 400 before any authentication.
        mockMvc.perform(get(URI.create("/api/metriks/../admin/css/dry-run"))
                        .header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(URI.create("/api/metriks/../admin")).header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(URI.create("/api/metriks/%2e%2e/admin/css/dry-run"))
                        .header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                .andExpect(status().isBadRequest());
    }

    /** No key configured: no Metriks key is accepted. */
    @Nested
    @TestPropertySource(properties = "front.security.metriks-key=")
    class WithoutConfiguredKey {

        @Autowired
        private WebApplicationContext nestedContext;

        @Test
        void anyKeyIsUnauthorized() throws Exception {
            MockMvc nestedMockMvc = MockMvcBuilders.webAppContextSetup(nestedContext).apply(springSecurity()).build();

            nestedMockMvc.perform(get(METRIKS_CSS).header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                    .andExpect(status().isUnauthorized());
            nestedMockMvc.perform(get(METRIKS_CSS).header(UrlConstants.APIKEY_PARAMETER, ""))
                    .andExpect(status().isUnauthorized());
        }
    }

    /**
     * {@code front.security.enabled=false} (local testing only): every URL is permitted and no filter is installed, so
     * the key grants nothing; method security still refuses the anonymous call.
     */
    @Nested
    @TestPropertySource(properties = "front.security.enabled=false")
    class WithSecurityDisabled {

        @Autowired
        private WebApplicationContext nestedContext;

        @Test
        void metriksKeyGrantsNothing() throws Exception {
            MockMvc nestedMockMvc = MockMvcBuilders.webAppContextSetup(nestedContext).apply(springSecurity()).build();

            nestedMockMvc.perform(get(METRIKS_CSS).header(UrlConstants.APIKEY_PARAMETER, METRIKS_KEY))
                    .andExpect(status().isForbidden());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableConfigurationProperties({ SecurityProperties.class, CssProperties.class })
    @Import({ WebSecurityConfig.class, SharedTokenFilter.class, CssDryRunController.class, MetriksController.class,
            CssMetriksService.class, GlobalExceptionHandler.class })
    static class SecurityTestConfig {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        /**
         * The real controllers need it: no completed run since startup (an editor gets 204 on {@code /admin/css}) and
         * no persisted report ({@code /api/metriks/css} answers explicit events).
         */
        @Bean
        CssDryRunService cssDryRunService() {
            CssDryRunService service = Mockito.mock(CssDryRunService.class);
            when(service.readPersistedReport()).thenReturn(new PersistedReport(PersistedReport.State.ABSENT, null));
            return service;
        }
    }
}
