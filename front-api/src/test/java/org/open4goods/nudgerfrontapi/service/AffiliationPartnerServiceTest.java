package org.open4goods.nudgerfrontapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.model.affiliation.AffiliationPartner;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationPartnersProperties;
import org.open4goods.nudgerfrontapi.dto.partner.AffiliationPartnerDto;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.web.client.RestClient;

/**
 * Unit tests for the URL-encoding behaviour in {@link AffiliationPartnerService}.
 *
 * <p>The private helper {@code buildAssetUrl} is exercised via reflection to
 * verify that partner names containing spaces or special characters are
 * properly URL-encoded.</p>
 */
@ExtendWith(MockitoExtension.class)
class AffiliationPartnerServiceTest {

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
    void shouldBuildFaviconFromPortalUrl() throws Exception {
        Method mapToDto = AffiliationPartnerService.class.getDeclaredMethod("mapToDto", AffiliationPartner.class);
        mapToDto.setAccessible(true);
        AffiliationPartner partner = new AffiliationPartner();
        partner.setName("Leroy Merlin");
        partner.setAffiliationLink("https://www.awin1.com/cread.php?awinmid=1");
        partner.setPortalUrl("https://www.leroymerlin.fr/maison/");

        AffiliationPartnerDto dto = (AffiliationPartnerDto) mapToDto.invoke(service, partner);
        assertEquals("/api/favicon?url=https://www.leroymerlin.fr", dto.faviconUrl());

        partner.setPortalUrl(null);
        dto = (AffiliationPartnerDto) mapToDto.invoke(service, partner);
        assertNull(dto.faviconUrl());
    }

    /** GOU-5265: a token without target URL answers 400 at the click, so none is built without affiliation link. */
    @Test
    void shouldLinkToContribOnlyWithAffiliationLink() throws Exception {
        // Real token service: the link is proven by decoding it, as the redirect does.
        AffiliationService tokenService = new AffiliationService(
                new SerialisationService(), null, null, null, null);
        AffiliationPartnerService partnerService = new AffiliationPartnerService(
                RestClient.builder(), affiliationPartnersProperties, tokenService);
        Method mapToDto = AffiliationPartnerService.class.getDeclaredMethod("mapToDto", AffiliationPartner.class);
        mapToDto.setAccessible(true);
        AffiliationPartner partner = new AffiliationPartner();
        partner.setName("Speedy");
        partner.setPortalUrl("https://www.speedy.fr");

        for (String missing : new String[] { null, "", "  " }) {
            partner.setAffiliationLink(missing);
            AffiliationPartnerDto dto = (AffiliationPartnerDto) mapToDto.invoke(partnerService, partner);
            assertNull(dto.affiliationLink());
            assertEquals("https://www.speedy.fr", dto.portalUrl());
        }

        partner.setAffiliationLink("https://www.awin1.com/cread.php?awinmid=1");
        String link = ((AffiliationPartnerDto) mapToDto.invoke(partnerService, partner)).affiliationLink();
        assertTrue(link.startsWith(AffiliationPartnerService.CONTRIB_ENDPOINT));
        assertEquals("https://www.awin1.com/cread.php?awinmid=1", tokenService
                .decryptAffiliationLink(link.substring(AffiliationPartnerService.CONTRIB_ENDPOINT.length())).getUrl());
    }
}
