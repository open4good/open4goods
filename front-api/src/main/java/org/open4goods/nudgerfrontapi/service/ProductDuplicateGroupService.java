package org.open4goods.nudgerfrontapi.service;

import java.util.List;
import java.util.Objects;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductDuplicateGroups;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDuplicateGroupDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Exposes the duplicate group of a product page and its master page (SEO lot I.7, GOU-2733).
 *
 * <p>The group is computed by the batch ({@link ProductDuplicateGroups}). It is only exposed in a vertical that
 * enables {@code masterCanonical} (or listed by {@code front.master-canonical.enabled-verticals}), with a master
 * page: the page then follows the first step of the single index rule (canonical to the master page, never
 * {@code noindex}) and the sitemap leaves it out. Otherwise nothing is exposed and the page keeps D2 alone.</p>
 *
 * <p>A smartphone page joined as the same product as another one and that is not its variant head
 * ({@link VariantLines#canonicalHead}) gets the same group, its head as master, in a vertical whose variants go to
 * Google ({@code variants.google}, or listed by {@code variants.google-verticals}; ADR 0031, § 6, GOU-5765). A head
 * and the pages of another colour or capacity get none.</p>
 */
@Service
public class ProductDuplicateGroupService {

    private final MasterCanonicalProperties properties;
    private final VariantsProperties variantsProperties;

    /** Without any vertical listed by {@code variants.google-verticals}. */
    public ProductDuplicateGroupService(MasterCanonicalProperties properties) {
        this(properties, new VariantsProperties());
    }

    @Autowired
    public ProductDuplicateGroupService(MasterCanonicalProperties properties, VariantsProperties variantsProperties) {
        this.properties = properties;
        this.variantsProperties = variantsProperties;
    }

    /**
     * Map the duplicate group of a product.
     *
     * @param product        product of the page
     * @param vConfig        the product's vertical, {@code null} when unknown
     * @param edition edition of the site
     * @return the group, or {@code null} when none applies
     */
    public ProductDuplicateGroupDto map(Product product, VerticalConfig vConfig, Edition edition) {
        ProductDuplicateGroupDto master = masterDuplicate(product, vConfig, edition);
        return master != null ? master : variantDuplicate(product, vConfig, edition);
    }

    /**
     * The duplicate group of {@link ProductDuplicateGroups} only, without the exact duplicates of a line: the CSS feed
     * reads those under the YAML flag alone.
     *
     * @param product product of the page
     * @param vConfig the product's vertical, {@code null} when unknown
     * @param edition edition of the site
     * @return the group, or {@code null} when none applies
     */
    public ProductDuplicateGroupDto masterDuplicate(Product product, VerticalConfig vConfig, Edition edition) {
        ProductDuplicateGroup group = ProductDuplicateGroups.activeGroup(product);
        if (group == null || !ProductDuplicateGroups.isEnabled(vConfig, properties.getEnabledVerticals())) {
            return null;
        }
        boolean master = group.getMasterId().equals(product.getId());
        String masterFullSlug = master
                ? ProductCanonicalUrl.fullSlug(product, vConfig, edition)
                : ProductCanonicalUrl.fullSlugOfSlugs(group.getMasterUrl(), vConfig, edition);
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

    /** A page joined as the same product as its variant head, pointed to that head; {@code null} otherwise. */
    private ProductDuplicateGroupDto variantDuplicate(Product product, VerticalConfig vConfig, Edition edition) {
        VariantList.Variant head = VariantLines.canonicalHead(product, vConfig,
                variantsProperties.getGoogleVerticals());
        String headFullSlug = head == null ? null : ProductCanonicalUrl.fullSlugOfSlugs(head.url(), vConfig, edition);
        if (headFullSlug == null) {
            return null;
        }
        String ownGtin = product.gtin();
        List<String> alternatives = product.getModelGroup().getGtins() == null ? List.of()
                : product.getModelGroup().getGtins().stream()
                        .filter(Objects::nonNull)
                        .filter(gtin -> !gtin.equals(ownGtin))
                        .toList();
        return new ProductDuplicateGroupDto(false, head.gtin(), headFullSlug, alternatives);
    }
}
