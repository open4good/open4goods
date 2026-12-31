package org.open4goods.nudgerfrontapi.service.css;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.service.OfferFreshnessService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * The offers of the exact duplicates of a smartphone line on their head, for the Google CSS feed (ADR 0031, § 6,
 * GOU-5783). A page joined as the same product that is not its variant head is not sent
 * ({@link CssExclusionReason#NOT_VARIANT_HEAD}): its head carries its offers, so that no phone leaves the feed when
 * only a duplicate sells it. Lowest price, offers count and availability are then those of the head and its
 * duplicates, as the joined view of the page computes them ({@link TwinOffers#of}, read by
 * {@link OfferFreshnessService#freshPrices(Product, org.open4goods.model.localization.Market, boolean)}).
 *
 * <p>Under {@code variants.google} of the YAML only, as the rest of the feed: off, nothing changes. Under
 * {@code variants.enabled}, every page of a line reads the twins the batch stores ({@link #carriesDuplicates}).</p>
 */
@Service
@ConditionalOnProperty(prefix = "front.css", name = "enabled", havingValue = "true")
public class CssDuplicateOffers {

    private static final Logger LOGGER = LoggerFactory.getLogger(CssDuplicateOffers.class);

    /** Joins nothing: for a reader without repository (tests of the other rules). */
    public static final CssDuplicateOffers NONE = new CssDuplicateOffers(null, null, null);

    private final ProductRepository repository;
    private final VerticalsConfigService verticalsConfigService;
    private final OfferFreshnessService offerFreshnessService;

    public CssDuplicateOffers(ProductRepository repository, VerticalsConfigService verticalsConfigService,
            OfferFreshnessService offerFreshnessService) {
        this.repository = repository;
        this.verticalsConfigService = verticalsConfigService;
        this.offerFreshnessService = offerFreshnessService;
    }

    /**
     * Whether the feed reads the offers of a page with those of its exact duplicates, as its product page shows them:
     * as soon as {@code variants.enabled} of the YAML is on (the twins the batch stores, ADR 0027), and on the head of
     * exact duplicates under {@code variants.google} ({@link #join}). Both YAML flags only, as the rest of the feed.
     *
     * @param product page read by the feed
     * @return whether its offers are read joined
     */
    public boolean carriesDuplicates(Product product) {
        if (verticalsConfigService == null || product == null || product.getVertical() == null) {
            return false;
        }
        VerticalConfig vertical = verticalsConfigService.getConfigById(product.getVertical());
        return VariantLines.isEnabled(vertical, null) || VariantLines.isDuplicateHead(product, vertical, null);
    }

    /**
     * Copies on a head, in memory, the offers of its exact duplicates: the pages of its GTINs, in its vertical, that
     * point to it ({@link VariantLines#variantHead}, the pages the feed leaves out). Nothing is written. A read that
     * fails leaves the page as stored.
     *
     * @param product  page read by the feed, changed in place
     * @param vertical its vertical
     */
    public void join(Product product, VerticalConfig vertical) {
        if (repository == null || !VariantLines.isDuplicateHead(product, vertical, null)) {
            return;
        }
        ProductModelGroup group = product.getModelGroup();
        List<Long> ids = group.getGtins().stream().map(CssDuplicateOffers::id)
                .filter(id -> id > 0 && !id.equals(product.getId())).distinct().toList();
        Map<Long, Product> read;
        try {
            read = ids.isEmpty() ? Map.of() : repository.multiGetFields(ids, VariantLines.DUPLICATE_OFFER_FIELDS);
        } catch (RuntimeException e) {
            LOGGER.warn("CSS: exact duplicates of product {} not read, sent with its stored offers: {}",
                    product.getId(), e.toString());
            return;
        }
        List<Product> pages = new ArrayList<>();
        pages.add(product);
        read.values().stream()
                .filter(duplicate -> Objects.equals(group.getGtins(), gtins(duplicate)))
                .filter(duplicate -> {
                    var head = VariantLines.variantHead(duplicate, vertical, null);
                    return head != null && product.getId().equals(duplicate.getModelGroup().getHeadId());
                })
                .forEach(pages::add);
        group.setTwins(TwinOffers.of(product, pages, offerFreshnessService.now(), offerFreshnessService.maxAge()));
    }

    private static List<String> gtins(Product page) {
        return page.getModelGroup() == null ? null : page.getModelGroup().getGtins();
    }

    private static long id(String gtin) {
        try {
            return gtin == null ? -1 : Long.parseLong(gtin.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
