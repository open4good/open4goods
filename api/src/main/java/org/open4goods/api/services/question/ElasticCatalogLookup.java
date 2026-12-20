package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;

/**
 * {@link CatalogLookup} backed by the product index and the verticals configuration. A product has an active offer
 * when its offers count is positive, and is rated when it holds an ImpactScore of its vertical's current methodology
 * ({@link ProductIndexability#shownImpactScore}, GOU-4666) that its last assessment did not flag as
 * {@code NOT_RATED}.
 */
public class ElasticCatalogLookup implements CatalogLookup {

    private final ProductRepository productRepository;
    private final VerticalsConfigService verticalsConfigService;

    /**
     * @param productRepository      product index
     * @param verticalsConfigService verticals configuration
     */
    public ElasticCatalogLookup(ProductRepository productRepository, VerticalsConfigService verticalsConfigService) {
        this.productRepository = productRepository;
        this.verticalsConfigService = verticalsConfigService;
    }

    @Override
    public Optional<ProductFacts> product(String gtin) {
        long id;
        try {
            id = Long.parseLong(gtin);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        Product product;
        try {
            product = productRepository.getByIdWithoutEmbedding(id);
        } catch (ResourceNotFoundException e) {
            return Optional.empty();
        }
        boolean activeOffer = product.getOffersCount() != null && product.getOffersCount() > 0;
        Double score = null;
        boolean notRated = product.getImpactScoreMeta() != null
                && org.open4goods.model.product.ImpactScoreMeta.Status.NOT_RATED.name().equals(product.getImpactScoreMeta().getStatus());
        // A V1 or legacy score of a vertical now in V2 is not shown on the site: not a score here either
        Score shown = ProductIndexability.shownImpactScore(product,
                verticalsConfigService.getConfigById(product.getVertical()));
        if (shown != null && shown.getValue() != null && !notRated) {
            score = shown.getValue();
        }
        BigDecimal price = product.bestPrice() == null || product.bestPrice().getPrice() == null ? null
                : BigDecimal.valueOf(product.bestPrice().getPrice());
        return Optional.of(new ProductFacts(gtin, product.getVertical(), activeOffer, score, price));
    }

    @Override
    public List<Category> categories() {
        return verticalsConfigService.getConfigsWithoutDefault(true).stream().map(this::toCategory).toList();
    }

    private Category toCategory(VerticalConfig config) {
        String name = config.getI18n() != null && config.getI18n().get("fr") != null
                && config.getI18n().get("fr").getVerticalHomeTitle() != null
                        ? config.getI18n().get("fr").getVerticalHomeTitle() : config.getId();
        List<String> subs = config.getSubsets() == null ? List.of()
                : config.getSubsets().stream().map(VerticalSubset::getId).filter(java.util.Objects::nonNull).toList();
        return new Category(config.getId(), name, subs);
    }
}
