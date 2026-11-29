package org.open4goods.mcpserver.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Filter;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.IndexedAttribute;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SortOption;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SortRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubCategory;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubsetCriteria;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolResults.AppliedFilters;
import org.open4goods.mcpserver.dto.ToolResults.BetterAlternative;
import org.open4goods.mcpserver.dto.ToolResults.BetterAlternativesResult;
import org.open4goods.mcpserver.dto.ToolResults.CapacityBand;
import org.open4goods.mcpserver.dto.ToolResults.ImpactScoreView;
import org.open4goods.mcpserver.dto.ToolResults.OfferView;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.service.ProductViewMapper.Capacity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Logic of {@code find_better_alternatives}: the products of a product's category whose ImpactScore is strictly
 * higher, comparable in use, in ImpactScore order.
 *
 * <p>Comparable in use means:</p>
 * <ul>
 * <li>a size within the band of the category ({@link ProductViewMapper#CAPACITIES}: place settings, kg, litres,
 * inches). A reference without size is compared within the sub-category whose page filters it matches, else within
 * the whole category, and the note says the size was not compared;</li>
 * <li>a best new offer at most {@value #DEFAULT_PRICE_RATIO} times the reference's best new offer, or at most the
 * {@code maxPrice} of the agent. A reference without new offer drops the price constraint, and the note says so.</li>
 * </ul>
 *
 * <p>These filters narrow the list and never reorder it: the order is front-api's ImpactScore order, highest first
 * (ADR 0022). A reference that is not rated, in a category Nudger does not rate, or without category gets no
 * alternative at all: without a reference score, no product can be called better.</p>
 *
 * <p>Two front-api calls at most, both through the bulkhead: the reference product, then one filtered search of the
 * category's product cards ({@code POST /products/cards}, the search of {@code POST /products} with the light card
 * facets, whose indexed attributes carry the size). The covered categories and their sub-categories come from the
 * cached category list.</p>
 */
@Service
public class BetterAlternativesService {

    /** Default price ceiling: this times the reference's best new price. */
    static final double DEFAULT_PRICE_RATIO = 1.2;

    /** Position level of the products among the best of their category. */
    static final String TOP_LEVEL = "excellent";

    /** Candidates fetched per alternative asked: rated, strictly better and new-priced ones are kept afterwards. */
    private static final int FETCH_FACTOR = 3;

    private static final Logger LOGGER = LoggerFactory.getLogger(BetterAlternativesService.class);
    private static final Pattern INDEXED_FIELD = Pattern.compile("attributes\\.indexed\\.([^.]+)\\.(numericValue|value)");

    private final FrontApiClient frontApiClient;
    private final CategoryCatalogService catalog;
    private final ProductViewMapper mapper;
    private final LinkService linkService;
    private final McpServerProperties properties;

    /**
     * @param frontApiClient front-api client
     * @param catalog        covered categories and their sub-categories (cached)
     * @param mapper         product view mapper
     * @param linkService    public link builder
     * @param properties     server settings (result limits)
     */
    public BetterAlternativesService(FrontApiClient frontApiClient, CategoryCatalogService catalog,
            ProductViewMapper mapper, LinkService linkService, McpServerProperties properties) {
        this.frontApiClient = frontApiClient;
        this.catalog = catalog;
        this.mapper = mapper;
        this.linkService = linkService;
        this.properties = properties;
    }

    /**
     * @param gtin         reference product GTIN
     * @param maxPrice     price ceiling of the best new offer in euros, {@code null} for the default
     * @param limit        number of alternatives, {@code null} for the default
     * @param includeLinks whether offers carry their {@code /contrib/} link, {@code null} for true
     * @param channel      MCP client channel
     * @return the alternatives with the filters applied
     */
    public BetterAlternativesResult find(String gtin, Double maxPrice, Integer limit, Boolean includeLinks,
            String channel) {
        long code = EcoProductService.parseGtin(gtin);
        if (maxPrice != null && (!Double.isFinite(maxPrice) || maxPrice <= 0)) {
            throw new InvalidInputException("maxPrice doit être positif.");
        }
        int size = EcoProductService.clampLimit(limit, properties);
        boolean links = !Boolean.FALSE.equals(includeLinks);
        LOGGER.info("MCP tool find_better_alternatives gtin {}", code);
        Product product = EcoProductService.requireProduct(frontApiClient, code);
        String categoryId = EcoProductService.vertical(product);
        boolean covered = catalog.isCovered(categoryId);
        ProductSummary reference = mapper.summary(product, covered, ProductViewMapper.NEW, channel, links);
        Double referenceScore = ProductViewMapper.impactScoreValue(product);
        if (!reference.impactScore().rated() || referenceScore == null) {
            return new BetterAlternativesResult(reference, categoryId, null, List.of(), null, notRatedNote(reference),
                    disclosure(links, reference, List.of()));
        }
        Category category = catalog.find(categoryId).orElseThrow();

        Comparison comparison = comparison(product, category, reference, maxPrice);
        List<Filter> filters = new ArrayList<>(EcoProductService.filters(comparison.applied().maxPrice(), null, true));
        filters.add(new Filter(EcoProductService.IMPACT_SORT_FIELD, "range", null, referenceScore, null, Boolean.TRUE,
                null));
        filters.addAll(comparison.filters());
        int pageSize = Math.min(size * FETCH_FACTOR, properties.getMaxResults() * 2);
        List<Product> candidates = frontApiClient.searchInCategory(category.id(), null, new ProductSearchRequest(
                new SortRequest(List.of(new SortOption(EcoProductService.IMPACT_SORT_FIELD, "desc"))),
                EcoProductService.filterRequest(filters)), pageSize);

        List<BetterAlternative> alternatives = alternatives(candidates, reference, comparison.applied().maxPrice(),
                channel, links, size);
        String note = joined(alternativesNote(alternatives, reference), comparison.note(),
                EcoProductService.limitNote(limit, size));
        return new BetterAlternativesResult(reference, category.id(), comparison.applied(), alternatives,
                "ImpactScore décroissant (" + linkService.methodologyUrl() + ")", note,
                disclosure(links, reference, alternatives));
    }

    /**
     * The products kept from front-api's answer, in its order: rated, strictly better once rounded as shown, with a
     * best new offer under the ceiling, the reference itself aside. front-api has already applied the filters; these
     * checks hold whatever it returns.
     */
    private List<BetterAlternative> alternatives(List<Product> candidates, ProductSummary reference, Double maxPrice,
            String channel, boolean links, int size) {
        double referenceScore = reference.impactScore().scoreOn20();
        List<BetterAlternative> alternatives = new ArrayList<>();
        for (Product candidate : candidates) {
            if (alternatives.size() >= size) {
                break;
            }
            ProductSummary summary = mapper.summary(candidate, true, ProductViewMapper.NEW, channel, links);
            if (summary.gtin() == null || summary.gtin().equals(reference.gtin()) || !summary.impactScore().rated()
                    || summary.impactScore().scoreOn20() == null) {
                continue;
            }
            double gain = ProductViewMapper.round(summary.impactScore().scoreOn20() - referenceScore);
            if (gain <= 0) {
                continue;
            }
            OfferView offer = summary.bestOffer();
            if (maxPrice != null && (offer == null || offer.price() == null || offer.price() > maxPrice)) {
                // The index filters the cheapest offer of any condition: a used offer let this product through.
                continue;
            }
            alternatives.add(new BetterAlternative(summary, gain));
        }
        return alternatives;
    }

    /**
     * The comparison applied to a rated reference: its size band, else its sub-category, else none; its price
     * ceiling.
     */
    private Comparison comparison(Product product, Category category, ProductSummary reference, Double maxPrice) {
        List<Filter> filters = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        CapacityBand band = null;
        String subcategoryId = null;
        Capacity capacity = ProductViewMapper.capacityOf(category.id());
        Double size = ProductViewMapper.capacityValue(product);
        if (capacity != null && size != null) {
            band = new CapacityBand(capacity.key(), capacity.unit(), size, capacity.min(size), capacity.max(size));
            filters.add(new Filter(capacity.field(), "range", null, band.min(), band.max()));
            notes.add("Capacité comparée : de " + number(band.min()) + " à " + number(band.max()) + " " + band.unit()
                    + " ; les produits qui ne la renseignent pas sont écartés.");
        }
        else {
            SubCategory subcategory = matchingSubcategory(category, ProductViewMapper.indexedAttributes(product));
            String why = capacity == null ? "cette catégorie n'a pas d'attribut de capacité"
                    : "la référence ne renseigne pas sa capacité";
            if (subcategory != null) {
                subcategoryId = subcategory.id();
                filters.addAll(CategoryCatalogService.activatedFilters(subcategory));
                notes.add("Capacité non comparée (" + why + ") : alternatives prises dans la sous-catégorie "
                        + subcategoryId + " de la référence.");
            }
            else {
                notes.add("Capacité non comparée (" + why + ") : alternatives prises dans toute la catégorie.");
            }
        }
        Double referencePrice = reference.bestOffer() == null ? null : reference.bestOffer().price();
        Double ceiling;
        String priceRule;
        if (maxPrice != null) {
            ceiling = ProductViewMapper.round2(maxPrice);
            priceRule = "maxPrice donné : meilleure offre neuve au plus " + number(ceiling) + " €.";
        }
        else if (referencePrice != null && referencePrice > 0) {
            ceiling = ProductViewMapper.round2(referencePrice * DEFAULT_PRICE_RATIO);
            priceRule = "Meilleure offre neuve au plus " + number(ceiling) + " €, soit "
                    + Math.round(DEFAULT_PRICE_RATIO * 100) + " % du meilleur prix neuf de la référence ("
                    + number(referencePrice) + " €).";
        }
        else {
            ceiling = null;
            priceRule = "Prix non comparé : la référence n'a pas d'offre neuve suivie.";
        }
        AppliedFilters applied = new AppliedFilters(reference.impactScore().scoreOn20(), band, subcategoryId, ceiling,
                referencePrice, priceRule);
        return new Comparison(applied, filters, String.join(" ", notes));
    }

    /**
     * The sub-category whose page filters the reference matches, read on its indexed attributes: the one with the
     * most criteria, the first in the site's order on a tie. A criterion that cannot be read on the attributes (a
     * ranking percentile, another field) makes its sub-category unmatched.
     *
     * @param category  covered category
     * @param attributes indexed attributes of the reference
     * @return the sub-category, {@code null} when none matches
     */
    static SubCategory matchingSubcategory(Category category, Map<String, IndexedAttribute> attributes) {
        if (category.subCategories() == null) {
            return null;
        }
        SubCategory best = null;
        int bestCriteria = 0;
        for (SubCategory subcategory : category.subCategories()) {
            if (subcategory == null || subcategory.id() == null || subcategory.activatedFilters() == null
                    || subcategory.activatedFilters().isEmpty()) {
                continue;
            }
            boolean matches = subcategory.activatedFilters().stream().allMatch(criteria -> matches(criteria, attributes));
            if (matches && subcategory.activatedFilters().size() > bestCriteria) {
                best = subcategory;
                bestCriteria = subcategory.activatedFilters().size();
            }
        }
        return best;
    }

    /**
     * @return whether the attributes meet one criterion of a sub-category, as front-api would filter it
     */
    private static boolean matches(SubsetCriteria criteria, Map<String, IndexedAttribute> attributes) {
        if (criteria == null || criteria.field() == null || criteria.operator() == null
                || criteria.fromPercent() != null || criteria.toPercent() != null) {
            return false;
        }
        Matcher field = INDEXED_FIELD.matcher(criteria.field());
        IndexedAttribute attribute = field.matches() ? attributes.get(field.group(1)) : null;
        if (attribute == null || criteria.value() == null) {
            return false;
        }
        String operator = criteria.operator();
        if ("EQUALS".equals(operator) || "CONTAINS".equals(operator)) {
            if (attribute.value() == null) {
                return false;
            }
            // As front-api's term and contains queries on the keyword value: exact, case included.
            String value = attribute.value().trim();
            String expected = criteria.value().trim();
            return "EQUALS".equals(operator) ? value.equals(expected) : value.contains(expected);
        }
        Double value = "numericValue".equals(field.group(2)) && attribute.numericValue() != null
                ? attribute.numericValue()
                : ProductViewMapper.number(attribute.value());
        Double bound = ProductViewMapper.number(criteria.value());
        if (value == null || bound == null) {
            return false;
        }
        return switch (operator) {
            case "LOWER_THAN" -> value < bound;
            case "LOWER_THAN_OR_EQUAL" -> value <= bound;
            case "GREATER_THAN" -> value > bound;
            case "GREATER_THAN_OR_EQUAL" -> value >= bound;
            default -> false;
        };
    }

    /**
     * @return what the list means: how many alternatives, or why there is none
     */
    private static String alternativesNote(List<BetterAlternative> alternatives, ProductSummary reference) {
        ImpactScoreView score = reference.impactScore();
        boolean first = Integer.valueOf(1).equals(score.position());
        boolean top = first || TOP_LEVEL.equals(score.level());
        String rank = score.position() == null || score.rankedAmong() == null ? ""
                : ", position " + score.position() + " sur " + score.rankedAmong();
        if (alternatives.isEmpty()) {
            if (first) {
                return "Aucune alternative : la référence a le meilleur ImpactScore de sa catégorie" + rank + ".";
            }
            if (top) {
                return "Aucun produit comparable n'a un meilleur ImpactScore : la référence est déjà parmi les mieux "
                        + "notées de sa catégorie (niveau excellent" + rank + ").";
            }
            return "Aucun produit comparable n'a un meilleur ImpactScore avec ces filtres. Un maxPrice plus élevé, ou "
                    + "search_products sur la catégorie, élargit la recherche.";
        }
        String found = alternatives.size() + " alternative(s) au meilleur ImpactScore, du plus élevé au plus bas ; "
                + "bestOffer est la meilleure offre neuve, hasUsedOffers signale de l'occasion (find_used_alternatives).";
        return top ? found + " La référence est déjà parmi les mieux notées de sa catégorie (niveau excellent" + rank
                + ") : les écarts sont faibles." : found;
    }

    /**
     * @return why a reference that is not rated gets no alternative, by its existing reason
     */
    private static String notRatedNote(ProductSummary reference) {
        String reason = Objects.requireNonNullElse(reference.impactScore().notRatedReason(), "");
        String why = switch (reason) {
            case ProductViewMapper.UNCLASSIFIED -> "Nudger n'a pas encore classé ce produit dans une catégorie : il n'a "
                    + "pas d'ImpactScore pour l'instant, ce qui ne dit rien de sa catégorie.";
            case ProductViewMapper.CATEGORY_NOT_COVERED -> "Ce produit est dans une catégorie que Nudger ne note pas : "
                    + "il n'a pas d'ImpactScore.";
            default -> "Nudger n'a pas assez de données fiables pour noter ce produit : il n'a pas d'ImpactScore.";
        };
        String next = ProductViewMapper.CATEGORY_NOT_COVERED.equals(reason) ? ""
                : " search_products avec categoryId (voir list_categories) classe les produits notés d'une catégorie.";
        return "Aucune alternative : " + why + " Sans ImpactScore de référence, aucun produit ne peut être dit mieux "
                + "noté." + next;
    }

    private static String disclosure(boolean links, ProductSummary reference, List<BetterAlternative> alternatives) {
        if (!links) {
            return null;
        }
        boolean linked = hasLink(reference) || alternatives.stream().anyMatch(item -> hasLink(item.product()));
        return linked ? EcoProductService.DISCLOSURE : null;
    }

    private static boolean hasLink(ProductSummary summary) {
        return summary.bestOffer() != null && summary.bestOffer().link() != null;
    }

    private static String joined(String... parts) {
        return String.join(" ", Arrays.stream(parts).filter(Objects::nonNull).toList());
    }

    /**
     * @return the value without a trailing {@code .0}
     */
    private static String number(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    /**
     * @param applied the filters as echoed to the agent
     * @param filters the same filters for front-api, size or sub-category only
     * @param note    the comparison in words
     */
    private record Comparison(AppliedFilters applied, List<Filter> filters, String note) {
    }
}
