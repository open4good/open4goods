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
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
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
 * Google ({@code variants.google}, or listed by {@code variants.google-verticals}; ADR 0031, § 6, GOU-5765), when that
 * head is indexable in the edition ({@link EditionIndexingService#isIndexable}, the rule of the sitemap): otherwise
 * the page keeps its own canonical and stays in the sitemap (GOU-5783). A head and the pages of another colour or
 * capacity get none.</p>
 */
@Service
public class ProductDuplicateGroupService {

    /** Whether the head of exact duplicates may be indexed in an edition (GOU-5783). */
    @FunctionalInterface
    public interface HeadIndexability {

        /** No head is indexable: no duplicate points to its head. */
        HeadIndexability NONE = (headId, vConfig, edition) -> false;

        /**
         * @param headId  id of the head
         * @param vConfig vertical of the duplicate
         * @param edition edition of the page
         * @return {@code true} when the head page may be indexed in that edition
         */
        boolean isIndexable(long headId, VerticalConfig vConfig, Edition edition);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductDuplicateGroupService.class);

    private final MasterCanonicalProperties properties;
    private final VariantsProperties variantsProperties;
    private final HeadIndexability headIndexability;

    /** Without any vertical listed by {@code variants.google-verticals}. */
    public ProductDuplicateGroupService(MasterCanonicalProperties properties) {
        this(properties, new VariantsProperties(), HeadIndexability.NONE);
    }

    /**
     * @param properties         verticals whose duplicates point to their master page
     * @param variantsProperties verticals whose variants go to Google
     * @param headIndexability   whether the head of exact duplicates may be indexed in an edition
     */
    public ProductDuplicateGroupService(MasterCanonicalProperties properties, VariantsProperties variantsProperties,
            HeadIndexability headIndexability) {
        this.properties = properties;
        this.variantsProperties = variantsProperties;
        this.headIndexability = headIndexability;
    }

    /**
     * The head is read from the repository and judged by {@link EditionIndexingService}, that depends on this
     * service: it is resolved on use.
     */
    @Autowired
    public ProductDuplicateGroupService(MasterCanonicalProperties properties, VariantsProperties variantsProperties,
            ProductRepository repository, ObjectProvider<EditionIndexingService> editionIndexingService) {
        this(properties, variantsProperties,
                (headId, vConfig, edition) -> isIndexableHead(repository, editionIndexingService.getObject(), headId,
                        vConfig, edition));
    }

    /** A head of the duplicate's vertical, not excluded, indexable in the edition; any failure says no. */
    private static boolean isIndexableHead(ProductRepository repository, EditionIndexingService indexing, long headId,
            VerticalConfig vConfig, Edition edition) {
        try {
            Product head = repository.getByIdWithoutEmbedding(headId);
            return head != null && !head.isExcluded() && vConfig != null
                    && Objects.equals(vConfig.getId(), head.getVertical())
                    && indexing.isIndexable(head, vConfig, edition);
        } catch (Exception e) {
            LOGGER.debug("Head {} of exact duplicates not read, the duplicate keeps its canonical: {}", headId,
                    e.toString());
            return false;
        }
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
                variantsProperties.getGoogleVerticals(),
                headId -> headIndexability.isIndexable(headId, vConfig, edition));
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
