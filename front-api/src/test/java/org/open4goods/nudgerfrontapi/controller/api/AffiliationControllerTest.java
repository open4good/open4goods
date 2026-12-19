package org.open4goods.nudgerfrontapi.controller.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationClickRefProperties;
import org.open4goods.nudgerfrontapi.service.AffiliationClickRefService;
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.ContributionVote;
import org.open4goods.services.contribution.repository.AffiliationClickRepository;
import org.open4goods.services.contribution.repository.ContributionVoteRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.nudgerfrontapi.controller.advice.GlobalExceptionHandler;
import org.open4goods.nudgerfrontapi.service.AffiliationService;
import org.open4goods.nudgerfrontapi.service.exception.InvalidAffiliationTokenException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Unit tests for {@link AffiliationController}.
 */
@ExtendWith(MockitoExtension.class)
class AffiliationControllerTest {

    @Mock
    private AffiliationService affiliationService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AffiliationController controller = new AffiliationController(affiliationService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(new SimpleMeterRegistry()))
                .setMessageConverters(new MappingJackson2HttpMessageConverter())
                .build();
    }

    @Test
    void getRedirectShouldReturnANonCacheableFound() throws Exception {
        when(affiliationService.trackRedirect(anyString(), anyString(), isNull()))
                .thenReturn("https://example.com");

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "token-value")
                .param("domainLanguage", "fr")
                .header(HttpHeaders.USER_AGENT, "Mozilla/5.0")
                .header(AffiliationController.ORIGIN_HEADER, "/fours/four-encastrable"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("X-Locale", "fr"));

        verify(affiliationService).trackRedirect("token-value", "/fours/four-encastrable", null);
    }

    @Test
    void getRedirectShouldWorkWithoutOriginHeader() throws Exception {
        when(affiliationService.trackRedirect(anyString(), isNull(), isNull()))
                .thenReturn("https://example.com");

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "token-value")
                .param("domainLanguage", "fr"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com"));

        verify(affiliationService).trackRedirect("token-value", null, null);
    }

    @Test
    void getRedirectShouldForwardTheContentHeader() throws Exception {
        when(affiliationService.trackRedirect(anyString(), anyString(), anyString()))
                .thenReturn("https://example.com");

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "token-value")
                .param("domainLanguage", "fr")
                .header(AffiliationController.ORIGIN_HEADER, "/fours/four-encastrable")
                .header(AffiliationController.CONTENT_HEADER, "/blog/choisir-un-four"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com"));

        verify(affiliationService).trackRedirect("token-value", "/fours/four-encastrable", "/blog/choisir-un-four");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/fours/x", "https://nudger.fr/blog/x", "/blog/x?y", "/blog/"
            + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
            + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void redirectShouldStayAFoundWhateverTheContentHeader(String contentPath) throws Exception {
        // The service ignores an invalid value (AffiliationServiceTest); the controller never rejects it.
        when(affiliationService.trackRedirect(anyString(), isNull(), anyString()))
                .thenReturn("https://example.com");

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "token-value")
                .param("domainLanguage", "fr")
                .header(AffiliationController.CONTENT_HEADER, contentPath))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com"));
    }

    @Test
    void postRedirectShouldForwardTheContentHeader() throws Exception {
        when(affiliationService.trackRedirect(anyString(), isNull(), anyString()))
                .thenReturn("https://example.com/post");

        mockMvc.perform(post("/affiliations/redirect")
                .param("token", "token-value")
                .param("domainLanguage", "fr")
                .header(AffiliationController.CONTENT_HEADER, "/guides/lave-linge")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(status().isFound());

        verify(affiliationService).trackRedirect("token-value", null, "/guides/lave-linge");
    }

    @Test
    void postRedirectShouldReturnANonCacheableFound() throws Exception {
        when(affiliationService.trackRedirect(anyString(), isNull(), isNull()))
                .thenReturn("https://example.com/post");

        mockMvc.perform(post("/affiliations/redirect")
                .param("token", "token-value")
                .param("domainLanguage", "en")
                .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (X11)")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/post"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("X-Locale", "en"));

        verify(affiliationService).trackRedirect("token-value", null, null);
    }

    @Test
    void shouldReturnBadRequestWhenTokenIsInvalid() throws Exception {
        when(affiliationService.trackRedirect(anyString(), isNull(), isNull()))
                .thenThrow(new InvalidAffiliationTokenException("Invalid token"));

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "broken")
                .param("domainLanguage", "fr"))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    void redirectShouldEncodeIllegalCharactersInMerchantUrl() throws Exception {
        when(affiliationService.trackRedirect(anyString(), isNull(), isNull()))
                .thenReturn("https://track.effiliation.com/servlet/effi.redir?id_compteur=1&url=https://www.carrefour.fr/p/jeu de société|v2 {x} é?a=%20b");

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "t")
                .param("domainLanguage", "fr"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "https://track.effiliation.com/servlet/effi.redir?id_compteur=1&url=https://www.carrefour.fr/p/jeu%20de%20soci%C3%A9t%C3%A9%7Cv2%20%7Bx%7D%20%C3%A9?a=%20b"));
    }

    @Test
    void redirectShouldEncodeLonePercentBracketsAndExtraFragmentMarker() throws Exception {
        when(affiliationService.trackRedirect(anyString(), isNull(), isNull()))
                .thenReturn("https://www.carrefour.fr/p/promo-50%-off?f[0]=a%2Fb#top#2");

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "t")
                .param("domainLanguage", "fr"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "https://www.carrefour.fr/p/promo-50%25-off?f%5B0%5D=a%2Fb#top%232"));
    }

    @Test
    void redirectShouldRejectNonHttpScheme() throws Exception {
        when(affiliationService.trackRedirect(anyString(), isNull(), isNull()))
                .thenReturn("javascript:alert(1)");

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "t")
                .param("domainLanguage", "fr"))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    // --- X-Affiliation-Crawler (GOU-4599): real service, real click reference, mocked repositories ---

    private static final String AWIN_URL = "https://www.awin1.com/cread.php?awinmid=1&awinaffid=2&ued=https%3A%2F%2Fwww.darty.com%2Fp";

    /** Controller over a real {@link AffiliationService} whose Awin click reference is enabled. */
    private MockMvc crawlerMockMvc(ContributionVoteRepository votes, AffiliationClickRepository clicks,
            String[] tokenHolder) {
        AffiliationClickRefProperties properties = new AffiliationClickRefProperties();
        properties.setAwinEnabled(true);
        AffiliationService service = new AffiliationService(new SerialisationService(), votes, clicks,
                new AffiliationClickRefService(properties));
        tokenHolder[0] = service.encryptAffiliationLink("darty.com", AWIN_URL, "0123456789012");
        return MockMvcBuilders.standaloneSetup(new AffiliationController(service))
                .setControllerAdvice(new GlobalExceptionHandler(new SimpleMeterRegistry()))
                .setMessageConverters(new MappingJackson2HttpMessageConverter())
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    void verifiedCrawlerShouldBeRedirectedWithoutAnyRecordNorClickRef(String method) throws Exception {
        ContributionVoteRepository votes = mock(ContributionVoteRepository.class);
        AffiliationClickRepository clicks = mock(AffiliationClickRepository.class);
        String[] token = new String[1];
        MockMvc mvc = crawlerMockMvc(votes, clicks, token);

        var request = "GET".equals(method) ? get("/affiliations/redirect") : post("/affiliations/redirect")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED);
        mvc.perform(request
                .param("token", token[0])
                .param("domainLanguage", "fr")
                .header(AffiliationController.CRAWLER_HEADER, " Storebot-Google ")
                .header(AffiliationController.ORIGIN_HEADER, "/fours/four-encastrable")
                .header(AffiliationController.CONTENT_HEADER, "/blog/choisir-un-four"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, AWIN_URL))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("X-Locale", "fr"));

        verify(clicks, never()).save(any());
        verify(votes, never()).save(any());
        verifyNoInteractions(clicks, votes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    void invalidTokenShouldStillBeABadRequestForACrawler(String method) throws Exception {
        ContributionVoteRepository votes = mock(ContributionVoteRepository.class);
        AffiliationClickRepository clicks = mock(AffiliationClickRepository.class);
        MockMvc mvc = crawlerMockMvc(votes, clicks, new String[1]);

        var request = "GET".equals(method) ? get("/affiliations/redirect") : post("/affiliations/redirect")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED);
        mvc.perform(request
                .param("token", "broken")
                .param("domainLanguage", "fr")
                .header(AffiliationController.CRAWLER_HEADER, "Storebot-Google"))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));

        verifyNoInteractions(clicks, votes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "Storebot Google", "Storebot/Google", "a;b", "é", "<script>",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void emptyOrMalformedCrawlerHeaderShouldStillCountTheClick(String crawler) throws Exception {
        ContributionVoteRepository votes = mock(ContributionVoteRepository.class);
        AffiliationClickRepository clicks = mock(AffiliationClickRepository.class);
        String[] token = new String[1];
        MockMvc mvc = crawlerMockMvc(votes, clicks, token);

        String location = mvc.perform(get("/affiliations/redirect")
                .param("token", token[0])
                .param("domainLanguage", "fr")
                .header(AffiliationController.CRAWLER_HEADER, crawler))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);

        verify(clicks).save(any(AffiliationClick.class));
        verify(votes).save(any(ContributionVote.class));
        // The click reference of the network is added, as for any counted click.
        org.assertj.core.api.Assertions.assertThat(location).contains("clickref=").isNotEqualTo(AWIN_URL);
    }

    @Test
    void crawlerHeaderShouldReachTheCrawlerPathOnly() throws Exception {
        when(affiliationService.resolveCrawlerRedirect("token-value", "Storebot-Google"))
                .thenReturn("https://example.com/target");

        mockMvc.perform(get("/affiliations/redirect")
                .param("token", "token-value")
                .param("domainLanguage", "fr")
                .header(AffiliationController.CRAWLER_HEADER, "Storebot-Google"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/target"));

        verify(affiliationService).resolveCrawlerRedirect("token-value", "Storebot-Google");
        verify(affiliationService, never()).trackRedirect(anyString(), any(), any());
    }
}
