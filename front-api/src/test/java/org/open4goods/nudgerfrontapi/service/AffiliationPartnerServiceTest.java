package org.open4goods.nudgerfrontapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.model.localization.Market;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationPartnersProperties;
import org.open4goods.nudgerfrontapi.dto.partner.AffiliationPartnerDto;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Unit tests for {@link AffiliationPartnerService}: URL encoding, links, and partners per market.
 *
 * <p>The private helper {@code buildAssetUrl} is exercised via reflection to
 * verify that partner names containing spaces or special characters are
 * properly URL-encoded.</p>
 */
@ExtendWith(MockitoExtension.class)
class AffiliationPartnerServiceTest {

    private static final AffiliationService TOKENS =
            new AffiliationService(new SerialisationService(), null, null, null, null);

    @Mock
    private AffiliationPartnersProperties affiliationPartnersProperties;

    @Mock
    private AffiliationService affiliationService;

    private AffiliationPartnerService service;
    private Method buildAssetUrl;

    @BeforeEach
    void setUp() throws Exception {        // Stub the properties used during construction
        when(affiliationPartnersProperties.getApiBaseUrl()).thenReturn("https://api.open4goods.org");
        when(affiliationPartnersProperties.getApiKey()).thenReturn("dummy-key");

        service = new AffiliationPartnerService(
                RestClient.builder(), affiliationPartnersProperties, affiliationService);

        // Obtain access to the private buildAssetUrl method
        buildAssetUrl = AffiliationPartnerService.class.getDeclaredMethod(
                "buildAssetUrl", String.class, String.class);
        buildAssetUrl.setAccessible(true);
    }

    private String invoke(String pathSuffix, String partnerName) throws Exception {
        return (String) buildAssetUrl.invoke(service, pathSuffix, partnerName);
    }

    @Test
    void shouldEncodePartnerNameWithSpaces() throws Exception {
        String result = invoke("/logo/", "Boulanger Retail");
        assertNotNull(result);
        assertEquals("/logo/Boulanger+Retail", result);
    }

    @Test
    void shouldEncodePartnerNameWithAmpersand() throws Exception {
        String result = invoke("/logo/", "Moyenne & Co");
        assertNotNull(result);
        assertTrue(result.contains("%26"), "Ampersand should be encoded as %26");
        assertEquals("/logo/Moyenne+%26+Co", result);
    }

    @Test
    void shouldHandleSimplePartnerNameWithoutSpecialChars() throws Exception {
        String result = invoke("/logo/", "amazon.fr");
        assertNotNull(result);
        assertEquals("/logo/amazon.fr", result);
    }

    @Test
    void shouldReturnNullWhenPartnerNameIsBlank() throws Exception {
        String result = invoke("/logo/", "   ");
        assertNull(result);
    }


    @Test
    void shouldEncodePartnerNameInFaviconPath() throws Exception {
        String result = invoke("/favicon?url=", "Moyenne & Co");
        assertNotNull(result);
        assertEquals("/favicon?url=Moyenne+%26+Co", result);
    }

    /** GOU-3377: the partner favicon comes from its portal URL, never from its name ("Leroy Merlin"). */
    @Test
    void shouldBuildFaviconFromPortalUrl() {
        AffiliationPartnerService loaded = loaded("""
                [{"name": "Leroy Merlin", "portalUrl": "https://www.leroymerlin.fr/maison/"}, {"name": "No portal"}]
                """);

        List<AffiliationPartnerDto> dtos = loaded.getPartnerDtos(Market.FR);
        assertEquals("/api/favicon?url=https://www.leroymerlin.fr", dtos.get(0).faviconUrl());
        assertNull(dtos.get(1).faviconUrl());
    }

    /** GOU-5265: a token without target URL answers 400 at the click, so none is built without affiliation link. */
    @Test
    void shouldLinkToContribOnlyWithAffiliationLink() {
        AffiliationPartnerService loaded = loaded("""
                [{"name": "Speedy", "portalUrl": "https://www.speedy.fr"},
                 {"name": "Speedy", "portalUrl": "https://www.speedy.fr", "affiliationLink": ""},
                 {"name": "Speedy", "portalUrl": "https://www.speedy.fr", "affiliationLink": "  "},
                 {"name": "Speedy", "affiliationLink": "https://www.awin1.com/cread.php?awinmid=1"}]
                """);

        List<AffiliationPartnerDto> dtos = loaded.getPartnerDtos(Market.FR);
        for (AffiliationPartnerDto dto : dtos.subList(0, 3)) {
            assertNull(dto.affiliationLink());
            assertEquals("https://www.speedy.fr", dto.portalUrl());
        }
        assertEquals("https://www.awin1.com/cread.php?awinmid=1", targetOf(dtos.get(3)));
    }

    /**
     * GOU-5367: each edition lists the partners of its market. Without markets, as in the answer of an older api, a
     * partner is French. The affiliation link is that of the home market, never given on a second market.
     */
    @Test
    void shouldListThePartnersOfTheMarketOnly() {
        AffiliationPartnerService loaded = loaded("""
                [{"name": "older-api.fr", "affiliationLink": "https://www.awin1.com/awclick.php?mid=1"},
                 {"name": "empty.fr", "affiliationLink": "https://www.awin1.com/awclick.php?mid=2", "markets": []},
                 {"name": "darty.com", "affiliationLink": "https://www.awin1.com/awclick.php?mid=3", "markets": ["FR"]},
                 {"name": "cdiscount.com", "portalUrl": "https://www.cdiscount.com", "markets": ["FR", "BE"],
                  "affiliationLink": "https://www.awin1.com/awclick.php?mid=4"},
                 {"name": "haendler.at", "affiliationLink": "https://www.awin1.com/awclick.php?mid=5",
                  "markets": ["AT"]}]
                """);

        List<AffiliationPartnerDto> france = loaded.getPartnerDtos(Market.FR);
        assertEquals(List.of("older-api.fr", "empty.fr", "darty.com", "cdiscount.com"), names(france));
        assertEquals("https://www.awin1.com/awclick.php?mid=4", targetOf(france.get(3)));

        List<AffiliationPartnerDto> austria = loaded.getPartnerDtos(Market.AT);
        assertEquals(List.of("haendler.at"), names(austria));
        assertEquals("https://www.awin1.com/awclick.php?mid=5", targetOf(austria.getFirst()));

        List<AffiliationPartnerDto> belgium = loaded.getPartnerDtos(Market.BE);
        assertEquals(List.of("cdiscount.com"), names(belgium));
        assertNull(belgium.getFirst().affiliationLink());
        assertEquals("https://www.cdiscount.com", belgium.getFirst().portalUrl());

        // Logos, merchant domains and statistics read every partner
        assertEquals(5, loaded.getPartners().size());
    }

    /** Service that has read this answer of the api, with the real token service: a link is proven by decoding it. */
    private AffiliationPartnerService loaded(String apiAnswer) {
        when(affiliationPartnersProperties.getPartnersPath()).thenReturn("/partners");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.open4goods.org/partners"))
                .andRespond(withSuccess(apiAnswer, MediaType.APPLICATION_JSON));
        AffiliationPartnerService loaded = new AffiliationPartnerService(builder, affiliationPartnersProperties,
                TOKENS);
        loaded.refreshPartners();
        server.verify();
        return loaded;
    }

    private static List<String> names(List<AffiliationPartnerDto> dtos) {
        return dtos.stream().map(AffiliationPartnerDto::name).toList();
    }

    /** @return the URL the link of the partner redirects to, read as the redirect does */
    private static String targetOf(AffiliationPartnerDto dto) {
        assertTrue(dto.affiliationLink().startsWith(AffiliationPartnerService.CONTRIB_ENDPOINT));
        return TOKENS.decryptAffiliationLink(
                dto.affiliationLink().substring(AffiliationPartnerService.CONTRIB_ENDPOINT.length())).getUrl();
    }
}
