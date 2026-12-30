package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.OfferValidity;
import org.open4goods.model.product.LineSummary;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantPrices;
import org.open4goods.model.product.VariantPrices.BestPrice;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Reader of the summary of a line and of the variants of a model (ADR 0031 sections 4 and 5, GOU-5760), the one that
 * the cards of the lists, the product page and Google share. The batch and the pass of the api store them in
 * {@code modelGroup.line} and {@code modelGroup.variants}; this reader never computes them again. It keeps a price while
 * its best offer is fresh ({@link OfferFreshnessService}), and drops a variant whose page left the vertical since the
 * last pass.
 *
 * <p>Wired to no answer yet: the variants of a vertical are off ({@code variants.enabled}) until the lot that shows
 * them.</p>
 */
@Service
public class ProductVariantsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductVariantsService.class);

    private static final String[] VERTICAL_FIELDS = { "id", "vertical" };

    private final VerticalsConfigService verticalsConfigService;
    private final VariantsProperties properties;
    private final OfferFreshnessService freshness;
    private final ProductRepository repository;

    public ProductVariantsService(VerticalsConfigService verticalsConfigService, VariantsProperties properties,
            OfferFreshnessService freshness, ProductRepository repository) {
        this.verticalsConfigService = verticalsConfigService;
        this.properties = properties;
        this.freshness = freshness;
        this.repository = repository;
    }

    /**
     * Summary of a line for one market.
     *
     * @param name   commercial name of the model, as a title writes it
     * @param prices lowest fresh price of the line, new and used apart, {@code null} without any
     * @param colors colours of the line, {@code null} without any
     */
    public record Line(String name, VariantPrices prices, List<String> colors) {
    }

    /**
     * One product of the model.
     *
     * @param gtin    GTIN of the page that shows it
     * @param storage storage, in the unit of the vertical
     * @param memory  memory, {@code null} when unknown
     * @param color   colour, {@code null} when unknown
     * @param shade   shade read in the titles, {@code null} without any
     * @param url     path of its page in the edition, {@code null} without slug
     * @param prices  best fresh price, new and used apart, {@code null} without any
     * @param current whether it is the product of the page read
     */
    public record Variant(String gtin, Double storage, Double memory, String color, String shade, String url,
            VariantPrices prices, boolean current) {

        /** @return whether a fresh offer sells it */
        public boolean hasOffer() {
            return prices != null;
        }
    }

    /**
     * The products of a model.
     *
     * @param count    products of the model, more than {@code variants} when the batch stored the first ones only
     * @param variants the products stored, in the order of the grid
     */
    public record Variants(int count, List<Variant> variants) {
    }

    /**
     * @param verticalId vertical of a page or of a list, may be {@code null}
     * @return whether its variants are on, the rule of the api ({@link VariantLines#isEnabled})
     */
    public boolean isEnabled(String verticalId) {
        if (!StringUtils.hasText(verticalId)) {
            return false;
        }
        VerticalConfig vertical = verticalsConfigService.getConfigById(verticalId);
        return vertical != null && VariantLines.isEnabled(vertical, properties.getEnabledVerticals());
    }

    /**
     * Summary of the line of a page that heads it. Reads nothing more.
     *
     * @param product page read, its source with {@code modelGroup}
     * @param edition edition of the site
     * @return the summary, {@code null} on a page that does not head a line or whose vertical changed since the batch
     */
    public Line line(Product product, Edition edition) {
        ProductModelGroup group = linked(product);
        if (group == null || !Boolean.TRUE.equals(group.getLineHead()) || group.getLine() == null) {
            return null;
        }
        LineSummary line = group.getLine();
        VariantPrices prices = line.prices() == null ? null : fresh(line.prices().get(edition.market()));
        return prices == null && line.colors() == null ? null : new Line(group.getName(), prices, line.colors());
    }

    /**
     * The products of the model of a page. Reads in one request the vertical of the other products, to drop one that
     * left the vertical since the last pass; on a failure the page is served without its variants.
     *
     * @param product page read, its source with {@code modelGroup}
     * @param vConfig the vertical of the product
     * @param edition edition of the site
     * @return the products, {@code null} without any or when the vertical of the page changed since the batch
     */
    public Variants variants(Product product, VerticalConfig vConfig, Edition edition) {
        ProductModelGroup group = linked(product);
        VariantList stored = group == null ? null : group.getVariants();
        if (stored == null || stored.pages() == null || stored.pages().isEmpty()) {
            return null;
        }
        long currentId = group.getConfidence() == Confidence.CERTAIN && group.getHeadId() != null ? group.getHeadId()
                : product.getId();
        List<Long> others = stored.pages().stream().map(variant -> id(variant.gtin()))
                .filter(id -> id > 0 && id != currentId).distinct().toList();
        Set<Long> inVertical;
        try {
            inVertical = others.isEmpty() ? Set.of() : repository.multiGetFields(others, VERTICAL_FIELDS).values()
                    .stream().filter(other -> product.getVertical().equals(other.getVertical()))
                    .map(Product::getId).collect(Collectors.toSet());
        } catch (RuntimeException e) {
            LOGGER.warn("Variants of product {} not read, page served without them: {}", product.getId(),
                    e.toString());
            return null;
        }
        List<Variant> variants = new ArrayList<>();
        int dropped = 0;
        for (VariantList.Variant variant : stored.pages()) {
            long id = id(variant.gtin());
            if (id != currentId && !inVertical.contains(id)) {
                dropped++;
                continue;
            }
            Map<String, String> slugs = variant.url();
            String url = slugs == null || slugs.isEmpty() ? null
                    : ProductCanonicalUrl.fullSlugOfSlugs(slugs, vConfig, edition);
            VariantPrices prices = variant.prices() == null ? null : fresh(variant.prices().get(edition.market()));
            variants.add(new Variant(variant.gtin(), variant.storage(), variant.memory(), variant.color(),
                    variant.shade(), url, prices, id == currentId));
        }
        return variants.isEmpty() ? null : new Variants(Math.max(variants.size(), stored.count() - dropped), variants);
    }

    /** The link of a page whose vertical is still that of the batch; {@code null} otherwise. */
    private static ProductModelGroup linked(Product product) {
        ProductModelGroup group = product == null ? null : product.getModelGroup();
        return group != null && StringUtils.hasText(product.getVertical())
                && product.getVertical().equals(group.getVertical()) ? group : null;
    }

    /** The prices whose best offer is still fresh, {@code null} without any. */
    private VariantPrices fresh(VariantPrices prices) {
        if (prices == null) {
            return null;
        }
        BestPrice newPrice = fresh(prices.newPrice());
        BestPrice usedPrice = fresh(prices.usedPrice());
        return newPrice == null && usedPrice == null ? null : new VariantPrices(newPrice, usedPrice);
    }

    private BestPrice fresh(BestPrice price) {
        return price != null && price.price() != null
                && OfferValidity.isValid(price.timeStamp(), price.expiresAt(), freshness.freshSince(), freshness.now())
                        ? price
                        : null;
    }

    private static long id(String gtin) {
        try {
            return gtin == null ? -1 : Long.parseLong(gtin.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
