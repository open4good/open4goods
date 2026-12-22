package org.open4goods.nudgerfrontapi.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kohsuke.github.GHRepository;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.repository.IcecatCategoryRepository;
import org.open4goods.icecat.repository.IcecatFeatureGroupRepository;
import org.open4goods.icecat.repository.IcecatFeatureRepository;
import org.open4goods.icecat.repository.IcecatSupplierRepository;
import org.open4goods.services.contribution.repository.AffiliationClickRepository;
import org.open4goods.services.contribution.repository.ContributionVoteRepository;
import org.open4goods.nudgerfrontapi.dto.auth.GoogleSsoLoginRequest;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.nudgerfrontapi.service.auth.GoogleIdentity;
import org.open4goods.nudgerfrontapi.service.auth.GoogleIdentityService;
import org.open4goods.nudgerfrontapi.service.auth.JwtService;
import org.open4goods.nudgerfrontapi.service.exception.GoogleIdentityVerificationException;
import org.open4goods.nudgerfrontapi.service.exception.GoogleSsoDisabledException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;


import jakarta.servlet.http.Cookie;
import tools.jackson.databind.ObjectMapper;

// The jwt-secret below is a deliberately low-entropy placeholder: SecurityProperties
// enforces @Size(min = 33), and a random-looking literal of that length is flagged by
// gitleaks' generic-api-key rule. Keep it word-shaped and keep it at least 33 characters.
@SpringBootTest(properties = {
        "front.cache.path=${java.io.tmpdir}",
        "front.security.jwt-secret=front-api-test-placeholder-jwt-signing-value",
        "front.security.google-sso.role-allowlist.[owner@example.com]=ROLE_SITEEDITOR"})
@AutoConfigureMockMvc

class AuthControllerIT {

    /** Needs an authentication, whatever its roles. */
    private static final String PROTECTED_PATH = "/v3/api-docs";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GHRepository ghRepository;

    @MockitoBean
    private BrandService brandService;


    @MockitoBean
    private IcecatFeatureRepository icecatFeatureRepository;

    @MockitoBean
    private IcecatCategoryRepository icecatCategoryRepository;

    @MockitoBean
    private IcecatFeatureGroupRepository icecatFeatureGroupRepository;

    @MockitoBean
    private IcecatSupplierRepository icecatSupplierRepository;

    @MockitoBean
    private ContributionVoteRepository contributionVoteRepository;

    @MockitoBean
    private AffiliationClickRepository affiliationClickRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    @MockitoBean
    private GoogleIdentityService googleIdentityService;

    @Autowired
    private ObjectMapper mapper;

    @Test
    void refreshIssuesNewAccessToken() throws Exception {
        var auth = new UsernamePasswordAuthenticationToken("user", "N/A");
        String refresh = jwtService.generateRefreshToken(auth);
        var result = mockMvc.perform(post("/auth/refresh")
                        .cookie(new Cookie("refresh-token", refresh))
                        .param("domainLanguage", "FR"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("access-token"))
                .andReturn();
        assertSecureAndSameSite(result.getResponse().getHeaders("Set-Cookie"));
    }

    @Test
    void refreshPreservesRoles() throws Exception {
        var auth = new UsernamePasswordAuthenticationToken("owner@example.com", "N/A",
                List.of(new SimpleGrantedAuthority("ROLE_SITEEDITOR"), new SimpleGrantedAuthority("XWIKIADMINGROUP")));
        String refresh = jwtService.generateRefreshToken(auth);

        var result = mockMvc.perform(post("/auth/refresh")
                        .cookie(new Cookie("refresh-token", refresh))
                        .param("domainLanguage", "FR"))
                .andExpect(status().isOk())
                .andReturn();

        String accessCookie = result.getResponse().getCookie("access-token").getValue();
        List<String> roles = jwtDecoder.decode(accessCookie).getClaimAsStringList("roles");
        assertThat(roles).containsExactlyInAnyOrder("ROLE_SITEEDITOR", "XWIKIADMINGROUP");
    }

    @Test
    void tokensOfAGoogleSessionAreNotInterchangeable() throws Exception {
        given(googleIdentityService.verify("valid-id-token", "expected-nonce"))
                .willReturn(new GoogleIdentity("owner@example.com", List.of("ROLE_SITEEDITOR")));
        var login = mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(new GoogleSsoLoginRequest("valid-id-token", "expected-nonce")))
                        .param("domainLanguage", "FR"))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        assertNotInterchangeable(login.getCookie("access-token").getValue(),
                login.getCookie("refresh-token").getValue());
    }

    @Test
    void tokensOfAPasswordSessionAreNotInterchangeable() throws Exception {
        var auth = new UsernamePasswordAuthenticationToken("user", "N/A",
                List.of(new SimpleGrantedAuthority("ROLE_SITEEDITOR")));

        assertNotInterchangeable(jwtService.generateAccessToken(auth), jwtService.generateRefreshToken(auth));
    }

    /** The validator of {@code token_use} comes on top of the default ones: the expiry is still checked. */
    @Test
    void expiredAccessTokenDoesNotAuthenticate() throws Exception {
        Instant issuedAt = Instant.now().minus(Duration.ofHours(1));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject("owner@example.com")
                .claim("token_use", "access")
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plus(Duration.ofMinutes(30)))
                .build();

        assertBearer(jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue(), 401);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void refreshWithoutRefreshTokenIsRefusedWithoutErrorLog(CapturedOutput output) throws Exception {
        mockMvc.perform(post("/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertRefreshRefused("");
        // The browser cookie of the frontend has another name, which Nuxt translates (GOU-4887).
        mockMvc.perform(post("/auth/refresh").cookie(new Cookie("refresh_token", "any")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        assertThat(output).doesNotContain("refresh-token");
    }

    /** Tokens signed before GOU-4884: no {@code token_use} claim, and nobody must be logged out by its arrival. */
    @ParameterizedTest
    @ValueSource(strings = { "google-sso", "pwd" })
    void refreshTokenIssuedBeforeTheTokenUseClaimStaysValid(String amr) throws Exception {
        Instant issuedAt = Instant.now().minus(Duration.ofDays(1));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject("owner@example.com")
                .claim("roles", List.of("ROLE_SITEEDITOR"))
                .claim("amr", amr)
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plus(Duration.ofDays(7)))
                .build();

        assertRefreshed(jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue());
    }

    @Test
    void googleLoginReturnsCookiesWhenIdentityVerified() throws Exception {
        given(googleIdentityService.verify("valid-id-token", "expected-nonce"))
                .willReturn(new GoogleIdentity("owner@example.com", List.of("ROLE_SITEEDITOR")));
        GoogleSsoLoginRequest req = new GoogleSsoLoginRequest("valid-id-token", "expected-nonce");

        var result = mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(req))
                        .param("domainLanguage", "FR"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("access-token"))
                .andExpect(cookie().exists("refresh-token"))
                .andReturn();
        assertSecureAndSameSite(result.getResponse().getHeaders("Set-Cookie"));
    }

    @Test
    void googleLoginRejectsUnverifiedOrUnallowlistedIdentity() throws Exception {
        given(googleIdentityService.verify("tampered-token", "n"))
                .willThrow(new GoogleIdentityVerificationException("Google ID token verification failed"));
        GoogleSsoLoginRequest req = new GoogleSsoLoginRequest("tampered-token", "n");

        mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(req))
                        .param("domainLanguage", "FR"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void googleLoginReturnsNotFoundWhenFlagDisabled() throws Exception {
        given(googleIdentityService.verify("any-token", "n"))
                .willThrow(new GoogleSsoDisabledException());
        GoogleSsoLoginRequest req = new GoogleSsoLoginRequest("any-token", "n");

        mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(req))
                        .param("domainLanguage", "FR"))
                .andExpect(status().isNotFound());
    }

    @Test
    void logoutClearsAuthCookies() throws Exception {
        var result = mockMvc.perform(post("/auth/logout")
                        .cookie(new Cookie("access-token", "access"),
                                new Cookie("refresh-token", "refresh"))
                        .param("domainLanguage", "FR"))
                .andExpect(status().isOk())
                .andExpect(cookie().value("access-token", ""))
                .andExpect(cookie().maxAge("access-token", 0))
                .andExpect(cookie().value("refresh-token", ""))
                .andExpect(cookie().maxAge("refresh-token", 0))
                .andReturn();
        assertSecureAndSameSite(result.getResponse().getHeaders("Set-Cookie"));
    }

    /** The access token authenticates and cannot renew the session, the refresh token does the opposite. */
    private void assertNotInterchangeable(String access, String refresh) throws Exception {
        assertBearer(access, 200);
        assertRefreshRefused(access);
        assertBearer(refresh, 401);
        // front-api sets this cookie but never reads it: neither token authenticates through it.
        mockMvc.perform(get(PROTECTED_PATH).cookie(new Cookie("access-token", access)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(PROTECTED_PATH).cookie(new Cookie("access-token", refresh)))
                .andExpect(status().isUnauthorized());
        assertRefreshed(refresh);
    }

    /** Through the real security chain and its decoder, which {@code jwt()} of spring-security-test bypasses. */
    private void assertBearer(String token, int expectedStatus) throws Exception {
        mockMvc.perform(get(PROTECTED_PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().is(expectedStatus));
    }

    private void assertRefreshRefused(String token) throws Exception {
        mockMvc.perform(post("/auth/refresh").cookie(new Cookie("refresh-token", token)))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    private void assertRefreshed(String token) throws Exception {
        var response = mockMvc.perform(post("/auth/refresh").cookie(new Cookie("refresh-token", token)))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        var access = jwtDecoder.decode(response.getCookie("access-token").getValue());
        assertThat(access.getClaimAsString("token_use")).isEqualTo("access");
        assertThat(access.getClaimAsStringList("roles")).containsExactly("ROLE_SITEEDITOR");
        assertThat(jwtDecoder.decode(response.getCookie("refresh-token").getValue()).hasClaim("token_use")).isFalse();
    }

    private static void assertSecureAndSameSite(List<String> setCookieHeaders) {
        assertThat(setCookieHeaders).isNotEmpty();
        assertThat(setCookieHeaders).allSatisfy(header -> {
            assertThat(header).containsIgnoringCase("Secure");
            assertThat(header).containsIgnoringCase("SameSite=Lax");
        });
    }
}
