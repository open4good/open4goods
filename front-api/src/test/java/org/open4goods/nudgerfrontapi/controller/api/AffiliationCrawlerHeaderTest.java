package org.open4goods.nudgerfrontapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.model.RolesConstants;
import org.open4goods.nudgerfrontapi.config.SharedTokenFilter;
import org.open4goods.nudgerfrontapi.config.EditionWebConfig;
import org.open4goods.nudgerfrontapi.config.WebSecurityConfig;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationClickRefProperties;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.open4goods.nudgerfrontapi.controller.advice.GlobalExceptionHandler;
import org.open4goods.nudgerfrontapi.service.AffiliationClickRefService;
import org.open4goods.nudgerfrontapi.service.AffiliationService;
import org.open4goods.nudgerfrontapi.service.AffiliationTargetTestSupport;
import org.open4goods.nudgerfrontapi.service.auth.JwtService;
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.ContributionVote;
import org.open4goods.services.contribution.repository.AffiliationClickRepository;
import org.open4goods.services.contribution.repository.ContributionVoteRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * {@code X-Affiliation-Crawler} on {@code GET} and {@code POST /affiliations/redirect} (GOU-4599), through the real
 * {@link WebSecurityConfig} chain: the machine token ({@code X-Shared-Token}) reaches the controller as
 * {@code ROLE_FRONTEND} through the real {@link SharedTokenFilter}, an editor session as a JWT. The real
 * {@link AffiliationService} runs with the Awin click reference enabled and mocked repositories; the context holds no
 * Elasticsearch and no network.
 */
@SpringJUnitWebConfig(AffiliationCrawlerHeaderTest.TestConfig.class)
@TestPropertySource(properties = {
        "front.security.enabled=true",
        "front.security.jwt-secret=0123456789012345678901234567890123456789012345678901234567890123",
        "front.security.shared-token=" + AffiliationCrawlerHeaderTest.SHARED_TOKEN
})
class AffiliationCrawlerHeaderTest {

    static final String SHARED_TOKEN = "test-shared-token";

    private static final String AWIN_URL = "https://www.awin1.com/cread.php?awinmid=1&awinaffid=2&ued=https%3A%2F%2Fwww.darty.com%2Fp";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AffiliationService affiliationService;

    @Autowired
    private ContributionVoteRepository votes;

    @Autowired
    private AffiliationClickRepository clicks;

    @Autowired
    private JwtEncoder jwtEncoder;

    private MockMvc mockMvc;

    private String token;

    @BeforeEach
    void setUp() {
        Mockito.reset(votes, clicks);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        token = affiliationService.encryptAffiliationLink("darty.com", AWIN_URL, "0123456789012");
    }

    private static MockHttpServletRequestBuilder redirect(String method) {
        return "GET".equals(method) ? get("/affiliations/redirect")
                : post("/affiliations/redirect").contentType(MediaType.APPLICATION_FORM_URLENCODED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    void machineTokenCallWithTheHeaderShouldBeRedirectedWithoutAnyRecordNorClickRef(String method) throws Exception {
        mockMvc.perform(redirect(method)
                .param("token", token)
                .param("edition", "fr-FR")
                .header("X-Shared-Token", SHARED_TOKEN)
                .header(AffiliationController.CRAWLER_HEADER, " Storebot-Google ")
                .header(AffiliationController.ORIGIN_HEADER, "/fours/four-encastrable")
                .header(AffiliationController.CONTENT_HEADER, "/blog/choisir-un-four"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, AWIN_URL))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        verify(clicks, never()).save(any());
        verify(votes, never()).save(any());
        verifyNoInteractions(clicks, votes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    void invalidTokenShouldStillBeABadRequestForACrawler(String method) throws Exception {
        mockMvc.perform(redirect(method)
                .param("token", "broken")
                .param("edition", "fr-FR")
                .header("X-Shared-Token", SHARED_TOKEN)
                .header(AffiliationController.CRAWLER_HEADER, "Storebot-Google"))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));

        verifyNoInteractions(clicks, votes);
    }

    /** Unknown host as the target or nested in a network link (GOU-5221): same 400 for a visitor and a robot. */
    @ParameterizedTest
    @CsvSource({ "https://example.com/p, ''", "https://example.com/p, Storebot-Google",
            "https://www.awin1.com/cread.php?ued=https%3A%2F%2Fexample.com, ''",
            "https://www.awin1.com/cread.php?ued=https%3A%2F%2Fexample.com, Storebot-Google" })
    void unknownTargetShouldBeABadRequestWithoutAnyRecord(String url, String crawler) throws Exception {
        String body = mockMvc.perform(redirect("GET")
                .param("token", affiliationService.encryptAffiliationLink("example.com", url))
                .param("edition", "fr-FR")
                .header("X-Shared-Token", SHARED_TOKEN)
                .header(AffiliationController.CRAWLER_HEADER, crawler))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("Invalid affiliation token").doesNotContain("example.com");
        verifyNoInteractions(clicks, votes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "Storebot Google", "Storebot/Google", "a;b", "é", "<script>",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void emptyOrMalformedCrawlerHeaderShouldStillCountTheClick(String crawler) throws Exception {
        assertCounted(redirect("GET")
                .header("X-Shared-Token", SHARED_TOKEN)
                .header(AffiliationController.CRAWLER_HEADER, crawler));
    }

    /** An editor session (JWT) is counted even with a valid header, also when it holds ROLE_FRONTEND too. */
    @ParameterizedTest
    @CsvSource({"GET, false", "POST, false", "GET, true"})
    void editorSessionWithTheHeaderShouldCountTheClick(String method, boolean withFrontendRole) throws Exception {
        SimpleGrantedAuthority editor = new SimpleGrantedAuthority(RolesConstants.ROLE_EDITOR);
        SimpleGrantedAuthority frontend = new SimpleGrantedAuthority(RolesConstants.ROLE_FRONTEND);
        assertCounted(redirect(method)
                .with(withFrontendRole ? jwt().authorities(editor, frontend) : jwt().authorities(editor))
                .header(AffiliationController.CRAWLER_HEADER, "Storebot-Google"));
    }

    /**
     * A real bearer token (decoded by the resource server) is never a machine-token call, whatever its roles and
     * whatever the {@code X-Shared-Token} sent with it: the click is counted.
     */
    @ParameterizedTest
    @CsvSource({ "ROLE_SITEEDITOR, test-shared-token", "ROLE_SITEEDITOR, wrong-token",
            "ROLE_SITEEDITOR;ROLE_FRONTEND, test-shared-token", "ROLE_FRONTEND, test-shared-token",
            "ROLE_FRONTEND, wrong-token" })
    void bearerTokenWithTheHeaderShouldCountTheClick(String roles, String sharedToken) throws Exception {
        assertCounted(redirect("GET")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer(roles.split(";")))
                .header("X-Shared-Token", sharedToken)
                .header(AffiliationController.CRAWLER_HEADER, "Storebot-Google"));
    }

    private String bearer(String... roles) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().subject("editor@example.org").claim("roles", List.of(roles))
                .claim(JwtService.TOKEN_USE_CLAIM, JwtService.TOKEN_USE_ACCESS)
                .issuedAt(now).expiresAt(now.plusSeconds(600)).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    /** Click and vote recorded, click reference of the network added: the redirect is counted as today. */
    private void assertCounted(MockHttpServletRequestBuilder request) throws Exception {
        String location = mockMvc.perform(request.param("token", token).param("edition", "fr-FR"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);

        verify(clicks).save(any(AffiliationClick.class));
        verify(votes).save(any(ContributionVote.class));
        assertThat(location).contains("clickref=").isNotEqualTo(AWIN_URL);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableConfigurationProperties(SecurityProperties.class)
    @Import({ WebSecurityConfig.class, SharedTokenFilter.class, AffiliationController.class,
            GlobalExceptionHandler.class, EditionWebConfig.class })
    static class TestConfig {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        ContributionVoteRepository contributionVoteRepository() {
            return Mockito.mock(ContributionVoteRepository.class);
        }

        @Bean
        AffiliationClickRepository affiliationClickRepository() {
            return Mockito.mock(AffiliationClickRepository.class);
        }

        @Bean
        AffiliationService affiliationService(ContributionVoteRepository votes, AffiliationClickRepository clicks) {
            AffiliationClickRefProperties properties = new AffiliationClickRefProperties();
            properties.setAwinEnabled(true);
            return new AffiliationService(new SerialisationService(), votes, clicks,
                    new AffiliationClickRefService(properties), AffiliationTargetTestSupport.shipped("darty.com"));
        }
    }
}
