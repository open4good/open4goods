package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.OfferValidity;
import org.open4goods.model.product.LineSummary;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantPrices;
import org.open4goods.model.product.VariantPrices.BestPrice;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductLineDto;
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
 * <p>The lists read the lines ({@link #card}, GOU-5763) of the verticals whose variants are on
 * ({@code variants.enabled}). The Google product group ({@link #group}) feeds {@code base.productGroup} of a product page under
 * {@code variants.google} (GOU-5765).</p>
 */
@Service
public class ProductVariantsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductVariantsService.class);

    private static final String[] VERTICAL_FIELDS = { "id", "vertical" };

    private static final String[] LINE_FIELDS = { "id", "vertical", "modelGroup.lineKey" };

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
     * The Google product group of a line (ADR 0031, § 6): its pages differ by colour only.
     *
     * @param id       {@link VariantLines#productGroupId(String)} of the line key
     * @param name     commercial name of the model, as a title writes it
     * @param storage  storage of the line, in the unit of the vertical
     * @param memory   memory of the line, {@code null} when unknown
     * @param variants the variant heads of the line that have a path in the edition, the one of the page read
     *                 included, in the order of the grid
     */
    public record Group(String id, String name, Double storage, Double memory, List<Variant> variants) {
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
     * What the card of a line head shows (GOU-5763). Reads nothing more: the pages of the line are the ones stored on the
     * head, that the pass of the api keeps up to date, without the check of {@link #variants}.
     *
     * @param product entry of a list with one entry per line, its source with {@code modelGroup}
     * @param vConfig the vertical of the product
     * @param edition edition of the site
     * @param bucket  condition bucket that the filters of the list ask for, {@code null} for both
     * @return the line, {@code null} without fresh price: the card then shows the offers of the page
     */
    public ProductLineDto card(Product product, VerticalConfig vConfig, Edition edition, ProductCondition bucket) {
        Line line = line(product, edition);
        if (line == null || line.prices() == null) {
            return null;
        }
        ProductModelGroup group = product.getModelGroup();
        List<VariantList.Variant> pages = group.getVariants() == null || group.getVariants().pages() == null ? List.of()
                : group.getVariants().pages().stream().filter(page -> VariantLines.isInLine(group, page)).toList();
        ProductLineDto.Price newPrice = price(ProductCondition.NEW, line, pages, product, vConfig, edition);
        ProductLineDto.Price usedPrice = price(ProductCondition.OCCASION, line, pages, product, vConfig, edition);
        List<ProductCondition> shown = Stream.of(ProductCondition.NEW, ProductCondition.OCCASION)
                .filter(condition -> bucket == null || bucket == condition).toList();
        int offersCount = shown.stream().map(line.prices()::of).filter(Objects::nonNull).map(BestPrice::offersCount)
                .filter(Objects::nonNull).mapToInt(Integer::intValue).sum();
        ProductLineDto.Price bestPrice = Stream.of(newPrice, usedPrice).filter(Objects::nonNull)
                .filter(price -> shown.contains(price.condition()))
                .min(Comparator.comparing(ProductLineDto.Price::price)).orElse(null);
        return new ProductLineDto(offersCount, bestPrice, newPrice, usedPrice, colors(pages, vConfig, edition));
    }

    /** Lowest price of the line in a bucket, with the page that has it: the head when none is stored with it. */
    private ProductLineDto.Price price(ProductCondition bucket, Line line, List<VariantList.Variant> pages,
            Product head, VerticalConfig vConfig, Edition edition) {
        BestPrice best = line.prices().of(bucket);
        if (best == null) {
            return null;
        }
        String page = pages.stream().filter(variant -> freshPrice(variant, bucket, edition) <= best.price())
                .map(variant -> path(variant, vConfig, edition)).filter(Objects::nonNull).findFirst()
                .orElseGet(() -> ProductCanonicalUrl.fullSlug(head, vConfig, edition));
        return new ProductLineDto.Price(bucket, best.price(), edition.market().currency(), page);
    }

    /**
     * One entry per shade, which opens its cheapest page. A page whose shade is unknown, or only names its colour, shows
     * no swatch next to the shades of that colour: it may be one of them.
     */
    private List<ProductLineDto.Color> colors(List<VariantList.Variant> pages, VerticalConfig vConfig,
            Edition edition) {
        String key = VariantLines.colourAttribute(vConfig);
        AttributeConfig attribute = key == null ? null : vConfig.getAttributesConfig().getAttributeConfigByKey(key);
        Map<String, Map<String, ProductLineDto.Color>> byColor = new TreeMap<>();
        pages.stream().filter(page -> path(page, vConfig, edition) != null)
                .sorted(Comparator.comparingDouble(page -> Math.min(freshPrice(page, ProductCondition.NEW, edition),
                        freshPrice(page, ProductCondition.OCCASION, edition))))
                .forEach(page -> {
                    ProductLineDto.Color color = color(page, attribute, vConfig, edition);
                    if (StringUtils.hasText(color.color())) {
                        byColor.computeIfAbsent(color.color(), code -> new TreeMap<>())
                                .putIfAbsent(color.shade() == null ? "" : color.shade(), color);
                    }
                });
        return byColor.values().stream().flatMap(shades -> {
            if (shades.size() > 1) {
                shades.remove("");
            }
            return shades.values().stream();
        }).toList();
    }

    /**
     * The colour of a page. Its shade is a phrase of the French titles, as the vocabulary of the vertical writes it
     * ({@code bleu nuit}), dropped when it only names the colour ({@code noire}, {@code black}); the French editions show
     * it, the others the label of the colour.
     */
    private static ProductLineDto.Color color(VariantList.Variant page, AttributeConfig attribute,
            VerticalConfig vConfig, Edition edition) {
        Map.Entry<String, String> known = page.shade() == null || vConfig.getVariants() == null ? null
                : vConfig.getVariants().getShades().entrySet().stream()
                        .filter(entry -> plain(entry.getKey()).equals(page.shade())).findFirst().orElse(null);
        String code = known == null ? page.color() : known.getValue();
        boolean named = known != null && !page.shade().equals(code) && (attribute == null
                || attribute.getMappings().keySet().stream().noneMatch(word -> plain(word).equals(page.shade())));
        String label = attribute == null || code == null ? null : attribute.valueLabel(code, edition.language());
        if (named && Locale.FRENCH.getLanguage().equals(edition.language())) {
            label = StringUtils.capitalize(known.getKey());
        }
        return new ProductLineDto.Color(page.gtin(), code, named ? known.getKey() : null, label == null ? code : label,
                path(page, vConfig, edition));
    }

    private static String plain(String words) {
        return org.apache.commons.lang3.StringUtils.stripAccents(words).toUpperCase(Locale.ROOT);
    }

    /** Fresh price of a page of the line in a bucket, infinite without any. */
    private double freshPrice(VariantList.Variant page, ProductCondition bucket, Edition edition) {
        VariantPrices prices = page.prices() == null ? null : fresh(page.prices().get(edition.market()));
        BestPrice best = prices == null ? null : prices.of(bucket);
        return best == null ? Double.POSITIVE_INFINITY : best.price();
    }

    private static String path(VariantList.Variant variant, VerticalConfig vConfig, Edition edition) {
        Map<String, String> slugs = variant.url();
        return slugs == null || slugs.isEmpty() ? null : ProductCanonicalUrl.fullSlugOfSlugs(slugs, vConfig, edition);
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
        return variants(product, vConfig, edition, null);
    }

    /**
     * The Google product group of the line of a page, when its vertical sends its variants to Google
     * ({@link VariantLines#isGoogleEnabled}, {@code variants.google-verticals}). Reads the line key of the other
     * products in the request that drops those that left the vertical.
     *
     * @param product page read, its source with {@code modelGroup}
     * @param vConfig the vertical of the product
     * @param edition edition of the site
     * @return the group, {@code null} when the flag is off, on a page not proven to be its model and capacity
     *         ({@link Confidence#CERTAIN}), or when the line has less than two variant heads with a path
     */
    public Group group(Product product, VerticalConfig vConfig, Edition edition) {
        ProductModelGroup group = linked(product);
        if (group == null || group.getConfidence() != Confidence.CERTAIN || !StringUtils.hasText(group.getLineKey())
                || !VariantLines.isGoogleEnabled(vConfig, properties.getGoogleVerticals())) {
            return null;
        }
        Variants line = variants(product, vConfig, edition, group.getLineKey());
        List<Variant> variants = line == null ? List.of()
                : line.variants().stream().filter(variant -> variant.url() != null).toList();
        Variant current = variants.stream().filter(Variant::current).findFirst().orElse(null);
        if (current == null || variants.size() < 2) {
            return null;
        }
        return new Group(VariantLines.productGroupId(group.getLineKey()), group.getName(), current.storage(),
                current.memory(), variants);
    }

    /** The products of the model, of the line {@code lineKey} only when it is set. */
    private Variants variants(Product product, VerticalConfig vConfig, Edition edition, String lineKey) {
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
            inVertical = others.isEmpty() ? Set.of()
                    : repository.multiGetFields(others, lineKey == null ? VERTICAL_FIELDS : LINE_FIELDS).values()
                            .stream().filter(other -> product.getVertical().equals(other.getVertical()))
                            .filter(other -> lineKey == null || (other.getModelGroup() != null
                                    && lineKey.equals(other.getModelGroup().getLineKey())))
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
            String url = path(variant, vConfig, edition);
            VariantPrices prices = variant.prices() == null ? null : fresh(variant.prices().get(edition.market()));
            variants.add(new Variant(variant.gtin(), variant.storage(), variant.memory(), variant.color(),
                    variant.shade(), url, prices, id == currentId));
        }
        return variants.isEmpty() ? null
                : new Variants(lineKey == null ? Math.max(variants.size(), stored.count() - dropped) : variants.size(),
                        variants);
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
