package org.open4goods.nudgerfrontapi.service;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.EditionProperties;
import org.open4goods.nudgerfrontapi.config.properties.EditionProperties.IndexRule;
import org.open4goods.nudgerfrontapi.dto.product.ProductDuplicateGroupDto;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Tells in which editions a page may be indexed, and gives the URLs of the same page in these editions
 * (ADR 0025, sections 6 to 8).
 * <p>
 * The alternates of a page are the same whatever the edition that asks for them, so that hreflang tags are reciprocal
 * by construction. They hold the page itself. They are empty when the page of the requested edition is not one of them
 * and when no other edition has the page.
 * </p>
 */
@Service
public class EditionIndexingService {

    private final Map<Edition, EditionProperties> settings;
    private final OfferFreshnessService offerFreshnessService;
    private final ProductSeoMetaService productSeoMetaService;
    private final ProductDuplicateGroupService productDuplicateGroupService;

    public EditionIndexingService(ApiProperties apiProperties, OfferFreshnessService offerFreshnessService,
            ProductSeoMetaService productSeoMetaService, ProductDuplicateGroupService productDuplicateGroupService) {
        this.settings = apiProperties.getEditions();
        this.offerFreshnessService = offerFreshnessService;
        this.productSeoMetaService = productSeoMetaService;
        this.productDuplicateGroupService = productDuplicateGroupService;
    }

    /**
     * Tell whether the product page may be indexed in an edition: the edition is live, the page is translated and the
     * product meets the edition's rule.
     *
     * @param product product of the page
     * @param vConfig the product's vertical, {@code null} when unknown
     * @param edition edition of the page
     * @return {@code true} when the page may be indexed
     */
    public boolean isIndexable(Product product, VerticalConfig vConfig, Edition edition) {
        return settings(edition).isLive(edition) && isTranslated(product, vConfig, edition)
                && meetsRule(product, ProductMappingService.methodologyVertical(product, vConfig), edition);
    }

    /**
     * URLs of a product page in the editions where it exists and is indexable. A page whose canonical is another
     * product's page has none.
     *
     * @param product product of the page
     * @param vConfig the product's vertical, {@code null} when unknown
     * @param edition edition of the page
     * @return absolute URL by edition tag, never {@code null}
     */
    public Map<String, String> productAlternates(Product product, VerticalConfig vConfig, Edition edition) {
        VerticalConfig vertical = ProductMappingService.methodologyVertical(product, vConfig);
        if (product.isExcluded() || (vertical != null && !vertical.isEnabled())) {
            return Map.of();
        }
        return alternates(edition, candidate -> {
            ProductDuplicateGroupDto group = productDuplicateGroupService.map(product, vConfig, candidate);
            return (group == null || group.master()) && isIndexable(product, vConfig, candidate)
                    ? ProductCanonicalUrl.fullSlug(product, vConfig, candidate) : null;
        });
    }

    /**
     * URLs of a category page in the editions where it exists and is indexable.
     *
     * @param vertical vertical of the page
     * @param edition  edition of the page
     * @return absolute URL by edition tag, never {@code null}
     */
    public Map<String, String> categoryAlternates(VerticalConfig vertical, Edition edition) {
        if (!vertical.isEnabled()) {
            return Map.of();
        }
        return alternates(edition, candidate -> {
            ProductI18nElements texts = candidate.localise(vertical.getI18n());
            boolean translated = texts != null && StringUtils.hasText(texts.getVerticalHomeTitle())
                    && StringUtils.hasText(texts.getVerticalMetaTitle())
                    && StringUtils.hasText(texts.getVerticalMetaDescription());
            return translated ? ProductCanonicalUrl.path(texts.getVerticalHomeUrl(), null) : null;
        });
    }

    /**
     * @param edition edition of the requested page
     * @param path    path of the page in an edition, {@code null} when it does not exist or is not indexable there
     */
    private Map<String, String> alternates(Edition edition, Function<Edition, String> path) {
        List<Edition> live = Arrays.stream(Edition.values())
                .filter(candidate -> settings(candidate).isLive(candidate)
                        && StringUtils.hasText(settings(candidate).getBaseUrl()))
                .toList();
        // Most requests stop here: no page is computed while a single edition is live
        if (live.size() < 2 || !live.contains(edition)) {
            return Map.of();
        }
        Map<String, String> urls = new LinkedHashMap<>();
        for (Edition candidate : live) {
            String candidatePath = path.apply(candidate);
            if (candidatePath != null) {
                urls.put(candidate.tag(),
                        StringUtils.trimTrailingCharacter(settings(candidate).getBaseUrl().trim(), '/') + candidatePath);
            }
        }
        return urls.size() > 1 && urls.containsKey(edition.tag()) ? urls : Map.of();
    }

    /**
     * The default edition is the language the catalogue is written in: its page always has its texts. Elsewhere the
     * page needs its URL, its title and its description in the edition's language.
     */
    private boolean isTranslated(Product product, VerticalConfig vConfig, Edition edition) {
        if (edition == Edition.DEFAULT) {
            return true;
        }
        if (product.getNames() == null || ProductCanonicalUrl.fullSlug(product, vConfig, edition) == null) {
            return false;
        }
        String title = edition.localise(product.getNames().getPageTitle());
        return StringUtils.hasText(title)
                && (StringUtils.hasText(edition.localise(product.getNames().getMetaDescription()))
                        || StringUtils.hasText(
                                productSeoMetaService.buildMetaDescription(product, title, vConfig, edition)));
    }

    private boolean meetsRule(Product product, VerticalConfig methodologyVertical, Edition edition) {
        if (settings(edition).indexRule(edition) == IndexRule.OFFER_OR_SCORE) {
            // Same rule as the product sitemap (D2, GOU-2705)
            return offerFreshnessService.isIndexable(product, methodologyVertical);
        }
        AggregatedPrices offers = offerFreshnessService.freshPrices(product, edition.market());
        return offers != null && !offers.getOffers().isEmpty()
                && methodologyVertical != null && methodologyVertical.getImpactScoreConfig() != null
                && methodologyVertical.getImpactScoreConfig().isV2Active()
                && ProductIndexability.shownImpactScore(product, methodologyVertical) != null;
    }

    private EditionProperties settings(Edition edition) {
        return settings.getOrDefault(edition, new EditionProperties());
    }
}
