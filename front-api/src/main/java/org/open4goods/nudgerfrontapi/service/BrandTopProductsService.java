package org.open4goods.nudgerfrontapi.service;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductDuplicateGroups;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.brand.BrandTopProductDto;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.CacheKey;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Ticker;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import jakarta.annotation.PreDestroy;

/**
 * Best rated products of a brand in a vertical, linked from the brand page (GOU-5589): plain links that let a search
 * engine reach the product pages from the brand pages.
 *
 * <p>Rules (described to the public by the "Classement des marques" section of the ranking page):</p>
 * <ul>
 * <li>the products are the brand's rated products of the vertical, by the rules of {@link BrandScoreService}
 * ({@link BrandScoreService#ratedProductsQuery}), on every raw {@code BRAND} value merged into the brand;</li>
 * <li>a product is kept only with an active offer on the edition's market, a page indexable in the edition
 * ({@link EditionIndexingService#isIndexable}, that is {@link ProductIndexability#isIndexable}) and canonical
 * ({@link ProductDuplicateGroups#isCanonicalisedDuplicate} false): the pages the product sitemap lists;</li>
 * <li>one product per model, as the Top 5 of the category hubs: the pages of one model (same brand and model once
 * normalized), of one duplicate group or joined into one model ({@code modelGroup}) give their best ranked page
 * only. The duplicate group counts whatever the proof on its pages ({@link ProductModelGroup.Confidence}), as in the
 * sitemap;</li>
 * <li>ordered as the list of the vertical: the reserved places first ({@link ReservedPlaces}, GOU-5744), then by
 * decreasing ImpactScore, then by GTIN; at most {@value #MAX_PRODUCTS}.</li>
 * </ul>
 *
 * <p>The search of a brand, vertical and edition is read page by page until enough distinct models are kept, up to
 * {@value #MAX_PAGES} pages of {@value #PAGE_SIZE} products: a model may have dozens of GTINs. Its result is kept for
 * {@code front.brands.score-cache-ttl} and reloaded off the request thread every
 * {@code front.brands.score-refresh-interval}: a brand page with a warm cache reads memory only; the first page asked
 * with a cold cache waits for the search. A product whose offers expired since the search leaves the list at once. A
 * failed search, whatever its page, is not cached and gives an empty list: it never fails the brand page.</p>
 */
@Service
public class BrandTopProductsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandTopProductsService.class);

    /** Maximum number of products linked per vertical of a brand page. */
    public static final int MAX_PRODUCTS = 5;

    /** Products kept in the cache per brand and vertical: a spare for those whose offers expire before the reload. */
    static final int KEPT_PRODUCTS = 2 * MAX_PRODUCTS;

    /** Products read per page of the search. */
    static final int PAGE_SIZE = 40;

    /** Maximum number of pages read for a brand and vertical, whose products may all be left out or of few models. */
    static final int MAX_PAGES = 10;

    /**
     * Heavy source fields that neither the choice nor the name, the path and the indexability of a page read. Fields are
     * left out rather than listed: a missing field would silently leave products out, above all outside the default
     * edition, whose rule reads the texts of the page.
     */
    private static final String[] UNREAD_FIELDS = { "embedding", "resources", "attributes.all", "eprelDatas",
            "descriptionsByDatasource", "datasourceCategories", "categoriesByDatasources", "datasourceCodes",
            "modelGroup.evidence" };

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NOT_ALPHANUMERIC = Pattern.compile("[^\\p{L}\\p{N}]+");

    /** Upper bound of the cached brand and vertical pairs. */
    private static final long MAX_ENTRIES = 20_000;

    private final BrandScoreService brandScoreService;
    private final ProductRepository repository;
    private final EditionIndexingService editionIndexingService;
    private final OfferFreshnessService offerFreshnessService;
    private final MasterCanonicalProperties masterCanonicalProperties;
    private final VerticalsConfigService verticalsConfigService;
    private final VariantsProperties variantsProperties;
    private final Clock clock;
    private final ExecutorService ownExecutor;
    private final LoadingCache<Key, List<TopProduct>> cache;

    @Autowired
    public BrandTopProductsService(BrandScoreService brandScoreService, ProductRepository repository,
            EditionIndexingService editionIndexingService, OfferFreshnessService offerFreshnessService,
            MasterCanonicalProperties masterCanonicalProperties, VerticalsConfigService verticalsConfigService,
            VariantsProperties variantsProperties, BrandsProperties properties, Ticker ticker) {
        this(brandScoreService, repository, editionIndexingService, offerFreshnessService, masterCanonicalProperties,
                verticalsConfigService, variantsProperties, properties, ticker, Clock.systemUTC(), null);
    }

    /**
     * @param brandScoreService         rules of the rated products
     * @param repository                product search
     * @param editionIndexingService    indexability of a product page in an edition
     * @param offerFreshnessService     maximum age of an active offer
     * @param masterCanonicalProperties verticals whose duplicate pages point to their master in this environment
     * @param verticalsConfigService    vertical configurations
     * @param variantsProperties        verticals whose variants are on in this environment
     * @param properties                cache lifetime and reload interval
     * @param ticker                    time source of the cache
     * @param clock                     time source of the offer freshness
     * @param refreshExecutor           executor of the reloads; {@code null} for a dedicated daemon thread
     */
    BrandTopProductsService(BrandScoreService brandScoreService, ProductRepository repository,
            EditionIndexingService editionIndexingService, OfferFreshnessService offerFreshnessService,
            MasterCanonicalProperties masterCanonicalProperties, VerticalsConfigService verticalsConfigService,
            VariantsProperties variantsProperties, BrandsProperties properties, Ticker ticker, Clock clock, Executor refreshExecutor) {
        this.brandScoreService = brandScoreService;
        this.repository = repository;
        this.editionIndexingService = editionIndexingService;
        this.offerFreshnessService = offerFreshnessService;
        this.masterCanonicalProperties = masterCanonicalProperties;
        this.verticalsConfigService = verticalsConfigService;
        this.variantsProperties = variantsProperties;
        this.clock = clock;
        // A blocking Elasticsearch search must not hold a common pool worker (GOU-3631).
        this.ownExecutor = refreshExecutor == null ? Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "brand-top-products-refresh");
            thread.setDaemon(true);
            return thread;
        }) : null;
        Duration ttl = properties.getScoreCacheTtl();
        Duration refresh = properties.getScoreRefreshInterval();
        Caffeine<Object, Object> builder = Caffeine.newBuilder()
                .ticker(ticker)
                .executor(refreshExecutor == null ? ownExecutor : refreshExecutor)
                .maximumSize(MAX_ENTRIES)
                .expireAfterWrite(ttl);
        if (refresh != null && refresh.isPositive() && refresh.compareTo(ttl) < 0) {
            builder.refreshAfterWrite(refresh);
        }
        this.cache = builder.build(this::load);
    }

    @PreDestroy
    void shutdown() {
        if (ownExecutor != null) {
            ownExecutor.shutdownNow();
        }
    }

    /**
     * Best rated products of a brand in a vertical, from the cache or from a search when it holds none.
     *
     * @param vertical    vertical of the brand page entry
     * @param brandName   canonical brand name
     * @param brandValues raw {@code BRAND} values merged into the brand ({@link BrandScoreService.BrandScore})
     * @param edition     edition of the brand page
     * @return at most {@value #MAX_PRODUCTS} products, best first; empty when none qualifies or the search fails, and
     *         without any search when the edition is not live, since none of its pages is indexable
     */
    public List<BrandTopProductDto> topProducts(VerticalConfig vertical, String brandName,
            Collection<String> brandValues, Edition edition) {
        if (vertical == null || StringUtils.isBlank(brandName) || brandValues == null || brandValues.isEmpty()
                || !editionIndexingService.isLive(edition)) {
            return List.of();
        }
        List<TopProduct> products;
        try {
            CacheKey methodology = brandScoreService.cacheKey(vertical.getId());
            if (methodology == null) {
                return List.of();
            }
            products = cache.get(new Key(methodology, brandName, List.copyOf(brandValues), edition));
        } catch (RuntimeException e) {
            LOGGER.warn("Best rated products of brand {} in vertical {} not read", brandName, vertical.getId(), e);
            return List.of();
        }
        long now = clock.millis();
        return products.stream()
                .filter(product -> product.activeUntil() >= now)
                .limit(MAX_PRODUCTS)
                .map(product -> new BrandTopProductDto(product.name(), product.fullSlug(), product.impactScore()))
                .toList();
    }

    /**
     * Reads the brand's rated products of the vertical, best first and page by page, until {@link #KEPT_PRODUCTS}
     * distinct models may be linked, the products are all read or {@link #MAX_PAGES} pages are. The failure of a page
     * fails the load: a partial list never enters the cache.
     *
     * @param key brand, vertical and edition
     * @return the products to link, best first, at most {@link #KEPT_PRODUCTS}
     */
    private List<TopProduct> load(Key key) {
        String verticalId = key.methodology().verticalId();
        VerticalConfig vertical = verticalsConfigService.getConfigById(verticalId);
        if (vertical == null) {
            return List.of();
        }
        List<FieldValue> values = key.brandValues().stream().map(FieldValue::of).toList();
        Query brand = Query.of(q -> q.terms(t -> t.field(BrandScoreService.BRAND_FIELD).terms(v -> v.value(values))));
        Query rated = brandScoreService.ratedProductsQuery(key.methodology());
        Sort order = Sort.by(Sort.Order.desc(BrandScoreService.SCORE_FIELD))
                .and(Sort.by(ProductRepository.stableSortTieBreak()));
        Query query = Query.of(q -> q.bool(b -> b.filter(rated).filter(brand)));
        Optional<SortOptions> reservedPlaces = ReservedPlaces.sort(repository, vertical);
        List<Product> products = new ArrayList<>();
        List<TopProduct> kept = List.of();
        for (int page = 0; page < MAX_PAGES; page++) {
            NativeQueryBuilder search = new NativeQueryBuilder().withQuery(query);
            reservedPlaces.ifPresent(search::withSort);
            SearchHits<Product> hits = repository.searchVertical(search
                    .withPageable(PageRequest.of(page, PAGE_SIZE, order))
                    .withSourceFilter(ProductRepository.customSourceFilter(null, UNREAD_FIELDS))
                    .build(), verticalId);
            List<Product> read = hits == null ? List.of()
                    : hits.getSearchHits().stream().map(SearchHit::getContent).toList();
            products.addAll(read);
            // Chosen again from every product read: the models counted here are those the page links
            kept = select(products, vertical, key.edition());
            if (kept.size() >= KEPT_PRODUCTS || read.size() < PAGE_SIZE) {
                return kept;
            }
        }
        LOGGER.warn("Best rated products of brand {} in vertical {}: only {} of {} models after {} products, the rest"
                + " is not read", key.brandName(), verticalId, kept.size(), KEPT_PRODUCTS, products.size());
        return kept;
    }

    /**
     * Keeps the products a brand page may link, one per model, best first.
     *
     * @param products rated products of the brand in the vertical, in any order
     * @param vertical their vertical
     * @param edition  edition of the brand page
     * @return at most {@link #KEPT_PRODUCTS} products, in the order of the class description
     */
    List<TopProduct> select(List<Product> products, VerticalConfig vertical, Edition edition) {
        long now = clock.millis();
        Duration maxAge = offerFreshnessService.getMaxAge();
        Set<String> extraEnabled = masterCanonicalProperties == null ? null
                : masterCanonicalProperties.getEnabledVerticals();
        List<Candidate> candidates = new ArrayList<>();
        for (Product product : products) {
            Score score = ProductIndexability.shownImpactScore(product, vertical);
            if (score == null || score.getValue() == null || product.getId() == null) {
                continue;
            }
            long activeUntil = activeUntil(product, edition.market(), now, maxAge);
            if (activeUntil < now || ProductDuplicateGroups.isCanonicalisedDuplicate(product, vertical, extraEnabled)
                    || !editionIndexingService.isIndexable(product, vertical, edition)) {
                continue;
            }
            String fullSlug = ProductCanonicalUrl.fullSlug(product, vertical, edition);
            String name = ProductMappingService.resolvePreferredName(product, edition);
            if (StringUtils.isBlank(fullSlug) || StringUtils.isBlank(name)) {
                continue;
            }
            candidates.add(new Candidate(product, new TopProduct(product.getId(), name, fullSlug, score.getValue(),
                    activeUntil)));
        }
        Comparator<Candidate> byScore = Comparator.comparingDouble((Candidate c) -> c.top().impactScore()).reversed();
        candidates.sort((ReservedPlaces.isActive(vertical)
                ? Comparator.comparing(Candidate::product, ReservedPlaces.FIRST).thenComparing(byScore) : byScore)
                .thenComparingLong(c -> c.top().gtin()));
        boolean variants = VariantLines.isEnabled(vertical, variantsProperties.getEnabledVerticals());
        Set<String> models = new HashSet<>();
        List<TopProduct> kept = new ArrayList<>();
        for (Candidate candidate : candidates) {
            List<String> keys = modelKeys(candidate.product(), variants);
            boolean known = keys.stream().anyMatch(models::contains);
            models.addAll(keys);
            if (!known && kept.size() < KEPT_PRODUCTS) {
                kept.add(candidate.top());
            }
        }
        return List.copyOf(kept);
    }

    /**
     * Keys of the model of a product: its brand and model once normalized, as the Top 5 of the category hubs
     * ({@code frontend/app/utils/_distinct-models.ts}, GOU-4605), its duplicate group and the head of its joined pages
     * ({@code modelGroup}) when it has them, otherwise its own GTIN. In a vertical whose variants are on, a page proven
     * to be its commercial model (ADR 0031) also has the key of that model, whatever its capacity and colour. Two
     * products sharing one key are the same model.
     *
     * @param product  product
     * @param variants whether the variants of its vertical are on
     * @return its model keys, at least one
     */
    static List<String> modelKeys(Product product, boolean variants) {
        List<String> keys = new ArrayList<>(3);
        String brand = normalizedModelPart(product.brand());
        String model = normalizedModelPart(product.model());
        if (brand != null && model != null) {
            keys.add("model:" + brand + "|" + model);
        }
        ProductDuplicateGroup group = ProductDuplicateGroups.activeGroup(product);
        if (group != null) {
            keys.add(StringUtils.isNotBlank(group.getKey()) ? "group:" + group.getKey() : "master:" + group.getMasterId());
        }
        ProductModelGroup joined = product.getModelGroup();
        if (joined != null && Objects.equals(joined.getVertical(), product.getVertical())) {
            if (joined.getLineKey() == null) {
                if (joined.getHeadId() != null) {
                    keys.add("head:" + joined.getHeadId());
                }
            } else if (variants && joined.getConfidence() == Confidence.CERTAIN) {
                keys.add("variants:" + joined.getCandidateKey());
            }
        }
        if (keys.isEmpty()) {
            keys.add("gtin:" + product.getId());
        }
        return keys;
    }

    /**
     * Brand or model in upper case, without accents, spaces or punctuation, so that {@code CORE-X5} and
     * {@code core x5 } match: the rule of {@code normalizeModelPart} ({@code _distinct-models.ts}).
     *
     * @param value brand or model
     * @return the normalized value, {@code null} when nothing is left
     */
    static String normalizedModelPart(String value) {
        if (value == null) {
            return null;
        }
        String key = NOT_ALPHANUMERIC.matcher(MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD))
                .replaceAll("")).replaceAll("").toUpperCase(Locale.ROOT);
        return key.isEmpty() ? null : key;
    }

    /**
     * Instant until which a product keeps an active offer ({@link ProductIndexability#isActiveOffer}) on a market.
     *
     * @return the last instant one of its offers stays active, {@link Long#MIN_VALUE} without active offer
     */
    private static long activeUntil(Product product, Market market, long now, Duration maxAge) {
        AggregatedPrices prices = product.getPrice();
        Collection<AggregatedPrice> offers = prices == null ? null : prices.forMarket(market).getOffers();
        if (offers == null) {
            return Long.MIN_VALUE;
        }
        return offers.stream()
                .filter(offer -> ProductIndexability.isActiveOffer(offer, now, maxAge))
                .mapToLong(offer -> offer.getTimeStamp() + maxAge.toMillis())
                .max()
                .orElse(Long.MIN_VALUE);
    }

    /**
     * @param methodology vertical and methodology of the rated products, as in the brand score cache
     * @param brandName   canonical brand name
     * @param brandValues raw {@code BRAND} values of the brand
     * @param edition     edition of the brand page
     */
    private record Key(CacheKey methodology, String brandName, List<String> brandValues, Edition edition) {
    }

    /**
     * A product the brand page may link.
     *
     * @param gtin        GTIN of the product
     * @param name        name in the edition
     * @param fullSlug    canonical path of its page
     * @param impactScore its ImpactScore
     * @param activeUntil last instant, epoch milliseconds, one of its offers stays active
     */
    record TopProduct(long gtin, String name, String fullSlug, double impactScore, long activeUntil) {
    }

    private record Candidate(Product product, TopProduct top) {
    }
}
