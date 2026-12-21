package org.open4goods.nudgerfrontapi.service;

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
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.open4goods.icecat.model.AttributesFeatureGroups;
import org.open4goods.icecat.services.IcecatService;
import org.open4goods.model.Localisable;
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
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.product.ProductNameResolver;
import org.open4goods.model.product.ProductTexts;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.PdfInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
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
import org.open4goods.nudgerfrontapi.dto.product.ProductDto.ProductDtoComponent;
import org.open4goods.nudgerfrontapi.dto.product.ProductEprelDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductExternalIdsDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductGtinInfoDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductIdentityDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImageDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImpactScoreStatusDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductIndexedAttributeDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductNamesDto;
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
import org.open4goods.model.localization.DomainLanguage;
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

import com.ibm.icu.util.ULocale;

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
    private static final String DEFAULT_LANGUAGE_KEY = "default";
    private static final String IMAGES_PATH = "/images/";
    private static final String PDFS_PATH = "/pdfs/";
    private static final String VIDEOS_PATH = "/videos/";
    private static final String ICON_PATH = "/icon/";
    private static final String IMAGE_WEBP_MEDIATYPE = "image/webp";
    private static final String PRODUCT_REFERENCE_CACHE_PREFIX = "product-ref";
    /** Not rated: the product's ImpactScore belongs to another methodology version than the vertical's current one. */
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
            BrandPageService brandPageService) {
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
        if (this.referenceCache == null) {
            logger.warn("Cache {} is not configured; product reference caching disabled.",
                    CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);
        }
    }

    /**
     * Retrieve a product from the repository and project it to the frontend DTO.
     *
     * @param gtin           GTIN identifier used to lookup the product
     * @param locale         locale requested by the caller
     * @param includes       optional set of DTO components to include
     * @param domainLanguage domain language requested by the caller
     * @return populated DTO ready to be serialised
     * @throws ResourceNotFoundException when the product does not exist
     */
    public ProductDto getProduct(long gtin, Locale locale, Set<String> includes, DomainLanguage domainLanguage)
            throws ResourceNotFoundException {
        Product product = repository.getByIdWithoutEmbedding(gtin);
        return mapProduct(product, locale, includes, domainLanguage, true);
    }

    /**
     * Map the product domain model to the DTO expected by the frontend while
     * applying localisation rules.
     *
     * @param product        product retrieved from the repository
     * @param locale         locale requested by the caller
     * @param includes       requested components (defaults to all when
     *                       {@code null})
     * @param domainLanguage domain language requested by the caller
     * @return DTO representing the product or {@code null} when no vertical
     *         configuration matches
     */
    public ProductDto mapProduct(Product product, Locale locale, Set<String> includes, DomainLanguage domainLanguage,
            boolean resolveProductReferences) {

    	/*
    	 * // TODO : this part is CRITICAL for performance.
    	 * We should add a timer here to monitor the impact of the mapping
    	 */
    	io.micrometer.core.instrument.Timer.Sample sample = io.micrometer.core.instrument.Timer.start(io.micrometer.core.instrument.Metrics.globalRegistry);

        VerticalConfig vConfig = resolveVerticalConfig(product.getVertical());
        EnumSet<ProductDtoComponent> components = resolveComponents(includes);

        ProductBaseDto base = components.contains(ProductDtoComponent.base)
                ? mapBase(product, vConfig, domainLanguage, locale)
                : null;
        ProductIdentityDto identity = components.contains(ProductDtoComponent.identity)
                ? mapIdentity(product, domainLanguage, locale)
                : null;
        ProductNamesDto names = components.contains(ProductDtoComponent.names)
                ? mapNames(product, domainLanguage, locale, vConfig)
                : null;
        ProductAttributesDto attributes = components.contains(ProductDtoComponent.attributes)
                ? mapAttributes(product, vConfig, domainLanguage)
                : null;
        ProductResourcesDto resources = components.contains(ProductDtoComponent.resources) ? mapResources(product)
                : null;
        ProductDatasourcesDto datasources = components.contains(ProductDtoComponent.datasources)
                ? mapDatasources(product)
                : null;
        Map<Long, ProductReferenceDto> referencedProducts = components.contains(ProductDtoComponent.scores)
                && resolveProductReferences
                        ? resolveReferencedProducts(product, domainLanguage, locale, vConfig)
                        : Collections.emptyMap();
        ProductScoresDto scores = components.contains(ProductDtoComponent.scores)
                ? mapScores(product, domainLanguage, vConfig, referencedProducts)
                : null;
        ProductEprelDto eprel = components.contains(ProductDtoComponent.eprel)
                ? mapEprel(product)
                : null;
        ProductOffersDto offers = components.contains(ProductDtoComponent.offers) ? mapOffers(product) : null;
        ProductTimelineDto timeline = components.contains(ProductDtoComponent.timeline)
                ? productTimelineService.mapTimeline(product)
                : null;

        // Slug and canonical path follow the single rule shared with the sitemap
        // generation (GOU-1366): they never depend on the request locale.
        String slug = ProductCanonicalUrl.slug(product, domainLanguage);
        String fullSlug = ProductCanonicalUrl.fullSlug(product, vConfig, domainLanguage);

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
    private Map<Long, ProductReferenceDto> resolveReferencedProducts(Product product, DomainLanguage domainLanguage,
            Locale locale, VerticalConfig vConf) {
        Set<Long> referencedIds = collectReferencedProductIds(product);
        if (referencedIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return fetchProductReferences(referencedIds, domainLanguage, locale, vConf);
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
    private Map<Long, ProductReferenceDto> fetchProductReferences(Set<Long> ids, DomainLanguage domainLanguage,
            Locale locale, VerticalConfig vConf) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, ProductReferenceDto> resolved = new LinkedHashMap<>();
        List<Long> missing = new ArrayList<>();
        for (Long id : ids) {
            if (id == null) {
                continue;
            }
            ProductReferenceDto cached = getCachedProductReference(id, domainLanguage, locale);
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
                        ProductReferenceDto referenceDto = mapProductReference(referencedProduct, domainLanguage,
                                locale, vConf);
                        resolved.put(id, referenceDto);
                        cacheProductReference(id, domainLanguage, locale, referenceDto);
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
    private ProductReferenceDto mapProductReference(Product referencedProduct, DomainLanguage domainLanguage,
            Locale locale, VerticalConfig vConf) {
        if (referencedProduct == null) {
            return null;
        }
        String preferredName = resolvePreferredName(referencedProduct, domainLanguage, locale);
        String fullSlug = ProductCanonicalUrl.fullSlug(referencedProduct,
                resolveVerticalConfig(referencedProduct.getVertical()), domainLanguage);

        ProductScoresDto scores = null;
        if (referencedProduct.getScores().size() > 0) {
            scores = mapScores(referencedProduct, domainLanguage, vConf, null);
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
    private ProductReferenceDto getCachedProductReference(Long id, DomainLanguage domainLanguage, Locale locale) {
        if (referenceCache == null || id == null) {
            return null;
        }
        Cache.ValueWrapper wrapper = referenceCache.get(referenceCacheKey(id, domainLanguage, locale));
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
    private void cacheProductReference(Long id, DomainLanguage domainLanguage, Locale locale,
            ProductReferenceDto referenceDto) {
        if (referenceCache == null || id == null || referenceDto == null) {
            return;
        }
        referenceCache.put(referenceCacheKey(id, domainLanguage, locale), referenceDto);
    }

    /**
     * Build the cache key used to store referenced products.
     */
    private String referenceCacheKey(Long id, DomainLanguage domainLanguage, Locale locale) {
        String languageKey;
        if (domainLanguage != null && StringUtils.hasText(domainLanguage.languageTag())) {
            languageKey = domainLanguage.languageTag();
        } else if (locale != null) {
            languageKey = locale.toLanguageTag();
        } else {
            languageKey = DEFAULT_LANGUAGE_KEY;
        }
        return PRODUCT_REFERENCE_CACHE_PREFIX + ':' + id + ':' + languageKey;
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
     */
    private ProductBaseDto mapBase(Product product, VerticalConfig vConfig, DomainLanguage domainLanguage,
            Locale locale) {
        VerticalConfig methodologyVertical = methodologyVertical(product, vConfig);
        Score ecoscore = currentEcoscore(product, methodologyVertical);
        String preferredName = resolvePreferredName(product, domainLanguage, locale);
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
                mapGtinInfo(product.getGtinInfos(), domainLanguage, locale),
                resolveCoverImageUrl(product.getCoverImagePath()),
                preferredName,
                ecoscore == null ? null : ecoscore.getValue(),
                offerFreshnessService.isIndexable(product, methodologyVertical),
                productDuplicateGroupService.map(product, vConfig, domainLanguage));
    }

    /**
     * Map identity information such as alternate brand/model names, and the slug of the brand page when
     * {@link BrandPageService#servedSlug(String)} serves it (GOU-4661).
     *
     * @param product product being mapped
     * @param domainLanguage requested domain language
     * @param locale requested locale
     * @return mapped identity dto
     */
    private ProductIdentityDto mapIdentity(Product product, DomainLanguage domainLanguage, Locale locale) {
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
                resolvePreferredName(product, domainLanguage, locale),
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
     * @param domainLanguage requested domain language
     * @param locale         requested locale
     * @param vConfig        resolved vertical configuration
     * @return localised names or {@code null} when the product has no names
     */
    private ProductNamesDto mapNames(Product product, DomainLanguage domainLanguage, Locale locale, VerticalConfig vConfig) {
        if (product.getNames() == null) {
            return null;
        }
        String seoName = resolveProductSeoName(product, domainLanguage, locale);
        String metaDescription = productSeoMetaService.buildMetaDescription(product, seoName, vConfig, domainLanguage);
        // A model that does not name the product (APPLE A3094, SAMSUNG SM-A175F/DSB) gives way to the commercial name
        String commercialLabel = productSeoMetaService.commercialLabel(product, seoName, vConfig, domainLanguage);
        String pageTitleLabel = commercialLabel == null ? null
                : productSeoMetaService.pageTitleLabel(product, seoName, vConfig, domainLanguage);
        return new ProductNamesDto(
                commercialLabel != null ? commercialLabel : resolveDisplayName(product, domainLanguage, locale),
                commercialLabel != null ? commercialLabel
                        : safeCanonicalName(product, resolveLocalisedString(product.getNames().getCardName(), domainLanguage, locale)),
                pageTitleLabel != null ? pageTitleLabel
                        : productSeoMetaService.withColorSuffix(product, vConfig, domainLanguage,
                                productSeoMetaService.stripManufacturerReference(
                                        safeCanonicalName(product, resolveLocalisedString(product.getNames().getPageTitle(), domainLanguage, locale)),
                                        product)),
                safeCanonicalName(product, resolveLocalisedString(product.getNames().getSeoName(), domainLanguage, locale)),
                productSeoMetaService.buildMetaTitle(product, seoName, vConfig, domainLanguage),
                metaDescription != null ? metaDescription
                        : resolveLocalisedString(product.getNames().getMetaDescription(), domainLanguage, locale),
                resolveLocalisedString(product.getNames().getProductMetaOpenGraphTitle(), domainLanguage, locale),
                resolveLocalisedString(product.getNames().getProductMetaOpenGraphDescription(), domainLanguage, locale),
                productFactualSummaryService.build(product, vConfig, domainLanguage));
    }

    /**
     * Resolve the display name. A product without vertical whose name falls back to brand and model (or the GTIN)
     * takes the name of its best offer instead, cleaned and truncated; otherwise the name is unchanged.
     */
    private String resolveDisplayName(Product product, DomainLanguage domainLanguage, Locale locale) {
        String name = safeCanonicalName(product, resolveLocalisedString(product.getNames().getDisplayName(), domainLanguage, locale));
        if (StringUtils.hasText(product.getVertical())) {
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
        String offerName = cleanOfferName(bestOfferName(product));
        return offerName != null ? offerName : name;
    }

    private String bestOfferName(Product product) {
        AggregatedPrices prices = product.getPrice();
        if (prices != null) {
            AggregatedPrice best = prices.getMinPrice();
            if (best != null && StringUtils.hasText(best.getOfferName())) {
                return best.getOfferName();
            }
            if (prices.getOffers() != null) {
                String named = prices.getOffers().stream()
                        .filter(o -> o != null && StringUtils.hasText(o.getOfferName()))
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
     * @param domainLanguage requested domain language
     * @param locale requested locale
     * @return localized SEO name or fallback display name
     */
    private String resolveProductSeoName(Product product, DomainLanguage domainLanguage, Locale locale) {
        ProductTexts names = product == null ? null : product.getNames();
        if (names == null) {
            return null;
        }

        String resolved = safeCanonicalName(product, resolveLocalisedString(names.getSeoName(), domainLanguage, locale));
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        resolved = safeCanonicalName(product, resolveLocalisedString(names.getPageTitle(), domainLanguage, locale));
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        return safeCanonicalName(product, resolvePreferredName(names, domainLanguage, locale));
    }

    /**
     * Resolve a safe displayable product name, filtering unresolved templates
     * and generic vertical labels.
     *
     * @param product product identity used by the resolver
     * @param candidate candidate name
     * @return safe candidate or resolver fallback
     */
    private String safeCanonicalName(Product product, String candidate) {
        if (ProductNameResolver.isSafeProductName(candidate, product)) {
            return candidate;
        }
        return ProductNameResolver.resolve(product, null);
    }

    /**
     * Resolve the preferred localized name for the product using the requested
     * language and locale.
     *
     * @param product product to resolve
     * @param domainLanguage requested domain language
     * @param locale requested locale
     * @return resolved name, or {@code null} when none exists
     */
    private String resolvePreferredName(Product product, DomainLanguage domainLanguage, Locale locale) {
        if (product == null) {
            return null;
        }

        ProductTexts names = product.getNames();
        String resolved = resolvePreferredName(names, domainLanguage, locale);
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        String languageKey = domainLanguage != null ? domainLanguage.languageTag() : null;
        if (languageKey == null && locale != null) {
            languageKey = locale.toLanguageTag();
        }
        return product.preferredName(languageKey);
    }

    /**
     * Resolve the preferred localized name from the product names block.
     *
     * @param names product names container
     * @param domainLanguage requested domain language
     * @param locale requested locale
     * @return resolved name or {@code null} when not available
     */
    private String resolvePreferredName(ProductTexts names, DomainLanguage domainLanguage, Locale locale) {
        if (names == null) {
            return null;
        }

        String resolved = resolveLocalisedString(names.getDisplayName(), domainLanguage, locale);
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        resolved = resolveLocalisedString(names.getCardName(), domainLanguage, locale);
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        resolved = resolveLocalisedString(names.getPageTitle(), domainLanguage, locale);
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        resolved = resolveLocalisedString(names.getSeoName(), domainLanguage, locale);
        if (StringUtils.hasText(resolved)) {
            return resolved;
        }

        return null;
    }

    /**
     * Map the detailed attributes block including indexed and referential values.
     */
    private ProductAttributesDto mapAttributes(Product product, VerticalConfig vConfig, DomainLanguage domainLanguage) {
        ProductAttributes attributes = product.getAttributes();
        List<ProductClassifiedAttributeGroupDto> classifiedAttributes = mapClassifiedAttributes(product, vConfig,
                domainLanguage);
        if (attributes == null) {
            return new ProductAttributesDto(Collections.emptyMap(), Collections.emptyMap(), classifiedAttributes, Collections.emptyMap());
        }
        Set<String> excluded = resolveExcludedAttributes(vConfig);
        Map<String, ProductIndexedAttributeDto> indexed;
        if (attributes.getIndexed() == null) {
            indexed = Collections.emptyMap();
        } else {
            indexed = new LinkedHashMap<>();
            attributes.getIndexed().forEach((key, value) -> {
                if (!excluded.contains(key)) {
                    indexed.put(key, mapIndexedAttribute(value, vConfig, domainLanguage));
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

        return new ProductAttributesDto(referential, indexed, classifiedAttributes, allAttributes);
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
            DomainLanguage domainLanguage) {
        if (product == null || product.getAttributes() == null || vConfig == null) {
            return Collections.emptyList();
        }
        List<AttributesFeatureGroups> groups = icecatService.features(vConfig, resolveIcecatLanguage(domainLanguage),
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
                            group.getName(),
                            mapAttributeList(filteredAttributes),
                            mapAttributeList(features),
                            mapAttributeList(unFeatures));
                })
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
    }

    private String resolveIcecatLanguage(DomainLanguage domainLanguage) {
        return domainLanguage == null ? DomainLanguage.en.languageTag() : domainLanguage.languageTag();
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
     */
    private ProductDatasourcesDto mapDatasources(Product product) {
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

        return new ProductDatasourcesDto(datasourceCodes, product.getDescriptionsByDatasource(), resolveFavicons(product),
                datasourceAttributionService.describe(sourceNames, product.getSourceAttributions()));
    }

    private Map<String, String> resolveFavicons(Product product) {
        if (product.getDescriptionsByDatasource() == null || product.getDescriptionsByDatasource().isEmpty()) {
            return Collections.emptyMap();
        }

        Map<String, String> favicons = new LinkedHashMap<>();
        for (String datasource : product.getDescriptionsByDatasource().keySet()) {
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
     * Only an ImpactScore of the vertical's current methodology is exposed (design
     * {@code docs/impactscore/v2-design.md}, section 4.2): the product's version is
     * {@code impactScoreMeta.methodologyVersion}, or 1 for a legacy score without metadata. When it differs from the
     * vertical's effective version, or when a product without offers was assessed with another revision of the matrix
     * ({@code impactScoreMeta.methodologyRevision}, missing included, GOU-4734), {@code ecoscore},
     * {@code scores.ECOSCORE} and {@code ranking} are left out and {@code impactScore} says {@code NOT_RATED}
     * ({@code OUTDATED_METHOD}). See {@link ImpactScoreConfig#isCurrentMethodology(ImpactScoreConfig, Product)}.
     */
    private ProductScoresDto mapScores(Product product, DomainLanguage domainLanguage, VerticalConfig vConf,
            Map<Long, ProductReferenceDto> referencedProducts) {
        VerticalConfig methodologyVertical = methodologyVertical(product, vConf);
        ImpactScoreConfig impactScoreConfig = methodologyVertical == null ? null
                : methodologyVertical.getImpactScoreConfig();
        boolean currentMethodology = ImpactScoreConfig.isCurrentMethodology(impactScoreConfig, product);
        Map<String, ProductScoreDto> scores = product.getScores() == null
                ? Collections.emptyMap()
                : product.getScores().entrySet().stream()
                        .filter(entry -> currentMethodology || !Product.ECOSCORE_NAME.equals(entry.getKey()))
                        .collect(Collectors.toMap(Entry::getKey,
                                entry -> mapScore(entry.getValue(), domainLanguage, vConf, referencedProducts),
                                (left, right) -> right,
                                LinkedHashMap::new));
        ProductScoreDto ecoscore = !currentMethodology || product.ecoscore() == null
                ? null
                : mapScore(product.ecoscore(), domainLanguage, vConf, referencedProducts);
        ProductRankingDto ranking = currentMethodology ? mapRanking(product, referencedProducts) : null;
        ProductImpactScoreStatusDto impactScore = impactScoreConfig == null ? null
                : mapImpactScoreStatus(product, impactScoreConfig, currentMethodology);
        return new ProductScoresDto(scores, ecoscore, ranking, impactScore);
    }

    /**
     * The product's ImpactScore when it may be shown, that is when it belongs to the vertical's current methodology
     * (design {@code docs/impactscore/v2-design.md}, 4.2).
     *
     * @param product the product
     * @param vConf   the product's vertical, {@code null} when unknown
     * @return the ECOSCORE score, or {@code null} when absent or of another methodology version or revision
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
     * @param product            the product
     * @param impactScoreConfig  the vertical's ImpactScore configuration
     * @param currentMethodology whether the product was assessed with the vertical's current methodology
     * @return the status, never {@code null}
     */
    private ProductImpactScoreStatusDto mapImpactScoreStatus(Product product, ImpactScoreConfig impactScoreConfig,
            boolean currentMethodology) {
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
        if (rated && ranking != null && ranking.getGlobalCount() > 0) {
            position = ranking.getGlobalPosition();
            ratedCount = ranking.getGlobalCount();
            if (ranking.getGlobalCount() > 1 && ecoscore.getRanking() != null) {
                // Percent rounded down, so that it agrees with the label computed on the exact share
                betterThanPercent = ImpactScorePosition.betterThanPercent(ecoscore.getRanking(), ratedCount);
                level = impactScoreConfig.positionLevel(
                        ImpactScorePosition.betterThan(ecoscore.getRanking(), ratedCount), ratedCount);
            }
        }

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
                ImpactScoreBrandCriteriaMapping.productBrandCriteria(product, impactScoreConfig, rated));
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
     * stale offers included.
     */
    private ProductOffersDto mapOffers(Product product) {
        AggregatedPrices aggregatedPrices = offerFreshnessService.freshPrices(product);
        String gtin = product.gtin();
        ProductAggregatedPriceDto bestPrice = aggregatedPrices == null ? null
                : mapAggregatedPrice(aggregatedPrices.getMinPrice(), gtin);
        ProductAggregatedPriceDto bestNew = aggregatedPrices == null ? null
                : mapAggregatedPrice(aggregatedPrices.bestNewOffer(), gtin);
        ProductAggregatedPriceDto bestOccasion = aggregatedPrices == null ? null
                : mapAggregatedPrice(aggregatedPrices.bestOccasionOffer(), gtin);
        ProductAggregatedPriceDto headlineOffer = mapAggregatedPrice(
                OfferFreshnessService.headlineOffer(aggregatedPrices), gtin);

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
                                            .map(offer -> mapAggregatedPrice(offer, gtin))
                                            .collect(Collectors.toList()),
                                    (left, right) -> right,
                                    () -> new EnumMap<>(ProductCondition.class)));
            newHistory = mapPriceHistory(aggregatedPrices.getNewPricehistory());
            occasionHistory = mapPriceHistory(aggregatedPrices.getOccasionPricehistory());
            newMerchantHistory = mapMerchantPriceHistory(aggregatedPrices, ProductCondition.NEW);
            occasionMerchantHistory = mapMerchantPriceHistory(aggregatedPrices, ProductCondition.OCCASION);
            newTrend = mapPriceTrend(computePriceTrend(aggregatedPrices.getNewPricehistory(),
                    aggregatedPrices.bestNewOffer(), aggregatedPrices.getTrends(), ProductCondition.NEW));
            occasionTrend = mapPriceTrend(computePriceTrend(aggregatedPrices.getOccasionPricehistory(),
                    aggregatedPrices.bestOccasionOffer(), aggregatedPrices.getTrends(), ProductCondition.OCCASION));
        }

        Integer offersCount = aggregatedPrices == null ? product.getOffersCount() : aggregatedPrices.getOffers().size();

        // Amazon search link (GOU-1396): only on a product without any fresh offer, i.e. exactly when the
        // mapped offer block is empty; never counted as an offer.
        boolean hasOffers = (offersCount != null && offersCount > 0) || bestPrice != null
                || offersByCondition.values().stream().anyMatch(list -> list != null && !list.isEmpty());
        String amazonSearchLink = amazonSearchLinkService.buildContribLink(gtin, hasOffers);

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
                offerFreshnessService.lastOfferSeen(product.getPrice(), ProductCondition.NEW),
                offerFreshnessService.lastOfferSeen(product.getPrice(), ProductCondition.OCCASION),
                headlineOffer);
    }

    /**
     * Retrieve a paginated list of products and map them to DTOs.
     *
     * @param pageable       pagination configuration
     * @param locale         locale requested by the caller
     * @param includes       optional set of components to include
     * @param aggregation    aggregation configuration (currently ignored but
     *                       reserved for future use)
     * @param domainLanguage domain language requested by the caller
     * @return page of mapped products
     */
    /**
     * Execute a paginated search on products and convert the results to DTOs
     * alongside aggregation metadata.
     *
     * @param pageable       pagination information requested by the caller
     * @param locale         locale resolved for the request
     * @param includes       requested DTO components
     * @param aggregation    optional aggregation definition
     * @param domainLanguage requested domain language
     * @param verticalId     optional vertical identifier
     * @param query          optional free text query
     * @param filters        optional search filters applied on the Elasticsearch
     *                       query
     * @return response payload containing paginated products and aggregations
     */
    public ProductSearchResponseDto searchProducts(Pageable pageable, Locale locale, Set<String> includes,
            AggregationRequestDto aggregation, DomainLanguage domainLanguage, String verticalId, String query,
            FilterRequestDto filters) {

        SearchService.SearchResult result = searchService.search(pageable, verticalId, query, aggregation, filters);
        SearchHits<Product> hits = result.hits();

        List<ProductDto> items = hits.getSearchHits().stream()
                .map(SearchHit::getContent)
                .map(product -> mapProduct(product, locale, includes, domainLanguage, false))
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
    private ProductGtinInfoDto mapGtinInfo(GtinInfo gtinInfo, DomainLanguage domainLanguage, Locale locale) {
        if (gtinInfo == null) {
            return null;
        }

        BarcodeType upcType = gtinInfo.detectOriginalBarcodeType().orElse(gtinInfo.getUpcType());

        String countryCode = gtinInfo.getCountry();
        if (!StringUtils.hasText(countryCode)) {
            return new ProductGtinInfoDto(upcType, null, null, null);
        }

        ULocale displayLocale = resolveDisplayLocale(domainLanguage, locale);
        String countryName = new ULocale("", countryCode).getDisplayCountry(displayLocale);
        String countryFlagUrl = "/images/flags/" + countryCode.toLowerCase(Locale.ROOT) + ".webp";

        return new ProductGtinInfoDto(upcType, countryCode, countryName, countryFlagUrl);
    }

    /**
     * Resolve the ICU locale used to display country names.
     */
    private ULocale resolveDisplayLocale(DomainLanguage domainLanguage, Locale locale) {
        if (domainLanguage != null && StringUtils.hasText(domainLanguage.languageTag())) {
            return ULocale.forLanguageTag(domainLanguage.languageTag());
        }
        if (locale != null) {
            return ULocale.forLocale(locale);
        }
        return ULocale.getDefault();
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
     */
    /**
     * Map indexed attributes which include localisation hints and scoring flags.
     *
     * <p>
     * This method applies defensive null handling to prevent NPE when
     * AttributeConfig
     * entries have missing or incomplete name fields. Fallback order:
     * <ol>
     * <li>Requested locale from domainLanguage</li>
     * <li>'default' locale if requested locale missing</li>
     * <li>Raw attribute key if name field is null</li>
     * </ol>
     *
     * @param attribute      the indexed attribute to map
     * @param vConfig        the vertical configuration containing attribute
     *                       metadata
     * @param domainLanguage the requested domain language for localisation
     * @return the mapped DTO or null if the input attribute is null
     */
    private ProductIndexedAttributeDto mapIndexedAttribute(IndexedAttribute attribute, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        if (attribute == null) {
            return null;
        }

        String displayName = attribute.getName();

        AttributeConfig config = resolveIndexedAttributeConfig(attribute.getName(), vConfig);
        String verticalId = vConfig == null ? null : vConfig.getId();

        if (config != null) {

            // Defensive null handling: check if getName() returns null
            if (config.getName() == null) {
                logger.warn(
                        "AttributeConfig.getName() is null for attribute key='{}', vertical='{}', locale='{}'. Falling back to attribute key.",
                        attribute.getName(),
                        verticalId,
                        domainLanguage.languageTag());
                displayName = attribute.getName(); // Fallback to attribute key
            } else {
                // Try to get the requested locale
                String requestedLocale = domainLanguage.languageTag();
                String localisedName = config.getName().get(requestedLocale);

                if (localisedName == null) {
                    // Requested locale missing, try 'default' locale
                    localisedName = config.getName().get(DEFAULT_LANGUAGE_KEY);

                    if (localisedName == null) {
                        // Even 'default' locale missing, fall back to attribute key
                        logger.warn(
                                "AttributeConfig missing both locale '{}' and 'default' for attribute key='{}', vertical='{}'. Available locales: {}. Falling back to attribute key.",
                                requestedLocale,
                                attribute.getName(),
                                verticalId,
                                config.getName().keySet());
                        localisedName = attribute.getName();
                    } else {
                        // Successfully fell back to 'default' locale
                        logger.debug(
                                "AttributeConfig missing locale '{}' for attribute key='{}', vertical='{}'. Using 'default' locale.",
                                requestedLocale,
                                attribute.getName(),
                                verticalId);
                    }
                }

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
                config == null || domainLanguage == null ? null
                        : config.valueLabel(attribute.getValue(), domainLanguage.languageTag()));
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
                pdfInfo == null ? null : pdfInfo.getLanguage(),
                pdfInfo == null ? null : pdfInfo.getLanguageConfidence());
    }

    /**
     * Map aggregated price data and rebuild the affiliation link when needed. The product GTIN is carried by the
     * affiliation token so that the click is recorded with the product it comes from.
     */
    private ProductAggregatedPriceDto mapAggregatedPrice(AggregatedPrice price, String gtin) {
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
                price.getOfferName(),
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
                price.getShippingTime());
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
    private ProductScoreDto mapScore(Score score, DomainLanguage domainLanguage, VerticalConfig vConf,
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
                title = localise(nudgeToolScore.getTitle(), domainLanguage);
                description = localise(nudgeToolScore.getDescription(), domainLanguage);
            }
            if (!StringUtils.hasText(title)) {
                logger.debug("No attribute-backed metadata found for score {}", score.getName());
                title = score.getName();
            }
        } else {
            title = localise(attributeConfig.getScoreTitle(), domainLanguage);
            if (!StringUtils.hasText(title)) {
                title = localise(attributeConfig.getName(), domainLanguage);
            }
            description = localise(attributeConfig.getScoreDescription(), domainLanguage);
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
     * Convenience overload to localise string attributes when no display locale is
     * available.
     */
    private String localise(Localisable<String, String> localisable, DomainLanguage domainLanguage) {
        return resolveLocalisedString(localisable, domainLanguage, null);
    }

    /**
     * Resolve a string localisable by delegating to
     * {@link #resolveLocalised(Localisable, DomainLanguage, Locale)}.
     */
    private String resolveLocalisedString(Localisable<String, String> localisable, DomainLanguage domainLanguage,
            Locale locale) {
        ResolvedLocalisedValue<String> resolved = resolveLocalised(localisable, domainLanguage, locale);
        return resolved.value();
    }

    /**
     * Resolve the best matching value from a {@link Localisable} structure.
     */
    private <T> ResolvedLocalisedValue<T> resolveLocalised(Localisable<String, T> localisable,
            DomainLanguage domainLanguage, Locale locale) {
        if (localisable == null || localisable.isEmpty()) {
            return new ResolvedLocalisedValue<>(null, null);
        }
        for (String key : candidateLanguageKeys(domainLanguage, locale)) {
            if (localisable.containsKey(key)) {
                T value = localisable.get(key);
                if (value != null) {
                    return new ResolvedLocalisedValue<>(key, value);
                }
            }
        }
        Optional<Entry<String, T>> fallback = localisable.entrySet().stream()
                .filter(entry -> entry.getValue() != null)
                .findFirst();
        return fallback.map(entry -> new ResolvedLocalisedValue<>(entry.getKey(), entry.getValue()))
                .orElseGet(() -> new ResolvedLocalisedValue<>(null, null));
    }

    /**
     * Build a deterministic list of language keys used to look up localised values.
     */
    private Set<String> candidateLanguageKeys(DomainLanguage domainLanguage, Locale locale) {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        if (domainLanguage != null) {
            String iso = domainLanguage.name();
            String tag = domainLanguage.languageTag();
            String normalizedTag = tag.replace('_', '-');
            keys.add(iso);
            keys.add(iso.toLowerCase(Locale.ROOT));
            keys.add(iso.toUpperCase(Locale.ROOT));
            keys.add(tag);
            keys.add(tag.toLowerCase(Locale.ROOT));
            keys.add(normalizedTag);
            keys.add(normalizedTag.toLowerCase(Locale.ROOT));
            if (normalizedTag.contains("-")) {
                String base = normalizedTag.substring(0, normalizedTag.indexOf('-'));
                keys.add(base);
                keys.add(base.toLowerCase(Locale.ROOT));
            }
        }
        if (locale != null) {
            String language = locale.getLanguage();
            if (language != null && !language.isBlank()) {
                keys.add(language);
                keys.add(language.toLowerCase(Locale.ROOT));
            }
            String localeTag = locale.toLanguageTag();
            if (localeTag != null && !localeTag.isBlank()) {
                keys.add(localeTag);
                keys.add(localeTag.toLowerCase(Locale.ROOT));
            }
        }
        keys.add(DEFAULT_LANGUAGE_KEY);
        return keys;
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

    /**
     * Small value object capturing the resolved key and value for localisation
     * lookups.
     */
    private record ResolvedLocalisedValue<T>(String key, T value) {
    }
}
