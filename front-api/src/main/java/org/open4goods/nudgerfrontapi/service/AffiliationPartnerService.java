package org.open4goods.nudgerfrontapi.service;

import jakarta.annotation.PostConstruct;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.open4goods.model.affiliation.AffiliationPartner;
import org.open4goods.model.constants.UrlConstants;
import org.open4goods.model.localization.Market;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationPartnersProperties;
import org.open4goods.nudgerfrontapi.dto.partner.AffiliationPartnerDto;
import org.open4goods.nudgerfrontapi.utils.FaviconUrls;
import org.open4goods.services.contribution.model.ContributionVote;
import org.open4goods.services.contribution.service.ContributionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Service responsible for retrieving affiliation partners from the back-office API and caching them in memory.
 * <p>
 * The refresh cycle keeps the list of partners available even when the back-office experiences transient errors
 * by never exposing a partially loaded state.
 * </p>
 */
@Service
public class AffiliationPartnerService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AffiliationPartnerService.class);
    private static final ParameterizedTypeReference<List<AffiliationPartner>> PARTNERS_TYPE =
            new ParameterizedTypeReference<>() { };
    public static final String CONTRIB_ENDPOINT = "/contrib/";

    private final RestClient restClient;
    private final AffiliationPartnersProperties properties;
    private final AtomicReference<List<AffiliationPartner>> partners = new AtomicReference<>(List.of());
    private static final String LOGO_ENDPOINT = "/api/logo/";

    private final AffiliationService affiliationService;

    public AffiliationPartnerService(RestClient.Builder restClientBuilder, AffiliationPartnersProperties properties,
            AffiliationService affiliationService) {
        this.properties = properties;
        this.affiliationService = affiliationService;
        this.restClient = restClientBuilder.baseUrl(properties.getApiBaseUrl())
                .defaultHeader(UrlConstants.APIKEY_PARAMETER, properties.getApiKey())
                .build();
    }

    /**
     * Returns the latest affiliation partners snapshot, every market included.
     *
     * @return immutable list of affiliation partners
     */
    public List<AffiliationPartner> getPartners() {
        return partners.get();
    }

    /**
     * Returns the affiliation partners of a market mapped to DTOs enriched with asset URLs. On a second market of the
     * partner, the DTO has no affiliation link: the only one known is that of its home market (GOU-5367).
     *
     * @param market market of the edition
     * @return immutable list of partner DTOs, empty when the market has no partner
     */
    public List<AffiliationPartnerDto> getPartnerDtos(Market market) {
        return partners.get().stream()
                .filter(partner -> partner.getMarkets().contains(market))
                .map(partner -> mapToDto(partner, market))
                .toList();
    }

    /**
     * Trigger an initial refresh once the Spring context is ready so the cache is primed before the first request.
     */
    @PostConstruct
    public void preloadPartners() {
        refreshPartners();
    }

    /**
     * Refreshes the cached list of affiliation partners from the back-office API.
     * Retains the previous value when the HTTP call fails.
     */
    @Scheduled(fixedDelayString = "PT1H")
    public void refreshPartners() {
        try {
            List<AffiliationPartner> fetched = restClient.get().uri(properties.getPartnersPath()).retrieve()
                    .body(PARTNERS_TYPE);
            List<AffiliationPartner> immutablePartners = fetched == null ? List.of() : List.copyOf(fetched);
            partners.set(immutablePartners);
            LOGGER.info("Loaded {} affiliation partners from backend.", immutablePartners.size());
        }
        catch (Exception exception) {
            LOGGER.warn("Failed to refresh affiliation partners. Preserving {} cached partners. Error: {}",
                    partners.get().size(), exception.getMessage(), exception);
        }
    }

    /**
     * Map a domain partner to its REST DTO representation while enriching it with asset URLs.
     *
     * @param partner partner as returned by the back-office API
     * @param market  market the partner is shown on
     * @return immutable DTO ready to be serialised
     */
    private AffiliationPartnerDto mapToDto(AffiliationPartner partner, Market market) {
        String logoUrl = buildAssetUrl(LOGO_ENDPOINT, partner.getName());
        String faviconUrl = FaviconUrls.forUrl(partner.getPortalUrl());
        List<String> countryCodes = partner.getCountryCodes() == null
                ? List.of()
                : partner.getCountryCodes().stream()
                        .sorted(Comparator.naturalOrder())
                        .toList();

        return new AffiliationPartnerDto(
                partner.getId(),
                partner.getName(),
                partner.getMarkets().getFirst() == market ? contribPath(partner) : null,
                partner.getPortalUrl(),
                logoUrl,
                faviconUrl,
                countryCodes
        );
    }

    /**
     * Path of the {@code /contrib/} redirect of a partner. A token without target URL is refused with a 400 at the
     * click, so a partner without affiliation link gets none (GOU-5265).
     *
     * @param partner partner as returned by the back-office API
     * @return {@code /contrib/<token>}, or {@code null} when the partner has no affiliation link
     */
    private String contribPath(AffiliationPartner partner) {
        if (!StringUtils.hasText(partner.getAffiliationLink())) {
            return null;
        }
        return CONTRIB_ENDPOINT
                + affiliationService.encryptAffiliationLink(partner.getName(), partner.getAffiliationLink());
    }

    /**
     * Build an asset URL exposed through the Nuxt API proxy.
     *
     * @param pathSuffix suffix prepended with a slash (e.g. {@code /logo/})
     * @param partnerName partner name used as key in the asset storage
     * @return fully qualified asset URL or {@code null} when data is missing
     */
    private String buildAssetUrl(String pathSuffix, String partnerName) {
        if (!StringUtils.hasText(pathSuffix) || !StringUtils.hasText(partnerName)) {
            return null;
        }
        String encodedName = URLEncoder.encode(partnerName, StandardCharsets.UTF_8);
        return pathSuffix + encodedName;
    }
}
