package org.open4goods.nudgerfrontapi.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.apache.commons.lang3.math.NumberUtils;
import org.open4goods.icecat.model.AttributesFeatureGroups;
import org.open4goods.icecat.services.IcecatService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ProductAttributes;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.constants.CacheConstants;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.price.PriceTrend;
import org.open4goods.model.product.BarcodeType;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ExternalIds;
import org.open4goods.model.product.GtinInfo;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.VariantPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductNameResolver;
import org.open4goods.model.product.ProductTexts;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.TwinAttributes;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.PdfInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreBreakdown;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.NudgeToolScore;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.SourceConfidence;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.dto.PageDto;
import org.open4goods.nudgerfrontapi.dto.PageMetaDto;
import org.open4goods.nudgerfrontapi.dto.product.PriceTrendState;
import org.open4goods.nudgerfrontapi.dto.product.ProductAggregatedPriceDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductAttributeDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductAttributeSourceDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductAttributesDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductBaseDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductCardinalityDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductClassifiedAttributeGroupDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDatasourcesDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto.ProductDtoComponent;
import org.open4goods.nudgerfrontapi.dto.product.ProductEprelDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductExternalIdsDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductGtinInfoDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductIdentityDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImageDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImpactScoreStatusDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductIndexedAttributeDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductNamesDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDuplicateGroupDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductGroupDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductVariantDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductVariantLineDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductVariantsDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductGroupVariantDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductLineDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductOffersDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductPdfDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductPriceHistoryDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductPriceHistoryEntryDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductPriceTrendDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductRankingDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductReferenceDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductResourcesDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductScoreDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductScoresDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductSourcedAttributeDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductValueProvenanceDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductTimelineDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductVideoDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchResponseDto;
import org.open4goods.nudgerfrontapi.utils.ImpactScorePosition;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Maps {@link Product} domain entities to DTOs consumed by the frontend API.
 * <p>
 * The service centralises every projection required by the Nuxt application:
 * conditional component
 * inclusion, localisation of textual content and enrichment of affiliation
 * links. By keeping the
 * conversion logic here we ensure controllers stay declarative and consistent.
 * </p>
 */
@Service
public class ProductMappingService {

    private static final Logger logger = LoggerFactory.getLogger(ProductMappingService.class);
    private static final String IMAGES_PATH = "/images/";
    private static final String PDFS_PATH = "/pdfs/";
    private static final String VIDEOS_PATH = "/videos/";
    private static final String ICON_PATH = "/icon/";
    private static final String IMAGE_WEBP_MEDIATYPE = "image/webp";
    private static final String PRODUCT_REFERENCE_CACHE_PREFIX = "product-ref";
    /** Not rated: {@link ImpactScoreConfig#isCurrentMethodology(ImpactScoreConfig, Product)} refuses the product's ImpactScore. */
    private static final String OUTDATED_METHOD = "OUTDATED_METHOD";
    /** Not rated: the product was never assessed. */
    private static final String NOT_SCORED = "NOT_SCORED";

    private final ProductRepository repository;
    private final ApiProperties apiProperties;
    private final VerticalsConfigService verticalsConfigService;
    private final SearchService searchService;
    private final AffiliationService affiliationService;
    private final IcecatService icecatService;
    private final Cache referenceCache;
    private final ProductTimelineService productTimelineService;
    private final ProductSeoMetaService productSeoMetaService;
    private final ProductFactualSummaryService productFactualSummaryService;
    private final ProductDuplicateGroupService productDuplicateGroupService;
    private final OfferFreshnessService offerFreshnessService;
    private final AmazonSearchLinkService amazonSearchLinkService;
    private final DatasourceAttributionService datasourceAttributionService;
    private final MerchantDomainsService merchantDomainsService;
    private final BrandPageService brandPageService;
    private final EditionIndexingService editionIndexingService;
    private final SameProductViewService sameProductViewService;
    private final ProductNearModelService productNearModelService;
    private final ProductVariantsService productVariantsService;

    public ProductMappingService(ProductRepository repository,
            ApiProperties apiProperties,
            VerticalsConfigService verticalsConfigService,
            SearchService searchService,
            AffiliationService affiliationService,
            IcecatService icecatService,
            CacheManager cacheManager,
            ProductTimelineService productTimelineService,
            ProductSeoMetaService productSeoMetaService,
            OfferFreshnessService offerFreshnessService,
            AmazonSearchLinkService amazonSearchLinkService,
            DatasourceAttributionService datasourceAttributionService,
            ProductFactualSummaryService productFactualSummaryService,
            ProductDuplicateGroupService productDuplicateGroupService,
            MerchantDomainsService merchantDomainsService,
            BrandPageService brandPageService,
            EditionIndexingService editionIndexingService,
            SameProductViewService sameProductViewService,
            ProductNearModelService productNearModelService,
            ProductVariantsService productVariantsService) {
        this.repository = repository;
        this.apiProperties = apiProperties;
        this.verticalsConfigService = verticalsConfigService;
        this.searchService = searchService;
        this.affiliationService = affiliationService;
        this.icecatService = icecatService;
        this.referenceCache = cacheManager.getCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);
        this.productTimelineService = productTimelineService;
        this.productSeoMetaService = productSeoMetaService;
        this.productFactualSummaryService = productFactualSummaryService;
        this.productDuplicateGroupService = productDuplicateGroupService;
        this.offerFreshnessService = offerFreshnessService;
        this.amazonSearchLinkService = amazonSearchLinkService;
        this.datasourceAttributionService = datasourceAttributionService;
        this.merchantDomainsService = merchantDomainsService;
        this.brandPageService = brandPageService;
        this.editionIndexingService = editionIndexingService;
        this.sameProductViewService = sameProductViewService;
        this.productNearModelService = productNearModelService;
        this.productVariantsService = productVariantsService;
        if (this.referenceCache == null) {
            logger.warn("Cache {} is not configured; product reference caching disabled.",
                    CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);
        }
    }

    /**
     * Retrieve a product from the repository and project it to the frontend DTO.
     *
     * @param gtin           GTIN identifier used to lookup the product
     * @param includes       optional set of DTO components to include
     * @param edition edition of the site, {@code null} for the default one
     * @return populated DTO ready to be serialised
     * @throws ResourceNotFoundException when the product does not exist
     */
    public ProductDto getProduct(long gtin, Set<String> includes, Edition edition)
            throws ResourceNotFoundException {
        return getProduct(gtin, includes, edition, false);
    }

    /**
     * {@link #getProduct(long, Set, Edition)}, with the joined view of the same product (ADR 0027, GOU-5504).
     *
     * @param joinedOffers whether to add the offers of the other joined pages, in a vertical whose joined view is on,
     *                     and the near model of a page left separate, in a vertical that enables it (GOU-5753)
     */
    public ProductDto getProduct(long gtin, Set<String> includes, Edition edition, boolean joinedOffers)
            throws ResourceNotFoundException {
        Product product = repository.getByIdWithoutEmbedding(gtin);
        return mapProduct(product, includes, Edition.orDefault(edition), true, joinedOffers);
    }

    /**
     * The calculation file of the ImpactScore of a product, in methodology version 3 (GOU-5825): its values, the
     * scale and the weight of each criterion, and the rule.
     *
     * @param gtin    GTIN of the product
     * @param edition edition of the site, {@code null} for the default one
     * @return the file
     * @throws ResourceNotFoundException when the product does not exist, and when its stored score has no detail: not
     *                                   rated, before version 3, or a score the engine does not explain
     *                                   ({@link ImpactScoreV3Mapping#stored})
     */
    public ImpactScoreCalculationDto getImpactScoreCalculation(long gtin, Edition edition)
            throws ResourceNotFoundException {
        Product product = repository.getByIdWithoutEmbedding(gtin);
        VerticalConfig vertical = methodologyVertical(product, resolveVerticalConfig(product.getVertical()));
        ImpactScoreConfig config = vertical == null ? null : vertical.getImpactScoreConfig();
        ImpactScoreBreakdown stored = ImpactScoreV3Mapping.stored(product, config).orElseThrow(
                () -> new ResourceNotFoundException("Product '" + gtin + "' has no ImpactScore calculation"));
        return ImpactScoreV3Mapping.calculation(product, vertical, stored, Edition.orDefault(edition));
    }

    /**
     * Map the product domain model to the DTO expected by the frontend while
     * applying localisation rules.
     *
     * @param product        product retrieved from the repository
     * @param includes       requested components (defaults to all when
     *                       {@code null})
     * @param edition edition of the site
     * @return DTO representing the product or {@code null} when no vertical
     *         configuration matches
     */
    public ProductDto mapProduct(Product product, Set<String> includes, Edition edition,
            boolean resolveProductReferences) {
        return mapProduct(product, includes, edition, resolveProductReferences, false);
    }

    /**
     * {@link #mapProduct(Product, Set, Edition, boolean)}, with the joined view of the same product (GOU-5504).
     *
     * @param joinedOffers whether to add the offers of the other joined pages, in a vertical whose joined view is on
     */
    public ProductDto mapProduct(Product product, Set<String> includes, Edition edition,
            boolean resolveProductReferences, boolean joinedOffers) {
        return mapProduct(product, includes, edition, resolveProductReferences, joinedOffers, false, null);
    }

    /**
     * {@link #mapProduct(Product, Set, Edition, boolean)} for an entry of a list with one entry per line (ADR 0031,
     * GOU-5763): the offers also hold the line that the product heads, and its names leave the colour out, even without
     * offer of the line on the market of the edition.
     *
     * @param product  line head, or page alone on its line
     * @param includes requested components
     * @param edition  edition of the site
     * @param bucket   {@link ProductCondition#NEW} or {@link ProductCondition#OCCASION} when the filters of the list
     *                 ask for one, {@code null} for both
     * @return the product
     */
    public ProductDto mapLine(Product product, Set<String> includes, Edition edition, ProductCondition bucket) {
        return mapProduct(product, includes, edition, false, false, true, productVariantsService.card(product,
                resolveVerticalConfig(product.getVertical()), edition, bucket));
    }

    private ProductDto mapProduct(Product product, Set<String> includes, Edition edition,
            boolean resolveProductReferences, boolean joinedOffers, boolean lineEntry, ProductLineDto line) {
        // The page of a variant shows the offers its price counts, those of its joined pages (ADR 0031), and so does its
        // entry in a search with a text; the entry of a line has them in its summary and never asks for them
        boolean joined = joinedOffers && sameProductViewService.joinsDuplicates(product.getVertical());

    	io.micrometer.core.instrument.Timer.Sample sample = io.micrometer.core.instrument.Timer.start(io.micrometer.core.instrument.Metrics.globalRegistry);

        VerticalConfig vConfig = resolveVerticalConfig(product.getVertical());
        EnumSet<ProductDtoComponent> components = resolveComponents(includes);

        ProductBaseDto base = components.contains(ProductDtoComponent.base)
                // Its own flag, not the one of the joined view; the lists never read the other page
                ? mapBase(product, vConfig, edition, joinedOffers && resolveProductReferences
                        && sameProductViewService.isNearModelEnabled(product.getVertical()),
                        joinedOffers && resolveProductReferences)
                : null;
        ProductIdentityDto identity = components.contains(ProductDtoComponent.identity)
                ? mapIdentity(product, edition)
                : null;
        ProductNamesDto names = components.contains(ProductDtoComponent.names)
                ? mapNames(product, edition, vConfig, joined, lineEntry)
                : null;
        ProductAttributesDto attributes = components.contains(ProductDtoComponent.attributes)
                // Only the page of a product resolves its references: the lists never carry the values of the twins
                ? mapAttributes(product, vConfig, edition, joined && resolveProductReferences)
                : null;
        ProductResourcesDto resources = components.contains(ProductDtoComponent.resources) ? mapResources(product)
                : null;
        ProductDatasourcesDto datasources = components.contains(ProductDtoComponent.datasources)
                ? mapDatasources(product, edition, attributes == null ? null : attributes.twinAttributes())
                : null;
        Map<Long, ProductReferenceDto> referencedProducts = components.contains(ProductDtoComponent.scores)
                && resolveProductReferences
                        ? resolveReferencedProducts(product, edition, vConfig)
                        : Collections.emptyMap();
        ProductScoresDto scores = components.contains(ProductDtoComponent.scores)
                // Only the page of a product details its ImpactScore (GOU-5825): a list is not loaded for it
                ? mapScores(product, edition, vConfig, referencedProducts, resolveProductReferences)
                : null;
        ProductEprelDto eprel = components.contains(ProductDtoComponent.eprel)
                ? mapEprel(product)
                : null;
        ProductOffersDto offers = components.contains(ProductDtoComponent.offers)
                ? mapOffers(product, edition, joined, line)
                : null;
        ProductTimelineDto timeline = components.contains(ProductDtoComponent.timeline)
                ? productTimelineService.mapTimeline(product, edition.market(), vConfig)
                : null;

        // Slug and canonical path follow the single rule shared with the sitemap
        // generation (GOU-1366): they only depend on the edition.
        String slug = ProductCanonicalUrl.slug(product, edition);
        String fullSlug = ProductCanonicalUrl.fullSlug(product, vConfig, edition);

        ProductDto dto = new ProductDto(
                product.getId(),
                slug,
                fullSlug,
                base,
                identity,
                names,
                attributes,
                resources,
                datasources,
                scores,
                eprel,
                offers,
                timeline);

        sample.stop(io.micrometer.core.instrument.Timer.builder("product.mapping")
        		.tag("vertical", product.getVertical() != null ? product.getVertical() : "unknown")
        		.register(io.micrometer.core.instrument.Metrics.globalRegistry));

        return dto;
    }

    /**
     * Resolve the products referenced by score extremes or rankings and project
     * them to lightweight DTOs.
     */
    private Map<Long, ProductReferenceDto> resolveReferencedProducts(Product product, Edition edition, VerticalConfig vConf) {
        Set<Long> referencedIds = collectReferencedProductIds(product);
        if (referencedIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return fetchProductReferences(referencedIds, edition, vConf);
    }

    /**
     * Collect all product identifiers referenced by score extremes or rankings.
     */
    private Set<Long> collectReferencedProductIds(Product product) {
        if (product == null) {
            return Collections.emptySet();
        }
        Set<Long> ids = new LinkedHashSet<>();
        Score ecoscore = product.ecoscore();
        if (ecoscore != null) {
            collectScoreReferences(ids, List.of(ecoscore));
        }
        EcoScoreRanking ranking = product.getRanking();
        if (ranking != null) {
            if (ranking.getGlobalBest() != null) {
                ids.add(ranking.getGlobalBest());
            }
            if (ranking.getGlobalBetter() != null) {
                ids.add(ranking.getGlobalBetter());
            }
        }
        return ids;
    }

    /**
     * Append score extreme identifiers to the provided set.
     */
    private void collectScoreReferences(Set<Long> ids, Collection<Score> scores) {
        if (ids == null || scores == null) {
            return;
        }
        for (Score score : scores) {
            if (score == null) {
                continue;
            }
            if (score.getLowestScoreId() != null) {
                ids.add(score.getLowestScoreId());
            }
            if (score.getHighestScoreId() != null) {
                ids.add(score.getHighestScoreId());
            }
        }
    }

    /**
     * Retrieve product references from the cache or repository.
     */
    private Map<Long, ProductReferenceDto> fetchProductReferences(Set<Long> ids, Edition edition, VerticalConfig vConf) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, ProductReferenceDto> resolved = new LinkedHashMap<>();
        List<Long> missing = new ArrayList<>();
        for (Long id : ids) {
            if (id == null) {
                continue;
            }
            ProductReferenceDto cached = getCachedProductReference(id, edition);
            if (cached != null) {
                resolved.put(id, cached);
            } else {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            try {
                Map<String, Product> fetched = repository.multiGetByIdWithoutEmbedding(missing);
                for (Long id : missing) {
                    Product referencedProduct = fetched.get(String.valueOf(id));
                    if (referencedProduct != null) {
                        ProductReferenceDto referenceDto = mapProductReference(referencedProduct, edition, vConf);
                        resolved.put(id, referenceDto);
                        cacheProductReference(id, edition, referenceDto);
                    }
                }
            } catch (ResourceNotFoundException ex) {
                logger.warn("Unable to resolve referenced products {}: {}", missing, ex.getMessage());
            }
        }
        return resolved;
    }

    /**
     * Project a referenced product to the lightweight DTO used by rankings and
     * extremes.
     */
    private ProductReferenceDto mapProductReference(Product referencedProduct, Edition edition, VerticalConfig vConf) {
        if (referencedProduct == null) {
            return null;
        }
        String preferredName = resolvePreferredName(referencedProduct, edition);
        String fullSlug = ProductCanonicalUrl.fullSlug(referencedProduct,
                resolveVerticalConfig(referencedProduct.getVertical()), edition);

        ProductScoresDto scores = null;
        if (referencedProduct.getScores().size() > 0) {
            scores = mapScores(referencedProduct, edition, vConf, null, false);
        }

        return new ProductReferenceDto(
                referencedProduct.getId(),
                fullSlug,
                preferredName,
                referencedProduct.brand(),
                referencedProduct.model(),
                scores);
    }

    /**
     * Retrieve a product reference from the cache when available.
     */
    private ProductReferenceDto getCachedProductReference(Long id, Edition edition) {
        if (referenceCache == null || id == null) {
            return null;
        }
        Cache.ValueWrapper wrapper = referenceCache.get(referenceCacheKey(id, edition));
        if (wrapper == null) {
            return null;
        }
        Object value = wrapper.get();
        if (value instanceof ProductReferenceDto referenceDto) {
            return referenceDto;
        }
        return null;
    }

    /**
     * Store a freshly resolved product reference in the cache.
     */
    private void cacheProductReference(Long id, Edition edition,
            ProductReferenceDto referenceDto) {
        if (referenceCache == null || id == null || referenceDto == null) {
            return;
        }
        referenceCache.put(referenceCacheKey(id, edition), referenceDto);
    }

    /**
     * Build the cache key used to store referenced products.
     */
    private String referenceCacheKey(Long id, Edition edition) {
        return PRODUCT_REFERENCE_CACHE_PREFIX + ':' + id + ':' + edition.tag();
    }

    /**
     * Translate the user provided includes into the enum set used internally.
     *
     * @param includes includes provided by the caller
     * @return resolved set of components, defaults to all when empty or
     *         {@code null}
     */
    private EnumSet<ProductDtoComponent> resolveComponents(Set<String> includes) {
        if (includes == null || includes.isEmpty()) {
            return EnumSet.allOf(ProductDtoComponent.class);
        }
        EnumSet<ProductDtoComponent> resolved = EnumSet.noneOf(ProductDtoComponent.class);
        for (String include : includes) {
            if (include == null || include.isBlank()) {
                continue;
            }
            try {
                resolved.add(ProductDtoComponent.valueOf(include.trim()));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Unknown component requested: " + include, ex);
            }
        }
        return resolved.isEmpty() ? EnumSet.allOf(ProductDtoComponent.class) : resolved;
    }

    /**
     * Map immutable product fields describing core metadata (creation timestamps,
     * vertical etc.).
     *
     * @param nearModels whether the caller asks for the near model of the page, in a vertical where it is on
     * @param productPage whether the caller is the page of the product, the only one that reads its variants
     */
    private ProductBaseDto mapBase(Product product, VerticalConfig vConfig, Edition edition,
            boolean nearModels, boolean productPage) {
        ProductDuplicateGroupDto duplicateGroup = productDuplicateGroupService.map(product, vConfig, edition);
        VerticalConfig methodologyVertical = methodologyVertical(product, vConfig);
        Score ecoscore = currentEcoscore(product, methodologyVertical);
        ProductVariantsService.PageVariants variants = productPage
                ? productVariantsService.page(product, vConfig, edition)
                : null;
        String preferredName = resolvePreferredName(product, edition);
        return new ProductBaseDto(
                product.getId(),
                product.getCreationDate(),
                product.getLastChange(),
                product.getVertical(),
                mapExternalIds(product.getExternalIds()),
                product.getGoogleTaxonomyId(),
                product.isExcluded(),
                product.getExcludedCauses() == null ? Collections.emptySet()
                        : new LinkedHashSet<>(product.getExcludedCauses()),
                mapGtinInfo(product.getGtinInfos(), edition),
                resolveCoverImageUrl(product.getCoverImagePath()),
                preferredName,
                ecoscore == null ? null : ecoscore.getValue(),
                editionIndexingService.isIndexable(product, vConfig, edition),
                editionIndexingService.productAlternates(product, vConfig, edition),
                nearModels ? withProvenGtins(duplicateGroup, product) : duplicateGroup,
                nearModels ? productNearModelService.map(product, vConfig, edition) : null,
                variants == null ? null : mapProductGroup(variants.group()),
                variants == null ? null : mapVariants(variants.model()));
    }

    /** The swatches and the grid of a page (GOU-5764), {@code null} without any. */
    private static ProductVariantsDto mapVariants(ProductVariantsService.Model model) {
        return model == null ? null
                : new ProductVariantsDto(model.count(), model.linesOnly(), model.lines().stream()
                        .map(line -> new ProductVariantLineDto(line.storage(), line.memory(), line.variants().stream()
                                .map(ProductMappingService::mapVariant).toList()))
                        .toList());
    }

    private static ProductVariantDto mapVariant(ProductVariantsService.ModelVariant shown) {
        ProductVariantsService.Variant variant = shown.variant();
        VariantPrices prices = variant.prices();
        return new ProductVariantDto(variant.gtin(), variant.url(), shown.color(), shown.shade(),
                shown.colorLabel(),
                prices == null || prices.newPrice() == null ? null : prices.newPrice().price(),
                prices == null || prices.usedPrice() == null ? null : prices.usedPrice().price(), variant.current());
    }

    /** The Google product group of the line of a page (GOU-5765), {@code null} without any. */
    private static ProductGroupDto mapProductGroup(ProductVariantsService.Group group) {
        if (group == null) {
            return null;
        }
        return new ProductGroupDto(group.id(), group.name(), group.storage(), group.memory(),
                group.variants().stream().map(variant -> new ProductGroupVariantDto(variant.gtin(), variant.url(),
                        variant.color(), variant.shade(), variant.current())).toList());
    }

    /**
     * Keeps, among the other GTINs of the group, those that the batch joined with this page: another candidate may be
     * the different model that one of the two pages links. The master page and the canonical path stay.
     *
     * <p>The group is kept as it is while the batch has stored no verdict on the page, or a stale one, of another
     * vertical. {@link ProductNearModelService} ignores the same verdicts, so such a page links no near model.</p>
     */
    private static ProductDuplicateGroupDto withProvenGtins(ProductDuplicateGroupDto group, Product product) {
        ProductModelGroup proof = product.getModelGroup();
        if (group == null || proof == null || proof.getGtins() == null
                || !Objects.equals(proof.getVertical(), product.getVertical())) {
            return group;
        }
        return new ProductDuplicateGroupDto(group.master(), group.masterGtin(), group.masterFullSlug(),
                group.alternativeGtins().stream().filter(proof.getGtins()::contains).toList());
    }

    /**
     * Map identity information such as alternate brand/model names, and the slug of the brand page when
     * {@link BrandPageService#servedSlug(String)} serves it (GOU-4661).
     *
     * @param product product being mapped
     * @param edition edition of the site
     * @return mapped identity dto
     */
    private ProductIdentityDto mapIdentity(Product product, Edition edition) {
        Map<String, String> akaBrandsByDatasource = product.getAkaBrands() == null
                ? Collections.emptyMap()
                : new LinkedHashMap<>(product.getAkaBrands());
        Set<String> akaBrands = product.akaBrands() == null
                ? Collections.emptySet()
                : new LinkedHashSet<>(product.akaBrands());
        Set<String> akaModels = product.getAkaModels() == null
                ? Collections.emptySet()
                : new LinkedHashSet<>(product.getAkaModels());

        String brand = product.brand();
        return new ProductIdentityDto(
                brand,
                brandPageService.servedSlug(brand).orElse(null),
                product.model(),
                resolvePreferredName(product, edition),
                safeCall(product::randomModel),
                safeCall(product::shortestModel),
                akaModels,
                akaBrandsByDatasource,
                akaBrands);
    }

    /**
     * Map the localised names and SEO metadata associated with the product.
     * <p>
     * {@code metaTitle} and {@code metaDescription} are computed by
     * {@link ProductSeoMetaService}, the single source of truth for product SEO
     * metadata; the stored meta description is only a fallback. The page title
     * (H1) drops the manufacturer reference appended to some models. When the model is only a regulatory
     * number (Apple {@code A3094}, GOU-3003) or, in the verticals of {@code front.commercial-name.enabled-verticals},
     * a technical reference ({@code SAMSUNG SM-A175F/DSB}, GOU-3016), the display name, card name and page title take
     * the commercial label of {@link ProductSeoMetaService#commercialLabel}; the page title keeps the reference after it
     * for the brands of {@code front.commercial-name.reference-suffix-brands} ({@link ProductSeoMetaService#pageTitleLabel},
     * GOU-3792). The page title and meta title of a colour variant sharing its title end with its colour
     * ({@link ProductSeoMetaService#withColorSuffix}, GOU-4033). {@code factualSummary} is built by
     * {@link ProductFactualSummaryService} when the vertical flag is on (GOU-2802).
     * </p>
     *
     * @param product        product being mapped
     * @param edition edition of the site
     * @param vConfig        resolved vertical configuration
     * @param joined         whether the page also shows the offers of its twins
     * @param line           whether the product stands for its line in a list
     * @return localised names or {@code null} when the product has no names
     */
    private ProductNamesDto mapNames(Product product, Edition edition, VerticalConfig vConfig, boolean joined,
            boolean line) {
        if (product.getNames() == null) {
            return null;
        }
        String seoName = resolveProductSeoName(product, edition);
        String metaDescription = productSeoMetaService.buildMetaDescription(product, seoName, vConfig, edition,
                joined);
        // A model that does not name the product (APPLE A3094, SAMSUNG SM-A175F/DSB) gives way to the commercial name
        String lineLabel = line ? productSeoMetaService.lineLabel(product, edition) : null;
        String commercialLabel = lineLabel != null ? lineLabel
                : productSeoMetaService.commercialLabel(product, seoName, vConfig, edition);
        String pageTitleLabel = commercialLabel == null ? null
                : productSeoMetaService.pageTitleLabel(product, seoName, vConfig, edition);
        return new ProductNamesDto(
                commercialLabel != null ? commercialLabel : resolveDisplayName(product, edition),
                commercialLabel != null ? commercialLabel
                        : safeCanonicalName(product, edition, edition.localise(product.getNames().getCardName())),
                pageTitleLabel != null ? pageTitleLabel
                        : productSeoMetaService.withColorSuffix(product, vConfig, edition,
                                productSeoMetaService.stripManufacturerReference(
                                        safeCanonicalName(product, edition, edition.localise(product.getNames().getPageTitle())),
                                        product)),
                safeCanonicalName(product, edition, edition.localise(product.getNames().getSeoName())),
                productSeoMetaService.buildMetaTitle(product, seoName, vConfig, edition),
                metaDescription != null ? metaDescription
                        : edition.localise(product.getNames().getMetaDescription()),
                edition.localise(product.getNames().getProductMetaOpenGraphTitle()),
                edition.localise(product.getNames().getProductMetaOpenGraphDescription()),
                productFactualSummaryService.build(product, vConfig, edition, joined));
    }

    /**
     * Resolve the display name. A product without vertical whose name falls back to brand and model (or the GTIN)
     * takes the name of its best offer instead, cleaned and truncated; otherwise the name is unchanged. Only the French
     * editions do so: the offer names of the catalogue are in French.
     */
    private String resolveDisplayName(Product product, Edition edition) {
        String name = safeCanonicalName(product, edition, edition.localise(product.getNames().getDisplayName()));
        if (!edition.isInCatalogueLanguage() || StringUtils.hasText(product.getVertical())) {
            return name;
        }
        String fallback = (product.brand() == null ? "" : product.brand().trim()) + " "
                + (product.model() == null ? "" : product.model().trim());
        String normalizedName = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        boolean properName = StringUtils.hasText(normalizedName)
                && !normalizedName.equalsIgnoreCase(fallback.trim().replaceAll("\\s+", " "))
                && !normalizedName.equals(String.valueOf(product.getId()));
        if (properName) {
            return name;
        }
        String offerName = cleanOfferName(bestOfferName(product, edition));
        return offerName != null ? offerName : name;
    }

    /** @return the best offer name in the language of the edition: a market can have offers in another one (GOU-5237) */
    private String bestOfferName(Product product, Edition edition) {
        AggregatedPrices prices = product.getPrice() == null ? null : product.getPrice().forMarket(edition.market());
        if (prices != null) {
            AggregatedPrice best = prices.getMinPrice();
            if (best != null && StringUtils.hasText(offerName(best, edition))) {
                return best.getOfferName();
            }
            if (prices.getOffers() != null) {
                String named = prices.getOffers().stream()
                        .filter(o -> o != null && StringUtils.hasText(offerName(o, edition)))
                        .min(Comparator.comparing((AggregatedPrice o) -> o.getPrice() == null ? Double.MAX_VALUE : o.getPrice()))
                        .map(AggregatedPrice::getOfferName).orElse(null);
                if (named != null) {
                    return named;
                }
            }
        }
        return product.getOfferNames() == null ? null : product.getOfferNames().stream()
                .filter(StringUtils::hasText).max(Comparator.comparingInt(String::length)).orElse(null);
    }

    /**
     * @return the name of an offer, {@code null} when its feed is in another language than the edition. An offer without
     *         language is in the main language of its market
     */
    private static String offerName(AggregatedPrice offer, Edition edition) {
        boolean otherLanguage = offer.getLanguage() != null && !offer.getLanguage().equals(edition.language());
        return otherLanguage ? null : offer.getOfferName();
    }

    private static final int MAX_DISPLAY_NAME_LENGTH = 120;

    private String cleanOfferName(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String cleaned = raw.replace("\"\"", "\"").replaceAll("\\s+", " ").trim();
        if (cleaned.length() > MAX_DISPLAY_NAME_LENGTH) {
            int cut = cleaned.lastIndexOf(' ', MAX_DISPLAY_NAME_LENGTH - 1);
            cleaned = cleaned.substring(0, cut > MAX_DISPLAY_NAME_LENGTH / 2 ? cut : MAX_DISPLAY_NAME_LENGTH - 1).trim() + "…";
        }
        return StringUtils.hasText(cleaned) ? cleaned : null;
    }

    /**
     * Resolve the most SEO-friendly product name from localized product texts.
     *
     * @param product product being mapped
     * @param edition edition of the site
     * @return localized SEO name or fallback display name
     */
    private String resolveProductSeoName(Product product, Edition edition) {
        ProductTexts names = product == null ? null : product.getNames();
        if (names == null) {
            return null;
        }

        String resolved = safeCanonicalName(product, edition, edition.localise(names.getSeoName()));
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        resolved = safeCanonicalName(product, edition, edition.localise(names.getPageTitle()));
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        return safeCanonicalName(product, edition, resolvePreferredName(names, edition));
    }

    /**
     * Resolve a safe displayable product name, filtering unresolved templates
     * and generic vertical labels.
     *
     * @param product product identity used by the resolver
     * @param edition edition of the site
     * @param candidate candidate name
     * @return safe candidate or resolver fallback
     */
    private String safeCanonicalName(Product product, Edition edition, String candidate) {
        if (ProductNameResolver.isSafeProductName(candidate, product)) {
            return candidate;
        }
        return neutralName(product, edition);
    }

    /**
     * Name of a product without text in the edition. The merchants of the catalogue write the offer names in French: only
     * the French editions fall back to them.
     */
    private static String neutralName(Product product, Edition edition) {
        return edition.isInCatalogueLanguage() ? ProductNameResolver.resolve(product, null)
                : ProductNameResolver.resolveWithoutOffers(product);
    }

    /**
     * Name of the product in the edition, else its brand and model, which belong to no language.
     *
     * @param product product to resolve
     * @param edition edition of the site
     * @return resolved name, or {@code null} when none exists; also the link text of a brand page
     *         ({@link BrandTopProductsService})
     */
    static String resolvePreferredName(Product product, Edition edition) {
        if (product == null) {
            return null;
        }

        ProductTexts names = product.getNames();
        String resolved = resolvePreferredName(names, edition);
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        return neutralName(product, edition);
    }

    /**
     * Resolve the preferred localized name from the product names block.
     *
     * @param names product names container
     * @param edition edition of the site
     * @return resolved name or {@code null} when not available
     */
    private static String resolvePreferredName(ProductTexts names, Edition edition) {
        if (names == null) {
            return null;
        }

        String resolved = edition.localise(names.getDisplayName());
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        resolved = edition.localise(names.getCardName());
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        resolved = edition.localise(names.getPageTitle());
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        resolved = edition.localise(names.getSeoName());
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        return null;
    }

    /**
     * Map the detailed attributes block including indexed and referential values.
     *
     * @param withTwins whether to add the values of the twins for the attributes the page lacks
     */
    private ProductAttributesDto mapAttributes(Product product, VerticalConfig vConfig, Edition edition,
            boolean withTwins) {
        ProductAttributes attributes = product.getAttributes();
        List<ProductClassifiedAttributeGroupDto> classifiedAttributes = mapClassifiedAttributes(product, vConfig,
                edition);
        Set<String> excluded = resolveExcludedAttributes(vConfig);
        Map<String, ProductIndexedAttributeDto> twinAttributes = withTwins
                ? mapTwinAttributes(product, excluded, vConfig, edition) : null;
        if (attributes == null) {
            return new ProductAttributesDto(Collections.emptyMap(), Collections.emptyMap(), classifiedAttributes,
                    Collections.emptyMap(), twinAttributes);
        }
        Map<String, ProductIndexedAttributeDto> indexed;
        if (attributes.getIndexed() == null) {
            indexed = Collections.emptyMap();
        } else {
            indexed = new LinkedHashMap<>();
            attributes.getIndexed().forEach((key, value) -> {
                if (!excluded.contains(key)) {
                    ProductIndexedAttributeDto attribute = mapIndexedAttribute(value, vConfig, edition, null);
                    if (ProductFactualSummaryService.USAGE_COST_ATTRIBUTE.equals(key)) {
                        attribute = atMarketPrice(attribute, vConfig, edition);
                    }
                    if (attribute != null || value == null) {
                        indexed.put(key, attribute);
                    }
                }
            });
        }
        Map<String, String> referential;
        if (attributes.getReferentielAttributes() == null) {
            referential = Collections.emptyMap();
        } else {
            referential = new LinkedHashMap<>();
            attributes.getReferentielAttributes().forEach((key, value) -> referential.put(key.toString(), value));
        }

        Map<String, ProductAttributeDto> allAttributes;
        if (attributes.getAll() == null) {
            allAttributes = Collections.emptyMap();
        } else {
            allAttributes = new LinkedHashMap<>();
            attributes.getAll().forEach((key, value) -> {
                if (!excluded.contains(key)) {
                    allAttributes.put(key, mapProductAttribute(value));
                }
            });
        }

        return new ProductAttributesDto(referential, indexed, classifiedAttributes, allAttributes, twinAttributes);
    }

    /**
     * Values of the twins for the attributes the page lacks (ADR 0027, section 5), apart from the indexed ones: the
     * structured data, the scores and the comparisons read the values of the page only.
     *
     * @return the values by attribute key, {@code null} without any
     */
    private Map<String, ProductIndexedAttributeDto> mapTwinAttributes(Product product, Set<String> excluded,
            VerticalConfig vConfig, Edition edition) {
        Map<String, ProductIndexedAttributeDto> mapped = new LinkedHashMap<>();
        TwinAttributes.shown(product).forEach((key, twin) -> {
            if (excluded.contains(key)) {
                return;
            }
            IndexedAttribute attribute = new IndexedAttribute();
            attribute.setName(key);
            attribute.setValue(twin.value());
            attribute.setNumericValue(twin.numericValue());
            attribute.setProvenance(twin.provenance());
            if (twin.provenance() != null) {
                SourcedAttribute source = new SourcedAttribute();
                source.setDataSourcename(twin.provenance().datasource());
                source.setValue(twin.value());
                source.setName(twin.provenance().path());
                source.setIcecatTaxonomyId(twin.provenance().icecatFeatureId());
                attribute.setSource(Set.of(source));
            }
            mapped.put(key, mapIndexedAttribute(attribute, vConfig, edition, twin.gtin()));
        });
        return mapped.isEmpty() ? null : mapped;
    }

    /**
     * Attribute keys excluded by the applicable configuration (the vertical one, or the default one for a product
     * outside any vertical). Exact key match: stale indexed documents must not leak excluded attributes.
     */
    private Set<String> resolveExcludedAttributes(VerticalConfig vConfig) {
        VerticalConfig config = vConfig != null ? vConfig : verticalsConfigService.getDefaultConfig();
        if (config == null || config.getAttributesConfig() == null
                || config.getAttributesConfig().getExclusions() == null) {
            return Collections.emptySet();
        }
        return config.getAttributesConfig().getExclusions();
    }

    private List<ProductClassifiedAttributeGroupDto> mapClassifiedAttributes(Product product, VerticalConfig vConfig,
            Edition edition) {
        if (product == null || product.getAttributes() == null || vConfig == null) {
            return Collections.emptyList();
        }
        List<AttributesFeatureGroups> groups = icecatService.features(vConfig, edition.language(),
                product);
        if (groups == null || groups.isEmpty()) {
            return Collections.emptyList();
        }
        return groups.stream()
                .map(group -> {
                    var features = group.features();
                    var unFeatures = group.unFeatures();

                    // Assuming Attribute has proper equals/hashCode
                    var excluded = new java.util.HashSet<>();
                    excluded.addAll(features);
                    excluded.addAll(unFeatures);

                    var filteredAttributes = group.getAttributes().stream()
                            .filter(a -> !excluded.contains(a))
                            .collect(java.util.stream.Collectors.toList());

                    return new ProductClassifiedAttributeGroupDto(
                            edition.localise(group.getFeatureGroup().getName()),
                            mapAttributeList(filteredAttributes),
                            mapAttributeList(features),
                            mapAttributeList(unFeatures));
                })
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
    }

    private List<ProductAttributeDto> mapAttributeList(List<ProductAttribute> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return Collections.emptyList();
        }
        return attributes.stream()
                .map(this::mapProductAttribute)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * Map images, videos and documents attached to the product.
     */
    private ProductResourcesDto mapResources(Product product) {
        List<ProductImageDto> images = product.images() == null
                ? Collections.emptyList()
                : product.images().stream()
                        .map(this::mapImage)
                        .filter(Objects::nonNull)
                        .toList();
        List<ProductVideoDto> videos = product.videos() == null
                ? Collections.emptyList()
                : product.videos().stream()
                        .map(this::mapVideo)
                        .filter(Objects::nonNull)
                        .toList();
        List<ProductPdfDto> pdfs = product.pdfs() == null
                ? Collections.emptyList()
                : product.pdfs().stream()
                        .map(this::mapPdf)
                        .filter(Objects::nonNull)
                        .toList();

        return new ProductResourcesDto(images, videos, pdfs, resolveCoverImageUrl(product.getCoverImagePath()),
                product.externalCover());
    }

    /**
     * Map datasource statistics associated with the product, and describe its sources (portal URL, licence and
     * attribution, GOU-2302). The sources are the keys of {@code datasourceCodes} without the technical completion
     * keys, read here rather than from {@code Product.sources}, which is only written on full indexation, plus the
     * keys of {@code sourceAttributions}, whose record link and dates they carry (GOU-3302).
     *
     * @param twinAttributes values of the twins shown on the page, may be {@code null}: their sources are credited too,
     *                       without a record, which would be the one of another page (GOU-5506)
     */
    private ProductDatasourcesDto mapDatasources(Product product, Edition edition,
            Map<String, ProductIndexedAttributeDto> twinAttributes) {
        Map<String, Long> datasourceCodes = new LinkedHashMap<>();
        if (product.getDatasourceCodes() != null) {
            product.getDatasourceCodes().forEach((name, code) -> {
                if (!Product.TECHNICAL_DATASOURCE_CODES.contains(name)) {
                    datasourceCodes.put(name, code);
                }
            });
        }

        // A source attributed by the reference projection is listed even if it left no datasource code (GOU-3302).
        Set<String> sourceNames = new LinkedHashSet<>(datasourceCodes.keySet());
        if (product.getSourceAttributions() != null) {
            product.getSourceAttributions().keySet().stream()
                    .filter(name -> !Product.TECHNICAL_DATASOURCE_CODES.contains(name))
                    .forEach(sourceNames::add);
        }
        if (twinAttributes != null) {
            twinAttributes.values().stream().map(ProductIndexedAttributeDto::sourcing)
                    .flatMap(sourcing -> sourcing.sources().stream())
                    .map(ProductSourcedAttributeDto::datasourceName).filter(StringUtils::hasText)
                    // The offer titles are not a datasource
                    .filter(name -> !GlobalSearchRelevance.OFFER_NAMES_FIELD.equals(name))
                    .filter(name -> sourceNames.stream().noneMatch(name::equalsIgnoreCase))
                    .forEach(sourceNames::add);
        }

        // The merchants of the catalogue write in French: no other edition gets their text (GOU-5356)
        Map<String, String> descriptions = edition.isInCatalogueLanguage() ? product.getDescriptionsByDatasource()
                : Collections.emptyMap();
        return new ProductDatasourcesDto(datasourceCodes, descriptions, resolveFavicons(descriptions),
                datasourceAttributionService.describe(sourceNames, product.getSourceAttributions()));
    }

    private Map<String, String> resolveFavicons(Map<String, String> descriptions) {
        if (descriptions == null || descriptions.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<String, String> favicons = new LinkedHashMap<>();
        for (String datasource : descriptions.keySet()) {
             String url = merchantDomainsService.faviconUrl(datasource);
             if (StringUtils.hasText(url)) {
                 favicons.put(datasource, url);
             }
        }
        return favicons;
    }

    /**
     * Map the EPREL metadata attached to the product by cloning the domain entity
     * while removing heavy sections.
     */
    private ProductEprelDto mapEprel(Product product) {
        if (product == null) {
            return null;
        }
        return ProductEprelDto.from(product.getEprelDatas());
    }

    /**
     * Map eco score and other computed scores into DTO representations.
     * <p>
     * An ImpactScore is exposed only when {@link ImpactScoreConfig#isCurrentMethodology(ImpactScoreConfig, Product)}
     * accepts it: that method alone holds the rule (the methodology versions the vertical accepts and, for a product
     * without offers before version 3, the revision of the matrix), no condition on a version is written here. When it refuses the
     * score, {@code ecoscore}, {@code scores.ECOSCORE} and {@code ranking} are left out and {@code impactScore} says
     * {@code NOT_RATED} ({@code OUTDATED_METHOD}).
     * <p>
     * The version served with a score is the product's own ({@code impactScoreMeta.methodologyVersion}, or none for a
     * legacy score without metadata, treated as version 1), never the vertical's, which is
     * {@code currentMethodologyVersion}: a shown score is not always of that version. Such a score is served alone,
     * without the detail of version 3 (GOU-5825).
     *
     * @param page whether the answer is the page of the product: in methodology version 3, {@code impactScore} then
     *             details the score criterion by criterion (GOU-5825)
     */
    private ProductScoresDto mapScores(Product product, Edition edition, VerticalConfig vConf,
            Map<Long, ProductReferenceDto> referencedProducts, boolean page) {
        VerticalConfig methodologyVertical = methodologyVertical(product, vConf);
        ImpactScoreConfig impactScoreConfig = methodologyVertical == null ? null
                : methodologyVertical.getImpactScoreConfig();
        boolean currentMethodology = ImpactScoreConfig.isCurrentMethodology(impactScoreConfig, product);
        Map<String, ProductScoreDto> scores = product.getScores() == null
                ? Collections.emptyMap()
                : product.getScores().entrySet().stream()
                        .filter(entry -> currentMethodology || !Product.ECOSCORE_NAME.equals(entry.getKey()))
                        .collect(Collectors.toMap(Entry::getKey,
                                entry -> mapScore(entry.getValue(), edition, vConf, referencedProducts),
                                (left, right) -> right,
                                LinkedHashMap::new));
        ProductScoreDto ecoscore = !currentMethodology || product.ecoscore() == null
                ? null
                : mapScore(product.ecoscore(), edition, vConf, referencedProducts);
        ProductRankingDto ranking = currentMethodology ? mapRanking(product, referencedProducts) : null;
        ProductImpactScoreStatusDto impactScore = impactScoreConfig == null ? null
                : mapImpactScoreStatus(product, methodologyVertical, currentMethodology, page, edition);
        return new ProductScoresDto(scores, ecoscore, ranking, impactScore);
    }

    /**
     * The product's ImpactScore when it may be shown, that is when it belongs to the vertical's current methodology
     * (design {@code docs/impactscore/v2-design.md}, 4.2).
     *
     * @param product the product
     * @param vConf   the product's vertical, {@code null} when unknown
     * @return the ECOSCORE score, or {@code null} when absent or refused by
     *         {@link ImpactScoreConfig#isCurrentMethodology(ImpactScoreConfig, Product)}
     */
    static Score currentEcoscore(Product product, VerticalConfig vConf) {
        return ProductIndexability.shownImpactScore(product, vConf);
    }

    /**
     * The configuration that decides the methodology of a product's ImpactScore: the product's own vertical only.
     * The {@code _default} configuration that {@link #resolveVerticalConfig(String)} falls back to for a vertical
     * without configuration is V1 and belongs to no vertical: such a product gets no methodology rule, as in
     * {@code ProductRepository.currentImpactScoreQuery(Map)} which drives search, counts and sorts (GOU-4666). The
     * fallback still serves the labels and attributes.
     *
     * @param product the product
     * @param vConf   the resolved configuration, possibly the default one
     * @return {@code vConf} when it is the configuration of the product's vertical, {@code null} otherwise
     */
    static VerticalConfig methodologyVertical(Product product, VerticalConfig vConf) {
        return vConf != null && product != null && product.getVertical() != null
                && product.getVertical().equals(vConf.getId()) ? vConf : null;
    }

    /**
     * Map the ImpactScore status of a product under the vertical's current methodology (design section 4.1), with
     * the brand part when a brand criterion is active for the vertical (section 2.11, GOU-4437).
     *
     * <p>In methodology version 3 (GOU-5825), the stored score is explained by its breakdown when the engine gives one
     * ({@link ImpactScoreV3Mapping#stored}). Without it the score is shown without its detail: that never means "not
     * rated", which only {@code status} says.
     *
     * @param product            the product
     * @param vertical           the product's vertical, with an ImpactScore configuration
     * @param currentMethodology whether the product was assessed with the vertical's current methodology
     * @param page               whether the answer is the page of the product, which alone carries the detail
     * @param edition            edition of the site, for the label of a value read in a value table
     * @return the status, never {@code null}
     */
    private ProductImpactScoreStatusDto mapImpactScoreStatus(Product product, VerticalConfig vertical,
            boolean currentMethodology, boolean page, Edition edition) {
        ImpactScoreConfig impactScoreConfig = vertical.getImpactScoreConfig();
        ImpactScoreMeta meta = product.getImpactScoreMeta();
        Score ecoscore = product.ecoscore();
        String status;
        String notRatedReason;
        if (!currentMethodology) {
            status = ImpactScoreMeta.Status.NOT_RATED.name();
            notRatedReason = meta == null && ecoscore == null ? NOT_SCORED : OUTDATED_METHOD;
        } else if (ecoscore != null) {
            status = ImpactScoreMeta.Status.RATED.name();
            notRatedReason = null;
        } else {
            status = ImpactScoreMeta.Status.NOT_RATED.name();
            notRatedReason = meta == null ? NOT_SCORED : meta.getNotRatedReason();
        }

        boolean rated = ecoscore != null && currentMethodology;
        EcoScoreRanking ranking = product.getRanking();
        Long position = null;
        Long ratedCount = null;
        Integer betterThanPercent = null;
        String level = null;
        String placement = null;
        if (rated && ranking != null && ranking.getGlobalCount() > 0) {
            position = ranking.getGlobalPosition();
            ratedCount = ranking.getGlobalCount();
            // Rule turned off: the lists are back to the order of the scores before the next batch ranks again
            placement = impactScoreConfig.reservedPlaces() == null || ecoscore.getRanking() == null ? null
                    : ReservedPlaces.placement(ranking, ecoscore.getRanking());
            if (ranking.getGlobalCount() > 1 && ecoscore.getRanking() != null) {
                // Percent rounded down, so that it agrees with the label computed on the exact share
                betterThanPercent = ImpactScorePosition.betterThanPercent(ecoscore.getRanking(), ratedCount);
                level = impactScoreConfig.positionLevel(
                        ImpactScorePosition.betterThan(ecoscore.getRanking(), ratedCount), ratedCount);
            }
        }

        ImpactScoreBreakdown stored = rated ? ImpactScoreV3Mapping.stored(product, impactScoreConfig).orElse(null)
                : null;
        ImpactScoreV3Mapping.ProductDetail detail = stored == null || !page ? null
                : ImpactScoreV3Mapping.productDetail(product, vertical, stored, edition);

        return new ProductImpactScoreStatusDto(
                status,
                notRatedReason,
                meta == null ? null : meta.getMethodologyVersion(),
                meta == null ? null : meta.getMethodologyRevision(),
                meta == null ? null : meta.getScoredAt(),
                impactScoreConfig.effectiveMethodologyVersion(),
                meta == null ? null : meta.getRealWeightCoverage(),
                meta == null ? null : meta.getRealCriteriaCount(),
                meta == null ? null : meta.getTotalCriteriaCount(),
                position,
                ratedCount,
                betterThanPercent,
                level,
                ImpactScoreBrandCriteriaMapping.productBrandCriteria(product, impactScoreConfig, rated, stored),
                placement,
                rated && impactScoreConfig.isV3Active() && ecoscore.getMetadatas() != null
                        ? ecoscore.getMetadatas().get(ImpactScoreScale.REVISION_METADATA)
                        : null,
                detail == null ? null : detail.possibleMin(),
                detail == null ? null : detail.possibleMax(),
                detail == null ? null : detail.criteria());
    }

    /**
     * Map ranking information provided by the product repository.
     */
    private ProductRankingDto mapRanking(Product product, Map<Long, ProductReferenceDto> referencedProducts) {
        EcoScoreRanking ranking = product.getRanking();
        if (ranking == null) {
            return null;
        }
        return new ProductRankingDto(
                ranking.getGlobalPosition(),
                ranking.getGlobalCount(),
                null == referencedProducts ? null : referencedProducts.get(ranking.getGlobalBest()),
                null == referencedProducts ? null : referencedProducts.get(ranking.getGlobalBetter()),
                ranking.getSpecializedPosition(),
                ranking.getSpecializedCount(),
                ranking.getSpecializedBest(),
                ranking.getSpecializedBetter());
    }

    /**
     * Map offers including best prices, histories and trends, plus the Amazon search link of a product without offer.
     * <p>
     * Only fresh offers are mapped (see {@link OfferFreshnessService}): the offer list, the best prices, the
     * offer count and the {@code /contrib/} links are all derived from them, so a product whose offers are
     * all stale is mapped as a product without offer, and gets the Amazon search link. The headline offer is the
     * single rule of the top of the page, the JSON-LD and the Google CSS input
     * ({@link OfferFreshnessService#headlineOffer}, GOU-4562). Price histories and
     * trends are kept, and the date an offer was last seen per condition is read from the indexed prices,
     * stale offers included. Everything is read on the market of the edition (GOU-4375).
     * <p>
     * In the joined view, the offers of the twins are mapped with those of the page. The histories stay those of the
     * page, and its trends compare them with its own best offer.
     */
    private ProductOffersDto mapOffers(Product product, Edition edition, boolean joined, ProductLineDto line) {
        Market market = edition.market();
        AggregatedPrices own = offerFreshnessService.freshPrices(product, market);
        AggregatedPrices aggregatedPrices = joined ? offerFreshnessService.freshPrices(product, market, true) : own;
        String gtin = product.gtin();
        ProductAggregatedPriceDto bestPrice = aggregatedPrices == null ? null
                : mapAggregatedPrice(aggregatedPrices.getMinPrice(), gtin, edition);
        ProductAggregatedPriceDto bestNew = aggregatedPrices == null ? null
                : mapAggregatedPrice(aggregatedPrices.bestNewOffer(), gtin, edition);
        ProductAggregatedPriceDto bestOccasion = aggregatedPrices == null ? null
                : mapAggregatedPrice(aggregatedPrices.bestOccasionOffer(), gtin, edition);
        ProductAggregatedPriceDto headlineOffer = mapAggregatedPrice(
                OfferFreshnessService.headlineOffer(aggregatedPrices), gtin, edition);

        Map<ProductCondition, List<ProductAggregatedPriceDto>> offersByCondition = Collections.emptyMap();
        ProductPriceHistoryDto newHistory = null;
        ProductPriceHistoryDto occasionHistory = null;
        List<ProductPriceHistoryEntryDto> newMerchantHistory = null;
        List<ProductPriceHistoryEntryDto> occasionMerchantHistory = null;
        ProductPriceTrendDto newTrend = null;
        ProductPriceTrendDto occasionTrend = null;

        if (aggregatedPrices != null) {
            offersByCondition = aggregatedPrices.getConditions() == null
                    ? Collections.emptyMap()
                    : aggregatedPrices.getConditions().stream()
                            .collect(Collectors.toMap(
                                    condition -> condition,
                                    condition -> aggregatedPrices.sortedOffers(condition).stream()
                                            .map(offer -> mapAggregatedPrice(offer, gtin, edition))
                                            .collect(Collectors.toList()),
                                    (left, right) -> right,
                                    () -> new EnumMap<>(ProductCondition.class)));
        }
        if (own != null) {
            newHistory = mapPriceHistory(own.getNewPricehistory());
            occasionHistory = mapPriceHistory(own.getOccasionPricehistory());
            newMerchantHistory = mapMerchantPriceHistory(own, ProductCondition.NEW);
            occasionMerchantHistory = mapMerchantPriceHistory(own, ProductCondition.OCCASION);
            // No own offer, no trend in the joined view: the shown offer is another page's
            newTrend = joined && own.bestNewOffer() == null ? null : mapPriceTrend(computePriceTrend(
                    own.getNewPricehistory(),
                    own.bestNewOffer(), own.getTrends(), ProductCondition.NEW));
            occasionTrend = joined && own.bestOccasionOffer() == null ? null : mapPriceTrend(computePriceTrend(
                    own.getOccasionPricehistory(),
                    own.bestOccasionOffer(), own.getTrends(), ProductCondition.OCCASION));
        }

        Integer offersCount = aggregatedPrices == null ? Integer.valueOf(product.offersCount(market))
                : aggregatedPrices.getOffers().size();

        // Amazon search link (GOU-1396): only on a product without any fresh offer, i.e. exactly when the
        // mapped offer block is empty; never counted as an offer.
        boolean hasOffers = (offersCount != null && offersCount > 0) || bestPrice != null
                || offersByCondition.values().stream().anyMatch(list -> list != null && !list.isEmpty());
        String amazonSearchLink = amazonSearchLinkService.buildContribLink(gtin, hasOffers, market);

        return new ProductOffersDto(
                offersCount,
                aggregatedPrices != null && aggregatedPrices.getConditions().stream().anyMatch(ProductCondition::isUsed),
                bestPrice,
                bestNew,
                bestOccasion,
                offersByCondition,
                newHistory,
                occasionHistory,
                newMerchantHistory,
                occasionMerchantHistory,
                newTrend,
                occasionTrend,
                amazonSearchLink,
                offerFreshnessService.lastOfferSeen(product, market, ProductCondition.NEW),
                offerFreshnessService.lastOfferSeen(product, market, ProductCondition.OCCASION),
                headlineOffer,
                line);
    }

    /**
     * Execute a paginated search on products and convert the results to DTOs
     * alongside aggregation metadata.
     *
     * @param pageable       pagination information requested by the caller
     * @param includes       requested DTO components
     * @param aggregation    optional aggregation definition
     * @param edition edition of the site
     * @param verticalId     optional vertical identifier
     * @param query          optional free text query
     * @param filters        optional search filters applied on the Elasticsearch
     *                       query
     * @return response payload containing paginated products and aggregations
     */
    public ProductSearchResponseDto searchProducts(Pageable pageable, Set<String> includes,
            AggregationRequestDto aggregation, Edition edition, String verticalId, String query,
            FilterRequestDto filters) {

        SearchService.SearchResult result = searchService.search(pageable, verticalId, query, aggregation, filters,
                edition.market());
        SearchHits<Product> hits = result.hits();

        List<ProductDto> items = hits.getSearchHits().stream()
                .map(SearchHit::getContent)
                .map(product -> mapProduct(product, includes, edition, false))
                .toList();

        Page<ProductDto> page = new PageImpl<>(items, pageable, hits.getTotalHits());
        PageMetaDto meta = new PageMetaDto(page.getNumber(), page.getSize(), page.getTotalElements(),
                page.getTotalPages());
        PageDto<ProductDto> pageDto = new PageDto<>(meta, items);

        return new ProductSearchResponseDto(pageDto, result.aggregations());
    }

    /**
     * Map external identifier references (ASIN, SKU, ...).
     */
    private ProductExternalIdsDto mapExternalIds(ExternalIds externalIds) {
        if (externalIds == null) {
            return null;
        }
        return new ProductExternalIdsDto(
                externalIds.getAsin(),
                externalIds.getIcecat(),
                externalIds.getMpn() == null ? Collections.emptySet() : new LinkedHashSet<>(externalIds.getMpn()),
                externalIds.getSku() == null ? Collections.emptySet() : new LinkedHashSet<>(externalIds.getSku()));
    }

    /**
     * Map GTIN related information including localisation of country name.
     */
    private ProductGtinInfoDto mapGtinInfo(GtinInfo gtinInfo, Edition edition) {
        if (gtinInfo == null) {
            return null;
        }

        BarcodeType upcType = gtinInfo.detectOriginalBarcodeType().orElse(gtinInfo.getUpcType());

        String countryCode = gtinInfo.getCountry();
        if (!StringUtils.hasText(countryCode)) {
            return new ProductGtinInfoDto(upcType, null, null, null);
        }

        String countryName = Locale.of("", countryCode).getDisplayCountry(Locale.forLanguageTag(edition.language()));
        String countryFlagUrl = "/images/flags/" + countryCode.toLowerCase(Locale.ROOT) + ".webp";

        return new ProductGtinInfoDto(upcType, countryCode, countryName, countryFlagUrl);
    }

    /**
     * Resolve the vertical configuration matching the provided identifier with
     * fallback to the default configuration.
     */
    private VerticalConfig resolveVerticalConfig(String verticalId) {
        if (!StringUtils.hasText(verticalId)) {
            return null;
        }
        VerticalConfig config = verticalsConfigService.getConfigById(verticalId);
        if (config == null) {
            config = verticalsConfigService.getConfigByIdOrDefault(verticalId);
        }
        return config;
    }

    /**
     * Build the public URL of the cover image based on the configured resource
     * root.
     */
    private String resolveCoverImageUrl(String coverImagePath) {
        if (!StringUtils.hasText(coverImagePath)) {
            return null;
        }
        String resourceRoot = apiProperties.getResourceRootPath();
        if (!StringUtils.hasText(resourceRoot)) {
            return coverImagePath;
        }
        return resourceRoot + coverImagePath;
    }

    /**
     * Build the public URL of a resource using the configured root path and cache
     * key information.
     */
    private String buildResourceUrl(Resource resource, String pathSegment) {
        if (resource == null) {
            return null;
        }
        String resourceRoot = apiProperties.getResourceRootPath();
        if (!StringUtils.hasText(resourceRoot)
                || !StringUtils.hasText(pathSegment)
                || !StringUtils.hasText(resource.getFileName())
                || !StringUtils.hasText(resource.getCacheKey())
                || !StringUtils.hasText(resource.getExtension())) {
            return resource.getUrl();
        }
        return resourceRoot + pathSegment + resource.getFileName() + "_" + resource.getCacheKey() + "."
                + resource.getExtension();
    }

    /**
     * Convert a resource URL to its optimised WebP variant by replacing the
     * extension.
     */
    private String toWebpUrl(String originalUrl) {
        if (!StringUtils.hasText(originalUrl)) {
            return originalUrl;
        }
        int querySeparatorIndex = originalUrl.indexOf('?');
        String basePath = querySeparatorIndex >= 0 ? originalUrl.substring(0, querySeparatorIndex) : originalUrl;
        String query = querySeparatorIndex >= 0 ? originalUrl.substring(querySeparatorIndex) : "";

        int lastSlashIndex = basePath.lastIndexOf('/');
        int extensionIndex = basePath.lastIndexOf('.');
        if (extensionIndex > lastSlashIndex) {
            basePath = basePath.substring(0, extensionIndex + 1) + "webp";
        } else {
            basePath = basePath + ".webp";
        }
        return basePath + query;
    }

    /**
     * Map indexed attributes which include localisation hints and scoring flags.
     *
     * <p>
     * An attribute without a name in the edition keeps its catalogue key, which belongs to no language.
     * </p>
     *
     * @param attribute      the indexed attribute to map
     * @param vConfig        the vertical configuration containing attribute
     *                       metadata
     * @param edition the edition of the site
     * @param twinGtin GTIN of the other page the value comes from, {@code null} for a value of the page
     * @return the mapped DTO or null if the input attribute is null
     */
    private ProductIndexedAttributeDto mapIndexedAttribute(IndexedAttribute attribute, VerticalConfig vConfig,
            Edition edition, String twinGtin) {
        if (attribute == null) {
            return null;
        }

        String displayName = attribute.getName();

        AttributeConfig config = resolveIndexedAttributeConfig(attribute.getName(), vConfig);
        String verticalId = vConfig == null ? null : vConfig.getId();

        if (config != null) {
            String localisedName = edition.localise(config.getName());
            if (localisedName == null) {
                logger.debug("Attribute '{}' of vertical '{}' has no name in edition {}: its key is served.",
                        attribute.getName(), verticalId, edition.tag());
            } else {
                displayName = localisedName;
            }
        }

        ProductAttributeSourceDto sourcing = mapAttributeSourcing(attribute, attribute.getValue());
        ValueProvenance provenance = attribute.getProvenance();
        return new ProductIndexedAttributeDto(
                displayName,
                attribute.getValue(),
                attribute.getNumericValue(),
                sourcing,
                provenance == null ? null
                        : new ProductValueProvenanceDto(provenance.sourceClass(), provenance.date(),
                                provenance.confidence()),
                isUnverified(provenance, config == null ? null : config.getGovernance()),
                config == null ? null
                        : config.valueLabel(attribute.getValue(), edition.language()),
                twinGtin);
    }

    /**
     * Usage cost at the electricity price of the market: it is indexed once, at the French price (GOU-5238). The page
     * shows the sourcing before the value, so its amounts are converted too (GOU-5345).
     *
     * @return the attribute of the edition, {@code null} when the price of the market is unknown
     */
    private static ProductIndexedAttributeDto atMarketPrice(ProductIndexedAttributeDto cost, VerticalConfig vConfig,
            Edition edition) {
        if (cost == null || edition.market() == Market.FR) {
            return cost;
        }
        Double factor = vConfig == null ? null : vConfig.usageCostFactor(edition.market());
        if (factor == null || cost.numericValue() == null) {
            return null;
        }
        BigDecimal value = atMarketPrice(BigDecimal.valueOf(cost.numericValue()), factor);
        return new ProductIndexedAttributeDto(cost.name(), value.toPlainString(), value.doubleValue(),
                atMarketPrice(cost.sourcing(), value, factor), cost.provenance(), cost.unverified(), cost.label(),
                cost.twinGtin());
    }

    private static BigDecimal atMarketPrice(BigDecimal amount, double factor) {
        return amount.multiply(BigDecimal.valueOf(factor)).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Sourcing of the usage cost at the price of the market. A source whose value is not a number cannot be converted:
     * it is left out rather than shown at the French price.
     */
    private static ProductAttributeSourceDto atMarketPrice(ProductAttributeSourceDto sourcing, BigDecimal bestValue,
            double factor) {
        Set<ProductSourcedAttributeDto> sources = new LinkedHashSet<>();
        for (ProductSourcedAttributeDto source : sourcing.sources()) {
            String amount = source.value() == null ? "" : source.value().trim().replace(',', '.');
            if (NumberUtils.isParsable(amount)) {
                sources.add(new ProductSourcedAttributeDto(source.datasourceName(),
                        atMarketPrice(new BigDecimal(amount), factor).toPlainString(), source.language(),
                        source.icecatTaxonomyId(), source.name()));
            }
        }
        return new ProductAttributeSourceDto(bestValue.toPlainString(), sources, sourcing.conflicts());
    }

    /**
     * A value is not verified when its confidence is {@code LOW}, or weaker than the {@code scoreMinConfidence} of the
     * attribute in the matrix (GOU-3942). An unknown confidence (document aggregated before the provenance, source the
     * matrix does not rate) is never marked: nothing is guessed.
     */
    static boolean isUnverified(ValueProvenance provenance, AttributeGovernance governance) {
        SourceConfidence confidence = provenance == null ? null : provenance.confidence();
        if (confidence == null) {
            return false;
        }
        if (confidence == SourceConfidence.LOW) {
            return true;
        }
        SourceConfidence threshold = governance == null ? null : governance.scoreMinConfidence();
        // SourceConfidence is declared from the most to the least trusted level
        return threshold != null && confidence.compareTo(threshold) > 0;
    }

    /**
     * Resolve the configuration labelling an indexed attribute: the vertical one, else the shared definition of
     * {@code attributes/*.yml}, so that a product without vertical never shows a raw key (GOU-3702).
     */
    private AttributeConfig resolveIndexedAttributeConfig(String key, VerticalConfig vConfig) {
        if (vConfig != null && vConfig.getAttributesConfig() != null) {
            AttributeConfig verticalConfig = vConfig.getAttributesConfig().getAttributeConfigByKey(key);
            if (verticalConfig != null) {
                return verticalConfig;
            }
        }
        return verticalsConfigService.getCatalogAttributeConfig(key);
    }

    /**
     * Map a generic attribute entry including provenance metadata.
     */
    private ProductAttributeDto mapProductAttribute(ProductAttribute attribute) {
        if (attribute == null) {
            return null;
        }
        ProductAttributeSourceDto sourcing = mapAttributeSourcing(attribute, attribute.getValue());
        return new ProductAttributeDto(
                attribute.getName(),
                attribute.getValue(),
                attribute.getIcecatTaxonomyIds() == null ? Collections.emptySet()
                        : new LinkedHashSet<>(attribute.getIcecatTaxonomyIds()),
                sourcing);
    }

    /**
     * Build the sourcing metadata for an attribute.
     */
    private ProductAttributeSourceDto mapAttributeSourcing(SourcableAttribute attribute, String attributeValue) {
        if (attribute == null) {
            return new ProductAttributeSourceDto(attributeValue, Collections.emptySet(), false);
        }
        Set<ProductSourcedAttributeDto> sources = attribute.getSource() == null
                ? Collections.emptySet()
                : attribute.getSource().stream()
                        .map(this::mapSourcedAttribute)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toCollection(LinkedHashSet::new));
        boolean conflicts = attribute.getSource() != null && attribute.hasConflicts();
        return new ProductAttributeSourceDto(attributeValue, sources, conflicts);
    }

    /**
     * Map a sourced attribute containing provenance metadata.
     */
    private ProductSourcedAttributeDto mapSourcedAttribute(SourcedAttribute attribute) {
        if (attribute == null) {
            return null;
        }
        return new ProductSourcedAttributeDto(
                attribute.getDataSourcename(),
                attribute.getValue(),
                attribute.getLanguage(),
                attribute.getIcecatTaxonomyId(),
                attribute.getName());
    }

    /**
     * Map an image resource to the dedicated DTO.
     */
    private ProductImageDto mapImage(Resource resource) {
        if (resource == null) {
            return null;
        }
        ImageInfo imageInfo = resource.getImageInfo();
        String originalUrl = buildResourceUrl(resource, IMAGES_PATH);
        return new ProductImageDto(
                toWebpUrl(originalUrl),
                IMAGE_WEBP_MEDIATYPE,
                originalUrl,
                resource.getMimeType(),
                resource.getTimeStamp(),
                resource.getCacheKey(),
                resource.isEvicted(),
                resource.isProcessed(),
                resource.getStatus(),
                resource.getFileSize(),
                resource.getFileName(),
                resource.getExtension(),
                resource.getMd5(),
                resource.getResourceType(),
                imageInfo == null ? null : imageInfo.getHeight(),
                imageInfo == null ? null : imageInfo.getWidth(),
                resource.getGroup(),
                resource.getDatasourceName(),
                resource.getTags() == null ? Collections.emptySet() : new LinkedHashSet<>(resource.getTags()),
                resource.getHardTags() == null ? Collections.emptySet() : new LinkedHashSet<>(resource.getHardTags()));
    }

    /**
     * Map a video resource to the dedicated DTO.
     */
    private ProductVideoDto mapVideo(Resource resource) {
        if (resource == null) {
            return null;
        }
        String publicUrl = buildResourceUrl(resource, VIDEOS_PATH);
        String originalUrl = resource.getUrl();
        String uploadDate = resource.getTimeStamp() == null ? null : Instant.ofEpochMilli(resource.getTimeStamp()).toString();
        String providerUrl = isEmbeddableVideoUrl(originalUrl) ? originalUrl : null;
        String contentUrl = providerUrl == null ? publicUrl : null;
        return new ProductVideoDto(
                publicUrl,
                originalUrl,
                resource.getMimeType(),
                resource.getTimeStamp(),
                resource.getCacheKey(),
                resource.isEvicted(),
                resource.isProcessed(),
                resource.getStatus(),
                resource.getFileSize(),
                resource.getFileName(),
                resource.getExtension(),
                resource.getMd5(),
                resource.getResourceType(),
                resource.getGroup(),
                resource.getDatasourceName(),
                resource.getTags() == null ? Collections.emptySet() : new LinkedHashSet<>(resource.getTags()),
                resource.getHardTags() == null ? Collections.emptySet() : new LinkedHashSet<>(resource.getHardTags()),
                resource.bestNameFromTag(),
                null,
                null,
                uploadDate,
                null,
                contentUrl,
                providerUrl);
    }

    /**
     * Identifies provider URLs that should be exposed as embeddable videos
     * instead of direct file downloads.
     */
    private boolean isEmbeddableVideoUrl(String url) {
        if (!StringUtils.hasText(url)) {
            return false;
        }
        String normalized = url.toLowerCase(Locale.ROOT);
        return normalized.contains("youtube.com/embed/")
                || normalized.contains("youtu.be/")
                || normalized.contains("player.vimeo.com/video/")
                || normalized.contains("dailymotion.com/embed/");
    }

    /**
     * Map a PDF resource to the dedicated DTO.
     */
    private ProductPdfDto mapPdf(Resource resource) {
        if (resource == null) {
            return null;
        }
        PdfInfo pdfInfo = resource.getPdfInfo();
        // The language declared by the source wins over the one detected in the text, whose confidence then has no object
        boolean declaredLanguage = StringUtils.hasText(resource.getLanguage());
        return new ProductPdfDto(
                buildResourceUrl(resource, PDFS_PATH),
                resource.getMimeType(),
                resource.getTimeStamp(),
                resource.getCacheKey(),
                resource.isEvicted(),
                resource.isProcessed(),
                resource.getStatus(),
                resource.getFileSize(),
                resource.getFileName(),
                resource.getExtension(),
                resource.getMd5(),
                resource.getResourceType(),
                resource.getGroup(),
                resource.getDatasourceName(),
                resource.getTags() == null ? Collections.emptySet() : new LinkedHashSet<>(resource.getTags()),
                resource.getHardTags() == null ? Collections.emptySet() : new LinkedHashSet<>(resource.getHardTags()),
                pdfInfo == null ? null : pdfInfo.getMetadataTitle(),
                pdfInfo == null ? null : pdfInfo.getExtractedTitle(),
                pdfInfo == null ? null : pdfInfo.getNumberOfPages(),
                pdfInfo == null ? null : pdfInfo.getAuthor(),
                pdfInfo == null ? null : pdfInfo.getSubject(),
                pdfInfo == null ? null : pdfInfo.getKeywords(),
                pdfInfo == null ? null : pdfInfo.getCreationDate(),
                pdfInfo == null ? null : pdfInfo.getModificationDate(),
                pdfInfo == null ? null : pdfInfo.getProducer(),
                declaredLanguage ? resource.getLanguage() : pdfInfo == null ? null : pdfInfo.getLanguage(),
                declaredLanguage || pdfInfo == null ? null : pdfInfo.getLanguageConfidence());
    }

    /**
     * Map aggregated price data and rebuild the affiliation link when needed. The product GTIN is carried by the
     * affiliation token so that the click is recorded with the product it comes from. The home market of the merchant is
     * only given when it is not that of the edition (GOU-5237).
     */
    private ProductAggregatedPriceDto mapAggregatedPrice(AggregatedPrice price, String gtin, Edition edition) {
        if (price == null) {
            return null;
        }
        String url = price.getUrl();
        if (StringUtils.hasText(price.getDatasourceName()) && StringUtils.hasText(price.getUrl())) {
            // Same path as AffiliationService#offerContribPath, the headlineOfferLink sent to Google (GOU-4562).
            url = AffiliationPartnerService.CONTRIB_ENDPOINT
                    + affiliationService.encryptAffiliationLink(price.getDatasourceName(), price.getUrl(), gtin);
        }
        return new ProductAggregatedPriceDto(
                price.getDatasourceName(),
                merchantDomainsService.faviconUrl(price.getDatasourceName()),
                offerName(price, edition),
                url,
                price.getCompensation(),
                price.getProductState(),
                price.getAffiliationToken(),
                price.getPrice(),
                price.getCurrency(),
                price.getTimeStamp(),
                safeCall(price::shortPrice),
                price.getQuantityInStock(),
                price.getShippingCost(),
                price.getShippingTime(),
                price.getImportedAt(),
                price.getHomeMarket() == edition.market() ? null : price.getHomeMarket(),
                price.getGtin());
    }

    /**
     * Map the price history entries to DTOs and compute derived statistics.
     */
    private ProductPriceHistoryDto mapPriceHistory(List<PriceHistory> history) {
        if (history == null || history.isEmpty()) {
            return null;
        }
        List<ProductPriceHistoryEntryDto> entries = history.stream()
                .map(this::mapPriceHistoryEntry)
                .collect(Collectors.toList());
        PriceHistory lowest = history.stream().min((left, right) -> Double.compare(left.price(), right.price()))
                .orElse(null);
        PriceHistory highest = history.stream().max((left, right) -> Double.compare(left.price(), right.price()))
                .orElse(null);
        Double average = history.stream().mapToDouble(PriceHistory::price).average().orElse(Double.NaN);
        if (Double.isNaN(average)) {
            average = null;
        }
        return new ProductPriceHistoryDto(
                entries,
                mapPriceHistoryEntry(lowest),
                mapPriceHistoryEntry(highest),
                average);
    }

    /**
     * Map the price history of each merchant of a condition (GOU-3211), keeping the merchants that have a fresh
     * offer of that condition: a usual price is only read for a shown offer, and each merchant keeps up to 60
     * entries.
     *
     * @param prices    fresh prices of the product
     * @param condition condition of the history
     * @return the entries in time order, {@code null} when none
     */
    private List<ProductPriceHistoryEntryDto> mapMerchantPriceHistory(AggregatedPrices prices,
            ProductCondition condition) {
        List<PriceHistory> history = prices.getMerchantHistory(condition);
        if (history == null || history.isEmpty() || prices.getOffers() == null) {
            return null;
        }
        Set<String> merchants = prices.getOffers().stream()
                .filter(offer -> offer.getProductState() != null
                        && offer.getProductState().bucket() == condition.bucket())
                .map(AggregatedPrice::getDatasourceName)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<ProductPriceHistoryEntryDto> entries = history.stream()
                .filter(entry -> entry != null && merchants.contains(entry.datasourceName()))
                .map(this::mapPriceHistoryEntry)
                .toList();
        return entries.isEmpty() ? null : entries;
    }

    /**
     * Build the DTO representation of a price trend computed from a price history.
     *
     * @param priceTrend domain model trend computed from
     *                   {@link PriceTrend#of(java.util.List, AggregatedPrice)}
     * @return DTO mirroring the supplied trend or {@code null} when none is
     *         provided
     */
    private ProductPriceTrendDto mapPriceTrend(PriceTrend priceTrend) {
        if (priceTrend == null || null == priceTrend.actualPrice()) {
            return null;
        }
        return new ProductPriceTrendDto(
                toTrendState(priceTrend.trend()),
                priceTrend.period(),
                priceTrend.actualPrice(),
                priceTrend.lastPrice(),
                priceTrend.variation(),
                priceTrend.historicalLowestPrice(),
                priceTrend.historicalVariation(),
                priceTrend.lastPriceDatasourceName());
    }

    /**
     * Compute the raw price trend using the supplied history and reference price.
     * Fallback to stored trends if history is missing or insufficient.
     *
     * <p>The variation compares the offer with its merchant's own previous price when the history has one, else
     * with the previous best price ({@code PriceTrend.previousPrice}, GOU-3000); the DTO names the merchant of the
     * compared price ({@code lastPriceDatasourceName}).
     *
     * @param history     chronological price history entries
     * @param actualPrice price used as the current reference for the trend
     * @param trends      map of pre-computed trends
     * @param condition   product condition to lookup in trends map
     * @return computed {@link PriceTrend} or {@code null}
     */
    private PriceTrend computePriceTrend(List<PriceHistory> history, AggregatedPrice actualPrice, Map<ProductCondition, Integer> trends, ProductCondition condition) {
        PriceTrend fromHistory = null;
        if (history != null && !history.isEmpty()) {
            fromHistory = PriceTrend.of(history, actualPrice);
        }

        // Return history-based trend if it indicates a change or if we have enough data to be sure it's stable
        if (fromHistory != null && (fromHistory.trend() != 0 || history.size() >= 2)) {
            return fromHistory;
        }

        // Fallback to stored trend; second-hand and refurbished share one trend (GOU-4578)
        Integer storedTrend = trends == null ? null : trends.entrySet().stream()
                .filter(e -> e.getKey() != null && e.getKey().bucket() == condition.bucket())
                .map(Map.Entry::getValue)
                .filter(v -> v != null && v != 0)
                .findFirst()
                .orElse(null);
        if (storedTrend != null) {
            // Return synthetic trend based on stored value
            return new PriceTrend(
                    storedTrend,
                    null,
                    actualPrice != null ? actualPrice.getPrice() : null,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        return fromHistory;
    }

    /**
     * Convert the integer trend indicator to its API level enumeration.
     *
     * @param trendValue numeric trend indicator returned by the domain model
     * @return matching {@link PriceTrendState} or {@code null} when the value is
     *         not recognised
     */
    private PriceTrendState toTrendState(Integer trendValue) {
        if (trendValue == null) {
            return null;
        }
        return switch (trendValue) {
            case -1 -> PriceTrendState.PRICE_DECREASE;
            case 0 -> PriceTrendState.PRICE_STABLE;
            case 1 -> PriceTrendState.PRICE_INCREASE;
            default -> null;
        };
    }

    /**
     * Map a single price history entry.
     */
    private ProductPriceHistoryEntryDto mapPriceHistoryEntry(PriceHistory entry) {
        if (entry == null) {
            return null;
        }
        return new ProductPriceHistoryEntryDto(entry.timestamp(), entry.price(), entry.datasourceName());
    }

    /**
     * Map a score into its DTO, including localisation of impact criteria when
     * possible.
     */
    private ProductScoreDto mapScore(Score score, Edition edition, VerticalConfig vConf,
            Map<Long, ProductReferenceDto> referencedProducts) {
        if (score == null) {
            return null;
        }

        AttributeConfig attributeConfig = vConf == null || vConf.getAttributesConfig() == null
                ? null
                : vConf.getAttributesConfig().getAttributeConfigByKey(score.getName());

        String description = null;
        String title = null;
        if (attributeConfig == null) {
            // Composite scores (DURABILITY, ENERGY_CONSUMPTION...) have no attribute: their labels are those of the
            // vertical's nudge tool scores. Otherwise fall back to the score identifier.
            NudgeToolScore nudgeToolScore = nudgeToolScore(vConf, score.getName());
            if (nudgeToolScore != null) {
                title = edition.localise(nudgeToolScore.getTitle());
                description = edition.localise(nudgeToolScore.getDescription());
            }
            if (!StringUtils.hasText(title)) {
                logger.debug("No attribute-backed metadata found for score {}", score.getName());
                title = score.getName();
            }
        } else {
            title = edition.localise(attributeConfig.getScoreTitle());
            if (!StringUtils.hasText(title)) {
                title = edition.localise(attributeConfig.getName());
            }
            description = edition.localise(attributeConfig.getScoreDescription());
        }

        Map<Long, ProductReferenceDto> references = referencedProducts == null ? Collections.emptyMap()
                : referencedProducts;

        return new ProductScoreDto(
                score.getName(),
                title,
                description,
                score.getVirtual(),
                score.getValue(),
                mapCardinality(score.getAbsolute()),
                mapCardinality(score.getRelativ()),
                score.getMetadatas(),
                score.getRanking(),
                references.get(score.getLowestScoreId()),
                references.get(score.getHighestScoreId()),
                safeCall(score::percent),
                safeCall(score::on20),
                safeCall(score::absValue),
                safeCall(score::relValue),
                safeCall(score::letter));
    }

    /**
     * The vertical's nudge tool score of a score name, which labels the composite scores.
     *
     * @param vConf     the product's vertical, {@code null} when unknown
     * @param scoreName the score name
     * @return the nudge tool score, or {@code null} when the vertical has none of that name
     */
    private static NudgeToolScore nudgeToolScore(VerticalConfig vConf, String scoreName) {
        if (vConf == null || vConf.getNudgeToolConfig() == null || vConf.getNudgeToolConfig().getScores() == null
                || scoreName == null) {
            return null;
        }
        return vConf.getNudgeToolConfig().getScores().stream()
                .filter(Objects::nonNull)
                .filter(candidate -> scoreName.equals(candidate.getScoreName()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Map cardinality statistics for score computation.
     */
    private ProductCardinalityDto mapCardinality(Cardinality cardinality) {
        if (cardinality == null) {
            return null;
        }
        return new ProductCardinalityDto(
                cardinality.getMin(),
                cardinality.getMax(),
                cardinality.getAvg(),
                cardinality.getCount(),
                cardinality.getSum(),
                cardinality.getStdDev(),
                cardinality.getValue());
    }

    /**
     * Execute a supplier and swallow unexpected exceptions, returning {@code null}
     * on failure.
     */
    private <T> T safeCall(Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (Exception ex) {
            logger.debug("Computed helper failed: {}", ex.getMessage());
            return null;
        }
    }
}
