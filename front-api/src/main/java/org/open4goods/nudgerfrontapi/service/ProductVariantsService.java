package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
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
import org.open4goods.model.vertical.matrix.VariantAxis;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductLineDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reader of the summary of a line and of the variants of a model (ADR 0031 sections 4 and 5, GOU-5760), the one that
 * the cards of the lists, the product page and Google share. The batch and the pass of the api store them in
 * {@code modelGroup.line} and {@code modelGroup.variants}; this reader never computes them again. It keeps a price while
 * its best offer is fresh ({@link OfferFreshnessService}), and drops a variant whose page left the vertical since the
 * last pass.
 *
 * <p>The lists read the lines ({@link #card}, GOU-5763) of the verticals whose variants are on
 * ({@code variants.enabled}). A product page asks once, through {@link #page}: the swatches and the grid under the same
 * flag (GOU-5764) and the Google product group under {@code variants.google} (GOU-5765) share one request.</p>
 */
@Service
public class ProductVariantsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductVariantsService.class);

    private static final PageVariants NOTHING = new PageVariants(null, null);

    private static final List<ProductCondition> BUCKETS = List.of(ProductCondition.NEW, ProductCondition.OCCASION);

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
     * @param lineKey key of its line, as the last batch stored it on its page
     * @param storage storage, in the unit of the vertical
     * @param memory  memory, {@code null} when unknown
     * @param color   colour, {@code null} when unknown
     * @param shade   shade read in the titles, {@code null} without any
     * @param url     path of its page in the edition, {@code null} without slug
     * @param prices  best fresh price, new and used apart, {@code null} without any
     * @param current whether it is the product of the page read
     */
    public record Variant(String gtin, String lineKey, Double storage, Double memory, String color, String shade,
            String url, VariantPrices prices, boolean current) {
    }

    /**
     * What a product page shows of the variants of its model.
     *
     * @param group its Google product group, {@code null} without any
     * @param model the swatches and the grid, {@code null} without any
     */
    public record PageVariants(Group group, Model model) {
    }

    /**
     * The products of a model, by line.
     *
     * @param count     products of the model
     * @param linesOnly whether the stored list lacks a cell ({@link VariantList#showsLinesOnly()}): the grid then shows the lines
     * @param lines     the lines, by storage then memory
     */
    public record Model(int count, boolean linesOnly, List<ModelLine> lines) {
    }

    /**
     * One capacity of a model.
     *
     * @param storage  storage, in the unit of the vertical
     * @param memory   memory, {@code null} unless several lines share the storage
     * @param variants its products, in the order of the grid
     */
    public record ModelLine(Double storage, Double memory, List<ModelVariant> variants) {
    }

    /**
     * One product of a line, ready to display.
     *
     * @param variant    the product; the one of the page has the path and the prices of the page read
     * @param color      colour code of its shade, else of the product, {@code null} when unknown
     * @param shade      shade as the vocabulary of the vertical writes it, {@code null} when it only names the colour
     * @param colorLabel colour in the language of the edition, {@code null} when unknown
     */
    public record ModelVariant(Variant variant, String color, String shade, String colorLabel) {
    }

    /**
     * The Google product group of a line (ADR 0031, § 6): its pages differ by colour only.
     *
     * @param id       {@link VariantLines#productGroupId(String)} of the line key
     * @param name     name of the line head, the same on every page of the line ({@link VariantLines#lineName})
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
        if (!StringUtils.isNotBlank(verticalId)) {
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
     * head, that the pass of the api keeps up to date, without the check of {@link #page}.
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
        List<ProductCondition> shown = BUCKETS.stream()
                .filter(condition -> bucket == null || bucket == condition).toList();
        int offersCount = shown.stream().map(line.prices()::of).filter(Objects::nonNull).map(BestPrice::offersCount)
                .filter(Objects::nonNull).mapToInt(Integer::intValue).sum();
        ProductLineDto.Price bestPrice = Stream.of(newPrice, usedPrice).filter(Objects::nonNull)
                .filter(price -> shown.contains(price.condition()))
                .min(Comparator.comparing(ProductLineDto.Price::price)).orElse(null);
        return new ProductLineDto(offersCount, bestPrice, newPrice, usedPrice, colors(pages, shown, vConfig, edition));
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
     * One entry per label in the edition, which opens its cheapest page: the shades that a language names alike ("Schwarz")
     * share one, without shade when they differ. A page whose shade is unknown, or only names its colour, shows no swatch
     * next to the named shades of that colour: it may be one of them.
     *
     * @param shown conditions that the filters of the list ask for: the cheapest page is the one of these, then, for a
     *              colour without any offer in them, the one of every condition
     */
    private List<ProductLineDto.Color> colors(List<VariantList.Variant> pages, List<ProductCondition> shown,
            VerticalConfig vConfig, Edition edition) {
        Colours colours = Colours.of(vConfig);
        Map<String, Map<String, ProductLineDto.Color>> byColor = new TreeMap<>();
        pages.stream().filter(page -> path(page, vConfig, edition) != null)
                .sorted(Comparator.<VariantList.Variant>comparingDouble(page -> freshPrice(page, shown, edition))
                        .thenComparingDouble(page -> freshPrice(page, BUCKETS, edition)))
                .forEach(page -> {
                    Colour colour = colours.read(page.color(), page.shade(), edition);
                    if (StringUtils.isNotBlank(colour.code())) {
                        String label = colour.label() == null ? colour.code() : colour.label();
                        byColor.computeIfAbsent(colour.code(), code -> new TreeMap<>())
                                .merge(label, new ProductLineDto.Color(page.gtin(), colour.code(), colour.shade(), label,
                                        path(page, vConfig, edition)), ProductVariantsService::sameLabel);
                    }
                });
        return byColor.values().stream().flatMap(labels -> labels.values().stream()
                .filter(color -> labels.size() == 1 || color.shade() != null)).toList();
    }

    /** The cheapest page of a label, without shade when another page of that label has another one. */
    private static ProductLineDto.Color sameLabel(ProductLineDto.Color cheapest, ProductLineDto.Color other) {
        return Objects.equals(cheapest.shade(), other.shade()) ? cheapest
                : new ProductLineDto.Color(cheapest.gtin(), cheapest.color(), null, cheapest.label(), cheapest.fullSlug());
    }

    private double freshPrice(VariantList.Variant page, List<ProductCondition> buckets, Edition edition) {
        return buckets.stream().mapToDouble(bucket -> freshPrice(page, bucket, edition)).min()
                .orElse(Double.POSITIVE_INFINITY);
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
     * What the page of a product shows of the variants of its model. Reads in one request the vertical and the line of
     * the other products, to drop one that left the vertical since the last pass, and their name: every page of a line
     * publishes to Google the name of its line head ({@link VariantLines#lineName}, GOU-5783). Reads nothing when both flags
     * are off, nor on a page not proven to be its model and capacity ({@link Confidence#CERTAIN}), whose place in the
     * grid would be a guess. On a failure the page is served without its variants.
     *
     * @param product page read, its source with {@code modelGroup}
     * @param vConfig the vertical of the product
     * @param edition edition of the site
     * @return what the page shows, never {@code null}
     */
    public PageVariants page(Product product, VerticalConfig vConfig, Edition edition) {
        ProductModelGroup group = linked(product);
        if (group == null || group.getConfidence() != Confidence.CERTAIN
                || StringUtils.isBlank(group.getLineKey())) {
            return NOTHING;
        }
        boolean google = VariantLines.isGoogleEnabled(vConfig, properties.getGoogleVerticals());
        boolean shown = VariantLines.isEnabled(vConfig, properties.getEnabledVerticals());
        Map<Long, String> names = new HashMap<>();
        List<Variant> variants = google || shown ? variants(product, group, vConfig, edition, names) : List.of();
        return variants.stream().noneMatch(Variant::current) ? NOTHING
                : new PageVariants(google ? group(product, group, variants, names) : null,
                        shown ? model(product, group, variants, vConfig, edition) : null);
    }

    /**
     * The Google product group of the line, {@code null} with less than two variant heads that have a path, or without
     * any name.
     */
    private static Group group(Product product, ProductModelGroup group, List<Variant> variants,
            Map<Long, String> names) {
        List<Variant> line = variants.stream()
                .filter(variant -> variant.url() != null && group.getLineKey().equals(variant.lineKey())).toList();
        Variant current = line.stream().filter(Variant::current).findFirst().orElse(null);
        if (current == null || line.size() < 2) {
            return null;
        }
        names.putIfAbsent(product.getId(), group.getName());
        String name = VariantLines.lineName(group.getLineHeadId(),
                line.stream().map(variant -> id(variant.gtin())).toList(), names::get);
        return name == null ? null
                : new Group(VariantLines.productGroupId(group.getLineKey()), name, current.storage(), current.memory(),
                        line);
    }

    /**
     * The model by line, {@code null} without another product to show. The product of the page has the prices of the
     * page itself, joined offers included, so that its swatch says what the buy box says.
     */
    private Model model(Product product, ProductModelGroup group, List<Variant> variants, VerticalConfig vConfig,
            Edition edition) {
        Colours colours = Colours.of(vConfig);
        Map<Double, Set<String>> linesOfStorage = new HashMap<>();
        variants.forEach(variant -> linesOfStorage.computeIfAbsent(variant.storage(), key -> new HashSet<>())
                .add(variant.lineKey()));
        Map<List<Double>, List<ModelVariant>> lines = new LinkedHashMap<>();
        int shown = 0;
        for (Variant variant : variants) {
            if (!variant.current() && variant.url() == null) {
                continue;
            }
            Variant read = !variant.current() ? variant
                    : new Variant(product.gtin(), variant.lineKey(), variant.storage(), variant.memory(),
                            variant.color(), variant.shade(), ProductCanonicalUrl.fullSlug(product, vConfig, edition),
                            pagePrices(product, edition), true);
            Double memory = linesOfStorage.get(variant.storage()).size() > 1 ? variant.memory() : null;
            // Not List.of: a capacity may be null
            lines.computeIfAbsent(Arrays.asList(variant.storage(), memory), key -> new ArrayList<>())
                    .add(modelVariant(read, colours, edition));
            shown++;
        }
        VariantList stored = group.getVariants();
        return shown < 2 ? null
                : new Model(stored.count() - stored.pages().size() + shown,
                        stored.showsLinesOnly(),
                        lines.entrySet().stream().map(line -> new ModelLine(line.getKey().getFirst(),
                                line.getKey().getLast(), line.getValue())).toList());
    }

    /** Best fresh prices of the page, with the offers of its joined pages: those of its buy box. */
    private VariantPrices pagePrices(Product product, Edition edition) {
        AggregatedPrices prices = freshness.freshPrices(product, edition.market(), true);
        BestPrice newPrice = prices == null ? null : bestPrice(prices.bestNewOffer());
        BestPrice usedPrice = prices == null ? null : bestPrice(prices.bestOccasionOffer());
        return newPrice == null && usedPrice == null ? null : new VariantPrices(newPrice, usedPrice);
    }

    private static BestPrice bestPrice(AggregatedPrice offer) {
        return offer == null || offer.getPrice() == null ? null
                : new BestPrice(offer.getPrice(), null, offer.getTimeStamp(), offer.getExpiresAt());
    }

    /** The attribute of the colour axis, {@code null} when the matrix declares none. */
    private static AttributeConfig colourAxis(VerticalConfig vConfig) {
        return vConfig == null ? null : vConfig.getAttributesConfig().getConfigs().stream()
                .filter(attribute -> attribute.getGovernance() != null
                        && attribute.getGovernance().variantAxis() != null
                        && attribute.getGovernance().variantAxis().role() == VariantAxis.Role.SECONDARY)
                .findFirst().orElse(null);
    }

    /**
     * Vocabulary of the colours of a vertical, its phrases written as {@link #plain} once for all the variants of a page.
     *
     * @param axis   attribute of the colour axis, {@code null} without any
     * @param shades shades of the titles, phrase to colour code, by plain phrase
     * @param names  plain words that only name a colour
     */
    private record Colours(AttributeConfig axis, Map<String, Map.Entry<String, String>> shades, Set<String> names) {

        static Colours of(VerticalConfig vConfig) {
            AttributeConfig axis = colourAxis(vConfig);
            return new Colours(axis,
                    vConfig == null || vConfig.getVariants() == null ? Map.of()
                            : vConfig.getVariants().getShades().entrySet().stream().collect(
                                    Collectors.toMap(entry -> plain(entry.getKey()), entry -> entry, (a, b) -> a)),
                    axis == null ? Set.of()
                            : axis.getMappings().keySet().stream().map(ProductVariantsService::plain)
                                    .collect(Collectors.toSet()));
        }

        /**
         * The colour of a variant, ready to display. The shade is a phrase of the French titles: French editions show it
         * as the vocabulary of the vertical writes it ("Bleu nuit"), unless it only names the colour ("NOIRE", "BLACK");
         * the others show the label of the colour.
         */
        Colour read(String color, String phrase, Edition edition) {
            Map.Entry<String, String> known = phrase == null ? null : shades.get(phrase);
            String code = known == null ? color : known.getValue();
            String shade = known == null || phrase.equals(code) || names.contains(phrase) ? null : known.getKey();
            return new Colour(code, shade, shade != null && Locale.FRENCH.getLanguage().equals(edition.language())
                    ? StringUtils.capitalize(shade)
                    : axis == null ? null : axis.valueLabel(code, edition.language()));
        }
    }

    /**
     * @param code  colour code of the shade, else of the product, {@code null} when unknown
     * @param shade shade as the vocabulary writes it, {@code null} when unknown or when it only names the colour
     * @param label shade or colour in the language of the edition, {@code null} when unknown
     */
    private record Colour(String code, String shade, String label) {
    }

    private static ModelVariant modelVariant(Variant variant, Colours colours, Edition edition) {
        Colour colour = colours.read(variant.color(), variant.shade(), edition);
        return new ModelVariant(variant, colour.code(), colour.shade(), colour.label());
    }

    private static String plain(String words) {
        return StringUtils.stripAccents(words).toUpperCase(Locale.ROOT);
    }

    /**
     * The products stored on the page that are still in its vertical; empty without any or when they are not read.
     * {@code names} receives the name of each page of the line read, its line head and the head of the page included
     * (GOU-5783).
     */
    private List<Variant> variants(Product product, ProductModelGroup group, VerticalConfig vConfig,
            Edition edition, Map<Long, String> names) {
        VariantList stored = group.getVariants();
        if (stored == null || stored.pages() == null || stored.pages().isEmpty()) {
            return List.of();
        }
        Set<Long> ownIds = ownIds(product, group);
        List<Long> listed = stored.pages().stream().map(variant -> id(variant.gtin())).toList();
        Map<Long, String> lineKeys = new HashMap<>();
        try {
            // Without another product, nothing to show: nothing is read
            Map<Long, Product> read = listed.stream().allMatch(id -> id <= 0 || ownIds.contains(id)) ? Map.of()
                    : repository.multiGetFields(lineReads(listed, product.getId(), group),
                            VariantLines.LINE_NAME_FIELDS);
            read.values().stream()
                    .filter(other -> product.getVertical().equals(other.getVertical())
                            && other.getModelGroup() != null && other.getModelGroup().getLineKey() != null)
                    .forEach(other -> {
                        lineKeys.put(other.getId(), other.getModelGroup().getLineKey());
                        if (group.getLineKey().equals(other.getModelGroup().getLineKey())
                                && StringUtils.isNotBlank(other.getModelGroup().getName())) {
                            names.put(other.getId(), other.getModelGroup().getName());
                        }
                    });
        } catch (RuntimeException e) {
            LOGGER.warn("Variants of product {} not read, page served without them: {}", product.getId(),
                    e.toString());
            return List.of();
        }
        List<Variant> variants = new ArrayList<>();
        for (VariantList.Variant variant : stored.pages()) {
            long id = id(variant.gtin());
            boolean current = ownIds.contains(id);
            if (!current && !lineKeys.containsKey(id)) {
                continue;
            }
            String url = path(variant, vConfig, edition);
            VariantPrices prices = variant.prices() == null ? null : fresh(variant.prices().get(edition.market()));
            variants.add(new Variant(variant.gtin(), current ? group.getLineKey() : lineKeys.get(id),
                    variant.storage(), variant.memory(), variant.color(), variant.shade(), url, prices, current));
        }
        return variants;
    }

    /**
     * The barcodes of the product of the page, as numbers: an id has no leading zero. The list holds one entry for the
     * joined pages of a product, under any of them: the head page, or another one once the head left the vertical.
     */
    private static Set<Long> ownIds(Product product, ProductModelGroup group) {
        Set<Long> ids = new HashSet<>(Arrays.asList(product.getId(), group.getHeadId()));
        if (group.getGtins() != null) {
            group.getGtins().forEach(gtin -> ids.add(id(gtin)));
        }
        return ids;
    }

    /** The pages read for a line: those listed, then the head of the page and the line head; never the page itself. */
    private static List<Long> lineReads(List<Long> listed, Long productId, ProductModelGroup group) {
        Set<Long> read = new LinkedHashSet<>(listed);
        read.addAll(Arrays.asList(group.getHeadId(), group.getLineHeadId()));
        return read.stream().filter(id -> id != null && id > 0 && !id.equals(productId)).toList();
    }

    /** The link of a page whose vertical is still that of the batch; {@code null} otherwise. */
    private static ProductModelGroup linked(Product product) {
        ProductModelGroup group = product == null ? null : product.getModelGroup();
        return group != null && StringUtils.isNotBlank(product.getVertical())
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
