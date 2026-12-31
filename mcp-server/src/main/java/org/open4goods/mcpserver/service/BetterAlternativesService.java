package org.open4goods.mcpserver.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Filter;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SortOption;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SortRequest;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolResults.AppliedFilters;
import org.open4goods.mcpserver.dto.ToolResults.BetterAlternative;
import org.open4goods.mcpserver.dto.ToolResults.BetterAlternativesResult;
import org.open4goods.mcpserver.dto.ToolResults.CapacityBand;
import org.open4goods.mcpserver.dto.ToolResults.ImpactScoreView;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.service.EcoProductService.OfferCriteria;
import org.open4goods.mcpserver.service.ModelVariants.Line;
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
 * inches). A reference without a plausible size is compared within the whole category, and the note says the size
 * was not compared;</li>
 * <li>a best new offer at most {@value #DEFAULT_PRICE_RATIO} times the reference's best new offer, or at most the
 * {@code maxPrice} of the agent. A reference without new offer drops the price constraint, and the note says so.</li>
 * </ul>
 *
 * <p>These filters narrow the list and never reorder it: the order is front-api's ImpactScore order, highest first
 * (ADR 0022). A reference that is not rated, in a category Nudger does not rate, or without category gets no
 * alternative at all: without a reference score, no product can be called better.</p>
 *
 * <p>front-api filters what it can; a candidate is checked again afterwards (rated, better once rounded as shown, an
 * active offer shown and, with a ceiling, its best new offer under it: {@link EcoProductService.OfferCriteria}, as
 * {@code search_products} checks it), so a page may yield fewer alternatives than it holds. Up to {@value #MAX_PAGES}
 * pages are read until the limit is met or a page comes back short: four front-api calls at most, all through the
 * bulkhead (the reference product, then the pages of the category's product cards, {@code POST /products/cards}, the
 * search of {@code POST /products} with the card facets, whose indexed attributes carry the size). When the last page
 * read was full, the note says the list may be partial. The covered categories come from the cached category
 * list.</p>
 *
 * <p>The variants of a model are one alternative ({@link ModelVariants}): the first in the ImpactScore order stands for
 * them and lists the others, and the limit counts models.</p>
 */
@Service
public class BetterAlternativesService {

    /** Default price ceiling: this times the reference's best new price. */
    static final double DEFAULT_PRICE_RATIO = 1.2;

    /** Position level of the products among the best of their category. */
    static final String TOP_LEVEL = ProductViewMapper.TOP_LEVEL;

    /** Most pages of candidates read for one call. */
    static final int MAX_PAGES = 3;

    /** Candidates per page per alternative asked. */
    private static final int FETCH_FACTOR = 3;

    private static final Logger LOGGER = LoggerFactory.getLogger(BetterAlternativesService.class);

    private final FrontApiClient frontApiClient;
    private final CategoryCatalogService catalog;
    private final ProductViewMapper mapper;
    private final LinkService linkService;
    private final McpServerProperties properties;

    /**
     * @param frontApiClient front-api client
     * @param catalog        covered categories (cached)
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
            return new BetterAlternativesResult(reference, categoryId, null, List.of(), null,
                    "Aucune alternative : sans ImpactScore de référence, aucun produit ne peut être dit mieux noté. "
                            + EcoProductService.notRatedNote(reference),
                    disclosure(links, reference, List.of()));
        }
        Category category = catalog.find(categoryId).orElseThrow();

        Comparison comparison = comparison(product, category, reference, maxPrice);
        Double ceiling = comparison.applied().maxPrice();
        // With a ceiling, only products with a new offer: the index holds the cheapest offer of any condition. The same
        // criteria are checked again on the offer shown, which the index may no longer hold as fresh.
        OfferCriteria criteria = new OfferCriteria(ceiling, ceiling == null ? null : ProductViewMapper.NEW, false);
        List<Filter> filters = new ArrayList<>(EcoProductService.filters(criteria.maxPrice(), criteria.condition(),
                true));
        filters.add(new Filter(EcoProductService.IMPACT_SORT_FIELD, "range", null, referenceScore, null, Boolean.TRUE,
                null));
        filters.addAll(comparison.filters());
        ProductSearchRequest request = new ProductSearchRequest(
                new SortRequest(List.of(new SortOption(EcoProductService.IMPACT_SORT_FIELD, "desc"))),
                EcoProductService.filterRequest(filters));
        int pageSize = Math.min(size * FETCH_FACTOR, properties.getMaxResults() * 2);

        List<Line> kept = new ArrayList<>();
        Map<String, Double> gains = new HashMap<>();
        ModelVariants.Counter models = new ModelVariants.Counter();
        Set<String> seen = new HashSet<>();
        boolean exhausted = false;
        int read = 0;
        for (int page = 0; page < MAX_PAGES && models.models() < size; page++) {
            List<Product> candidates = frontApiClient.searchInCategory(category.id(), null, request, page, pageSize);
            read += candidates.size();
            keep(candidates, reference, criteria, channel, links, size, kept, gains, models, seen);
            if (candidates.size() < pageSize) {
                exhausted = true;
                break;
            }
        }
        // The variants of a model are one alternative: the first in the ImpactScore order stands for them. A second
        // capacity may split a model from its unsized variants, hence the cut.
        List<BetterAlternative> alternatives = ModelVariants.group(kept).stream()
                .limit(size)
                .map(summary -> new BetterAlternative(summary, gains.get(summary.gtin())))
                .toList();
        boolean partial = !exhausted && alternatives.size() < size;
        String note = joined(alternativesNote(alternatives, reference, partial, read,
                category.reservedPlaces() != null, ProductViewMapper.amongTheBestInVersionThree(product)),
                comparison.note(),
                EcoProductService.limitNote(limit, size));
        return new BetterAlternativesResult(reference, category.id(), comparison.applied(), alternatives,
                EcoProductService.impactOrder(category.reservedPlaces(), linkService), note,
                disclosure(links, reference, alternatives));
    }

    /**
     * Keeps the candidates of one page, in front-api's order: rated, strictly better once rounded as shown, with an
     * active offer shown and, with a ceiling, a best new offer under it ({@code criteria}), neither the reference nor
     * one already kept. front-api has already applied the filters on the index; these checks hold whatever it returns.
     * Once {@code size} models are kept, only the variants of these models are still kept ({@link ModelVariants}).
     */
    private void keep(List<Product> candidates, ProductSummary reference, OfferCriteria criteria, String channel,
            boolean links, int size, List<Line> kept, Map<String, Double> gains, ModelVariants.Counter models,
            Set<String> seen) {
        double referenceScore = reference.impactScore().scoreOn20();
        for (Product candidate : candidates) {
            ModelVariants.Key key = ModelVariants.key(candidate);
            if (models.models() >= size && !models.has(key)) {
                continue;
            }
            ProductSummary summary = mapper.summary(candidate, true, ProductViewMapper.NEW, channel, links);
            if (summary.gtin() == null || summary.gtin().equals(reference.gtin()) || !seen.add(summary.gtin())
                    || !summary.impactScore().rated() || summary.impactScore().scoreOn20() == null) {
                continue;
            }
            double gain = ProductViewMapper.round(summary.impactScore().scoreOn20() - referenceScore);
            if (gain <= 0) {
                continue;
            }
            if (!criteria.accepts(summary)) {
                continue;
            }
            Line line = new Line(summary, key);
            models.add(line);
            kept.add(line);
            gains.put(summary.gtin(), gain);
        }
    }

    /**
     * The comparison applied to a rated reference: its size band, else none; its price ceiling.
     */
    private static Comparison comparison(Product product, Category category, ProductSummary reference,
            Double maxPrice) {
        List<Filter> filters = new ArrayList<>();
        CapacityBand band = null;
        String capacityNote;
        Capacity capacity = ProductViewMapper.capacityOf(category.id());
        Double size = ProductViewMapper.capacityValue(product);
        if (capacity != null && size != null) {
            band = new CapacityBand(capacity.key(), capacity.unit(), size, capacity.min(size), capacity.max(size));
            filters.add(new Filter(capacity.field(), "range", null, band.min(), band.max()));
            capacityNote = band.min() == band.max()
                    ? "Capacité comparée : même capacité exactement que la référence (" + number(band.min()) + " "
                            + band.unit() + ") ; les produits qui ne la renseignent pas sont écartés."
                    : "Capacité comparée : de " + number(band.min()) + " à " + number(band.max()) + " "
                            + band.unit() + " ; les produits qui ne la renseignent pas sont écartés.";
        }
        else {
            capacityNote = "Capacité non comparée (" + (capacity == null
                    ? "cette catégorie n'a pas d'attribut de capacité"
                    : "capacité de la référence non renseignée ou invalide")
                    + ") : alternatives prises dans toute la catégorie.";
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
                    + Math.round(DEFAULT_PRICE_RATIO * 100) + " % de la meilleure offre neuve de la référence ("
                    + number(referencePrice) + " €).";
        }
        else {
            ceiling = null;
            priceRule = "Prix non comparé : la référence n'a pas d'offre neuve suivie.";
        }
        AppliedFilters applied = new AppliedFilters(reference.impactScore().scoreOn20(), band, ceiling, referencePrice,
                priceRule);
        return new Comparison(applied, filters, capacityNote);
    }

    /**
     * @param partial whether pages ran out while the last one read was full
     * @param read    candidates read
     * @param reserved whether the category reserves its first places (GOU-5744): the first product may then not have the
     *                 best ImpactScore, nor the list go from the highest to the lowest
     * @param amongTheBest whether a reference rated in methodology 3 is in the best level of its category
     *                 ({@link ProductViewMapper#amongTheBestInVersionThree})
     * @return what the list means: how many alternatives, or why there is none
     */
    private static String alternativesNote(List<BetterAlternative> alternatives, ProductSummary reference,
            boolean partial, int read, boolean reserved, boolean amongTheBest) {
        ImpactScoreView score = reference.impactScore();
        boolean first = Integer.valueOf(1).equals(score.position());
        boolean top = first || TOP_LEVEL.equals(score.positionLevel()) || amongTheBest;
        // Methodology 3 has no level word: the share of the rated products the reference is ahead of says the same.
        boolean v3 = score.methodologyVersion() != null
                && score.methodologyVersion() >= ProductViewMapper.FROZEN_SCALE_VERSION;
        String level = score.positionLevel() != null ? "impactScore.positionLevel = " + score.positionLevel()
                : v3 && score.betterThanPercent() != null ? "mieux classée que " + score.betterThanPercent()
                        + " % des produits notés de sa catégorie" : "";
        String place = score.position() == null || score.rankedAmong() == null ? ""
                : "position " + score.position() + " sur " + score.rankedAmong();
        String where = level.isEmpty() || place.isEmpty() ? level + place : level + ", " + place;
        String rank = where.isEmpty() ? "" : " (" + where + ")";
        String widen = "Un maxPrice plus élevé, ou search_products sur la catégorie, élargit la recherche.";
        if (alternatives.isEmpty()) {
            if (first && !reserved) {
                return "Aucune alternative : la référence a le meilleur ImpactScore de sa catégorie" + rank + ".";
            }
            if (partial) {
                return "Aucune alternative parmi les " + read + " premiers produits mieux notés lus (non notés, même "
                        + "note affichée, sans offre active ou offre neuve au-dessus du plafond) : liste partielle, "
                        + "d'autres produits "
                        + "comparables peuvent suivre. " + widen;
            }
            if (top) {
                return "Aucun produit comparable n'a un meilleur ImpactScore : la référence est déjà parmi les mieux "
                        + "notées de sa catégorie" + rank + ".";
            }
            return "Aucun produit comparable n'a un meilleur ImpactScore avec ces filtres. " + widen;
        }
        String found = alternatives.size() + " alternative(s) au meilleur ImpactScore" + (reserved ? "" : ", du plus élevé au plus bas") + " ; "
                + "bestOffer est la meilleure offre neuve, hasUsedOffers signale de l'occasion (find_used_alternatives).";
        if (partial) {
            found += " Liste partielle : " + read + " produits mieux notés lus, d'autres produits comparables peuvent "
                    + "suivre.";
        }
        return top ? found + " La référence est déjà parmi les mieux notées de sa catégorie" + rank
                + " : les écarts sont faibles." : found;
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
     * @param filters the size filter for front-api, empty when the size is not compared
     * @param note    the size comparison in words
     */
    private record Comparison(AppliedFilters applied, List<Filter> filters, String note) {
    }
}
