package org.open4goods.nudgerfrontapi.service;

import java.util.List;
import java.util.Objects;

import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductDuplicateGroups;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDuplicateGroupDto;
import org.springframework.stereotype.Service;

/**
 * Exposes the duplicate group of a product page and its master page (SEO lot I.7, GOU-2733).
 *
 * <p>The group is computed by the batch ({@link ProductDuplicateGroups}). It is only exposed in a vertical that
 * enables {@code masterCanonical} (or listed by {@code front.master-canonical.enabled-verticals}), with a master
 * page: the page then follows the first step of the single index rule (canonical to the master page, never
 * {@code noindex}) and the sitemap leaves it out. Otherwise nothing is exposed and the page keeps D2 alone.</p>
 */
@Service
public class ProductDuplicateGroupService {

    private final MasterCanonicalProperties properties;

    public ProductDuplicateGroupService(MasterCanonicalProperties properties) {
        this.properties = properties;
    }

    /**
     * Map the duplicate group of a product.
     *
     * @param product        product of the page
     * @param vConfig        the product's vertical, {@code null} when unknown
     * @param domainLanguage domain language of the site
     * @return the group, or {@code null} when none applies
     */
    public ProductDuplicateGroupDto map(Product product, VerticalConfig vConfig, DomainLanguage domainLanguage) {
        ProductDuplicateGroup group = ProductDuplicateGroups.activeGroup(product);
        if (group == null || !ProductDuplicateGroups.isEnabled(vConfig, properties.getEnabledVerticals())) {
            return null;
        }
        boolean master = group.getMasterId().equals(product.getId());
        String masterFullSlug = master
                ? ProductCanonicalUrl.fullSlug(product, vConfig, domainLanguage)
                : ProductCanonicalUrl.fullSlugOfSlugs(group.getMasterUrl(), vConfig, domainLanguage);
        if (masterFullSlug == null) {
            return null;
        }
        String ownGtin = product.gtin();
        List<String> alternatives = group.getGtins().stream()
                .filter(Objects::nonNull)
                .filter(gtin -> !gtin.equals(ownGtin))
                .toList();
        return new ProductDuplicateGroupDto(master, group.getMasterGtin(), masterFullSlug, alternatives);
    }
}
