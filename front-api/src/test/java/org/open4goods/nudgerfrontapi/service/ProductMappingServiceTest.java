package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.offset;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.vertical.ImpactScoreBreakdown;
import org.open4goods.model.vertical.ImpactScoreNotApplicableRule;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreGradeDto;
import org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationCriterionDto;
import org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImpactScoreCriterionDto;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.mockito.MockedStatic;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.icecat.services.IcecatService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceConfidence;
import org.open4goods.nudgerfrontapi.dto.product.ProductAttributeSourceDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductIndexedAttributeDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductPdfDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductSourcedAttributeDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductValueProvenanceDto;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.constants.CacheConstants;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.Localisable;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.GtinInfo;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.LineSummary;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.SourceAttribution;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.TwinPrices;
import org.open4goods.model.product.VariantPrices;
import org.open4goods.model.product.ProductTexts;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.PdfInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScorePositionLabel;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.NudgeToolConfig;
import org.open4goods.model.vertical.NudgeToolScore;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.EditionWebConfig;
import org.open4goods.nudgerfrontapi.config.properties.AmazonSearchLinkProperties;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.config.properties.MerchantDomainsProperties;
import org.open4goods.nudgerfrontapi.config.properties.FactualSummaryProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.controller.api.ProductController;
import org.open4goods.nudgerfrontapi.dto.product.PriceTrendState;
import org.open4goods.nudgerfrontapi.dto.product.ProductAggregatedPriceDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductResourcesDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImageDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductImpactScoreStatusDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductNamesDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductOffersDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductScoreDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductSourceDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.TwinAttribute;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantLines;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductBaseDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDuplicateGroupDto;
import org.open4goods.nudgerfrontapi.service.css.CssDuplicateOffers;
import org.open4goods.nudgerfrontapi.service.css.CssEligibilityService;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.format.support.FormattingConversionService;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

class ProductMappingServiceTest {

    private ProductRepository repository;
    private ProductMappingService service;
    private ApiProperties apiProperties;
    private VerticalsConfigService verticalsConfigService;
    private AffiliationService affiliationService;
    private IcecatService icecatService;
    private SearchService searchService;
    private CacheManager cacheManager;
    private ProductTimelineService productTimelineService;
    private OfferFreshnessService offerFreshnessService;
    private DatasourceAttributionService datasourceAttributionService;
    private MasterCanonicalProperties masterCanonicalProperties;
    private CommercialNameProperties commercialNameProperties;
    private AffiliationPartnerService affiliationPartnerService;
    private BrandPageService brandPageService;
    private SameProductProperties sameProductProperties;
    private VariantsProperties variantsProperties;

    @BeforeEach
    void setUp() {
        repository = mock(ProductRepository.class);
        apiProperties = new ApiProperties();
        apiProperties.setResourceRootPath("https://static.example");
        verticalsConfigService = mock(VerticalsConfigService.class);
        affiliationService = mock(AffiliationService.class);
        icecatService = mock(IcecatService.class);
        searchService = mock(SearchService.class);
        cacheManager = mock(CacheManager.class);
        productTimelineService = new ProductTimelineService();
        CaffeineCache referenceCache = new CaffeineCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME,
                Caffeine.newBuilder().maximumSize(100).build());
        when(cacheManager.getCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)).thenReturn(referenceCache);
        offerFreshnessService = new OfferFreshnessService(new OfferFreshnessProperties());
        datasourceAttributionService = new DatasourceAttributionService(mock(RestClient.class));
        masterCanonicalProperties = new MasterCanonicalProperties();
        commercialNameProperties = new CommercialNameProperties();
        affiliationPartnerService = mock(AffiliationPartnerService.class);
        brandPageService = mock(BrandPageService.class);
        when(brandPageService.servedSlug(anyString())).thenReturn(java.util.Optional.empty());
        sameProductProperties = new SameProductProperties();
        variantsProperties = new VariantsProperties();
        service = newService(datasourceAttributionService);
    }

    private ProductMappingService newService(DatasourceAttributionService attributionService) {
        ProductSeoMetaService seoMetaService = new ProductSeoMetaService(offerFreshnessService,
                new ProductCommercialNameService(commercialNameProperties));
        ProductDuplicateGroupService duplicateGroupService = new ProductDuplicateGroupService(masterCanonicalProperties);
        SameProductViewService viewService = new SameProductViewService(verticalsConfigService, sameProductProperties,
                variantsProperties);
        return new ProductMappingService(repository, apiProperties,
                verticalsConfigService, searchService, affiliationService, icecatService, cacheManager,
                productTimelineService, seoMetaService, offerFreshnessService,
                new AmazonSearchLinkService(new AmazonSearchLinkProperties(), affiliationService), attributionService,
                new ProductFactualSummaryService(offerFreshnessService, repository,
                        new FactualSummaryProperties()),
                duplicateGroupService,
                new MerchantDomainsService(mock(RestClient.class), new MerchantDomainsProperties(),
                        affiliationPartnerService, offerFreshnessService, java.time.Clock.systemUTC()),
                brandPageService, new EditionIndexingService(apiProperties, offerFreshnessService, seoMetaService,
                        duplicateGroupService),
                viewService, new ProductNearModelService(repository, viewService),
                new ProductVariantsService(verticalsConfigService, variantsProperties, offerFreshnessService,
                        repository));
    }

    @Test
    void identityGivesTheBrandSlugOnlyWhenTheBrandPageServesIt() throws Exception {
        // GOU-4661: the slug comes from BrandPageService.servedSlug, null when the brand page would answer 404.
        long served = 4006381333931L;
        Product samsung = new Product(served);
        samsung.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Samsung");
        when(repository.getByIdWithoutEmbedding(served)).thenReturn(samsung);
        when(brandPageService.servedSlug("Samsung")).thenReturn(java.util.Optional.of("samsung"));
        long notServed = 4006381333948L;
        Product acme = new Product(notServed);
        acme.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "ACME");
        when(repository.getByIdWithoutEmbedding(notServed)).thenReturn(acme);

        ProductDto dto = service.getProduct(served, Set.of("identity"), Edition.FR_FR);
        assertThat(dto.identity().brand()).isEqualTo("Samsung");
        assertThat(dto.identity().brandSlug()).isEqualTo("samsung");
        assertThat(service.getProduct(notServed, Set.of("identity"), Edition.FR_FR)
                .identity().brandSlug()).isNull();
    }

    @Test
    void indexedAttributeOfProductWithoutVerticalKeepsItsCatalogLabel() throws Exception {
        // GOU-3702: a laptop without vertical, enriched by fr-indice-reparabilite, showed "REPAIRABILITY_INDEX".
        long gtin = 4711387831861L;
        Product product = new Product(gtin);
        IndexedAttribute index = new IndexedAttribute("REPAIRABILITY_INDEX", "9.4");
        index.setNumericValue(9.4);
        product.getAttributes().getIndexed().put("REPAIRABILITY_INDEX", index);
        IndexedAttribute unknown = new IndexedAttribute("UNKNOWN_KEY", "x");
        product.getAttributes().getIndexed().put("UNKNOWN_KEY", unknown);

        org.open4goods.model.vertical.AttributeConfig catalogConfig = new org.open4goods.model.vertical.AttributeConfig();
        catalogConfig.setKey("REPAIRABILITY_INDEX");
        Localisable<String, String> label = new Localisable<>();
        label.put("default", "Repairability index");
        label.put("fr", "Indice de réparabilité");
        catalogConfig.setName(label);
        when(verticalsConfigService.getCatalogAttributeConfig("REPAIRABILITY_INDEX")).thenReturn(catalogConfig);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR);

        assertThat(dto.attributes().indexedAttributes().get("REPAIRABILITY_INDEX").name())
                .isEqualTo("Indice de réparabilité");
        assertThat(dto.attributes().indexedAttributes().get("UNKNOWN_KEY").name()).isEqualTo("UNKNOWN_KEY");
    }

    @Test
    void indexedValueCarriesTheLabelOfItsCodeInTheRequestedLanguageOnly() throws Exception {
        // ADR 0025 section 10: the label of a code, absent when the language or the code has none (D13)
        long gtin = 4711387831864L;
        Product product = new Product(gtin);
        product.setVertical("dishwasher");
        product.getAttributes().getIndexed().put("INSTALLATION_TYPE",
                new IndexedAttribute("INSTALLATION_TYPE", "FREE_STANDING"));
        product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", "UNLISTED"));

        org.open4goods.model.vertical.AttributeConfig installation = new org.open4goods.model.vertical.AttributeConfig();
        installation.setKey("INSTALLATION_TYPE");
        Localisable<String, String> labels = new Localisable<>();
        labels.put("fr", "Pose libre");
        labels.put("de", "Freistehend");
        installation.setValues(Map.of("FREE_STANDING", labels));
        org.open4goods.model.vertical.AttributeConfig colour = new org.open4goods.model.vertical.AttributeConfig();
        colour.setKey("COLOR");
        colour.setValues(Map.of("BLACK", labels));
        VerticalConfig dishwasher = new VerticalConfig();
        dishwasher.setId("dishwasher");
        dishwasher.setAttributesConfig(new org.open4goods.model.vertical.AttributesConfig(List.of(installation, colour)));
        when(verticalsConfigService.getConfigById("dishwasher")).thenReturn(dishwasher);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        Map<String, ProductIndexedAttributeDto> french = service
                .getProduct(gtin, Set.of("attributes"), Edition.FR_FR).attributes()
                .indexedAttributes();
        Map<String, ProductIndexedAttributeDto> austrian = service
                .getProduct(gtin, Set.of("attributes"), Edition.DE_AT).attributes()
                .indexedAttributes();

        assertThat(french.get("INSTALLATION_TYPE").value()).isEqualTo("FREE_STANDING");
        assertThat(french.get("INSTALLATION_TYPE").label()).isEqualTo("Pose libre");
        assertThat(french.get("COLOR").label()).isNull();
        assertThat(austrian.get("INSTALLATION_TYPE").label()).isEqualTo("Freistehend");
        @SuppressWarnings("unchecked")
        Map<String, Object> json = new ObjectMapper().convertValue(austrian.get("COLOR"), Map.class);
        assertThat(json).doesNotContainKey("label");
    }

    @Test
    void indexedValueIsUnverifiedWhenLowOrBelowScoreMinConfidence() throws Exception {
        // GOU-3942: LOW is never verified; MEDIUM is below a HIGH threshold; HIGH meets it.
        long gtin = 4711387831862L;
        Product product = new Product(gtin);
        product.setVertical("laptop");
        product.getAttributes().getIndexed().put("GPU_MODEL", provenanced("GPU_MODEL", SourceConfidence.LOW));
        product.getAttributes().getIndexed().put("RAM", provenanced("RAM", SourceConfidence.MEDIUM));
        product.getAttributes().getIndexed().put("WEIGHT", provenanced("WEIGHT", SourceConfidence.HIGH));
        product.getAttributes().getIndexed().put("CPU", provenanced("CPU", SourceConfidence.MEDIUM));

        VerticalConfig laptop = new VerticalConfig();
        laptop.setId("laptop");
        org.open4goods.model.vertical.AttributesConfig attrsConfig = new org.open4goods.model.vertical.AttributesConfig();
        attrsConfig.setConfigs(List.of(governed("GPU_MODEL", null), governed("RAM", SourceConfidence.HIGH),
                governed("WEIGHT", SourceConfidence.HIGH), governed("CPU", SourceConfidence.MEDIUM)));
        laptop.setAttributesConfig(attrsConfig);
        when(verticalsConfigService.getConfigById("laptop")).thenReturn(laptop);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        Map<String, ProductIndexedAttributeDto> indexed = service
                .getProduct(gtin, Set.of("attributes"), Edition.FR_FR).attributes()
                .indexedAttributes();

        assertThat(indexed.get("GPU_MODEL").unverified()).isTrue();
        assertThat(indexed.get("RAM").unverified()).isTrue();
        assertThat(indexed.get("WEIGHT").unverified()).isFalse();
        assertThat(indexed.get("CPU").unverified()).isFalse();
        assertThat(indexed.get("RAM").provenance())
                .isEqualTo(new ProductValueProvenanceDto("ICECAT", 1765180800000L, SourceConfidence.MEDIUM));
    }

    @Test
    void indexedValueWithoutProvenanceKeepsItsResponse() throws Exception {
        // GOU-3942: a document aggregated before the provenance is not marked, and only the two fields are added.
        long gtin = 4711387831863L;
        Product product = new Product(gtin);
        IndexedAttribute weight = new IndexedAttribute("WEIGHT", "1.4");
        weight.setNumericValue(1.4);
        product.getAttributes().getIndexed().put("WEIGHT", weight);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductIndexedAttributeDto dto = service
                .getProduct(gtin, Set.of("attributes"), Edition.FR_FR).attributes()
                .indexedAttributes().get("WEIGHT");

        assertThat(dto.unverified()).isFalse();
        assertThat(dto.provenance()).isNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> json = new ObjectMapper().convertValue(dto, Map.class);
        assertThat(json).containsOnlyKeys("name", "value", "numericValue", "sourcing", "provenance", "unverified");
        assertThat(json.get("name")).isEqualTo("WEIGHT");
        assertThat(json.get("value")).isEqualTo("1.4");
        assertThat(json.get("numericValue")).isEqualTo(1.4);
    }

    private static IndexedAttribute provenanced(String key, SourceConfidence confidence) {
        IndexedAttribute attribute = new IndexedAttribute(key, "value");
        attribute.setProvenance(new ValueProvenance("ICECAT", "icecat.biz", key, 1, 1765180800000L, confidence));
        return attribute;
    }

    private static org.open4goods.model.vertical.AttributeConfig governed(String key, SourceConfidence scoreMin) {
        org.open4goods.model.vertical.AttributeConfig config = new org.open4goods.model.vertical.AttributeConfig();
        config.setKey(key);
        config.setGovernance(new AttributeGovernance(MatrixStatus.GOVERNED, List.of(), null, null, Set.of(), List.of(),
                scoreMin));
        return config;
    }

    @Test
    void attributesExcludedByDefaultConfigAreNotExposed() throws Exception {
        long gtin = 9782017148654L;
        Product product = new Product(gtin);
        org.open4goods.model.attribute.ProductAttribute decitre = new org.open4goods.model.attribute.ProductAttribute();
        decitre.setName("CLASSIFICATION DECITRE 1");
        decitre.setValue("Romans");
        org.open4goods.model.attribute.ProductAttribute editeur = new org.open4goods.model.attribute.ProductAttribute();
        editeur.setName("EDITEUR");
        editeur.setValue("Hachette");
        Map<String, org.open4goods.model.attribute.ProductAttribute> all = new HashMap<>();
        all.put("CLASSIFICATION DECITRE 1", decitre);
        all.put("EDITEUR", editeur);
        product.getAttributes().setAll(all);

        VerticalConfig defaultConfig = new VerticalConfig();
        org.open4goods.model.vertical.AttributesConfig attrsConfig = new org.open4goods.model.vertical.AttributesConfig();
        attrsConfig.setExclusions(Set.of("CLASSIFICATION DECITRE 1"));
        defaultConfig.setAttributesConfig(attrsConfig);
        when(verticalsConfigService.getDefaultConfig()).thenReturn(defaultConfig);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR);

        assertThat(dto.attributes().allAttributes()).containsOnlyKeys("EDITEUR");
    }

    @Test
    void getProductReturnsDtoWithBase() throws Exception {
        long gtin = 321L;
        Product product = new Product(gtin);
        product.setCreationDate(1L);
        product.setLastChange(2L);
        GtinInfo gtinInfo = new GtinInfo();
        gtinInfo.setCountry("FR");
        product.setGtinInfos(gtinInfo);
        product.setCoverImagePath("/covers/main.jpg");
        product.setOfferNames(Set.of("Eco Phone"));
        Score ecoscore = new Score("ECOSCORE", 12.5);
        HashMap<String, Score> scores = new HashMap<>();
        scores.put("ECOSCORE", ecoscore);
        product.setScores(scores);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("base"), Edition.FR_FR);

        assertThat(dto.base()).isNotNull();
        assertThat(dto.base().gtin()).isEqualTo(gtin);
        assertThat(dto.base().gtinInfo()).isNotNull();
        assertThat(dto.base().gtinInfo().countryCode()).isEqualTo("FR");
        assertThat(dto.base().gtinInfo().countryName()).isEqualTo("France");
        assertThat(dto.base().gtinInfo().countryFlagUrl()).isEqualTo("/images/flags/fr.webp");
        assertThat(dto.base().coverImagePath()).isEqualTo("https://static.example/covers/main.jpg");
        assertThat(dto.base().bestName()).isEqualTo("Eco Phone");
        assertThat(dto.base().ecoscoreValue()).isEqualTo(12.5);
        assertThat(dto.resources()).isNull();
    }

    @Test
    void datasourcesFacetHidesTechnicalCompletionMarkers() throws Exception {
        long gtin = 322L;
        Product product = new Product(gtin);
        product.getDatasourceCodes().put("eprel", 10L);
        product.getDatasourceCodes().put("eprel.searchSignature", -42L);
        product.getDatasourceCodes().put("wikidata.org.miss", 20L);
        product.getDatasourceCodes().put("rakuten.com", 30L);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("datasources"), Edition.FR_FR);

        assertThat(dto.datasources().datasourceCodes()).containsOnlyKeys("eprel", "rakuten.com");
        assertThat(product.getDatasourceCodes()).containsKey("eprel.searchSignature");
    }

    /** The merchants write in French: only the French editions get their descriptions (GOU-5356). */
    @Test
    void merchantDescriptionsAreGivenToTheFrenchEditionsOnly() throws Exception {
        long gtin = 323L;
        Product product = new Product(gtin);
        product.getDatasourceCodes().put("fnac.com", 30L);
        product.getDescriptionsByDatasource().put("fnac.com", "Four encastrable. Remise permanente de 5%");
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        for (Edition edition : Edition.values()) {
            ProductDto dto = service.getProduct(gtin, Set.of("datasources"), edition);

            assertThat(dto.datasources().datasourceCodes()).containsOnlyKeys("fnac.com");
            if (edition == Edition.FR_FR || edition == Edition.FR_BE) {
                assertThat(dto.datasources().descriptions())
                        .containsExactly(Map.entry("fnac.com", "Four encastrable. Remise permanente de 5%"));
            } else {
                assertThat(dto.datasources().descriptions()).as(edition.tag()).isEmpty();
                assertThat(dto.datasources().favicons()).as(edition.tag()).isEmpty();
            }
        }
    }

    /**
     * GOU-2302: each source of the product is described once, with the licence and attribution its datasource
     * configuration states (read from the api {@code GET /datasources}, keyed there by file name); a source that
     * states none gets null fields, never a guessed licence, and the technical completion keys are not sources.
     */
    @Test
    void datasourcesExposeTheAttributionOnlyForTheSourcesThatStateIt() throws Exception {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://api.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://api.test/datasources")).andRespond(withSuccess("""
                {
                  "fr-indice-durabilite.yml": {
                    "name": "fr-indice-durabilite",
                    "portalUrl": "https://www.data.gouv.fr/fr/datasets/indice-de-durabilite/",
                    "license": "Licence Ouverte 2.0",
                    "licenseUrl": "https://www.etalab.gouv.fr/licence-ouverte-open-licence/",
                    "attribution": "Producteurs, via data.gouv.fr",
                    "logLevel": {"levelInt": 30000, "levelStr": "WARN"},
                    "validationFields": ["GTIN"],
                    "csvDatasource": null
                  },
                  "icecat.biz.yml": {
                    "name": "icecat.biz",
                    "favico": "https://icecat.biz/favicon.ico?v=2",
                    "license": null,
                    "licenseUrl": "",
                    "attribution": "  "
                  }
                }
                """, MediaType.APPLICATION_JSON));
        DatasourceAttributionService attributionService = new DatasourceAttributionService(builder.build());
        attributionService.refresh();
        server.verify();

        long gtin = 323L;
        Product product = new Product(gtin);
        product.getDatasourceCodes().put("icecat.biz", 10L);
        product.getDatasourceCodes().put("fr-indice-durabilite", 20L);
        product.getDatasourceCodes().put(Product.ICECAT_MISS_CODE, 30L);
        // GOU-3302: the record of a credited source is exposed, never the one of a source that is not credited.
        product.getSourceAttributions().put("fr-indice-durabilite", new SourceAttribution("3600000000001",
                "https://www.data.gouv.fr/fr/datasets/indice-de-durabilite/#3600000000001", 1_764_460_800_000L,
                1_764_547_200_000L, "h1"));
        product.getSourceAttributions().put("icecat.biz",
                new SourceAttribution("1", "https://icecat.biz/p/1", 1L, 2L, "h2"));
        // Attributed without datasource code: still listed.
        product.getSourceAttributions().put("fr-indice-reparabilite",
                new SourceAttribution("42", null, null, 3L, "h3"));
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = newService(attributionService)
                .getProduct(gtin, Set.of("datasources"), Edition.FR_FR);

        assertThat(dto.datasources().sources()).containsExactly(
                new ProductSourceDto("fr-indice-durabilite", "https://www.data.gouv.fr/fr/datasets/indice-de-durabilite/",
                        "Licence Ouverte 2.0", "https://www.etalab.gouv.fr/licence-ouverte-open-licence/",
                        "Producteurs, via data.gouv.fr",
                        "https://www.data.gouv.fr/fr/datasets/indice-de-durabilite/#3600000000001",
                        1_764_460_800_000L, 1_764_547_200_000L),
                new ProductSourceDto("fr-indice-reparabilite", null, null, null, null),
                new ProductSourceDto("icecat.biz", null, null, null, null));
    }

    /**
     * GOU-5506: the page credits the sources of the values it shows from its twins, once and without a record, which it
     * does not have. A page that shows none of them lists its own sources only.
     */
    @Test
    void theSourcesOfTheShownTwinValuesAreCreditedWithoutRecord() throws Exception {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://api.test");
        MockRestServiceServer.bindTo(builder).build().expect(requestTo("http://api.test/datasources"))
                .andRespond(withSuccess("""
                        {"registry.yml": {"name": "registry", "portalUrl": "https://registry.example",
                         "license": "Licence Ouverte 2.0", "attribution": "Registre"},
                         "own.yml": {"name": "own", "license": "ODbL"}}
                        """, MediaType.APPLICATION_JSON));
        DatasourceAttributionService attributionService = new DatasourceAttributionService(builder.build());
        attributionService.refresh();
        ProductMappingService credited = newService(attributionService);
        VerticalConfig hood = new VerticalConfig();
        hood.setId("hood");
        when(verticalsConfigService.getConfigById("hood")).thenReturn(hood);
        sameProductProperties.setEnabledVerticals(Set.of("hood"));
        long gtin = 4_000_000_000_001L;
        Product product = new Product(gtin);
        product.setVertical("hood");
        product.getSourceAttributions().put("own", new SourceAttribution("1", "https://own.example/1", 1L, 2L, "h"));
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("hood");
        group.setGtins(List.of("4000000000001", "4000000000002"));
        Map<String, TwinAttribute> twins = new LinkedHashMap<>();
        for (String datasource : List.of("registry", "registry", "OWN", "offerNames")) {
            twins.put("KEY_" + twins.size(), new TwinAttribute("4000000000002", "1", 1.0,
                    new ValueProvenance("MERCHANT", datasource, "path", null, 1L, null)));
        }
        // Stored, but of a page that is no longer joined: not shown, not credited
        twins.put("GONE", new TwinAttribute("4000000000003", "1", 1.0,
                new ValueProvenance("MERCHANT", "gone", "path", null, 1L, null)));
        group.setTwinAttributes(twins);
        product.setModelGroup(group);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        ProductSourceDto own = new ProductSourceDto("own", null, "ODbL", null, null, "https://own.example/1", 1L, 2L);
        Set<String> page = Set.of("attributes", "datasources");

        assertThat(credited.getProduct(gtin, page, Edition.FR_FR, true).datasources().sources()).containsExactly(own,
                new ProductSourceDto("registry", "https://registry.example", "Licence Ouverte 2.0", null, "Registre"));
        assertThat(credited.getProduct(gtin, page, Edition.FR_FR).datasources().sources()).containsExactly(own);
        assertThat(credited.mapProduct(product, page, Edition.FR_FR, false, true).datasources().sources())
                .containsExactly(own);
        sameProductProperties.setEnabledVerticals(Set.of());
        assertThat(credited.getProduct(gtin, page, Edition.FR_FR, true).datasources().sources()).containsExactly(own);
    }

    @Test
    void getProductUsesLocalizedDisplayNameForPreferredName() throws Exception {
        long gtin = 777L;
        Product product = new Product(gtin);
        ProductTexts names = new ProductTexts();
        Localisable<String, String> displayName = new Localisable<>();
        displayName.put("fr", "Localized display name");
        names.setDisplayName(displayName);
        product.setNames(names);
        product.setOfferNames(Set.of("Fallback offer"));

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("base"), Edition.FR_FR);

        assertThat(dto.base()).isNotNull();
        assertThat(dto.base().bestName()).isEqualTo("Localized display name");
    }

    @Test
    void getProductNamesIncludesBackendComputedMetaTitle() throws Exception {
        long gtin = 1234567890123L;
        Product product = new Product(gtin);
        product.setVertical("phones");
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "FAIRPHONE");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "6");
        ProductTexts names = new ProductTexts();
        Localisable<String, String> seoName = new Localisable<>();
        seoName.put("fr", "Fairphone 6");
        names.setSeoName(seoName);
        Localisable<String, String> storedDescription = new Localisable<>();
        storedDescription.put("fr", "Stored description");
        names.setMetaDescription(storedDescription);
        product.setNames(names);
        product.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", 14.25)));
        product.setOffersCount(1);

        VerticalConfig verticalConfig = new VerticalConfig();
        ProductI18nElements frI18n = new ProductI18nElements();
        frI18n.getUrl().setPrefix("|| smartphone | telephone-mobile ||");
        verticalConfig.getI18n().put("fr", frI18n);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(verticalsConfigService.getConfigByIdOrDefault("phones")).thenReturn(verticalConfig);
        when(verticalsConfigService.getConfigById("phones")).thenReturn(verticalConfig);

        ProductDto dto = service.getProduct(gtin, Set.of("names"), Edition.FR_FR);

        assertThat(dto.names()).isNotNull();
        assertThat(dto.names().metaTitle()).isEqualTo("Fairphone 6 : smartphone – avis, prix et impact");
        assertThat(dto.names().metaDescription())
                .isEqualTo("Fairphone 6, smartphone : score impact 14,3/20. Historique de prix et Impact Score sur Nudger.");
    }

    private Product brandModelProduct(long gtin, String vertical, String... offers) {
        Product product = new Product(gtin);
        product.setVertical(vertical);
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "SAMSUNG");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "BN5901247A-1");
        ProductTexts names = new ProductTexts();
        Localisable<String, String> displayName = new Localisable<>();
        displayName.put("fr", "SAMSUNG BN5901247A-1");
        names.setDisplayName(displayName);
        product.setNames(names);
        if (offers.length > 0) {
            AggregatedPrices prices = new AggregatedPrices();
            Set<AggregatedPrice> set = new HashSet<>();
            double amount = 10;
            for (String offer : offers) {
                AggregatedPrice price = new AggregatedPrice();
                price.setOfferName(offer);
                price.setPrice(amount++);
                set.add(price);
            }
            prices.setOffers(set);
            product.setPrice(prices);
        }
        return product;
    }

    @Test
    void displayNameUsesBestOfferNameWithoutVertical() throws Exception {
        long gtin = 5901247000001L;
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(
                brandModelProduct(gtin, null, "Batterie  \"\"Samsung\"\" 3000 mAh", "Autre"));

        ProductDto dto = service.getProduct(gtin, Set.of("names"), Edition.FR_FR);

        assertThat(dto.names().displayName()).isEqualTo("Batterie \"Samsung\" 3000 mAh");
    }

    @Test
    void anotherEditionNeverShowsAFrenchOfferName() throws Exception {
        String offer = "Batterie de rechange 3000 mAh";
        Product named = brandModelProduct(5901247000005L, null, offer);
        named.setOfferNames(Set.of(offer));
        // Neither brand nor model: the French site shows the offer name, the others the GTIN
        Product unnamed = new Product(5901247000006L);
        unnamed.setOfferNames(Set.of(offer));
        unnamed.setPrice(named.getPrice());
        unnamed.setNames(new ProductTexts());
        when(repository.getByIdWithoutEmbedding(named.getId())).thenReturn(named);
        when(repository.getByIdWithoutEmbedding(unnamed.getId())).thenReturn(unnamed);
        Set<String> facets = Set.of("base", "identity", "names");

        ProductDto austrian = service.getProduct(named.getId(), facets, Edition.DE_AT);
        ProductDto austrianUnnamed = service.getProduct(unnamed.getId(), facets, Edition.DE_AT);
        ProductDto frenchUnnamed = service.getProduct(unnamed.getId(), facets, Edition.FR_FR);

        assertThat(austrian.names().displayName()).isEqualTo("SAMSUNG BN5901247A-1");
        assertThat(austrian.base().bestName()).isEqualTo("SAMSUNG BN5901247A-1");
        assertThat(austrianUnnamed.names().displayName()).isEqualTo("5901247000006");
        assertThat(austrianUnnamed.base().bestName()).isEqualTo("5901247000006");
        assertThat(austrianUnnamed.toString()).doesNotContain("Batterie");
        assertThat(frenchUnnamed.names().displayName()).isEqualTo(offer);
        assertThat(frenchUnnamed.base().bestName()).isEqualTo(offer);
        // The offer names are in French: an edition in French shows them too
        assertThat(service.getProduct(unnamed.getId(), facets, Edition.FR_BE).names().displayName()).isEqualTo(offer);
    }

    @Test
    void displayNameTruncatesLongOfferName() throws Exception {
        long gtin = 5901247000002L;
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(
                brandModelProduct(gtin, null, "mot ".repeat(60)));

        ProductDto dto = service.getProduct(gtin, Set.of("names"), Edition.FR_FR);

        assertThat(dto.names().displayName().length()).isLessThanOrEqualTo(121);
        assertThat(dto.names().displayName()).endsWith("…");
    }

    @Test
    void displayNameUnchangedWithVertical() throws Exception {
        long gtin = 5901247000003L;
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(brandModelProduct(gtin, "tv", "Offre TV"));

        ProductDto dto = service.getProduct(gtin, Set.of("names"), Edition.FR_FR);

        assertThat(dto.names().displayName()).isEqualTo("SAMSUNG BN5901247A-1");
    }

    @Test
    void displayNameUnchangedWithoutNamedOffer() throws Exception {
        long gtin = 5901247000004L;
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(brandModelProduct(gtin, null));

        ProductDto dto = service.getProduct(gtin, Set.of("names"), Edition.FR_FR);

        assertThat(dto.names().displayName()).isEqualTo("SAMSUNG BN5901247A-1");
    }

    @Test
    void getProductNamesDropsManufacturerReferenceFromPageTitle() throws Exception {
        long gtin = 7333394145372L;
        Product product = new Product(gtin);
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "ELECTROLUX");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "E62LB200S 911572124");
        ProductTexts names = new ProductTexts();
        Localisable<String, String> pageTitle = new Localisable<>();
        pageTitle.put("fr", "ELECTROLUX E62LB200S 911572124");
        names.setPageTitle(pageTitle);
        product.setNames(names);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("names"), Edition.FR_FR);

        assertThat(dto.names().pageTitle()).isEqualTo("ELECTROLUX E62LB200S");
        assertThat(dto.names().metaTitle()).isEqualTo("Electrolux E62LB200S – avis, prix et impact");
        assertThat(dto.names().metaTitle()).doesNotContain("911572124");
    }

    /** Product whose stored display name, card name and page title are all {@code storedName}. */
    private Product namedProduct(long gtin, String vertical, String brand, String model, String storedName,
            Double storageCapacity, String... offerNames) {
        Product product = new Product(gtin);
        product.setVertical(vertical);
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
        if (storageCapacity != null) {
            IndexedAttribute capacity = new IndexedAttribute("STORAGE_CAPACITY", String.valueOf(storageCapacity));
            capacity.setNumericValue(storageCapacity);
            product.getAttributes().getIndexed().put("STORAGE_CAPACITY", capacity);
        }
        product.setOfferNames(new LinkedHashSet<>(List.of(offerNames)));
        ProductTexts names = new ProductTexts();
        Localisable<String, String> displayName = new Localisable<>();
        displayName.put("fr", storedName);
        names.setDisplayName(displayName);
        Localisable<String, String> cardName = new Localisable<>();
        cardName.put("fr", storedName);
        names.setCardName(cardName);
        Localisable<String, String> pageTitle = new Localisable<>();
        pageTitle.put("fr", storedName);
        names.setPageTitle(pageTitle);
        product.setNames(names);
        return product;
    }

    private ProductNamesDto names(Product product) throws Exception {
        when(repository.getByIdWithoutEmbedding(product.getId())).thenReturn(product);
        return service.getProduct(product.getId(), Set.of("names"), Edition.FR_FR).names();
    }

    @Test
    void appleRegulatoryModelNamesTakeTheCommercialLabel() throws Exception {
        Product product = namedProduct(195949041020L, "smartphones", "APPLE", "A3094", "APPLE A3094", 128.0,
                "Apple iPhone 15 Plus 128 Go Jaune Débloqué", "IPHONE 15 PLUS 128GB YELLOW");

        ProductNamesDto names = names(product);

        assertThat(names.displayName()).isEqualTo("Apple iPhone 15 Plus 128 Go");
        assertThat(names.cardName()).isEqualTo("Apple iPhone 15 Plus 128 Go");
        assertThat(names.pageTitle()).isEqualTo("Apple iPhone 15 Plus 128 Go");
        // The meta title builds its label on its own: no doubled capacity
        assertThat(names.metaTitle()).isEqualTo("Apple iPhone 15 Plus 128 Go – avis, prix et impact");
    }

    @Test
    void appleRegulatoryModelWithoutCommercialNameKeepsItsNames() throws Exception {
        Product product = namedProduct(195949041037L, "smartphones", "APPLE", "A3094", "APPLE A3094", 128.0,
                "Smartphone Apple jaune");

        ProductNamesDto names = names(product);

        assertThat(names.displayName()).isEqualTo("APPLE A3094");
        assertThat(names.cardName()).isEqualTo("APPLE A3094");
        assertThat(names.pageTitle()).isEqualTo("APPLE A3094");
    }

    @Test
    void otherBrandsAndVerticalsKeepTheirNames() throws Exception {
        // Crosscall, a washing machine and a TV: same names as before GOU-3003
        Product crosscall = namedProduct(3700764305114L, "smartphones", "CROSSCALL", "SPX1.BO.NN000",
                "CROSSCALL SPX1.BO.NN000", 128.0, "Crosscall Spider-X1 128 Go noir");
        Product washer = namedProduct(6921727071802L, "washing-machines", "HISENSE", "WD3I8043BBF2",
                "HISENSE WD3I8043BBF2", null, "Lave-linge séchant Hisense WD3I8043BBF2 8 kg");
        Product tv = namedProduct(8806095567426L, "tv", "SAMSUNG", "TQ55Q60D", "SAMSUNG TQ55Q60D", null,
                "TV QLED Samsung TQ55Q60D 138 cm");

        for (Product product : List.of(crosscall, washer, tv)) {
            String stored = product.getNames().getDisplayName().get("fr");
            ProductNamesDto names = names(product);
            assertThat(names.displayName()).isEqualTo(stored);
            assertThat(names.cardName()).isEqualTo(stored);
            assertThat(names.pageTitle()).isEqualTo(stored);
        }
    }

    @Test
    void technicalModelNamesTakeTheOfferConsensusOnlyWhenTheVerticalIsEnabled() throws Exception {
        VerticalConfig smartphones = new VerticalConfig();
        smartphones.setId("smartphones");
        when(verticalsConfigService.getConfigById("smartphones")).thenReturn(smartphones);
        when(verticalsConfigService.getConfigByIdOrDefault("smartphones")).thenReturn(smartphones);
        Product product = namedProduct(8806097651192L, "smartphones", "SAMSUNG", "SM-A175F/DSB",
                "SAMSUNG SM-A175F/DSB", 128.0, "Samsung Galaxy A17 4 Go 128 Go Noir", "Galaxy A17 Noir 128 Go",
                "Smartphone Samsung Galaxy A17 Noir - 128 Go - 4 Go RAM", "Samsung SM-A175F/DSB");

        // Disabled by default: the names are the stored ones
        ProductNamesDto before = names(product);
        assertThat(before.displayName()).isEqualTo("SAMSUNG SM-A175F/DSB");
        assertThat(before.cardName()).isEqualTo("SAMSUNG SM-A175F/DSB");
        assertThat(before.pageTitle()).isEqualTo("SAMSUNG SM-A175F/DSB");
        assertThat(before.metaTitle()).startsWith("Samsung SM-A175F/DSB");

        commercialNameProperties.getEnabledVerticals().add("smartphones");
        ProductNamesDto after = names(product);

        assertThat(after.displayName()).isEqualTo("Samsung Galaxy A17 128 Go");
        assertThat(after.cardName()).isEqualTo("Samsung Galaxy A17 128 Go");
        assertThat(after.pageTitle()).isEqualTo("Samsung Galaxy A17 128 Go");
        assertThat(after.metaTitle()).isEqualTo("Samsung Galaxy A17 128 Go – avis, prix et impact");
    }

    @Test
    void referenceSuffixBrandsKeepTheReferenceInThePageTitleOnly() throws Exception {
        VerticalConfig smartphones = new VerticalConfig();
        smartphones.setId("smartphones");
        when(verticalsConfigService.getConfigById("smartphones")).thenReturn(smartphones);
        when(verticalsConfigService.getConfigByIdOrDefault("smartphones")).thenReturn(smartphones);
        Product product = namedProduct(8806099028282L, "smartphones", "SAMSUNG", "SM-A576B/DS",
                "SAMSUNG SM-A576B/DS", 128.0, "Samsung Galaxy A57 - 128 Go - Bleu marine",
                "Smartphone Samsung Galaxy A57 128 Go Bleu Marine naval", "Samsung Galaxy A57 Noir 128 Go");

        // Both properties empty: the stored names
        commercialNameProperties.getEnabledVerticals().clear();
        ProductNamesDto before = names(product);
        assertThat(before.displayName()).isEqualTo("SAMSUNG SM-A576B/DS");
        assertThat(before.cardName()).isEqualTo("SAMSUNG SM-A576B/DS");
        assertThat(before.pageTitle()).isEqualTo("SAMSUNG SM-A576B/DS");
        assertThat(before.metaTitle()).isEqualTo("Samsung SM-A576B/DS – avis, prix et impact");

        commercialNameProperties.getEnabledVerticals().add("smartphones");
        commercialNameProperties.getReferenceSuffixBrands().add("samsung");
        ProductNamesDto after = names(product);

        assertThat(after.displayName()).isEqualTo("Samsung Galaxy A57 128 Go");
        assertThat(after.cardName()).isEqualTo("Samsung Galaxy A57 128 Go");
        assertThat(after.pageTitle()).isEqualTo("Samsung Galaxy A57 128 Go SM-A576B/DS");
        assertThat(after.metaTitle()).isEqualTo("Samsung Galaxy A57 128 Go SM-A576B/DS – avis, prix et impact");
    }

    @Test
    void scoresIncludeReferencedProducts() throws Exception {
        long gtin = 555L;
        Product product = new Product(gtin);
        product.setVertical("phones");

        Score score = new Score("ENERGY", 10.0);
        score.setLowestScoreId(111L);
        score.setHighestScoreId(222L);
        HashMap<String, Score> scores = new HashMap<>();
        scores.put("ENERGY", score);
        product.setScores(scores);
        product.setOffersCount(1);

        EcoScoreRanking ranking = new EcoScoreRanking();
        ranking.setGlobalBest(111L);
        ranking.setGlobalBetter(222L);
        product.setRanking(ranking);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        Product lowest = new Product(111L);
        lowest.setVertical("phones");
        ProductTexts lowestTexts = new ProductTexts();
        Localisable<String, String> lowestUrl = new Localisable<>();
        lowestUrl.put("fr", "lowest");
        lowestTexts.setUrl(lowestUrl);
        lowest.setNames(lowestTexts);
        lowest.setOfferNames(Set.of("Lowest offer"));

        Product highest = new Product(222L);
        highest.setVertical("phones");
        ProductTexts highestTexts = new ProductTexts();
        Localisable<String, String> highestUrl = new Localisable<>();
        highestUrl.put("fr", "highest");
        highestTexts.setUrl(highestUrl);
        highest.setNames(highestTexts);
        highest.setOfferNames(Set.of("Highest offer"));

        Map<String, Product> referenced = new HashMap<>();
        referenced.put("111", lowest);
        referenced.put("222", highest);
        when(repository.multiGetByIdWithoutEmbedding(anyCollection())).thenReturn(referenced);

        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setId("phones");
        when(verticalsConfigService.getConfigById("phones")).thenReturn(verticalConfig);
        when(verticalsConfigService.getConfigByIdOrDefault("phones")).thenReturn(verticalConfig);

        ProductI18nElements frenchI18n = new ProductI18nElements();
        frenchI18n.setVerticalHomeUrl("phones");
        verticalConfig.getI18n().put("fr", frenchI18n);

        ProductDto dto = service.getProduct(gtin, Set.of("scores"), Edition.FR_FR);

        assertThat(dto.scores()).isNotNull();
        ProductScoreDto mappedScore = dto.scores().scores().get("ENERGY");
        assertThat(mappedScore).isNotNull();
        assertThat(mappedScore.lowestScore()).isNotNull();
        assertThat(mappedScore.lowestScore().id()).isEqualTo(111L);
        assertThat(mappedScore.lowestScore().fullSlug()).isEqualTo("/phones/lowest");
        assertThat(mappedScore.highestScore()).isNotNull();
        assertThat(mappedScore.highestScore().id()).isEqualTo(222L);
        assertThat(dto.scores().ranking()).isNotNull();
        assertThat(dto.scores().ranking().globalBest()).isNotNull();
        assertThat(dto.scores().ranking().globalBest().id()).isEqualTo(111L);
    }

    /** GOU-5540: the page finds the cover, with its dimensions, by the URL of the first image. */
    @Test
    void theFirstImageIsTheCoverEvenWhenItsGroupHoldsALargerOne() throws Exception {
        long gtin = 7333394145372L;
        Product product = new Product(gtin);
        for (int size : new int[] { 1200, 700 }) {
            Resource image = new Resource("https://legacy.example/" + size + ".jpg");
            image.setResourceType(ResourceType.IMAGE);
            image.setFileName("product");
            image.setCacheKey("k" + size);
            image.setExtension("jpg");
            image.setGroup(0);
            ImageInfo info = new ImageInfo();
            info.setWidth(size);
            info.setHeight(size);
            image.setImageInfo(info);
            product.getResources().add(image);
        }
        product.setCoverImagePath("/images/product_k700.webp");
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        var resources = service.getProduct(gtin, Set.of("resources"), Edition.FR_FR).resources();

        assertThat(resources.images()).singleElement().satisfies(image -> {
            assertThat(image.url()).isEqualTo(resources.coverImagePath());
            assertThat(image.width()).isEqualTo(700);
        });
    }

    @Test
    void resourcesFacetContainsCoverImagePathAndBuiltUrls() throws Exception {
        long gtin = 987L;
        Product product = new Product(gtin);
        product.setCoverImagePath("/covers/main.jpg");

        Resource image = new Resource();
        image.setResourceType(ResourceType.IMAGE);
        image.setFileName("main-image");
        image.setCacheKey("img123");
        image.setExtension("jpg");
        image.setUrl("https://legacy.example/images/main.jpg");
        ImageInfo imageInfo = new ImageInfo();
        imageInfo.setHeight(800);
        imageInfo.setWidth(600);
        image.setImageInfo(imageInfo);

        Resource pdf = new Resource();
        pdf.setResourceType(ResourceType.PDF);
        pdf.setFileName("manual");
        pdf.setCacheKey("pdf456");
        pdf.setExtension("pdf");
        pdf.setUrl("https://legacy.example/pdfs/manual.pdf");
        PdfInfo pdfInfo = new PdfInfo();
        pdfInfo.setMetadataTitle("User manual");
        pdfInfo.setExtractedTitle("Manual extracted");
        pdfInfo.setNumberOfPages(42);
        pdfInfo.setAuthor("Example Corp");
        pdfInfo.setLanguage("en");
        pdfInfo.setLanguageConfidence(0.95);
        pdf.setPdfInfo(pdfInfo);

        Resource video = new Resource();
        video.setResourceType(ResourceType.VIDEO);
        video.setFileName("teaser");
        video.setCacheKey("vid789");
        video.setExtension("mp4");
        video.setUrl("https://legacy.example/videos/teaser.mp4");

        product.setResources(new HashSet<>(Set.of(image, pdf, video)));

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        // GOU-5536: the address of a brand site is in no field, for an image already processed or not
        Resource brandImage = new Resource("https://media.brand.example/1.webp");
        brandImage.setDatasourceName(Product.MANUFACTURER_DATASOURCE);
        Resource processed = new Resource("https://media.brand.example/2.webp");
        processed.setDatasourceName(Product.MANUFACTURER_DATASOURCE);
        processed.setResourceType(ResourceType.IMAGE);
        processed.setFileName("brand");
        processed.setCacheKey("brand2");
        processed.setExtension("webp");
        processed.setImageInfo(imageInfo);
        processed.setProcessed(true);
        product.setResources(new HashSet<>(Set.of(brandImage, processed)));
        ProductResourcesDto fromBrand = service.getProduct(gtin, Set.of("resources"), Edition.FR_FR).resources();
        assertThat(fromBrand.images()).extracting(ProductImageDto::originalUrl)
                .containsExactly("https://static.example/images/brand_brand2.webp");
        assertThat(fromBrand.toString()).doesNotContain("brand.example");
        product.setResources(new HashSet<>(Set.of(image, pdf, video)));

        ProductDto dto = service.getProduct(gtin, Set.of("resources"), Edition.FR_FR);

        assertThat(dto.resources()).isNotNull();
        assertThat(dto.resources().coverImagePath()).isEqualTo("https://static.example/covers/main.jpg");
        assertThat(dto.resources().externalCover()).isEqualTo("https://legacy.example/images/main.jpg");
        assertThat(dto.resources().images()).hasSize(1);
        assertThat(dto.resources().videos()).hasSize(1);
        assertThat(dto.resources().pdfs()).hasSize(1);

        assertThat(dto.resources().images().get(0).url())
                .isEqualTo("https://static.example/images/main-image_img123.webp");
        assertThat(dto.resources().images().get(0).height()).isEqualTo(800);
        assertThat(dto.resources().images().get(0).width()).isEqualTo(600);

        assertThat(dto.resources().pdfs().get(0).url()).isEqualTo("https://static.example/pdfs/manual_pdf456.pdf");
        assertThat(dto.resources().pdfs().get(0).metadataTitle()).isEqualTo("User manual");
        assertThat(dto.resources().pdfs().get(0).numberOfPages()).isEqualTo(42);
        assertThat(dto.resources().pdfs().get(0).language()).isEqualTo("en");
        assertThat(dto.resources().pdfs().get(0).languageConfidence()).isEqualTo(0.95);

        // GOU-4380: the language declared by the source wins over the detected one
        pdf.setLanguage("de");
        ProductPdfDto declared = service.getProduct(gtin, Set.of("resources"), Edition.DE_AT).resources().pdfs().get(0);
        assertThat(declared.language()).isEqualTo("de");
        assertThat(declared.languageConfidence()).isNull();

        assertThat(dto.resources().videos().get(0).url()).isEqualTo("https://static.example/videos/teaser_vid789.mp4");
    }

    @Test
    void getProductComputesFullSlugWhenVerticalHomeUrlExists() throws Exception {
        long gtin = 12L;
        Product product = new Product(gtin);
        product.setVertical("electronics");
        Localisable<String, String> urlLocalisable = new Localisable<>();
        urlLocalisable.put("fr", "fairphone-4");
        product.getNames().setUrl(urlLocalisable);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setId("electronics");
        ProductI18nElements frenchI18n = new ProductI18nElements();
        frenchI18n.setVerticalHomeUrl("telephones-reconditionnes");
        verticalConfig.getI18n().put("fr", frenchI18n);
        when(verticalsConfigService.getConfigById("electronics")).thenReturn(verticalConfig);

        ProductDto dto = service.getProduct(gtin, Set.of("base"), Edition.FR_FR);

        assertThat(dto.slug()).isEqualTo("fairphone-4");
        assertThat(dto.fullSlug()).isEqualTo("/telephones-reconditionnes/fairphone-4");
    }

    @Test
    void getProductComputesFullSlugFromVerticalConfigWithSlashes() throws Exception {
        long gtin = 8431312260509L;
        Product product = new Product(gtin);
        product.setVertical("air-conditioners");
        Localisable<String, String> urlLocalisable = new Localisable<>();
        urlLocalisable.put("fr", "8431312260509-climatisation-midea-mmcs12hrn8qrd0");
        product.getNames().setUrl(urlLocalisable);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setId("air-conditioners");
        ProductI18nElements frI18n = new ProductI18nElements();
        frI18n.setVerticalHomeUrl("/climatiseurs/");
        verticalConfig.getI18n().put("fr", frI18n);
        when(verticalsConfigService.getConfigById("air-conditioners")).thenReturn(verticalConfig);

        ProductDto dto = service.getProduct(gtin, Set.of("base"), Edition.FR_FR);

        assertThat(dto.slug()).isEqualTo("8431312260509-climatisation-midea-mmcs12hrn8qrd0");
        assertThat(dto.fullSlug()).isEqualTo("/climatiseurs/8431312260509-climatisation-midea-mmcs12hrn8qrd0");
    }

    @Test
    void getProductFullSlugIsTheSharedCanonicalUrlAndNullWithoutTranslation() throws Exception {
        long gtin = 8806094831603L;
        Product product = new Product(gtin);
        product.setVertical("tv");
        Localisable<String, String> urlLocalisable = new Localisable<>();
        urlLocalisable.put("default", "8806094831603-smart-tv-qe32ls03cbu");
        urlLocalisable.put("en", "8806094831603-english-slug");
        product.getNames().setUrl(urlLocalisable);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setId("tv");
        ProductI18nElements frI18n = new ProductI18nElements();
        frI18n.setVerticalHomeUrl("televiseurs");
        verticalConfig.getI18n().put("fr", frI18n);
        when(verticalsConfigService.getConfigById("tv")).thenReturn(verticalConfig);

        ProductDto french = service.getProduct(gtin, Set.of("base"), Edition.FR_FR);

        assertThat(service.getProduct(gtin, Set.of("base"), null).fullSlug()).isEqualTo(french.fullSlug());
        assertThat(service.getProduct(gtin, Set.of("base"), Edition.DE_AT).fullSlug()).isNull();
        assertThat(service.getProduct(gtin, Set.of("base"), Edition.DE_AT).slug()).isNull();
        assertThat(french.fullSlug()).isEqualTo("/televiseurs/8806094831603-smart-tv-qe32ls03cbu")
                .isEqualTo(ProductCanonicalUrl.fullSlug(product, verticalConfig, Edition.FR_FR));
    }

    @Test
    void getProductComputesFullSlugFromSlugWhenProductHasNoCategory() throws Exception {
        long gtin = 8427973010706L;
        Product product = new Product(gtin);
        Localisable<String, String> urlLocalisable = new Localisable<>();
        urlLocalisable.put("fr", "/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50/");
        product.getNames().setUrl(urlLocalisable);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("base"), Edition.FR_FR);

        assertThat(dto.slug()).isEqualTo("/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50/");
        assertThat(dto.fullSlug()).isEqualTo("/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50");
    }

    @Test
    void offersUrlsAreEncryptedAndConditionRenamed() throws Exception {
        long gtin = 55L;
        Product product = new Product(gtin);
        AggregatedPrice aggregatedPrice = new AggregatedPrice();
        aggregatedPrice.setDatasourceName("amazon");
        aggregatedPrice.setUrl("https://example.com/product");
        aggregatedPrice.setOfferName("Eco Phone");
        aggregatedPrice.setCompensation(0.2);
        aggregatedPrice.setProductState(ProductCondition.NEW);
        aggregatedPrice.setAffiliationToken("raw-token");
        aggregatedPrice.setPrice(199.99);
        aggregatedPrice.setCurrency(Currency.EUR);
        aggregatedPrice.setTimeStamp(System.currentTimeMillis());
        aggregatedPrice.setQuantityInStock(8);
        aggregatedPrice.setShippingCost(4.99);
        aggregatedPrice.setShippingTime(3);

        AggregatedPrices aggregatedPrices = new AggregatedPrices();
        aggregatedPrices.setOffers(Set.of(aggregatedPrice));
        aggregatedPrices.setMinPrice(aggregatedPrice);
        aggregatedPrices.setConditions(EnumSet.of(ProductCondition.NEW));
        aggregatedPrices.setTrends(null);

        product.setPrice(aggregatedPrices);
        product.setOffersCount(1);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        // The product GTIN travels in the token so that the click is recorded with its product.
        when(affiliationService.encryptAffiliationLink("amazon", "https://example.com/product", product.gtin()))
                .thenReturn("encrypted-token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers()).isNotNull();
        assertThat(dto.offers().bestPrice()).isNotNull();
        assertThat(dto.offers().bestPrice().url()).isEqualTo("/contrib/encrypted-token");
        assertThat(dto.offers().bestPrice().condition()).isEqualTo(ProductCondition.NEW);
        assertThat(dto.offers().bestPrice().affiliationToken()).isEqualTo("raw-token");
        assertThat(dto.offers().bestPrice().quantityInStock()).isEqualTo(8);
        assertThat(dto.offers().bestPrice().shippingCost()).isEqualTo(4.99);
        assertThat(dto.offers().bestPrice().shippingTimeDays()).isEqualTo(3);
    }

    /**
     * GOU-4562: new at 500 EUR and occasion at 300 EUR. The top of the page puts the occasion forward, so does
     * {@code headlineOffer}, with the link of its button; the JSON-LD and the Google CSS input read the same offer.
     */
    @Test
    void headlineOfferIsTheOccasionOfferPutForwardByTheTopOfThePage() throws Exception {
        long gtin = 56L;
        Product product = new Product(gtin);
        AggregatedPrice newOffer = offer("darty.com", 500, ProductCondition.NEW);
        AggregatedPrice occasion = offer("backmarket.fr", 300, ProductCondition.OCCASION);
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(new HashSet<>(Set.of(newOffer, occasion)));
        prices.setConditions(EnumSet.of(ProductCondition.NEW, ProductCondition.OCCASION));
        product.setPrice(prices);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink(anyString(), anyString(), eq(product.gtin())))
                .thenAnswer(invocation -> "token-" + invocation.getArgument(0));

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().headlineOffer()).isEqualTo(dto.offers().bestOccasionOffer());
        assertThat(dto.offers().headlineOffer().price()).isEqualTo(300.0);
        assertThat(dto.offers().headlineOffer().condition()).isEqualTo(ProductCondition.OCCASION);
        assertThat(dto.offers().headlineOffer().url()).isEqualTo("/contrib/token-backmarket.fr");
        assertThat(dto.offers().bestPrice().price()).isEqualTo(300.0);
    }

    /**
     * GOU-5504: the offers of the twins stored on a joined page change nothing in the answer, read by the site, the MCP
     * server and the alerts.
     */
    @Test
    void theOffersOfTheTwinsAreNotInTheAnswer() throws Exception {
        long gtin = 4_000_000_000_001L;
        Product product = productWithOffers(gtin, offer("darty.com", 500, ProductCondition.NEW));
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        String without = mapper.writeValueAsString(service.getProduct(gtin, null, Edition.FR_FR));

        AggregatedPrice twin = offer("fnac.com", 479, ProductCondition.NEW).forTwin("4000000000002");
        ProductModelGroup joined = new ProductModelGroup();
        joined.setTwins(Map.of(Market.FR, new TwinPrices(
                new TwinPrices.MinPrice(479.0, twin.getTimeStamp(), ProductCondition.NEW, null), 1,
                List.of(ProductCondition.NEW), List.of(twin))));
        product.setModelGroup(joined);

        assertThat(mapper.writeValueAsString(service.getProduct(gtin, null, Edition.FR_FR))).isEqualTo(without)
                .contains("darty.com").doesNotContain("fnac.com", "4000000000002");
        // Asked for in a vertical whose joined view is off: the same answer
        assertThat(mapper.writeValueAsString(service.getProduct(gtin, null, Edition.FR_FR, true))).isEqualTo(without)
                .doesNotContain("twinGtin");
    }

    /**
     * ADR 0031 (GOU-5759): the name, proof and line that the batch stores on a smartphone change nothing on its page,
     * joined view asked or not, even with smartphones in the environment lists of the same product rule.
     */
    @Test
    void theLineOfASmartphoneChangesNothingOnItsPage() throws Exception {
        long gtin = 8_806_095_800_001L;
        VerticalConfig smartphones = new VerticalConfig();
        smartphones.setId("smartphones");
        when(verticalsConfigService.getConfigById("smartphones")).thenReturn(smartphones);
        sameProductProperties.setEnabledVerticals(Set.of("smartphones"));
        sameProductProperties.setNearModelVerticals(Set.of("smartphones"));
        Product product = productWithOffers(gtin, offer("darty.com", 799, ProductCondition.NEW));
        product.setVertical("smartphones");
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        String without = mapper.writeValueAsString(service.getProduct(gtin, null, Edition.FR_FR));

        ProductModelGroup line = new ProductModelGroup();
        line.setVertical("smartphones");
        line.setCandidateKey("smartphones|SAMSUNG|S25");
        line.setRelation(ProductModelGroup.Relation.SAME_PRODUCT);
        line.setConfidence(ProductModelGroup.Confidence.CERTAIN);
        line.setGtins(List.of("8806095800001", "8806095852393"));
        line.setHeadId(8_806_095_852_393L);
        line.setHead(false);
        line.setName("Galaxy S25");
        line.setLineKey("smartphones|SAMSUNG|S25|128");
        line.setLineHeadId(8_806_095_852_393L);
        line.setLineHead(false);
        line.setShade("BLEU NUIT");
        product.setModelGroup(line);

        assertThat(mapper.writeValueAsString(service.getProduct(gtin, null, Edition.FR_FR))).isEqualTo(without);
        assertThat(mapper.writeValueAsString(service.getProduct(gtin, null, Edition.FR_FR, true))).isEqualTo(without)
                .doesNotContain("8806095852393", "BLEU NUIT", "Galaxy S25");
    }

    /** GOU-5504: price, count, range and description read every offer; histories and trends stay those of the page. */
    @Test
    void theJoinedPageShowsTheOffersOfItsTwins_withoutAnotherRead() throws Exception {
        long gtin = 4_000_000_000_001L;
        VerticalConfig hood = new VerticalConfig();
        hood.setId("hood");
        when(verticalsConfigService.getConfigById("hood")).thenReturn(hood);
        sameProductProperties.setEnabledVerticals(Set.of("hood"));
        Product product = productWithOffers(gtin, offer("darty.com", 500, ProductCondition.NEW));
        product.setVertical("hood");
        product.getPrice().setTrends(Map.of(ProductCondition.NEW, -1, ProductCondition.OCCASION, 1));
        Product other = productWithOffers(4_000_000_000_002L, offer("fnac.com", 479, ProductCondition.NEW),
                offer("backmarket.fr", 390, ProductCondition.OCCASION));
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("hood");
        group.setTwins(TwinOffers.of(product, List.of(product, other), System.currentTimeMillis(),
                new OfferFreshnessProperties().getMaxAge()));
        product.setModelGroup(group);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto own = service.getProduct(gtin, null, Edition.FR_FR);
        int reads = mockingDetails(repository).getInvocations().size();
        ProductDto joined = service.getProduct(gtin, null, Edition.FR_FR, true);

        assertThat(mockingDetails(repository).getInvocations()).hasSize(2 * reads);
        assertThat(own.offers().offersCount()).isEqualTo(1);
        assertThat(joined.offers().offersCount()).isEqualTo(3);
        assertThat(joined.offers().bestPrice().price()).isEqualTo(390);
        assertThat(joined.offers().bestPrice().twinGtin()).isEqualTo("4000000000002");
        assertThat(joined.offers().bestNewOffer().price()).isEqualTo(479);
        assertThat(joined.offers().bestOccasionOffer().datasourceName()).isEqualTo("backmarket.fr");
        assertThat(joined.offers().offersByCondition().values().stream().flatMap(List::stream))
                .extracting(ProductAggregatedPriceDto::datasourceName, ProductAggregatedPriceDto::twinGtin)
                .containsExactlyInAnyOrder(tuple("darty.com", null),
                        tuple("fnac.com", "4000000000002"),
                        tuple("backmarket.fr", "4000000000002"));
        // The best new offer of the page itself; no second-hand offer of its own, no second-hand trend
        assertThat(joined.offers().newTrend()).isEqualTo(own.offers().newTrend()).isNotNull();
        assertThat(joined.offers().newTrend().actualPrice()).isEqualTo(500);
        assertThat(joined.offers().occasionTrend()).isNull();
        assertThat(joined.offers().newHistory()).isEqualTo(own.offers().newHistory());
        assertThat(new ProductCardMappingService(verticalsConfigService).toCard(joined, Set.of()).offers().bestPrice()
                .twinGtin()).isEqualTo("4000000000002");
        assertThat(product.getPrice().getOffers()).as("the cached product is not modified").hasSize(1);
    }

    /** GOU-5504: a master page that has lost its own offers shows those of its twins, and no trend. */
    @Test
    void theJoinedPageWithoutOwnOfferShowsThoseOfItsTwins() throws Exception {
        long gtin = 4_000_000_000_001L;
        VerticalConfig hood = new VerticalConfig();
        hood.setId("hood");
        when(verticalsConfigService.getConfigById("hood")).thenReturn(hood);
        sameProductProperties.setEnabledVerticals(Set.of("hood"));
        Product product = new Product(gtin);
        product.setVertical("hood");
        Product other = productWithOffers(4_000_000_000_002L, offer("fnac.com", 479, ProductCondition.NEW));
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("hood");
        group.setTwins(TwinOffers.of(product, List.of(product, other), System.currentTimeMillis(),
                new OfferFreshnessProperties().getMaxAge()));
        product.setModelGroup(group);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        assertThat(service.getProduct(gtin, null, Edition.FR_FR).offers().bestPrice()).isNull();
        ProductOffersDto joined = service.getProduct(gtin, null, Edition.FR_FR, true).offers();
        assertThat(joined.offersCount()).isEqualTo(1);
        assertThat(joined.bestPrice().price()).isEqualTo(479);
        assertThat(joined.newTrend()).isNull();
        // Another market: no offer copied from France
        assertThat(service.getProduct(gtin, null, Edition.FR_BE, true).offers().offersCount()).isZero();
    }

    /**
     * GOU-5506: the values of the twins come apart from the indexed attributes, which do not change. Without the
     * parameter or with the flag off, the answer is the one of a page that has no twin.
     */
    @Test
    void theJoinedPageShowsTheAttributesOfItsTwinsApart() throws Exception {
        long gtin = 4_000_000_000_001L;
        VerticalConfig hood = new VerticalConfig();
        hood.setId("hood");
        org.open4goods.model.vertical.AttributesConfig attributes = new org.open4goods.model.vertical.AttributesConfig(
                List.of(governed("WEIGHT", null), governed("TYPE", null), governed("NOISE", null)));
        attributes.setExclusions(Set.of("NOISE"));
        hood.setAttributesConfig(attributes);
        when(verticalsConfigService.getConfigById("hood")).thenReturn(hood);
        Product product = new Product(gtin);
        product.setVertical("hood");
        // The page has got its own type since the batch, of the lowest confidence
        product.getAttributes().getIndexed().put("TYPE", provenanced("TYPE", SourceConfidence.LOW));
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        ObjectMapper json = new ObjectMapper();
        String alone = json.writeValueAsString(service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR));

        ValueProvenance icecat = new ValueProvenance("ICECAT", "icecat.biz", "Weight", 94, 1L, SourceConfidence.LOW);
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("hood");
        group.setGtins(List.of("4000000000001", "4000000000002"));
        group.setTwinAttributes(Map.of("WEIGHT", new TwinAttribute("4000000000002", "72", 72.0, icecat),
                "TYPE", new TwinAttribute("4000000000002", "BUILT_IN", null, icecat),
                "NOISE", new TwinAttribute("4000000000002", "40", 40.0, icecat)));
        product.setModelGroup(group);

        assertThat(json.writeValueAsString(service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR, true)))
                .as("flag off").isEqualTo(alone).doesNotContain("twin");
        sameProductProperties.setEnabledVerticals(Set.of("hood"));
        assertThat(json.writeValueAsString(service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR)))
                .as("not asked for").isEqualTo(alone);

        var joined = service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR, true).attributes();
        assertThat(joined.indexedAttributes()).containsOnlyKeys("TYPE");
        assertThat(joined.indexedAttributes().get("TYPE").twinGtin()).isNull();
        assertThat(joined.twinAttributes()).containsOnlyKeys("WEIGHT");
        ProductIndexedAttributeDto weight = joined.twinAttributes().get("WEIGHT");
        assertThat(weight.value()).isEqualTo("72");
        assertThat(weight.numericValue()).isEqualTo(72.0);
        assertThat(weight.twinGtin()).isEqualTo("4000000000002");
        assertThat(weight.unverified()).isTrue();
        assertThat(weight.provenance().sourceClass()).isEqualTo("ICECAT");
        assertThat(weight.sourcing().sources()).singleElement()
                .satisfies(source -> assertThat(source.datasourceName()).isEqualTo("icecat.biz"));

        // The lists, the search and the suggest map with the joined view too: their cards stay the same
        assertThat(json.writeValueAsString(service.mapProduct(product, Set.of("attributes"), Edition.FR_FR, false, true)))
                .isEqualTo(json.writeValueAsString(
                        service.mapProduct(product, Set.of("attributes"), Edition.FR_FR, false, false)))
                .doesNotContain("twin");

        // Nothing of a page that is not among the joined ones, nor once the product has changed vertical
        group.setGtins(List.of("4000000000001", "4000000000003"));
        assertThat(service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR, true).attributes().twinAttributes())
                .isNull();
        group.setGtins(List.of("4000000000001", "4000000000002"));
        group.setVertical("oven");
        assertThat(json.writeValueAsString(service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR, true)))
                .isEqualTo(alone);
    }

    /**
     * GOU-5753: the answer of GET /products/{gtin} changes, and another page is read, only when the caller asks for it
     * in a vertical whose near models are on. The joined view is another flag. The lists never read the other page.
     */
    @Test
    void theNearModelIsServedOnlyWhenAskedForInAnEnabledVertical() throws Exception {
        long gtin = 4_000_000_000_001L;
        VerticalConfig hood = new VerticalConfig();
        hood.setId("hood");
        when(verticalsConfigService.getConfigById("hood")).thenReturn(hood);
        Product product = productWithOffers(gtin, offer("darty.com", 500, ProductCondition.NEW));
        product.setVertical("hood");
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        Product other = new Product(4_000_000_000_002L);
        other.setVertical("hood");
        other.getNames().getUrl().put("fr", "acme-x2");
        other.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "ACME");
        other.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "X2");
        when(repository.multiGetFields(anyCollection(), any(String[].class))).thenReturn(Map.of(other.getId(), other));
        String without = productJson(gtin, "");

        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("hood");
        group.setRelation(ProductModelGroup.Relation.UNCERTAIN);
        group.setConfidence(ProductModelGroup.Confidence.CONTRADICTED);
        group.setEvidence(List.of(new ProductModelGroup.Evidence(ProductModelGroup.EvidenceKind.MEASURE, "LITRES",
                "50.0", "70.0", "4000000000002")));
        product.setModelGroup(group);

        assertThat(productJson(gtin, "?joinedOffers=true")).as("flag off").isEqualTo(without);
        sameProductProperties.setEnabledVerticals(Set.of("hood"));
        assertThat(productJson(gtin, "?joinedOffers=true")).as("the joined view is another flag").isEqualTo(without);
        sameProductProperties.setEnabledVerticals(Set.of());
        sameProductProperties.setNearModelVerticals(Set.of("hood"));
        assertThat(productJson(gtin, "")).as("not asked for").isEqualTo(without).doesNotContain("nearModel");
        assertThat(productJson(gtin, "?joinedOffers=true&include=offers")).doesNotContain("nearModel");
        ObjectMapper json = new ObjectMapper();
        assertThat(json.writeValueAsString(service.mapProduct(product, null, Edition.FR_FR, false, true)))
                .as("a list").isEqualTo(json.writeValueAsString(
                        service.mapProduct(product, null, Edition.FR_FR, false, false)));
        verify(repository, never()).multiGetFields(anyCollection(), any(String[].class));

        // Absent fields are not in the answer
        String near = ",\"nearModel\":{\"confidence\":\"CONTRADICTED\",\"gtin\":4000000000002,\"bestName\":\"ACME X2\","
                + "\"fullSlug\":\"/acme-x2\",\"difference\":{\"kind\":\"MEASURE\",\"key\":\"LITRES\",\"name\":\"Volume\","
                + "\"value\":\"50\",\"otherValue\":\"70\",\"unit\":\"L\"}}";
        assertThat(productJson(gtin, "?joinedOffers=true")).contains(near);
        assertThat(productJson(gtin, "?joinedOffers=true").replace(near, "")).as("nothing else changes")
                .isEqualTo(without);
    }

    /**
     * GOU-5764: the variants of a smartphone are on its page only, when asked for and when the vertical is on; the offers
     * of a page joined as the same product then show, since the price of the variant counts them. Off, the answer is the
     * one of a page without variants, and nothing more is read.
     */
    @Test
    void theVariantsAreServedOnlyOnThePageOfAnEnabledVertical() throws Exception {
        long gtin = 8_806_095_852_393L;
        long other = 8_806_095_851_143L;
        VerticalConfig smartphones = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver())
                .getConfigById("smartphones");
        when(verticalsConfigService.getConfigById("smartphones")).thenReturn(smartphones);
        Product product = productWithOffers(gtin, offer("darty.com", 500, ProductCondition.NEW));
        product.setVertical("smartphones");
        product.getNames().getUrl().put("fr", "8806095852393-galaxy-s25");
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        String without = productJson(gtin, "?joinedOffers=true");

        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("smartphones");
        group.setConfidence(ProductModelGroup.Confidence.CERTAIN);
        group.setHeadId(gtin);
        group.setLineKey("smartphones|SAMSUNG|S25|128");
        group.setVariants(new VariantList(2, List.of(
                new VariantList.Variant(String.valueOf(gtin), 128.0, 12.0, "BLUE", "BLEU NUIT",
                        Map.of("fr", "8806095852393-galaxy-s25"), null),
                new VariantList.Variant(String.valueOf(other), 128.0, 12.0, "BLUE", "BLEU CLAIR",
                        Map.of("fr", "8806095851143-galaxy-s25"), null))));
        AggregatedPrice twin = offer("fnac.com", 480, ProductCondition.NEW);
        twin.setGtin("8806095800001");
        group.setTwins(Map.of(Market.FR, new TwinPrices(new TwinPrices.MinPrice(480.0, twin.getTimeStamp(),
                ProductCondition.NEW, null), 1, List.of(ProductCondition.NEW), List.of(twin))));
        product.setModelGroup(group);
        Product stored = new Product(other);
        stored.setVertical("smartphones");
        stored.setModelGroup(new ProductModelGroup());
        stored.getModelGroup().setLineKey("smartphones|SAMSUNG|S25|128");
        when(repository.multiGetFields(anyCollection(), any(String[].class))).thenReturn(Map.of(other, stored));

        assertThat(productJson(gtin, "?joinedOffers=true")).as("flag off").isEqualTo(without);
        variantsProperties.setEnabledVerticals(Set.of("smartphones"));
        assertThat(productJson(gtin, "")).as("not asked for").isEqualTo(without);
        ObjectMapper json = new ObjectMapper();
        ProductDto listed = service.mapProduct(product, null, Edition.FR_FR, false, true);
        assertThat(listed.offers().bestNewOffer().price()).as("found by a text: the price of the page").isEqualTo(480.0);
        assertThat(json.writeValueAsString(listed)).as("a list has no swatch").doesNotContain("\"variants\"");
        verify(repository, never()).multiGetFields(anyCollection(), any(String[].class));

        String answer = productJson(gtin, "?joinedOffers=true");
        assertThat(answer).contains("\"variants\":{\"count\":2,\"linesOnly\":false,\"lines\":[{\"storage\":128.0,"
                + "\"variants\":[{\"gtin\":\"8806095852393\",\"fullSlug\":\"/smartphones/8806095852393-galaxy-s25\","
                + "\"color\":\"BLUE\",\"shade\":\"bleu nuit\",\"colorLabel\":\"Bleu nuit\",\"newPrice\":480.0,\"current\":true},"
                + "{\"gtin\":\"8806095851143\",\"fullSlug\":\"/smartphones/8806095851143-galaxy-s25\","
                + "\"color\":\"BLUE\",\"shade\":\"bleu clair\",\"colorLabel\":\"Bleu clair\",\"current\":false}]}]}");
        assertThat(service.getProduct(gtin, null, Edition.FR_FR, true).offers().bestNewOffer().price())
                .as("the buy box shows the price of the swatch").isEqualTo(480.0);
        verify(repository, times(2)).multiGetFields(anyCollection(), any(String[].class));
    }

    /**
     * GOU-5764, GOU-5783: with {@code variants.enabled} of the YAML, the page of a phone and the Google CSS feed put the
     * same offer forward, that of an exact duplicate included, whether the feed reads the copies of the batch or, with
     * {@code variants.google}, the duplicates themselves.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void thePageAndTheCssFeedPutTheSameOfferForward(boolean google) throws Exception {
        long gtin = 8_806_095_852_393L;
        long other = 8_806_095_800_001L;
        VerticalConfig smartphones = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver())
                .getConfigById("smartphones");
        smartphones.getVariants().setGoogle(google);
        when(verticalsConfigService.getConfigById("smartphones")).thenReturn(smartphones);
        Product head = exactDuplicate(gtin, gtin, other, offer("darty.com", 500, ProductCondition.NEW));
        Product duplicate = exactDuplicate(other, gtin, other, offer("fnac.com", 480, ProductCondition.NEW),
                offer("boulanger.com", 300, ProductCondition.OCCASION));
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(head);
        when(repository.multiGetFields(List.of(other), VariantLines.DUPLICATE_OFFER_FIELDS))
                .thenReturn(Map.of(other, duplicate));
        head.getModelGroup().setTwins(TwinOffers.of(head, List.of(head, duplicate), offerFreshnessService.now(),
                offerFreshnessService.maxAge()));
        CssDuplicateOffers duplicateOffers = new CssDuplicateOffers(repository, verticalsConfigService,
                offerFreshnessService);
        CssEligibilityService feed = new CssEligibilityService(offerFreshnessService,
                new ProductDuplicateGroupService(masterCanonicalProperties),
                new SameProductViewService(verticalsConfigService, sameProductProperties), duplicateOffers,
                new CssProperties(), apiProperties);

        smartphones.getVariants().setEnabled(true);
        ProductAggregatedPriceDto shown = service.getProduct(gtin, null, Edition.FR_FR, true).offers().headlineOffer();
        duplicateOffers.join(head, smartphones);
        AggregatedPrice sent = feed.headlineOffer(head);

        assertThat(shown.price()).as("the used offer of the duplicate").isEqualTo(300.0);
        assertThat(sent.getPrice()).isEqualTo(shown.price());
        assertThat(sent.getDatasourceName()).isEqualTo(shown.datasourceName()).isEqualTo("boulanger.com");
        assertThat(sent.getProductState()).isEqualTo(shown.condition());
    }

    /** A page of two exact duplicates, with its offers on the French market. */
    private static Product exactDuplicate(long gtin, long head, long other, AggregatedPrice... offers) {
        List.of(offers).forEach(offer -> offer.setMarket(Market.FR));
        Product page = productWithOffers(gtin, offers);
        page.setVertical("smartphones");
        page.getNames().getUrl().put("fr", gtin + "-galaxy-s25");
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("smartphones");
        group.setRelation(ProductModelGroup.Relation.SAME_PRODUCT);
        group.setConfidence(ProductModelGroup.Confidence.CERTAIN);
        group.setHeadId(head);
        group.setGtins(List.of(String.valueOf(head), String.valueOf(other)));
        group.setLineKey("smartphones|SAMSUNG|S25|128");
        group.setVariants(new VariantList(1, List.of(new VariantList.Variant(String.valueOf(head), 128.0, 12.0, "BLUE",
                null, Map.of("fr", head + "-galaxy-s25"), null))));
        page.setModelGroup(group);
        return page;
    }

    /**
     * GOU-5754: with the near models on, a master page only lists the GTINs that the batch joined with it. Another page of
     * its group may link it as a different model, even when nothing contradicts the master page itself.
     */
    @Test
    void aMasterPageListsOnlyTheGtinsProvenToBeTheSameProduct() throws Exception {
        Product master = groupedProduct(777L, 778L, 779L);
        master.getNames().getUrl().put("fr", "777-own-slug");
        VerticalConfig vertical = verticalWithMethodology(2);
        vertical.getMasterCanonical().setEnabled(true);
        when(verticalsConfigService.getConfigById("tv")).thenReturn(vertical);
        when(repository.getByIdWithoutEmbedding(777L)).thenReturn(master);
        Product other = new Product(778L);
        other.setVertical("tv");
        other.getNames().getUrl().put("fr", "778-other-slug");
        when(repository.multiGetFields(anyCollection(), any(String[].class))).thenReturn(Map.of(778L, other));
        String without = productJson(777L, "?joinedOffers=true");
        assertThat(without).contains(ALL_GTINS);

        ProductModelGroup contradicted = verdict(ProductModelGroup.Confidence.CONTRADICTED, "777");
        contradicted.setEvidence(List.of(new ProductModelGroup.Evidence(ProductModelGroup.EvidenceKind.MEASURE,
                "INCHES", "55.0", "65.0", "778")));
        // Alone in its case, then a mixed group (779 is a real duplicate, 778 is not), then the master left separate
        assertProvenGtins(master, verdict(ProductModelGroup.Confidence.CERTAIN, "777"), "", without);
        assertProvenGtins(master, verdict(ProductModelGroup.Confidence.CERTAIN, "777", "779"), "\"779\"", without);
        assertProvenGtins(master, verdict(ProductModelGroup.Confidence.UNPROVEN, "777"), "", without);
        assertProvenGtins(master, contradicted, "", without);

        // No verdict yet, or a stale one: the list of the group
        master.setModelGroup(null);
        assertThat(productJson(777L, "?joinedOffers=true")).as("no verdict").isEqualTo(without);
        ProductModelGroup stale = verdict(ProductModelGroup.Confidence.UNPROVEN, "777");
        stale.setVertical("oven");
        master.setModelGroup(stale);
        assertThat(productJson(777L, "?joinedOffers=true")).as("stale verdict").isEqualTo(without);
    }

    private static final String ALL_GTINS = "\"alternativeGtins\":[\"778\",\"779\"]";

    /** The page lists {@code listed}, and nothing else changes but its near model; nothing at all when it is off. */
    private void assertProvenGtins(Product master, ProductModelGroup verdict, String listed, String without)
            throws Exception {
        String name = verdict.getConfidence() + " " + verdict.getGtins();
        boolean separate = verdict.getConfidence() != ProductModelGroup.Confidence.CERTAIN;
        master.setModelGroup(verdict);
        sameProductProperties.setNearModelVerticals(Set.of());
        assertThat(productJson(777L, "?joinedOffers=true")).as(name + ", flag off").isEqualTo(without);

        sameProductProperties.setNearModelVerticals(Set.of("tv"));
        assertThat(productJson(777L, "")).as(name + ", not asked for").isEqualTo(without);
        clearInvocations(repository);
        String answer = productJson(777L, "?joinedOffers=true");
        // No read for the list: only the near model of a separate page reads the other one, as before
        verify(repository, times(separate ? 1 : 0)).multiGetFields(anyCollection(), any(String[].class));
        String proven = "\"alternativeGtins\":[" + listed + "]";
        assertThat(answer).as(name).contains(proven);
        assertThat(answer.contains("\"nearModel\"")).as(name).isEqualTo(separate);
        // The master page, the canonical and all the rest stay
        assertThat(answer.replaceFirst(",\"nearModel\":\\{.*?\\}(?=\\},\"identity\")", "").replace(proven, ALL_GTINS))
                .as(name).isEqualTo(without);
    }

    /** Verdict of the batch on the master page of {@link #groupedProduct}. */
    private static ProductModelGroup verdict(ProductModelGroup.Confidence confidence, String... gtins) {
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("tv");
        group.setRelation(gtins.length > 1 ? ProductModelGroup.Relation.SAME_PRODUCT
                : ProductModelGroup.Relation.UNCERTAIN);
        group.setConfidence(confidence);
        group.setGtins(List.of(gtins));
        return group;
    }

    /** The answer of the controller, with the real mapping. */
    private String productJson(long gtin, String query) throws Exception {
        ProductController controller = new ProductController(service, verticalsConfigService, searchService,
                apiProperties, new ProductCardMappingService(verticalsConfigService),
                new SameProductViewService(verticalsConfigService, sameProductProperties));
        FormattingConversionService conversion = new DefaultFormattingConversionService();
        new EditionWebConfig().addFormatters(conversion);
        return MockMvcBuilders.standaloneSetup(controller).setConversionService(conversion).build()
                .perform(get("/products/" + gtin + query)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** GOU-4375: each edition shows the offers, count and history of its market, never those of another one. */
    @Test
    void eachEditionShowsTheOffersOfItsMarket() throws Exception {
        long gtin = 59L;
        Product product = productWithOffers(gtin, offer("darty.com", 500, ProductCondition.NEW));
        product.getPrice().getNewPricehistory().add(new PriceHistory(1_000L, 500.0, "darty.com"));
        AggregatedPrice austrian = offer("mediamarkt.at", 450, ProductCondition.NEW);
        austrian.setMarket(Market.AT);
        product.getPrice().addOffer(austrian);
        AggregatedPrices austrianPrices = product.getPrice().forMarket(Market.AT);
        austrianPrices.setMinPrice(austrian);
        austrianPrices.getConditions().add(ProductCondition.NEW);
        austrianPrices.getNewPricehistory().add(new PriceHistory(1_000L, 450.0, "mediamarkt.at"));
        product.setOffersCount(Market.AT, 1);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        var french = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR).offers();
        assertThat(french.offersCount()).isEqualTo(1);
        assertThat(french.bestPrice().datasourceName()).isEqualTo("darty.com");
        assertThat(french.offersByCondition().get(ProductCondition.NEW)).hasSize(1);
        assertThat(french.newHistory().entries()).extracting(entry -> entry.price()).containsExactly(500.0);

        var austria = service.getProduct(gtin, Set.of("offers"), Edition.DE_AT).offers();
        assertThat(austria.offersCount()).isEqualTo(1);
        assertThat(austria.bestPrice().datasourceName()).isEqualTo("mediamarkt.at");
        assertThat(austria.headlineOffer().price()).isEqualTo(450.0);
        assertThat(austria.newHistory().entries()).extracting(entry -> entry.price()).containsExactly(450.0);

        var belgium = service.getProduct(gtin, Set.of("offers"), Edition.FR_BE).offers();
        assertThat(belgium.offersCount()).isZero();
        assertThat(belgium.bestPrice()).isNull();
        assertThat(belgium.offersByCondition()).isEmpty();
    }

    /**
     * GOU-5237: the Belgian edition says that a merchant is in another country, and does not show an offer name of a
     * Dutch feed; an offer of a merchant of the market has no home market to say.
     */
    @Test
    void anOfferSaysWhenItsMerchantIsInAnotherCountry() throws Exception {
        long gtin = 60L;
        AggregatedPrice french = offer("cdiscount.com", 299, ProductCondition.NEW);
        french.setOfferName("Batterie 3000 mAh");
        Product product = productWithOffers(gtin, french);
        AggregatedPrice belgian = french.forSecondMarket(new SecondMarket(Market.BE, Set.of("smartphones")));
        AggregatedPrice dutch = offer("coolblue.be", 279, ProductCondition.NEW);
        dutch.setMarket(Market.BE);
        dutch.setLanguage("nl");
        dutch.setOfferName("Batterij 3000 mAh");
        AggregatedPrices prices = product.getPrice().forMarketToUpdate(Market.BE);
        prices.getOffers().addAll(List.of(belgian, dutch));
        prices.setMinPrice(dutch);
        prices.getConditions().add(ProductCondition.NEW);
        product.setOffersCount(Market.BE, 2);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto belgium = service.getProduct(gtin, Set.of("offers", "names"), Edition.FR_BE);
        assertThat(belgium.offers().offersByCondition().get(ProductCondition.NEW))
                .extracting(ProductAggregatedPriceDto::datasourceName, ProductAggregatedPriceDto::homeMarket,
                        ProductAggregatedPriceDto::offerName)
                .containsExactlyInAnyOrder(tuple("cdiscount.com", Market.FR, "Batterie 3000 mAh"),
                        tuple("coolblue.be", null, null));
        assertThat(belgium.names().displayName()).isEqualTo("Batterie 3000 mAh");

        assertThat(service.getProduct(gtin, Set.of("offers"), Edition.FR_FR).offers().bestPrice().homeMarket()).isNull();
    }

    @Test
    void headlineOfferIsTheNewOfferWithoutOccasionAndNullWithoutOffer() throws Exception {
        long gtin = 57L;
        Product product = new Product(gtin);
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(new HashSet<>(Set.of(offer("darty.com", 500, ProductCondition.NEW),
                offer("fnac.com", 480, ProductCondition.NEW))));
        prices.setConditions(EnumSet.of(ProductCondition.NEW));
        product.setPrice(prices);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);
        assertThat(dto.offers().headlineOffer().datasourceName()).isEqualTo("fnac.com");
        assertThat(dto.offers().headlineOffer().condition()).isEqualTo(ProductCondition.NEW);

        Product empty = new Product(58L);
        when(repository.getByIdWithoutEmbedding(58L)).thenReturn(empty);
        assertThat(service.getProduct(58L, Set.of("offers"), Edition.FR_FR).offers()
                .headlineOffer()).isNull();
    }

    private static AggregatedPrice offer(String merchant, double price, ProductCondition condition) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName(merchant);
        offer.setUrl("https://" + merchant + "/p");
        offer.setProductState(condition);
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setTimeStamp(System.currentTimeMillis());
        return offer;
    }

    /**
     * GOU-3377: the offer favicon comes from the merchant domain, not from the datasource name ("Boulanger" gave
     * {@code /api/favicon?url=https://Boulanger}, answered 400) nor from the offer URL (an awin1.com affiliation link).
     */
    @Test
    void offerFaviconIsBuiltFromTheMerchantDomain() throws Exception {
        long gtin = 4242005475841L;
        long now = System.currentTimeMillis();
        AggregatedPrice boulanger = OfferFreshnessServiceTest.offer("Boulanger", 999.0, ProductCondition.NEW, now);
        boulanger.setUrl("https://www.awin1.com/pclick.php?p=1&a=2&m=3");
        AggregatedPrice villatech = OfferFreshnessServiceTest.offer("Villatech", 1099.0, ProductCondition.NEW, now);
        AggregatedPrice darty = OfferFreshnessServiceTest.offer("darty.com", 1049.0, ProductCondition.NEW, now);
        darty.setUrl("https://www.awin1.com/pclick.php?p=4&a=2&m=7735");
        Product product = productWithOffers(gtin, boulanger, villatech, darty);
        org.open4goods.model.affiliation.AffiliationPartner partner = new org.open4goods.model.affiliation.AffiliationPartner();
        partner.setName("Boulanger");
        partner.setPortalUrl("https://www.boulanger.com");
        when(affiliationPartnerService.getPartners()).thenReturn(List.of(partner));
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink(anyString(), anyString(), eq(product.gtin())))
                .thenReturn("token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        Map<String, String> favicons = new HashMap<>();
        dto.offers().offersByCondition().values().stream().flatMap(List::stream)
                .forEach(offer -> favicons.put(offer.datasourceName(), offer.favicon()));
        assertThat(favicons).containsEntry("Boulanger", "/api/favicon?url=https://boulanger.com")
                .containsEntry("Villatech", null)
                .containsEntry("darty.com", "/api/favicon?url=https://darty.com");
    }

    /**
     * Realme GT 7 (6941764466838), GOU-3000: fnac.com still lists it at 1,000 EUR after darty.com's 399 EUR offer
     * left. The trend compares fnac.com with its own previous price (stable), not with darty.com's (+601 EUR), and
     * names the merchant of the compared price; the history entries keep their merchant. Merchants of the entries are
     * reconstructed from the prod history (it stored none before GOU-3000).
     */
    @Test
    void priceTrendComparesTheMerchantOfTheBestOfferWithItsOwnPreviousPrice() throws Exception {
        long gtin = 6941764466838L;
        long now = System.currentTimeMillis();
        AggregatedPrice fnac = OfferFreshnessServiceTest.offer("fnac.com", 1000.0, ProductCondition.NEW, now);
        Product product = productWithOffers(gtin, fnac);
        product.getPrice().setNewPricehistory(List.of(
                new PriceHistory(now - Duration.ofDays(30).toMillis(), 429.99, null),
                new PriceHistory(now - Duration.ofDays(17).toMillis(), 1000.0, "fnac.com"),
                new PriceHistory(now - Duration.ofDays(10).toMillis(), 399.0, "darty.com"),
                new PriceHistory(now - Duration.ofDays(1).toMillis(), 1000.0, "fnac.com")));

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink(eq("fnac.com"), anyString(), anyString())).thenReturn("token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().newTrend().trend()).isEqualTo(PriceTrendState.PRICE_STABLE);
        assertThat(dto.offers().newTrend().variation()).isZero();
        assertThat(dto.offers().newTrend().lastPriceDatasourceName()).isEqualTo("fnac.com");
        assertThat(dto.offers().newTrend().historicalLowestPrice()).isEqualTo(399.0);
        assertThat(dto.offers().newHistory().entries()).extracting(entry -> entry.datasourceName())
                .containsExactly(null, "fnac.com", "darty.com", "fnac.com");
        // An entry recorded before GOU-3000 has no merchant, left out of the JSON rather than written null.
        assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(dto.offers().newHistory().entries().getFirst()))
                .doesNotContain("datasourceName");
    }

    /**
     * GOU-3211: the price history of each merchant is exposed per condition, limited to the merchants with a fresh
     * offer of that condition (rakuten's offer is stale, cdiscount.com sells occasion only); the best price history
     * is unchanged.
     */
    @Test
    void merchantPriceHistoryKeepsTheMerchantsWithAFreshOfferOfTheCondition() throws Exception {
        long gtin = 6941764466838L;
        long now = System.currentTimeMillis();
        AggregatedPrice fnac = OfferFreshnessServiceTest.offer("fnac.com", 1000.0, ProductCondition.NEW, now);
        AggregatedPrice darty = OfferFreshnessServiceTest.offer("darty.com", 399.0, ProductCondition.NEW, now);
        AggregatedPrice rakuten = OfferFreshnessServiceTest.offer("rakuten", 350.0, ProductCondition.NEW,
                now - Duration.ofDays(28).toMillis());
        AggregatedPrice cdiscount = OfferFreshnessServiceTest.offer("cdiscount.com", 299.0, ProductCondition.OCCASION,
                now);
        Product product = productWithOffers(gtin, fnac, darty, rakuten, cdiscount);
        product.getPrice().setNewPricehistory(List.of(new PriceHistory(now - Duration.ofDays(3).toMillis(), 399.0,
                "darty.com")));
        product.getPrice().setNewMerchantPricehistory(List.of(
                new PriceHistory(now - Duration.ofDays(20).toMillis(), 999.0, "fnac.com"),
                new PriceHistory(now - Duration.ofDays(15).toMillis(), 350.0, "rakuten"),
                new PriceHistory(now - Duration.ofDays(10).toMillis(), 429.0, "darty.com"),
                new PriceHistory(now - Duration.ofDays(3).toMillis(), 399.0, "darty.com"),
                new PriceHistory(now - Duration.ofDays(1).toMillis(), 1000.0, "fnac.com"),
                new PriceHistory(now - Duration.ofDays(1).toMillis(), 299.0, "cdiscount.com")));

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink(anyString(), anyString(), anyString())).thenReturn("token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().newMerchantHistory())
                .extracting(entry -> entry.datasourceName() + "@" + entry.price())
                .containsExactly("fnac.com@999.0", "darty.com@429.0", "darty.com@399.0", "fnac.com@1000.0");
        assertThat(dto.offers().occasionMerchantHistory()).isNull();
        assertThat(dto.offers().newHistory().entries()).extracting(entry -> entry.price()).containsExactly(399.0);
    }

    @Test
    void staleOffersAreNotMappedNorTurnedIntoContribLinks() throws Exception {
        long gtin = 9782070360024L;
        long now = System.currentTimeMillis();
        AggregatedPrice fresh = OfferFreshnessServiceTest.offer("fnac", 12.0, ProductCondition.NEW,
                now - Duration.ofHours(1).toMillis());
        AggregatedPrice staleNew = OfferFreshnessServiceTest.offer("rakuten", 7.0, ProductCondition.NEW,
                now - Duration.ofDays(28).toMillis());
        AggregatedPrice staleOccasion = OfferFreshnessServiceTest.offer("rakuten", 3.0, ProductCondition.OCCASION,
                now - Duration.ofDays(28).toMillis());
        Product product = productWithOffers(gtin, staleOccasion, fresh, staleNew);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink("fnac", fresh.getUrl(), product.gtin()))
                .thenReturn("fresh-token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().offersCount()).isEqualTo(1);
        assertThat(dto.offers().hasOccasions()).isFalse();
        assertThat(dto.offers().bestPrice().datasourceName()).isEqualTo("fnac");
        assertThat(dto.offers().bestPrice().url()).isEqualTo("/contrib/fresh-token");
        assertThat(dto.offers().bestNewOffer().price()).isEqualTo(12.0);
        assertThat(dto.offers().bestOccasionOffer()).isNull();
        assertThat(dto.offers().offersByCondition()).containsOnlyKeys(ProductCondition.NEW);
        assertThat(dto.offers().offersByCondition().get(ProductCondition.NEW))
                .extracting(offer -> offer.datasourceName())
                .containsExactly("fnac");
        // No /contrib/ token is ever generated for a stale offer.
        verify(affiliationService, never()).encryptAffiliationLink(eq("rakuten"), anyString(), anyString());
    }

    @Test
    void productWithOnlyStaleOffersIsMappedAsProductWithoutOffer() throws Exception {
        long gtin = 9782070360031L;
        AggregatedPrice stale = OfferFreshnessServiceTest.offer("rakuten", 7.0, ProductCondition.NEW,
                System.currentTimeMillis() - Duration.ofDays(28).toMillis());
        Product product = productWithOffers(gtin, stale);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().offersCount()).isZero();
        assertThat(dto.offers().bestPrice()).isNull();
        assertThat(dto.offers().bestNewOffer()).isNull();
        assertThat(dto.offers().bestOccasionOffer()).isNull();
        assertThat(dto.offers().offersByCondition()).isEmpty();
        verify(affiliationService, never()).encryptAffiliationLink(eq("rakuten"), anyString(), anyString());
        // The stale offer still dates the last known price (GOU-1699).
        assertThat(dto.offers().newLastOfferSeen()).isEqualTo(stale.getTimeStamp());
        assertThat(dto.offers().occasionLastOfferSeen()).isNull();
    }

    @Test
    void productWithOnlyStaleOffersGetsTheAmazonSearchLink() throws Exception {
        long gtin = 9782070360031L;
        AggregatedPrice stale = OfferFreshnessServiceTest.offer("rakuten", 7.0, ProductCondition.NEW,
                System.currentTimeMillis() - Duration.ofDays(28).toMillis());
        Product product = productWithOffers(gtin, stale);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink("amazon.fr",
                "https://www.amazon.fr/s?k=9782070360031&tag=nudger-21", "9782070360031"))
                .thenReturn("amazon-token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        // Same condition as the empty price block of the frontend: no fresh offer is mapped.
        assertThat(dto.offers().offersCount()).isZero();
        assertThat(dto.offers().bestPrice()).isNull();
        assertThat(dto.offers().offersByCondition()).isEmpty();
        assertThat(dto.offers().amazonSearchLink()).isEqualTo("/contrib/amazon-token");
    }

    /**
     * GOU-4578: a product JSON that carries {@code "productState":"REFURBISHED"} is read (an unknown enum value
     * would fail the deserialization), and its refurbished offer is a second-hand one: best occasion offer,
     * occasion history, exposed under its own condition.
     */
    @Test
    void aRefurbishedOfferIsReadAsASecondHandOffer() throws Exception {
        long gtin = 9782070360031L;
        long now = System.currentTimeMillis();
        Product product = ProductDtoFixtures.MAPPER.readValue("{\"id\":" + gtin + ",\"price\":{\"conditions\":[\"NEW\","
                + "\"REFURBISHED\"],\"offers\":["
                + "{\"datasourceName\":\"fnac\",\"url\":\"https://fnac.example/n\",\"price\":500.0,\"currency\":\"EUR\","
                + "\"productState\":\"NEW\",\"timeStamp\":" + now + "},"
                + "{\"datasourceName\":\"backmarket\",\"url\":\"https://backmarket.example/r\",\"price\":300.0,"
                + "\"currency\":\"EUR\",\"productState\":\"REFURBISHED\",\"timeStamp\":" + now + "}],"
                + "\"occasionPricehistory\":[{\"timestamp\":" + now + ",\"price\":300.0,\"datasourceName\":\"backmarket\"}],"
                + "\"lastOfferSeen\":{\"REFURBISHED\":" + now + "}}}", Product.class);
        assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getProductState)
                .containsExactlyInAnyOrder(ProductCondition.NEW, ProductCondition.REFURBISHED);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink(any(), any(), any())).thenReturn("token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().hasOccasions()).isTrue();
        assertThat(dto.offers().bestOccasionOffer().datasourceName()).isEqualTo("backmarket");
        assertThat(dto.offers().bestOccasionOffer().condition()).isEqualTo(ProductCondition.REFURBISHED);
        assertThat(dto.offers().bestNewOffer().datasourceName()).isEqualTo("fnac");
        assertThat(dto.offers().offersByCondition()).containsOnlyKeys(ProductCondition.NEW, ProductCondition.REFURBISHED);
        assertThat(dto.offers().occasionHistory().entries()).extracting(entry -> entry.price()).containsExactly(300.0);
        assertThat(dto.offers().newHistory()).isNull();
        assertThat(dto.offers().occasionLastOfferSeen()).isEqualTo(now);
    }

    /** GOU-5190: an offer gives the import date of its feed when it has one; one indexed before has none. */
    @Test
    void anOfferGivesTheImportDateOfItsFeedBesideItsOwnDate() throws Exception {
        long gtin = 9782070360031L;
        long now = System.currentTimeMillis();
        long importedAt = now - 86_400_000L;
        String offer = "\"url\":\"https://shop.example/p\",\"price\":500.0,\"currency\":\"EUR\",\"productState\":\"NEW\","
                + "\"timeStamp\":" + now;
        Product product = ProductDtoFixtures.MAPPER.readValue("{\"id\":" + gtin + ",\"price\":{\"conditions\":[\"NEW\"],"
                + "\"offers\":[{\"datasourceName\":\"awin\",\"importedAt\":" + importedAt + "," + offer + "},"
                + "{\"datasourceName\":\"before\"," + offer + "}]}}", Product.class);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().offersByCondition().get(ProductCondition.NEW))
                .extracting(ProductAggregatedPriceDto::datasourceName, ProductAggregatedPriceDto::timeStamp,
                        ProductAggregatedPriceDto::importedAt)
                .containsExactlyInAnyOrder(tuple("awin", now, importedAt), tuple("before", now, null));
    }

    private static Product productWithOffers(long gtin, AggregatedPrice... offers) {
        Product product = new Product(gtin);
        AggregatedPrices aggregatedPrices = new AggregatedPrices();
        aggregatedPrices.setOffers(new HashSet<>(List.of(offers)));
        EnumSet<ProductCondition> conditions = EnumSet.noneOf(ProductCondition.class);
        AggregatedPrice min = null;
        for (AggregatedPrice offer : offers) {
            conditions.add(offer.getProductState());
            if (min == null || offer.getPrice() < min.getPrice()) {
                min = offer;
            }
        }
        aggregatedPrices.setConditions(conditions);
        // Precomputed at aggregation time, possibly from a stale offer.
        aggregatedPrices.setMinPrice(min);
        product.setPrice(aggregatedPrices);
        product.setOffersCount(offers.length);
        return product;
    }

    @Test
    void amazonSearchLinkIsExposedOnlyForAProductWithoutOfferAndAValidGtin() throws Exception {
        long gtin = 4006381333931L;
        Product product = new Product(gtin);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink("amazon.fr",
                "https://www.amazon.fr/s?k=4006381333931&tag=nudger-21", "4006381333931"))
                .thenReturn("amazon-token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().amazonSearchLink()).isEqualTo("/contrib/amazon-token");
        // The link is not an offer.
        assertThat(dto.offers().offersCount()).isZero();
        assertThat(dto.offers().bestPrice()).isNull();
        assertThat(dto.offers().offersByCondition()).isEmpty();
    }

    @Test
    void amazonSearchLinkIsAbsentWhenTheProductHasAnOffer() throws Exception {
        long gtin = 4006381333931L;
        Product product = new Product(gtin);
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName("darty.com");
        offer.setUrl("https://www.darty.com/p/1");
        offer.setProductState(ProductCondition.NEW);
        offer.setPrice(10.0);
        offer.setCurrency(Currency.EUR);
        offer.setTimeStamp(System.currentTimeMillis() - Duration.ofHours(1).toMillis());
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(Set.of(offer));
        prices.setMinPrice(offer);
        prices.setConditions(EnumSet.of(ProductCondition.NEW));
        product.setPrice(prices);
        product.setOffersCount(1);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(affiliationService.encryptAffiliationLink(eq("darty.com"), any(), any())).thenReturn("darty-token");

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().amazonSearchLink()).isNull();
        assertThat(dto.offers().offersCount()).isEqualTo(1);
        verify(affiliationService, never()).encryptAffiliationLink(eq("amazon.fr"), any(), any());
    }

    @Test
    void amazonSearchLinkIsAbsentForAnInvalidGtin() throws Exception {
        // Bad check digit (4006381333931 is the valid one).
        long gtin = 4006381333932L;
        Product product = new Product(gtin);
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_FR);

        assertThat(dto.offers().amazonSearchLink()).isNull();
        verify(affiliationService, never()).encryptAffiliationLink(eq("amazon.fr"), any(), any());
    }

    /** GOU-5238: no Amazon tag for Belgium yet, so no Amazon link there, not even the French one. */
    @Test
    void amazonSearchLinkIsAbsentFromTheBelgianEditionWithoutABelgianTag() throws Exception {
        long gtin = 4006381333931L;
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(new Product(gtin));

        ProductDto dto = service.getProduct(gtin, Set.of("offers"), Edition.FR_BE);

        assertThat(dto.offers().amazonSearchLink()).isNull();
        verify(affiliationService, never()).encryptAffiliationLink(any(), any(), any());
    }

    /** GOU-5238: indexed at the French electricity price, the usage cost is shown at the price of the market. */
    @Test
    void usageCostIsShownAtTheElectricityPriceOfTheMarket() throws Exception {
        long gtin = 4006381333931L;
        Product product = new Product(gtin);
        product.setVertical("tv");
        org.open4goods.model.attribute.IndexedAttribute cost = new org.open4goods.model.attribute.IndexedAttribute();
        cost.setName("USAGE_COST_YEAR");
        cost.setValue("15.19");
        cost.setNumericValue(15.19);
        cost.setSource(new LinkedHashSet<>(List.of(sourcedCost("dot.example", "15.19"),
                sourcedCost("comma.example", "10,00"), sourcedCost("text.example", "15.19 EUR"))));
        product.getAttributes().getIndexed().put("USAGE_COST_YEAR", cost);
        VerticalConfig tv = new VerticalConfig();
        tv.setId("tv");
        tv.setAverageKwhCost(0.194);
        tv.setAverageKwhCostByMarket(new HashMap<>(Map.of(Market.BE, 0.3575)));
        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(verticalsConfigService.getConfigById("tv")).thenReturn(tv);

        assertThat(usageCost(gtin, Edition.FR_FR).value()).isEqualTo("15.19");
        assertThat(usageCost(gtin, Edition.FR_FR).numericValue()).isEqualTo(15.19);
        // 15.19 / 0.194 * 0.3575
        assertThat(usageCost(gtin, Edition.FR_BE).value()).isEqualTo("27.99");
        assertThat(usageCost(gtin, Edition.FR_BE).numericValue()).isEqualTo(27.99);
        assertThat(usageCost(gtin, Edition.DE_AT)).as("no price for this market").isNull();

        // GOU-5345: the page and the comparator read the sourcing before the value
        ProductAttributeSourceDto french = usageCost(gtin, Edition.FR_FR).sourcing();
        assertThat(french.bestValue()).isEqualTo("15.19");
        assertThat(french.sources())
                .extracting(ProductSourcedAttributeDto::datasourceName, ProductSourcedAttributeDto::value)
                .containsExactlyInAnyOrder(tuple("dot.example", "15.19"), tuple("comma.example", "10,00"),
                        tuple("text.example", "15.19 EUR"));
        ProductAttributeSourceDto belgian = usageCost(gtin, Edition.FR_BE).sourcing();
        assertThat(belgian.bestValue()).isEqualTo("27.99");
        assertThat(belgian.conflicts()).isEqualTo(french.conflicts());
        assertThat(belgian.sources()).as("a value that is not a number is never shown at the French price")
                .extracting(ProductSourcedAttributeDto::datasourceName, ProductSourcedAttributeDto::value,
                        ProductSourcedAttributeDto::language)
                .containsExactlyInAnyOrder(tuple("dot.example", "27.99", "fr"), tuple("comma.example", "18.43", "fr"));
    }

    private static SourcedAttribute sourcedCost(String datasource, String value) {
        SourcedAttribute source = new SourcedAttribute();
        source.setDataSourcename(datasource);
        source.setValue(value);
        source.setLanguage("fr");
        return source;
    }

    private ProductIndexedAttributeDto usageCost(long gtin, Edition edition) throws Exception {
        return service.getProduct(gtin, Set.of("attributes"), edition).attributes().indexedAttributes()
                .get("USAGE_COST_YEAR");
    }

    /**
     * Test defensive null handling when AttributeConfig.getName() returns null.
     * Verifies that mapIndexedAttribute gracefully falls back to the attribute key
     * instead of throwing NullPointerException.
     */
    @Test
    void mapIndexedAttribute_shouldHandleNullAttributeConfigName() throws Exception {
        long gtin = 999L;
        Product product = new Product(gtin);
        product.setVertical("test-vertical");

        // Create an indexed attribute
        org.open4goods.model.attribute.IndexedAttribute indexedAttr = new org.open4goods.model.attribute.IndexedAttribute();
        indexedAttr.setName("TEST_ATTRIBUTE");
        indexedAttr.setValue("test value");
        indexedAttr.setNumericValue(42.0);

        org.open4goods.model.attribute.ProductAttributes productAttrs = new org.open4goods.model.attribute.ProductAttributes();
        Map<String, org.open4goods.model.attribute.IndexedAttribute> indexedMap = new HashMap<>();
        indexedMap.put("TEST_ATTRIBUTE", indexedAttr);
        productAttrs.setIndexed(indexedMap);
        product.setAttributes(productAttrs);

        // Create AttributeConfig with NULL name field (simulating the bug)
        org.open4goods.model.vertical.AttributeConfig attrConfig = new org.open4goods.model.vertical.AttributeConfig();
        attrConfig.setKey("TEST_ATTRIBUTE");
        attrConfig.setName(null); // This is the problematic case causing NPE

        org.open4goods.model.vertical.AttributesConfig attrsConfig = new org.open4goods.model.vertical.AttributesConfig();
        attrsConfig.setConfigs(List.of(attrConfig));

        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setId("test-vertical");
        verticalConfig.setAttributesConfig(attrsConfig);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(verticalsConfigService.getConfigById("test-vertical")).thenReturn(verticalConfig);

        // Execute - should NOT throw NPE, should fallback to attribute key
        ProductDto dto = service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR);

        // Verify: attributes facet exists and uses fallback name
        assertThat(dto.attributes()).isNotNull();
        assertThat(dto.attributes().indexedAttributes()).isNotNull();
        assertThat(dto.attributes().indexedAttributes()).containsKey("TEST_ATTRIBUTE");

        // Display name should be the attribute key (fallback) since config.getName()
        // was null
        assertThat(dto.attributes().indexedAttributes().get("TEST_ATTRIBUTE").name())
                .isEqualTo("TEST_ATTRIBUTE");
    }

    /**
     * Test defensive handling when the requested locale is missing from
     * AttributeConfig.
     * Verifies fallback to 'default' locale.
     */
    @Test
    void mapIndexedAttribute_shouldFallbackToDefaultLocaleWhenRequestedLocaleMissing() throws Exception {
        long gtin = 888L;
        Product product = new Product(gtin);
        product.setVertical("test-vertical");

        org.open4goods.model.attribute.IndexedAttribute indexedAttr = new org.open4goods.model.attribute.IndexedAttribute();
        indexedAttr.setName("COLOR");
        indexedAttr.setValue("Blue");

        org.open4goods.model.attribute.ProductAttributes productAttrs = new org.open4goods.model.attribute.ProductAttributes();
        Map<String, org.open4goods.model.attribute.IndexedAttribute> indexedMap = new HashMap<>();
        indexedMap.put("COLOR", indexedAttr);
        productAttrs.setIndexed(indexedMap);
        product.setAttributes(productAttrs);

        // AttributeConfig with 'default' and 'en' locales, but missing 'fr'
        org.open4goods.model.vertical.AttributeConfig attrConfig = new org.open4goods.model.vertical.AttributeConfig();
        attrConfig.setKey("COLOR");
        Localisable<String, String> name = new Localisable<>();
        name.put("default", "Color");
        name.put("en", "Colour");
        // Note: 'fr' locale is intentionally missing
        attrConfig.setName(name);

        org.open4goods.model.vertical.AttributesConfig attrsConfig = new org.open4goods.model.vertical.AttributesConfig();
        attrsConfig.setConfigs(List.of(attrConfig));

        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setId("test-vertical");
        verticalConfig.setAttributesConfig(attrsConfig);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(verticalsConfigService.getConfigById("test-vertical")).thenReturn(verticalConfig);

        // Request French locale (which is missing)
        ProductDto dto = service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR);

        // Should fallback to 'default' locale
        assertThat(dto.attributes()).isNotNull();
        assertThat(dto.attributes().indexedAttributes()).containsKey("COLOR");
        assertThat(dto.attributes().indexedAttributes().get("COLOR").name())
                .isEqualTo("Color"); // From 'default' locale
    }

    /**
     * Test defensive handling when both requested locale AND 'default' locale are
     * missing.
     * Verifies fallback to raw attribute key.
     */
    @Test
    void mapIndexedAttribute_shouldFallbackToAttributeKeyWhenBothLocalesMissing() throws Exception {
        long gtin = 777L;
        Product product = new Product(gtin);
        product.setVertical("test-vertical");

        org.open4goods.model.attribute.IndexedAttribute indexedAttr = new org.open4goods.model.attribute.IndexedAttribute();
        indexedAttr.setName("BRAND");
        indexedAttr.setValue("Samsung");

        org.open4goods.model.attribute.ProductAttributes productAttrs = new org.open4goods.model.attribute.ProductAttributes();
        Map<String, org.open4goods.model.attribute.IndexedAttribute> indexedMap = new HashMap<>();
        indexedMap.put("BRAND", indexedAttr);
        productAttrs.setIndexed(indexedMap);
        product.setAttributes(productAttrs);

        // AttributeConfig with only 'en' locale (missing both 'fr' and 'default')
        org.open4goods.model.vertical.AttributeConfig attrConfig = new org.open4goods.model.vertical.AttributeConfig();
        attrConfig.setKey("BRAND");
        Localisable<String, String> name = new Localisable<>();
        name.put("en", "Brand"); // Only English, no 'default' or 'fr'
        attrConfig.setName(name);

        org.open4goods.model.vertical.AttributesConfig attrsConfig = new org.open4goods.model.vertical.AttributesConfig();
        attrsConfig.setConfigs(List.of(attrConfig));

        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setId("test-vertical");
        verticalConfig.setAttributesConfig(attrsConfig);

        when(repository.getByIdWithoutEmbedding(gtin)).thenReturn(product);
        when(verticalsConfigService.getConfigById("test-vertical")).thenReturn(verticalConfig);

        // Request French locale (missing both 'fr' and 'default')
        ProductDto dto = service.getProduct(gtin, Set.of("attributes"), Edition.FR_FR);

        // Should fallback to raw attribute key
        assertThat(dto.attributes()).isNotNull();
        assertThat(dto.attributes().indexedAttributes()).containsKey("BRAND");
        assertThat(dto.attributes().indexedAttributes().get("BRAND").name())
                .isEqualTo("BRAND"); // Fallback to attribute key itself
    }

    // GOU-1882: only an ImpactScore of the vertical's current methodology is exposed (v2-design.md, 4.2)

    @Test
    void v1VerticalShowsALegacyScoreWithoutVersion() throws Exception {
        Product product = scoredProduct(null);
        // with offers: without offers, a score without revision is outdated (GOU-4734)
        product.setOffersCount(1);
        ProductDto dto = mapScoredProduct(product, verticalWithMethodology(1));

        assertThat(dto.scores().ecoscore()).isNotNull();
        assertThat(dto.scores().scores()).containsKey("ECOSCORE");
        assertThat(dto.scores().ranking()).isNotNull();
        assertThat(dto.base().ecoscoreValue()).isEqualTo(12.0);
        ProductImpactScoreStatusDto impactScore = dto.scores().impactScore();
        assertThat(impactScore.status()).isEqualTo("RATED");
        assertThat(impactScore.notRatedReason()).isNull();
        assertThat(impactScore.methodologyVersion()).isNull();
        assertThat(impactScore.currentMethodologyVersion()).isEqualTo(1);
        assertThat(impactScore.position()).isEqualTo(2L);
        assertThat(impactScore.ratedCount()).isEqualTo(5L);
        assertThat(impactScore.betterThanPercent()).isEqualTo(75);
        assertThat(impactScore.level()).as("GOU-3883: V1 gets the position label too").isEqualTo("good");
    }

    @Test
    void v1VerticalShowsNoPositionLabelBelowTheMinimumRatedCohort() throws Exception {
        // GOU-3883: same minimum as V2 (air conditioners, 51 rated products, stay without label)
        VerticalConfig vertical = verticalWithMethodology(1);
        vertical.getImpactScoreConfig().getV2().setMinRatedForPositionLabel(6);

        ProductImpactScoreStatusDto impactScore = mapScoredProduct(scoredProduct(1), vertical).scores().impactScore();

        assertThat(impactScore.status()).isEqualTo("RATED");
        assertThat(impactScore.position()).as("the position stays").isEqualTo(2L);
        assertThat(impactScore.betterThanPercent()).isEqualTo(75);
        assertThat(impactScore.level()).as("5 rated products, 6 needed for a label").isNull();
    }

    @Test
    void v1VerticalShowsAV1ScoreWithItsAssessment() throws Exception {
        Product product = scoredProduct(1);
        ProductImpactScoreStatusDto impactScore = mapScoredProduct(product, verticalWithMethodology(1)).scores()
                .impactScore();

        assertThat(impactScore.status()).isEqualTo("RATED");
        assertThat(impactScore.methodologyVersion()).isEqualTo(1);
        assertThat(impactScore.methodologyRevision())
                .isEqualTo(verticalWithMethodology(1).getImpactScoreConfig().getMethodologyRevision());
        assertThat(impactScore.scoredAt()).isEqualTo(1_794_163_200_000L);
        assertThat(impactScore.realWeightCoverage()).isEqualTo(0.8);
        assertThat(impactScore.realCriteriaCount()).isEqualTo(4);
        assertThat(impactScore.totalCriteriaCount()).isEqualTo(5);
    }

    @Test
    void v2VerticalShowsAV2ScoreWithItsPositionLabel() throws Exception {
        ProductDto dto = mapScoredProduct(scoredProduct(2), verticalWithMethodology(2));

        assertThat(dto.scores().ecoscore()).isNotNull();
        ProductImpactScoreStatusDto impactScore = dto.scores().impactScore();
        assertThat(impactScore.status()).isEqualTo("RATED");
        assertThat(impactScore.currentMethodologyVersion()).isEqualTo(2);
        assertThat(impactScore.betterThanPercent()).isEqualTo(75);
        assertThat(impactScore.level()).isEqualTo("good");
    }

    // GOU-4437: brand part of the ImpactScore (v2-design.md, 2.11), absent while the criterion is not active

    /** The fields of impactScore before GOU-4437: what an old client reads. */
    private static final Set<String> IMPACT_SCORE_FIELDS = Set.of("status", "notRatedReason", "methodologyVersion",
            "methodologyRevision", "scoredAt", "currentMethodologyVersion", "realWeightCoverage", "realCriteriaCount",
            "totalCriteriaCount", "position", "ratedCount", "betterThanPercent", "level");

    @Test
    void brandPartIsAbsentWhileTheBrandCriterionIsNotActive() throws Exception {
        VerticalConfig withoutBrand = verticalWithMethodology(2);
        VerticalConfig flagEmpty = verticalWithMethodology(2);
        flagEmpty.getImpactScoreConfig().getV2().setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.05)));

        ProductDto before = mapScoredProduct(scoredProduct(2), withoutBrand);
        ProductDto after = mapScoredProduct(scoredProduct(2), flagEmpty);

        assertThat(after.scores().impactScore().brandCriteria()).isNull();
        Map<String, Object> json = ProductDtoFixtures.MAPPER.convertValue(after.scores().impactScore(), Map.class);
        assertThat(json.keySet()).as("an old client sees no new field").isEqualTo(IMPACT_SCORE_FIELDS);
        assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(after.scores()))
                .as("flag empty: the same JSON as a vertical without brand criterion")
                .isEqualTo(ProductDtoFixtures.MAPPER.writeValueAsString(before.scores()));
    }

    @Test
    void placementSaysHowTheReservedPlacesMoveTheProduct() throws Exception {
        // GOU-5744: position 2 of 5; the brand part test above holds the JSON of a product the rule does not move
        assertThat(placement(null, null, true)).isNull();
        assertThat(placement(2L, 3L, true)).as("same place by the score").isNull();
        assertThat(placement(4L, 1L, true)).isEqualTo("RESERVED");
        assertThat(placement(1L, 4L, true)).isEqualTo("HELD_BACK");
        assertThat(placement(1L, 3L, true)).as("behind a holder of the same score, no lower score before it").isNull();
        assertThat(placement(4L, 1L, false)).as("rule off, ranks of the previous batch").isNull();
    }

    private String placement(Long scorePosition, Long scoreWorse, boolean enabled) throws Exception {
        Product product = scoredProduct(2);
        product.getRanking().setScorePosition(scorePosition);
        product.getRanking().setScoreWorse(scoreWorse);
        VerticalConfig vertical = verticalWithMethodology(2);
        vertical.getImpactScoreConfig().getV2().setReservedPlaces(new ImpactScoreReservedPlaces());
        vertical.getImpactScoreConfig().setReservedPlacesEnabled(enabled);
        ProductImpactScoreStatusDto impactScore = mapScoredProduct(product, vertical).scores().impactScore();
        // The position, the percent and the label speak of the place, as the "top X %" filters
        assertThat(impactScore.position()).isEqualTo(2L);
        assertThat(impactScore.betterThanPercent()).isEqualTo(75);
        assertThat(impactScore.level()).isEqualTo("good");
        return impactScore.placement();
    }

    @Test
    void brandPartShowsTheValueItsSourceAndItsEffectiveWeight() throws Exception {
        VerticalConfig vertical = verticalWithBrandCriterion();
        Product product = scoredProduct(2);
        product.getImpactScoreMeta().setMethodologyRevision(vertical.getImpactScoreConfig().getMethodologyRevision());
        product.getScores().put("BRAND_RELIABILITY", brandReliability(162.0));

        ProductImpactScoreStatusDto impactScore = mapScoredProduct(product, vertical).scores().impactScore();

        assertThat(impactScore.realWeightCoverage()).as("out of the coverage: unchanged").isEqualTo(0.8);
        assertThat(impactScore.brandCriteria()).singleElement().satisfies(brand -> {
            assertThat(brand.criterion()).isEqualTo("BRAND_RELIABILITY");
            assertThat(brand.status()).isEqualTo("VALUED");
            assertThat(brand.value()).as("the note as published, 0-200").isEqualTo(162.0);
            assertThat(brand.valueOn20()).isCloseTo(16.2, offset(1e-9));
            assertThat(brand.family()).isEqualTo("lave-linge hublot");
            assertThat(brand.edition()).isEqualTo("2026");
            assertThat(brand.publishedAt()).isEqualTo("2026-11-20");
            assertThat(brand.url()).isEqualTo("https://example.org/barometre");
            assertThat(brand.weight()).isEqualTo(0.05);
            // ENERGY at 1.0 x 0.95 in the active matrix, C = 0.8: 0.05 / (0.8 x 0.95 + 0.05)
            assertThat(brand.effectiveWeight()).isCloseTo(0.05 / 0.81, offset(1e-12));
        });
    }

    @Test
    void brandPartWithoutValueCarriesItsWeightOverToTheProductCriteria() throws Exception {
        VerticalConfig vertical = verticalWithBrandCriterion();
        Product product = scoredProduct(2);
        product.getImpactScoreMeta().setMethodologyRevision(vertical.getImpactScoreConfig().getMethodologyRevision());
        Score virtual = brandReliability(162.0);
        virtual.setVirtual(true);
        product.getScores().put("BRAND_RELIABILITY", virtual);

        ProductImpactScoreStatusDto impactScore = mapScoredProduct(product, vertical).scores().impactScore();

        assertThat(impactScore.brandCriteria()).as("a virtual score is no value: never imputed").singleElement()
                .satisfies(brand -> {
                    assertThat(brand.status()).isEqualTo("NO_VALUE");
                    assertThat(brand.value()).isNull();
                    assertThat(brand.valueOn20()).isNull();
                    assertThat(brand.family()).isNull();
                    assertThat(brand.edition()).isNull();
                    assertThat(brand.url()).isNull();
                    assertThat(brand.weight()).isEqualTo(0.05);
                    assertThat(brand.effectiveWeight()).isNull();
                });
        product.getScores().remove("BRAND_RELIABILITY");
        assertThat(mapScoredProduct(product, vertical).scores().impactScore().brandCriteria()).singleElement()
                .satisfies(brand -> assertThat(brand.status()).isEqualTo("NO_VALUE"));
    }

    @Test
    void brandPartHasNoEffectiveWeightForAScoreOfAnotherRevisionOrNotRated() throws Exception {
        VerticalConfig vertical = verticalWithBrandCriterion();
        Product otherRevision = scoredProduct(2);
        // with offers, a score of another revision stays shown until the next batch (GOU-4734)
        otherRevision.setOffersCount(1);
        otherRevision.getScores().put("BRAND_RELIABILITY", brandReliability(162.0));

        assertThat(mapScoredProduct(otherRevision, vertical).scores().impactScore().brandCriteria()).singleElement()
                .satisfies(brand -> {
                    assertThat(brand.status()).isEqualTo("VALUED");
                    assertThat(brand.effectiveWeight()).as("scored with another revision").isNull();
                });

        Product notRated = scoredProduct(2);
        notRated.getImpactScoreMeta().setMethodologyRevision(vertical.getImpactScoreConfig().getMethodologyRevision());
        notRated.getScores().remove("ECOSCORE");
        notRated.getScores().put("BRAND_RELIABILITY", brandReliability(162.0));
        ProductImpactScoreStatusDto impactScore = mapScoredProduct(notRated, vertical).scores().impactScore();
        assertThat(impactScore.status()).isEqualTo("NOT_RATED");
        assertThat(impactScore.brandCriteria()).singleElement()
                .satisfies(brand -> assertThat(brand.effectiveWeight()).isNull());
    }

    @Test
    void compositeScoresAreNamedByTheVerticalNudgeToolScores() throws Exception {
        Product product = scoredProduct(2);
        product.getScores().put("DURABILITY", new Score("DURABILITY", 2.5));
        product.getScores().put("UNLABELLED", new Score("UNLABELLED", 1.0));
        VerticalConfig vertical = verticalWithMethodology(2);
        NudgeToolScore durability = new NudgeToolScore();
        durability.setScoreName("DURABILITY");
        Localisable<String, String> title = new Localisable<>();
        title.put("en", "Durability");
        title.put("fr", "Durabilité");
        durability.setTitle(title);
        Localisable<String, String> description = new Localisable<>();
        description.put("fr", "Durabilité (indice et garantie)");
        durability.setDescription(description);
        NudgeToolConfig nudgeToolConfig = new NudgeToolConfig();
        nudgeToolConfig.setScores(List.of(durability));
        vertical.setNudgeToolConfig(nudgeToolConfig);

        Map<String, ProductScoreDto> scores = mapScoredProduct(product, vertical).scores().scores();

        assertThat(scores.get("DURABILITY").id()).isEqualTo("DURABILITY");
        assertThat(scores.get("DURABILITY").name()).as("was the raw id").isEqualTo("Durabilité");
        assertThat(scores.get("DURABILITY").description()).isEqualTo("Durabilité (indice et garantie)");
        assertThat(scores.get("UNLABELLED").name()).as("no label anywhere: the id").isEqualTo("UNLABELLED");
    }

    @Test
    void v2PercentIsRoundedDownSoThatItAgreesWithTheLabel() throws Exception {
        // Position 131 of 1266 without tie: 1135 products strictly worse, a share of 0.8972 ("excellent" from 0.90)
        ProductImpactScoreStatusDto justBelow = mapScoredProduct(rankedProduct(1135, 131, 1266),
                verticalWithMethodology(2)).scores().impactScore();

        assertThat(justBelow.betterThanPercent()).as("0.8972 used to show 90").isEqualTo(89);
        assertThat(justBelow.level()).isEqualTo("good");
    }

    @Test
    void v2PercentReachesTheLabelThresholdWithTheLabel() throws Exception {
        ProductImpactScoreStatusDto atThreshold = mapScoredProduct(rankedProduct(1139, 127, 1266),
                verticalWithMethodology(2)).scores().impactScore();

        assertThat(atThreshold.betterThanPercent()).isEqualTo(90);
        assertThat(atThreshold.level()).isEqualTo("excellent");
    }

    @Test
    void v2PercentIsExactOnWholeShares() throws Exception {
        // 29 / 100 is 0.29, and Math.floor(0.29 * 100) would give 28
        ProductImpactScoreStatusDto impactScore = mapScoredProduct(rankedProduct(29, 72, 101),
                verticalWithMethodology(2)).scores().impactScore();

        assertThat(impactScore.betterThanPercent()).isEqualTo(29);
        assertThat(impactScore.level()).isEqualTo("fair");
    }

    @Test
    void v2VerticalShowsNoPositionLabelBelowTheMinimumRatedCohort() throws Exception {
        VerticalConfig vertical = verticalWithMethodology(2);
        vertical.getImpactScoreConfig().getV2().setMinRatedForPositionLabel(6);

        ProductImpactScoreStatusDto impactScore = mapScoredProduct(scoredProduct(2), vertical).scores().impactScore();

        assertThat(impactScore.status()).isEqualTo("RATED");
        assertThat(impactScore.position()).as("the position stays").isEqualTo(2L);
        assertThat(impactScore.ratedCount()).isEqualTo(5L);
        assertThat(impactScore.betterThanPercent()).isEqualTo(75);
        assertThat(impactScore.level()).as("5 rated products, 6 needed for a label").isNull();
    }

    @Test
    void v2VerticalHidesALegacyScore() throws Exception {
        ProductDto dto = mapScoredProduct(scoredProduct(null), verticalWithMethodology(2));

        assertNotRated(dto, "OUTDATED_METHOD");
        assertThat(dto.scores().scores()).as("sub-scores stay").containsKey("ENERGY");
    }

    @Test
    void v2VerticalHidesAV1Score() throws Exception {
        assertNotRated(mapScoredProduct(scoredProduct(1), verticalWithMethodology(2)), "OUTDATED_METHOD");
    }

    @Test
    void v1VerticalHidesAV2ScoreAfterARollback() throws Exception {
        assertNotRated(mapScoredProduct(scoredProduct(2), verticalWithMethodology(1)), "OUTDATED_METHOD");
    }

    // GOU-5820: between the deployment of version 3 and its batch, a V2 score stays shown, and says it is a V2 score

    @Test
    void v3VerticalShowsAV2ScoreOfAProductWithOffersUntilTheBatch() throws Exception {
        Product product = scoredProduct(2);
        product.setOffersCount(2);

        ProductDto dto = mapScoredProduct(product, verticalWithMethodology(3));

        assertThat(dto.scores().ecoscore()).isNotNull();
        assertThat(dto.base().ecoscoreValue()).isEqualTo(12.0);
        ProductImpactScoreStatusDto impactScore = dto.scores().impactScore();
        assertThat(impactScore.status()).isEqualTo("RATED");
        assertThat(impactScore.position()).isEqualTo(2L);
        assertThat(impactScore.methodologyVersion()).isEqualTo(2);
        assertThat(impactScore.currentMethodologyVersion()).isEqualTo(3);
    }

    @Test
    void v3VerticalKeepsTheReasonOfAProductNotRatedInV2UntilTheBatch() throws Exception {
        Product product = scoredProduct(2);
        product.setOffersCount(2);
        product.getScores().remove("ECOSCORE");
        product.getImpactScoreMeta().setStatus("NOT_RATED");
        product.getImpactScoreMeta().setNotRatedReason("LOW_COVERAGE");

        ProductImpactScoreStatusDto impactScore = mapScoredProduct(product, verticalWithMethodology(3)).scores()
                .impactScore();
        assertThat(impactScore.status()).isEqualTo("NOT_RATED");
        assertThat(impactScore.notRatedReason()).as("not OUTDATED_METHOD").isEqualTo("LOW_COVERAGE");
    }

    @Test
    void v3VerticalHidesAV2ScoreWithoutOffersAndAV1Score() throws Exception {
        ProductDto withoutOffers = mapScoredProduct(scoredProduct(2), verticalWithMethodology(3));
        assertNotRated(withoutOffers, "OUTDATED_METHOD");
        assertThat(withoutOffers.base().indexable()).isFalse();

        Product v1 = scoredProduct(1);
        v1.setOffersCount(2);
        assertNotRated(mapScoredProduct(v1, verticalWithMethodology(3)), "OUTDATED_METHOD");
    }

    /**
     * GOU-5820: when the batch also scores the products without offers, their score of version 2 stays shown until it,
     * then the page has a score of version 3 without position.
     */
    @Test
    void aProductScoredWithoutOffersIsShownWithoutPosition() throws Exception {
        VerticalConfig vertical = verticalWithMethodology(3);
        vertical.getImpactScoreConfig().setScoredWithoutOffers(true);
        for (int stored : List.of(2, 3)) {
            Product product = scoredProduct(stored);
            product.setRanking(new EcoScoreRanking());

            ProductDto dto = mapScoredProduct(product, vertical);

            assertThat(dto.scores().ecoscore()).as("version %s", stored).isNotNull();
            assertThat(dto.base().ecoscoreValue()).isEqualTo(12.0);
            assertThat(dto.base().indexable()).isTrue();
            ProductImpactScoreStatusDto impactScore = dto.scores().impactScore();
            assertThat(impactScore.status()).isEqualTo("RATED");
            assertThat(impactScore.position()).as("never 'first of 0'").isNull();
            assertThat(impactScore.ratedCount()).isNull();
            assertThat(impactScore.betterThanPercent()).isNull();
            assertThat(impactScore.level()).isNull();
        }
    }

    @Test
    void v2VerticalHidesAV3ScoreAfterARollback() throws Exception {
        Product product = scoredProduct(3);
        product.setOffersCount(2);
        assertNotRated(mapScoredProduct(product, verticalWithMethodology(2)), "OUTDATED_METHOD");
    }

    // GOU-4666: the _default fallback (V1) of a vertical without configuration decides no methodology, as the search

    @Test
    void verticalWithoutConfigurationAppliesNoMethodologyRule() throws Exception {
        VerticalConfig defaultConfig = verticalWithMethodology(1);
        defaultConfig.setId(null);
        when(verticalsConfigService.getConfigById("tv")).thenReturn(null);
        when(verticalsConfigService.getConfigByIdOrDefault("tv")).thenReturn(defaultConfig);

        ProductDto dto = service.mapProduct(scoredProduct(2), Set.of("base", "scores"),
                Edition.FR_FR, false);

        assertThat(dto.scores().ecoscore()).as("a V2 score is not outdated by the default V1").isNotNull();
        assertThat(dto.base().ecoscoreValue()).isEqualTo(12.0);
        assertThat(dto.base().indexable()).as("shown score, as in the sitemap").isTrue();
        assertThat(dto.scores().impactScore()).as("no vertical methodology to report").isNull();
    }

    // GOU-4734: without offers, a score of another revision of the matrix is outdated, as one without revision

    @Test
    void productWithoutOffersHidesAScoreOfAnotherRevision() throws Exception {
        Product product = scoredProduct(2);
        product.getImpactScoreMeta().setMethodologyRevision("0123abcd");

        ProductDto dto = mapScoredProduct(product, verticalWithMethodology(2));

        assertNotRated(dto, "OUTDATED_METHOD");
        assertThat(dto.base().indexable()).as("no fresh offer, no current score").isFalse();
    }

    @Test
    void productWithoutOffersHidesAScoreWithoutRevision() throws Exception {
        Product product = scoredProduct(2);
        product.getImpactScoreMeta().setMethodologyRevision(null);

        assertNotRated(mapScoredProduct(product, verticalWithMethodology(2)), "OUTDATED_METHOD");
    }

    @Test
    void productWithOffersKeepsAScoreOfAnotherRevisionUntilTheNextBatch() throws Exception {
        Product product = scoredProduct(2);
        product.getImpactScoreMeta().setMethodologyRevision("0123abcd");
        product.setOffersCount(2);

        ProductDto dto = mapScoredProduct(product, verticalWithMethodology(2));

        assertThat(dto.scores().impactScore().status()).isEqualTo("RATED");
        assertThat(dto.scores().ecoscore()).isNotNull();
    }

    @Test
    void productWithoutOffersShowsAScoreOfTheCurrentRevision() throws Exception {
        ProductDto dto = mapScoredProduct(scoredProduct(2), verticalWithMethodology(2));

        assertThat(dto.scores().impactScore().status()).isEqualTo("RATED");
        assertThat(dto.scores().ecoscore()).isNotNull();
    }

    // GOU-2705: a page is indexable with a fresh offer or a score of the current methodology, the sitemap rule

    @Test
    void productWithACurrentScoreAndNoOfferIsIndexable() throws Exception {
        assertThat(mapScoredProduct(scoredProduct(2), verticalWithMethodology(2)).base().indexable()).isTrue();
    }

    @Test
    void productWithAnOutdatedScoreIsIndexableOnlyWithAFreshOffer() throws Exception {
        Product product = scoredProduct(1);
        assertThat(mapScoredProduct(product, verticalWithMethodology(2)).base().indexable()).isFalse();

        AggregatedPrice offer = new AggregatedPrice();
        offer.setPrice(499.0);
        offer.setDatasourceName("shop");
        offer.setTimeStamp(System.currentTimeMillis());
        product.getPrice().getOffers().add(offer);
        assertThat(mapScoredProduct(product, verticalWithMethodology(2)).base().indexable()).isTrue();
    }

    // GOU-2733: duplicate pages point to their master page, only in a vertical that enables it

    @Test
    void duplicateGroupIsAbsentWhenTheVerticalFlagIsOff() throws Exception {
        Product product = groupedProduct(777L, 778L);

        ProductBaseDto base = mapScoredProduct(product, verticalWithMethodology(2)).base();

        assertThat(base.duplicateGroup()).isNull();
        // Absent from the JSON, not null: the page payload stays the one of main while the flag is off
        assertThat(new ObjectMapper().writeValueAsString(base))
                .doesNotContain("duplicateGroup");
    }

    @Test
    void aNonMasterPageExposesTheCanonicalPathOfItsMaster() throws Exception {
        Product product = groupedProduct(778L, 777L, 779L);
        VerticalConfig vertical = verticalWithMethodology(2);
        vertical.getMasterCanonical().setEnabled(true);

        ProductDuplicateGroupDto group = mapScoredProduct(product, vertical).base().duplicateGroup();

        assertThat(group.master()).isFalse();
        assertThat(group.masterGtin()).isEqualTo("778");
        assertThat(group.masterFullSlug()).isEqualTo("/778-master-slug");
        assertThat(group.alternativeGtins()).containsExactly("778", "779");
        // D2 still answers for itself: the front skips noindex for a page canonicalised to its master
        assertThat(mapScoredProduct(product, vertical).base().indexable()).isTrue();
    }

    @Test
    void theMasterPageListsTheOtherGtinsOfItsGroup() throws Exception {
        Product product = groupedProduct(777L, 777L, 778L);
        product.getNames().getUrl().put("fr", "777-own-slug");
        VerticalConfig vertical = verticalWithMethodology(2);
        vertical.getMasterCanonical().setEnabled(true);

        ProductDuplicateGroupDto group = mapScoredProduct(product, vertical).base().duplicateGroup();

        assertThat(group.master()).isTrue();
        assertThat(group.masterFullSlug()).isEqualTo("/777-own-slug");
        assertThat(group.alternativeGtins()).containsExactly("778");
    }

    @Test
    void theEnvironmentListEnablesAVerticalForTheBetaCheckButNeverSmartphones() throws Exception {
        masterCanonicalProperties.setEnabledVerticals(Set.of("tv", "smartphones"));
        Product product = groupedProduct(778L, 777L);

        assertThat(mapScoredProduct(product, verticalWithMethodology(2)).base().duplicateGroup()).isNotNull();

        VerticalConfig smartphones = verticalWithMethodology(2);
        smartphones.setId("smartphones");
        smartphones.getMasterCanonical().setEnabled(true);
        assertThat(mapScoredProduct(product, smartphones).base().duplicateGroup()).isNull();
    }

    @Test
    void aGroupWithoutMasterIsNotExposed() throws Exception {
        Product product = groupedProduct(778L, 777L);
        product.getDuplicateGroup().setMasterId(null);
        VerticalConfig vertical = verticalWithMethodology(2);
        vertical.getMasterCanonical().setEnabled(true);

        assertThat(mapScoredProduct(product, vertical).base().duplicateGroup()).isNull();
    }

    /** {@link #scoredProduct} (GTIN 777) in a group of the given GTINs, as the batch stores it. */
    private static Product groupedProduct(long masterId, long... otherIds) {
        Product product = scoredProduct(2);
        ProductDuplicateGroup group = new ProductDuplicateGroup();
        group.setKey("tv|BRAND|MODEL");
        group.setVertical("tv");
        group.setMasterId(masterId);
        group.setMasterGtin(String.valueOf(masterId));
        group.getMasterUrl().put("fr", masterId + "-master-slug");
        java.util.TreeSet<Long> ids = new java.util.TreeSet<>();
        ids.add(777L);
        ids.add(masterId);
        for (long id : otherIds) {
            ids.add(id);
        }
        ids.forEach(id -> group.getGtins().add(String.valueOf(id)));
        product.setDuplicateGroup(group);
        return product;
    }

    @Test
    void productNeverScoredIsNotScored() throws Exception {
        Product product = scoredProduct(null);
        product.getScores().remove("ECOSCORE");
        product.setRanking(new EcoScoreRanking());

        assertNotRated(mapScoredProduct(product, verticalWithMethodology(2)), "NOT_SCORED");

        // V1 output unchanged (empty ranking still mapped), only the status is added
        ProductDto v1 = mapScoredProduct(product, verticalWithMethodology(1));
        assertThat(v1.scores().ecoscore()).isNull();
        assertThat(v1.scores().impactScore().status()).isEqualTo("NOT_RATED");
        assertThat(v1.scores().impactScore().notRatedReason()).isEqualTo("NOT_SCORED");
    }

    @Test
    void notRatedReasonOfTheBatchIsExposed() throws Exception {
        Product product = scoredProduct(2);
        product.getScores().remove("ECOSCORE");
        product.setRanking(new EcoScoreRanking());
        product.getImpactScoreMeta().setStatus("NOT_RATED");
        product.getImpactScoreMeta().setNotRatedReason("LOW_COVERAGE");

        ProductImpactScoreStatusDto impactScore = mapScoredProduct(product, verticalWithMethodology(2)).scores()
                .impactScore();
        assertThat(impactScore.status()).isEqualTo("NOT_RATED");
        assertThat(impactScore.notRatedReason()).isEqualTo("LOW_COVERAGE");
        assertThat(impactScore.realWeightCoverage()).isEqualTo(0.8);
        assertThat(impactScore.position()).isNull();
        assertThat(impactScore.level()).isNull();
    }

    private static void assertNotRated(ProductDto dto, String reason) {
        assertThat(dto.scores().ecoscore()).isNull();
        assertThat(dto.scores().scores()).doesNotContainKey("ECOSCORE");
        assertThat(dto.scores().ranking()).isNull();
        assertThat(dto.base().ecoscoreValue()).isNull();
        ProductImpactScoreStatusDto impactScore = dto.scores().impactScore();
        assertThat(impactScore.status()).isEqualTo("NOT_RATED");
        assertThat(impactScore.notRatedReason()).isEqualTo(reason);
        assertThat(impactScore.position()).isNull();
        assertThat(impactScore.betterThanPercent()).isNull();
        assertThat(impactScore.level()).isNull();
    }

    private ProductDto mapScoredProduct(Product product, VerticalConfig verticalConfig) {
        when(verticalsConfigService.getConfigById("tv")).thenReturn(verticalConfig);
        when(verticalsConfigService.getConfigByIdOrDefault("tv")).thenReturn(verticalConfig);
        return service.mapProduct(product, Set.of("base", "scores"), Edition.FR_FR, false);
    }

    /**
     * A product without offers, with an ImpactScore 12/20, rank 3 of 5 (position 2), assessed with {@code version}
     * (null: legacy) and the matrix of {@link #verticalWithMethodology} in that version.
     */
    private static Product scoredProduct(Integer version) {
        Product product = new Product(777L);
        product.setVertical("tv");
        Score ecoscore = new Score("ECOSCORE", 12.0);
        ecoscore.setRanking(3);
        HashMap<String, Score> scores = new HashMap<>();
        scores.put("ECOSCORE", ecoscore);
        scores.put("ENERGY", new Score("ENERGY", 3.0));
        product.setScores(scores);
        EcoScoreRanking ranking = new EcoScoreRanking();
        ranking.setGlobalPosition(2);
        ranking.setGlobalCount(5);
        product.setRanking(ranking);
        if (version != null) {
            ImpactScoreMeta meta = new ImpactScoreMeta();
            meta.setMethodologyVersion(version);
            meta.setMethodologyRevision(verticalWithMethodology(version).getImpactScoreConfig().getMethodologyRevision());
            meta.setScoredAt(1_794_163_200_000L);
            meta.setStatus("RATED");
            meta.setRealWeightCoverage(0.8);
            meta.setRealCriteriaCount(4);
            meta.setTotalCriteriaCount(5);
            product.setImpactScoreMeta(meta);
        }
        return product;
    }

    /** A V2 product with {@code strictlyWorse} rated products below it, at {@code position} of {@code count}. */
    private static Product rankedProduct(int strictlyWorse, long position, long count) {
        Product product = scoredProduct(2);
        product.ecoscore().setRanking(strictlyWorse);
        product.getRanking().setGlobalPosition(position);
        product.getRanking().setGlobalCount(count);
        return product;
    }

    /** A V2 vertical whose matrix takes BRAND_RELIABILITY at 0.05 (flag impactscore.brand-reliability-verticals). */
    /**
     * GOU-5763: an entry of a list with one entry per line has the name of its line, without colour, and the line in its
     * offers, whose own offers do not change; mapped as a page, the same product has neither.
     */
    @Test
    void anEntryPerLineHasTheNameAndTheOffersOfItsLine() {
        Product product = namedProduct(8806095000001L, "smartphones", "SAMSUNG", "SM-S931B",
                "Samsung Galaxy S25 SM-S931B Bleu nuit", 128.0, "Samsung Galaxy S25 128 Go Bleu nuit");
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("smartphones");
        group.setConfidence(ProductModelGroup.Confidence.CERTAIN);
        group.setName("Galaxy S25");
        group.setCandidateKey("smartphones|SAMSUNG|S25");
        group.setLineKey("smartphones|SAMSUNG|S25|128");
        group.setLineHead(true);
        group.setLine(new LineSummary(Map.of(Market.FR, new VariantPrices(new VariantPrices.BestPrice(699.0, 5,
                System.currentTimeMillis(), null), null)), List.of("BLUE")));
        product.setModelGroup(group);
        Set<String> components = ProductCardMappingService.CARD_COMPONENTS;

        ProductDto line = service.mapLine(product, components, Edition.FR_FR, null);
        ProductDto page = service.mapProduct(product, components, Edition.FR_FR, false, true);

        assertThat(line.names().cardName()).isEqualTo("Samsung Galaxy S25 128 Go");
        assertThat(line.names().displayName()).isEqualTo("Samsung Galaxy S25 128 Go");
        assertThat(line.offers().line().offersCount()).isEqualTo(5);
        assertThat(line.offers().line().newPrice().price()).isEqualTo(699.0);
        assertThat(line.offers().line().bestPrice()).isEqualTo(line.offers().line().newPrice());
        assertThat(line.offers().offersCount()).isEqualTo(page.offers().offersCount());
        assertThat(page.names().cardName()).isNotEqualTo("Samsung Galaxy S25 128 Go");
        assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(page)).doesNotContain("\"line\"");

        // Without an offer in Belgium, the entry still names its line and not the colour of its head
        ProductDto belgian = service.mapLine(product, components, Edition.FR_BE, null);
        assertThat(belgian.offers() == null ? null : belgian.offers().line()).isNull();
        assertThat(belgian.names().cardName()).isEqualTo("Samsung Galaxy S25 128 Go");
        // Two memories for this capacity: the name tells their lines apart
        group.setLineKey("smartphones|SAMSUNG|S25|128|8");
        assertThat(service.mapLine(product, components, Edition.FR_FR, null).names().cardName())
                .isEqualTo("Samsung Galaxy S25 128 Go, 8 Go RAM");
        // Moved since the batch: the line it had there no longer names it
        group.setVertical("tablets");
        assertThat(service.mapLine(product, components, Edition.FR_FR, null).names().cardName())
                .isEqualTo(page.names().cardName());
    }

    /** GOU-5763: a smartphone found by a text shows the offers of its exact duplicates, once its lines are on. */
    @Test
    void aSmartphoneFoundByATextShowsTheOffersOfItsExactDuplicates() {
        VerticalConfig smartphones = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver())
                .getConfigById("smartphones");
        when(verticalsConfigService.getConfigById("smartphones")).thenReturn(smartphones);
        Product page = productWithOffers(8806095000001L, offer("darty.com", 500, ProductCondition.NEW),
                offer("fnac.com", 510, ProductCondition.NEW));
        page.setVertical("smartphones");
        Product duplicate = productWithOffers(8806095000002L, offer("boulanger.com", 480, ProductCondition.NEW));
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("smartphones");
        group.setTwins(TwinOffers.of(page, List.of(page, duplicate), System.currentTimeMillis(),
                new OfferFreshnessProperties().getMaxAge()));
        page.setModelGroup(group);

        ProductDto off = service.mapProduct(page, null, Edition.FR_FR, false, true);
        variantsProperties.setEnabledVerticals(Set.of("smartphones"));
        ProductDto on = service.mapProduct(page, null, Edition.FR_FR, false, true);

        assertThat(off.offers().bestPrice().price()).isEqualTo(500);
        assertThat(off.offers().offersCount()).isEqualTo(2);
        assertThat(on.offers().bestPrice().price()).isEqualTo(480);
        assertThat(on.offers().offersCount()).isEqualTo(3);
    }

    private static VerticalConfig verticalWithBrandCriterion() {
        VerticalConfig vertical = verticalWithMethodology(2);
        vertical.getImpactScoreConfig().getV2().setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.05)));
        vertical.getImpactScoreConfig().setBrandCriteriaEnabled(true);
        return vertical;
    }

    /** A BRAND_RELIABILITY score as the api batch stores it: the note 0-200, normalised on 0-5, and its source. */
    private static Score brandReliability(double note) {
        Score score = new Score("BRAND_RELIABILITY", note);
        Cardinality absolute = new Cardinality();
        absolute.setValue(note);
        score.setAbsolute(absolute);
        Cardinality relativ = new Cardinality();
        relativ.setValue(note * 5.0 / 200.0);
        score.setRelativ(relativ);
        score.setMetadatas(new HashMap<>(Map.of("edition", "2026", "publishedAt", "2026-11-20",
                "family", "lave-linge hublot", "url", "https://example.org/barometre")));
        return score;
    }

    private static VerticalConfig verticalWithMethodology(int version) {
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        v2.setMinRealWeightCoverage(0.6);
        v2.setPositionLabels(List.of(new ImpactScorePositionLabel("excellent", 0.9),
                new ImpactScorePositionLabel("good", 0.5), new ImpactScorePositionLabel("fair", 0.1),
                new ImpactScorePositionLabel("poor", 0.0)));
        // the cohort of scoredProduct(): 5 rated products
        v2.setMinRatedForPositionLabel(5);
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        impactScoreConfig.setV2(v2);
        impactScoreConfig.setMethodologyVersionOverride(version);
        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setId("tv");
        verticalConfig.setImpactScoreConfig(impactScoreConfig);
        return verticalConfig;
    }

    // GOU-5825: ImpactScore version 3 on the page of a product (docs/impactscore/v3-design.md, section 7)

    static final List<String> RATED_VERTICALS = List.of("air-conditioner", "dishwasher", "freezer", "oven",
            "refrigerator", "smartphones", "tv", "washing-machine", "wine-cooler");

    /** The shipped verticals, the rated ones in version 3 on their provisional scale, as a test may load them. */
    static VerticalsConfigService realVerticals(boolean versionThree, String... brandVerticals) {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver(),
                versionThree ? String.join(":3,", RATED_VERTICALS) + ":3" : null, Set.of(brandVerticals), Set.of(), true);
    }

    /** The rated criteria of a vertical: weighted above 0, without the brand criteria, in the order of their keys. */
    private static List<String> ratedCriteria(ImpactScoreConfig config) {
        return config.activeCriteriasPonderation().entrySet().stream()
                .filter(entry -> entry.getValue() > 0.0 && !config.isOutOfCoverage(entry.getKey()))
                .map(Map.Entry::getKey).sorted().toList();
    }

    /**
     * A value for each rated criterion of a vertical: one of its classes when it has some, else a value inside its
     * frozen bounds, or beyond them one time out of four.
     */
    static Map<String, Double> someValues(VerticalConfig vertical) {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        double[] places = { 0.3, 1.5, 0.75, -0.2 };
        Map<String, Double> values = new LinkedHashMap<>();
        List<String> criteria = ratedCriteria(config);
        for (int i = 0; i < criteria.size(); i++) {
            String key = criteria.get(i);
            ImpactScoreScale.Criterion frozen = config.frozenCriterion(key);
            Map<String, Double> classes = vertical.getAttributesConfig().getAttributeConfigByKey(key).getNumericMapping();
            List<Double> inside = classes == null ? List.of() : classes.values().stream()
                    .filter(number -> number >= frozen.getMin() && number <= frozen.getMax()).sorted().toList();
            values.put(key, inside.isEmpty() ? frozen.getMin() + places[i % 4] * (frozen.getMax() - frozen.getMin())
                    : inside.get(inside.size() / 2));
        }
        return values;
    }

    /**
     * A product as the batch of version 3 stores it (design, sections 6 and 7): for each known criterion, its value and
     * its note on the frozen scale; no score for an unknown one; the ImpactScore of the engine, with the scale revision;
     * the assessment. The batch computes with {@link ImpactScoreBreakdown#of}: a reader never does.
     */
    static Product ratedInVersionThree(VerticalConfig vertical, Map<String, Double> values,
            Map<String, String> rawAttributes) {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        Product product = new Product(4242L);
        product.setVertical(vertical.getId());
        rawAttributes.forEach((name, value) -> {
            ProductAttribute attribute = new ProductAttribute();
            attribute.setName(name);
            attribute.setValue(value);
            product.getAttributes().getAll().put(name, attribute);
        });
        Map<String, Score> scores = new HashMap<>();
        values.forEach((key, value) -> {
            Score score = new Score(key, value);
            Cardinality relativ = new Cardinality();
            relativ.setValue(config.isOutOfCoverage(key) ? value * 5.0 / 200.0
                    : config.relative(vertical.getAttributesConfig().getAttributeConfigByKey(key), value));
            score.setRelativ(relativ);
            scores.put(key, score);
        });
        product.setScores(scores);
        ImpactScoreBreakdown batch = ImpactScoreBreakdown.of(product, config);
        Score ecoscore = new Score("ECOSCORE", batch.score());
        ecoscore.setMetadatas(new HashMap<>(Map.of(ImpactScoreScale.REVISION_METADATA, config.getScaleRevision())));
        scores.put("ECOSCORE", ecoscore);
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(3);
        meta.setMethodologyRevision(config.getMethodologyRevision());
        meta.setScoredAt(1_798_675_200_000L);
        meta.setStatus("RATED");
        meta.setRealWeightCoverage(batch.coverage());
        meta.setRealCriteriaCount(batch.realCount());
        meta.setTotalCriteriaCount(batch.totalCount());
        meta.setRealCriteria(batch.realCriteria());
        product.setImpactScoreMeta(meta);
        return product;
    }

    /** The page of a product of a real vertical, as {@code GET /products/{gtin}} serves it. */
    private ProductDto pageOfProduct(Product product, VerticalConfig vertical) throws Exception {
        when(verticalsConfigService.getConfigById(vertical.getId())).thenReturn(vertical);
        when(verticalsConfigService.getConfigByIdOrDefault(vertical.getId())).thenReturn(vertical);
        when(repository.getByIdWithoutEmbedding(product.getId())).thenReturn(product);
        return service.getProduct(product.getId(), Set.of("scores"), Edition.FR_FR);
    }

    private ProductImpactScoreStatusDto pageOf(Product product, VerticalConfig vertical) throws Exception {
        return pageOfProduct(product, vertical).scores().impactScore();
    }

    /** The calculation file of the product last given to {@link #pageOfProduct}, read back from its JSON. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> calculationFile(Product product) throws Exception {
        return ProductDtoFixtures.MAPPER.readValue(ProductDtoFixtures.MAPPER
                .writeValueAsString(service.getImpactScoreCalculation(product.getId(), Edition.FR_FR)), Map.class);
    }

    private static double number(Object value) {
        return ((Number) value).doubleValue();
    }

    /**
     * The score computed again with the calculation file alone, by the rule it states: neither the configuration nor
     * the engine is read.
     */
    @SuppressWarnings("unchecked")
    static double scoreFromFile(Map<String, Object> file) {
        double weights = 0.0;
        double sum = 0.0;
        for (Map<String, Object> criterion : (List<Map<String, Object>>) file.get("criteria")) {
            String status = (String) criterion.get("status");
            if ("notApplicable".equals(status)) {
                continue;
            }
            double note;
            if ("brand".equals(criterion.get("type"))) {
                note = number(criterion.get("relativeValue"));
            } else if ("unknown".equals(status)) {
                note = number(criterion.get("lowValue"));
            } else if ("bounds".equals(criterion.get("scaleType"))) {
                double worst = number(criterion.get("worstValue"));
                double best = number(criterion.get("bestValue"));
                note = Math.max(0.0, Math.min(5.0, 5.0 * (number(criterion.get("value")) - worst) / (best - worst)));
            } else {
                // Found by the number of the product, never by a name: several entries may share it, with one note
                List<Double> notes = ((List<Map<String, Object>>) criterion.get("grades")).stream()
                        .filter(grade -> number(grade.get("value")) == number(criterion.get("value")))
                        .map(grade -> number(grade.get("relativeValue"))).toList();
                assertThat(notes).as("%s: entries of grades worth %s", criterion.get("criterion"),
                        criterion.get("value")).isNotEmpty().containsOnly(notes.getFirst());
                note = notes.getFirst();
            }
            assertThat(note).as("%s: the note the file gives", criterion.get("criterion"))
                    .isCloseTo(number(criterion.get("relativeValue")), offset(1e-9));
            assertThat(number(criterion.get("points"))).as("%s: its points", criterion.get("criterion"))
                    .isCloseTo(4.0 * number(criterion.get("weight")) * note / number(file.get("countedWeight")),
                            offset(1e-9));
            weights += number(criterion.get("weight"));
            sum += number(criterion.get("weight")) * note;
        }
        assertThat(weights).as("countedWeight").isCloseTo(number(file.get("countedWeight")), offset(1e-12));
        return 4.0 * sum / weights;
    }

    /**
     * Criterion of the card: the score computed again from the file equals the displayed score, for each vertical. With
     * every value known, then without the heaviest criterion, then, where a rule exists, with a criterion that does not
     * apply.
     */
    @Test
    void inVersionThreeTheScoreComputedAgainFromTheFileIsTheDisplayedOne_forEachVertical() throws Exception {
        VerticalsConfigService verticals = realVerticals(true);
        int notApplicableCases = 0;
        for (String id : RATED_VERTICALS) {
            VerticalConfig vertical = verticals.getConfigById(id);
            ImpactScoreConfig config = vertical.getImpactScoreConfig();
            Map<String, Double> all = someValues(vertical);

            // 1. Every value is known
            Product known = ratedInVersionThree(vertical, all, Map.of());
            ProductImpactScoreStatusDto page = pageOf(known, vertical);
            double displayed = known.ecoscore().getValue();
            assertThat(page.status()).as(id).isEqualTo("RATED");
            assertThat(page.criteria()).as("%s: one line per criterion, heaviest first", id)
                    .extracting(ProductImpactScoreCriterionDto::criterion)
                    .containsExactlyInAnyOrderElementsOf(all.keySet());
            assertThat(page.criteria()).extracting(ProductImpactScoreCriterionDto::weight)
                    .isSortedAccordingTo(java.util.Comparator.reverseOrder());
            assertThat(page.criteria()).as(id).allSatisfy(line -> {
                assertThat(line.status()).isEqualTo("known");
                assertThat(line.value()).isEqualTo(all.get(line.criterion()));
                assertThat(line.relativeValue()).isEqualTo(known.getScores().get(line.criterion()).getRelativ().getValue());
            });
            assertThat(page.criteria().stream().mapToDouble(ProductImpactScoreCriterionDto::points).sum())
                    .as("%s: the points add up to the score", id).isCloseTo(displayed, offset(1e-9));
            assertThat(page.criteria().stream().mapToDouble(ProductImpactScoreCriterionDto::maxPoints).sum())
                    .as("%s: 20 points to win", id).isCloseTo(20.0, offset(1e-9));
            assertThat(page.possibleMin()).as("%s: nothing unknown", id).isEqualTo(displayed);
            assertThat(page.possibleMax()).isEqualTo(displayed);
            assertThat(page.scaleRevision()).isEqualTo(config.getScaleRevision());
            assertThat(page.realCriteriaCount()).isEqualTo(all.size());
            assertThat(page.totalCriteriaCount()).isEqualTo(all.size());
            Map<String, Object> file = calculationFile(known);
            assertThat(scoreFromFile(file)).as("%s: score computed again from the file", id)
                    .isCloseTo(displayed, offset(1e-9));
            assertThat(number(file.get("score"))).isEqualTo(displayed);
            assertThat(file).containsEntry("vertical", id).containsEntry("methodologyVersion", 3)
                    .containsEntry("methodologyRevision", config.getMethodologyRevision())
                    .containsEntry("scaleRevision", config.getScaleRevision())
                    .containsEntry("scaleDate", config.getScale().getExportDate())
                    .containsEntry("lowValueRule", config.getScale().getLowValueRule().name())
                    .containsEntry("formula", ImpactScoreCalculationDto.FORMULA);

            // 2. The heaviest criterion is unknown: it counts at the low value of the category
            String heaviest = page.criteria().getFirst().criterion();
            Map<String, Double> partial = new LinkedHashMap<>(all);
            partial.remove(heaviest);
            Product missing = ratedInVersionThree(vertical, partial, Map.of());
            page = pageOf(missing, vertical);
            displayed = missing.ecoscore().getValue();
            ProductImpactScoreCriterionDto unknown = page.criteria().getFirst();
            assertThat(unknown.criterion()).as(id).isEqualTo(heaviest);
            assertThat(unknown.status()).isEqualTo("unknown");
            assertThat(unknown.value()).isNull();
            assertThat(unknown.relativeValue()).as("%s %s: the low value", id, heaviest)
                    .isEqualTo(config.frozenCriterion(heaviest).getLowValue());
            assertThat(page.criteria().stream().mapToDouble(ProductImpactScoreCriterionDto::points).sum())
                    .as("%s, one unknown: the points add up to the score", id).isCloseTo(displayed, offset(1e-9));
            assertThat(page.possibleMin()).as("%s: the unknown at 0", id)
                    .isCloseTo(displayed - unknown.points(), offset(1e-8)).isLessThanOrEqualTo(displayed);
            assertThat(page.possibleMax()).as("%s: the unknown at 5", id)
                    .isCloseTo(displayed - unknown.points() + unknown.maxPoints(), offset(1e-8))
                    .isGreaterThanOrEqualTo(displayed);
            assertThat(page.realCriteriaCount()).isEqualTo(all.size() - 1);
            assertThat(page.totalCriteriaCount()).isEqualTo(all.size());
            file = calculationFile(missing);
            assertThat(scoreFromFile(file)).as("%s, one unknown: score computed again from the file", id)
                    .isCloseTo(displayed, offset(1e-9));
            assertThat(number(file.get("possibleMin"))).isEqualTo(page.possibleMin());
            assertThat(number(file.get("possibleMax"))).isEqualTo(page.possibleMax());

            // 3. A criterion that does not apply leaves the score and the weights
            for (ImpactScoreNotApplicableRule rule : config.getV3().getNotApplicable()) {
                notApplicableCases++;
                Map<String, Double> others = new LinkedHashMap<>(all);
                others.remove(rule.getCriterion());
                Product without = ratedInVersionThree(vertical, others,
                        Map.of(rule.getAttribute(), rule.getValues().getFirst()));
                page = pageOf(without, vertical);
                ProductImpactScoreCriterionDto line = page.criteria().stream()
                        .filter(criterion -> criterion.criterion().equals(rule.getCriterion())).findFirst().orElseThrow();
                assertThat(line).as("%s %s", id, rule.getCriterion()).isEqualTo(new ProductImpactScoreCriterionDto(
                        rule.getCriterion(), "notApplicable", null, null, null, null, null,
                        config.activeCriteriasPonderation().get(rule.getCriterion()), null, null));
                assertThat(page.criteria().stream().filter(criterion -> criterion.points() != null)
                        .mapToDouble(ProductImpactScoreCriterionDto::maxPoints).sum())
                        .as("%s: 20 points over the criteria that apply", id).isCloseTo(20.0, offset(1e-9));
                assertThat(page.totalCriteriaCount()).isEqualTo(all.size() - 1);
                assertThat(page.possibleMin()).isEqualTo(without.ecoscore().getValue());
                assertThat(scoreFromFile(calculationFile(without)))
                        .as("%s, %s not applicable: score computed again from the file", id, rule.getCriterion())
                        .isCloseTo(without.ecoscore().getValue(), offset(1e-9));
            }
        }
        assertThat(notApplicableCases).as("a shipped vertical has a \"not applicable\" rule").isPositive();
    }

    @Test
    void inVersionThreeTheFileNamesEachCriterionAndGivesItsScale() throws Exception {
        VerticalConfig washingMachine = realVerticals(true).getConfigById("washing-machine");
        Map<String, Double> values = someValues(washingMachine);
        values.put("WARRANTY", 2.0);
        values.put("CLASSE_ENERGY", 85.0);
        values.remove("WEIGHT");
        Product product = ratedInVersionThree(washingMachine, values, Map.of());

        ProductImpactScoreStatusDto page = pageOf(product, washingMachine);
        Map<String, ProductImpactScoreCriterionDto> lines = new HashMap<>();
        page.criteria().forEach(line -> lines.put(line.criterion(), line));
        assertThat(lines.get("WARRANTY").relativeValue()).as("2 years out of 5").isEqualTo(2.0);
        assertThat(lines.get("WARRANTY").grade()).isNull();
        assertThat(lines.get("CLASSE_ENERGY").grade()).isEqualTo("B");
        assertThat(lines.get("CLASSE_ENERGY").value()).isEqualTo(85.0);
        assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(lines.get("WEIGHT"))).as("absent, not null")
                .doesNotContain("null", "\"value\"", "grade").contains("\"status\":\"unknown\"", "relativeValue");

        ImpactScoreCalculationDto file = service.getImpactScoreCalculation(product.getId(), Edition.FR_FR);
        assertThat(file.gtin()).isEqualTo(4242L);
        assertThat(file.scoredAt()).isEqualTo(1_798_675_200_000L);
        Map<String, ImpactScoreCalculationCriterionDto> criteria = new HashMap<>();
        file.criteria().forEach(criterion -> criteria.put(criterion.criterion(), criterion));
        ImpactScoreCalculationCriterionDto warranty = criteria.get("WARRANTY");
        assertThat(warranty.name()).isEqualTo("Durée de garantie");
        assertThat(warranty.scaleType()).isEqualTo("bounds");
        assertThat(warranty.worstValue()).isZero();
        assertThat(warranty.bestValue()).isEqualTo(5.0);
        assertThat(warranty.value()).isEqualTo(2.0);
        assertThat(warranty.points()).isEqualTo(lines.get("WARRANTY").points());
        ImpactScoreCalculationCriterionDto energyClass = criteria.get("CLASSE_ENERGY");
        assertThat(energyClass.scaleType()).isEqualTo("grades");
        assertThat(energyClass.grade()).isEqualTo("B");
        assertThat(energyClass.grades()).extracting(ImpactScoreGradeDto::grade)
                .containsExactly("A", "B", "C", "D", "E", "F", "G");
        ImpactScoreCalculationCriterionDto weight = criteria.get("WEIGHT");
        assertThat(weight.status()).isEqualTo("unknown");
        assertThat(weight.unit()).as("the suffix of the values, without a unit").isEqualTo("kg");
        assertThat(warranty.unit()).isEqualTo("an(s)");
        assertThat(weight.lowValue()).isEqualTo(weight.relativeValue());
        ImpactScoreCalculationCriterionDto index = criteria.get("ENERGY_EFFICIENCY_INDEX");
        assertThat(index.unit()).as("an index has neither unit nor suffix: absent, never served empty").isNull();
        assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(file)).doesNotContain("\"unit\":\"\"")
                .doesNotContain("\"unit\":null");
    }

    /**
     * A criterion read in a value table (GOU-5825): the page and the file name the value the table read. A panel
     * family of 0 is said "OLED", and the file gives the note of each technology; the GWP of a refrigerant stays a
     * measure between two bounds, named "R32".
     */
    @Test
    void inVersionThreeAValueReadInAValueTableIsNamedOnThePageAndInTheFile() throws Exception {
        VerticalsConfigService verticals = realVerticals(true);
        VerticalConfig tv = verticals.getConfigById("tv");
        CategoryMappingServiceFullDtoTest.weighPanelFamily(verticals, tv);
        Map<String, Double> values = someValues(tv);
        values.put("DISPLAY_PANEL_FAMILY", 0.0);
        Product oled = ratedInVersionThree(tv, values, Map.of());
        oled.getAttributes().getIndexed().put("DISPLAY_TECHNOLOGY", new IndexedAttribute("DISPLAY_TECHNOLOGY", "OLED EVO"));

        ProductImpactScoreStatusDto page = pageOf(oled, tv);
        ProductImpactScoreCriterionDto panel = page.criteria().stream()
                .filter(line -> "DISPLAY_PANEL_FAMILY".equals(line.criterion())).findFirst().orElseThrow();
        assertThat(panel.valueLabel()).as("OLED EVO is read as OLED by the table").isEqualTo("OLED");
        assertThat(panel.value()).isZero();
        assertThat(panel.relativeValue()).isZero();
        assertThat(panel.grade()).as("a value of a table is named by valueLabel alone").isNull();
        assertThat(page.criteria()).filteredOn(line -> !"DISPLAY_PANEL_FAMILY".equals(line.criterion()))
                .as("no value table: no label").allSatisfy(line -> assertThat(line.valueLabel()).isNull());
        assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(page)).as("absent, not null").containsOnlyOnce("valueLabel");

        Map<String, Object> file = calculationFile(oled);
        @SuppressWarnings("unchecked")
        Map<String, Object> panelOfFile = ((List<Map<String, Object>>) file.get("criteria")).stream()
                .filter(criterion -> "DISPLAY_PANEL_FAMILY".equals(criterion.get("criterion"))).findFirst().orElseThrow();
        assertThat(panelOfFile).containsEntry("valueLabel", "OLED").containsEntry("scaleType", "grades")
                .doesNotContainKeys("grade", "worstValue", "bestValue", "unit");
        assertThat(panelOfFile.get("grades").toString()).contains("grade=OLED, value=0.0, relativeValue=0.0",
                "grade=QLED, value=1.0, relativeValue=5.0");
        assertThat(scoreFromFile(file)).as("the note of the number 0 is found in the grades of the file")
                .isCloseTo(oled.ecoscore().getValue(), offset(1e-9));
        assertThat((String) file.get("formula")).contains("the entry of grades whose value is value");

        // Another technology of the table, labelled in French; one the table does not hold is unknown
        oled.getAttributes().getIndexed().put("DISPLAY_TECHNOLOGY", new IndexedAttribute("DISPLAY_TECHNOLOGY", "QD-OLED"));
        assertThat(pageOf(oled, tv).criteria()).filteredOn(line -> "DISPLAY_PANEL_FAMILY".equals(line.criterion()))
                .extracting(ProductImpactScoreCriterionDto::valueLabel).containsExactly("QD-OLED");
        // The technology changed since the batch: the stored 0 is no longer what the table reads, nothing is named,
        // and the file still gives the score, since the note is found by the number
        oled.getAttributes().getIndexed().put("DISPLAY_TECHNOLOGY", new IndexedAttribute("DISPLAY_TECHNOLOGY", "QLED"));
        assertThat(pageOf(oled, tv).criteria()).filteredOn(line -> "DISPLAY_PANEL_FAMILY".equals(line.criterion()))
                .extracting(ProductImpactScoreCriterionDto::valueLabel).containsOnlyNulls();
        Map<String, Object> changed = calculationFile(oled);
        assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(changed)).doesNotContain("valueLabel");
        assertThat(scoreFromFile(changed)).as("without valueLabel").isCloseTo(oled.ecoscore().getValue(), offset(1e-9));

        // The eleven technologies of the catalogue, written as on a page: nine in the planned table, two out of it
        ImpactScoreCriterionValueTable table = tv.getImpactScoreConfig().criterionValueTable("DISPLAY_PANEL_FAMILY");
        Map<String, String> mappings = tv.getAttributesConfig().getAttributeConfigByKey("DISPLAY_TECHNOLOGY")
                .getMappings();
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("LCD", "LCD");
        labels.put("LED", "LED");
        labels.put("QLED", "QLED");
        labels.put("NEO QLED", "Neo QLED");
        labels.put("QNED", "QNED");
        labels.put("MINI_LED", "Mini LED");
        labels.put("NANOCELL", "NanoCell");
        labels.put("OLED", "OLED");
        labels.put("QD-OLED", "QD-OLED");
        labels.put("MICRO_LED", null);
        labels.put("PLASMA", null);
        for (Map.Entry<String, String> technology : labels.entrySet()) {
            Double stored = table.valueFor(technology.getKey(), mappings);
            assertThat(stored).as("%s in the table", technology.getKey())
                    .isEqualTo(technology.getValue() == null ? null
                            : technology.getValue().contains("OLED") ? Double.valueOf(0.0) : Double.valueOf(1.0));
            Map<String, Double> known = new LinkedHashMap<>(values);
            known.remove("DISPLAY_PANEL_FAMILY");
            if (stored != null) {
                known.put("DISPLAY_PANEL_FAMILY", stored);
            }
            Product product = ratedInVersionThree(tv, known, Map.of());
            product.getAttributes().getIndexed().put("DISPLAY_TECHNOLOGY",
                    new IndexedAttribute("DISPLAY_TECHNOLOGY", technology.getKey()));
            ProductImpactScoreCriterionDto line = pageOf(product, tv).criteria().stream()
                    .filter(criterion -> "DISPLAY_PANEL_FAMILY".equals(criterion.criterion())).findFirst().orElseThrow();
            assertThat(line.status()).as(technology.getKey()).isEqualTo(stored == null ? "unknown" : "known");
            assertThat(line.valueLabel()).as(technology.getKey()).isEqualTo(technology.getValue());
            assertThat(scoreFromFile(calculationFile(product))).as(technology.getKey())
                    .isCloseTo(product.ecoscore().getValue(), offset(1e-9));
        }

        // A table of measures: an air conditioner on R32 keeps its bounds, and its GWP of 675 is named
        VerticalConfig airConditioner = verticals.getConfigById("air-conditioner");
        Map<String, Double> measures = someValues(airConditioner);
        measures.put("REFRIGERANT_GWP", 675.0);
        Product r32 = ratedInVersionThree(airConditioner, measures, Map.of());
        r32.getAttributes().getIndexed().put("REFRIGERANT_NAME", new IndexedAttribute("REFRIGERANT_NAME", "R-32"));
        ProductImpactScoreCriterionDto gwp = pageOf(r32, airConditioner).criteria().stream()
                .filter(line -> "REFRIGERANT_GWP".equals(line.criterion())).findFirst().orElseThrow();
        assertThat(gwp.valueLabel()).isEqualTo("R32");
        assertThat(gwp.value()).isEqualTo(675.0);
        ImpactScoreCalculationCriterionDto gwpOfFile = service.getImpactScoreCalculation(r32.getId(), Edition.FR_FR)
                .criteria().stream().filter(criterion -> "REFRIGERANT_GWP".equals(criterion.criterion())).findFirst()
                .orElseThrow();
        assertThat(gwpOfFile.scaleType()).isEqualTo("bounds");
        assertThat(gwpOfFile.grades()).isNull();
        assertThat(gwpOfFile.worstValue()).isEqualTo(2088.0);
        assertThat(gwpOfFile.bestValue()).isEqualTo(3.0);
        assertThat(gwpOfFile.valueLabel()).isEqualTo("R32");
        assertThat(scoreFromFile(calculationFile(r32))).isCloseTo(r32.ecoscore().getValue(), offset(1e-9));
    }

    /**
     * The engine gives no breakdown: the score is shown without its detail, and that never reads "not rated". The file
     * answers 404.
     */
    @Test
    void inVersionThreeAScoreTheEngineDoesNotExplainIsShownWithoutItsDetail() throws Exception {
        VerticalsConfigService verticals = realVerticals(true);
        VerticalConfig airConditioner = verticals.getConfigById("air-conditioner");
        ImpactScoreNotApplicableRule rule = airConditioner.getImpactScoreConfig().getV3().getNotApplicable().getFirst();
        Map<String, Double> values = someValues(airConditioner);
        values.remove(rule.getCriterion());

        // Scored on another scale: between a deployment and the next batch
        Product otherScale = ratedInVersionThree(airConditioner, values, Map.of());
        otherScale.ecoscore().getMetadatas().put(ImpactScoreScale.REVISION_METADATA, "00000000");
        // "Not applicable" on the day of the batch, a type completed since: the criteria no longer give the stored score
        Product completed = ratedInVersionThree(airConditioner, values,
                Map.of(rule.getAttribute(), rule.getValues().getFirst()));
        completed.getAttributes().getAll().get(rule.getAttribute()).setValue("SINGLE_DUCT");
        for (Product product : List.of(otherScale, completed)) {
            ProductDto dto = pageOfProduct(product, airConditioner);
            ProductImpactScoreStatusDto page = dto.scores().impactScore();
            assertThat(page.status()).as("still rated").isEqualTo("RATED");
            assertThat(dto.scores().ecoscore().value()).isEqualTo(product.ecoscore().getValue());
            assertThat(page.criteria()).isNull();
            assertThat(page.possibleMin()).isNull();
            assertThat(page.possibleMax()).isNull();
            assertThat(page.realCriteriaCount()).as("the counts of the batch stay").isEqualTo(values.size());
            assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(page))
                    .doesNotContain("\"criteria\"", "possibleMin", "possibleMax");
            assertThatThrownBy(() -> service.getImpactScoreCalculation(product.getId(), Edition.FR_FR))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
        assertThat(pageOf(otherScale, airConditioner).scaleRevision()).as("the scale of the score, as stored")
                .isEqualTo("00000000");

        // A list never carries the detail, whatever the product
        Product explained = ratedInVersionThree(airConditioner, values, Map.of());
        assertThat(pageOf(explained, airConditioner).criteria()).isNotNull();
        ProductImpactScoreStatusDto listed = service.mapProduct(explained, Set.of("scores"), Edition.FR_FR, false)
                .scores().impactScore();
        assertThat(listed.status()).isEqualTo("RATED");
        assertThat(listed.criteria()).isNull();
        assertThat(listed.possibleMin()).isNull();

        // Not rated: no score, so no detail and no file
        Product notRated = ratedInVersionThree(airConditioner, values, Map.of());
        notRated.getScores().remove("ECOSCORE");
        notRated.getImpactScoreMeta().setStatus("NOT_RATED");
        notRated.getImpactScoreMeta().setNotRatedReason("LOW_COVERAGE");
        ProductImpactScoreStatusDto page = pageOf(notRated, airConditioner);
        assertThat(page.status()).isEqualTo("NOT_RATED");
        assertThat(page.criteria()).isNull();
        assertThat(page.scaleRevision()).isNull();
        assertThatThrownBy(() -> service.getImpactScoreCalculation(notRated.getId(), Edition.FR_FR))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    /**
     * Between the deployment of version 3 and its batch, a product may still hold the score of version 2. Whether it is
     * shown is the rule of {@link ImpactScoreConfig#isCurrentMethodology(ImpactScoreConfig, Product)} alone; shown or
     * not, the version served is the one of the product, the score has no detail of version 3, and no calculation file.
     * The rule is asked both ways, so that the test holds whatever it answers for such a product.
     *
     * <p>The answer of the rule is played here ({@code mockStatic}), because the branch does not hold the rule that
     * keeps such a score shown until the batch (#5036). Once #5036 is merged, this test must ask the real rule: drop
     * the mock, give the product an offer on a market of the cohort, and keep the "not shown" case with a product
     * without offer.</p>
     */
    @Test
    void inVersionThreeAScoreOfVersionTwoKeepsItsVersionAndHasNoDetailNorFile() throws Exception {
        VerticalConfig before = realVerticals(false).getConfigById("tv");
        VerticalConfig tv = realVerticals(true).getConfigById("tv");
        assertThat(before.getImpactScoreConfig().effectiveMethodologyVersion()).isEqualTo(2);
        // As the batch of version 2 stored it: a score, its criteria, the revision of the matrix of version 2
        Product product = scoredProduct(2);
        product.setId(4243L);
        product.setOffersCount(2);
        product.getImpactScoreMeta().setMethodologyRevision(before.getImpactScoreConfig().getMethodologyRevision());
        List<String> criteria = ratedCriteria(tv.getImpactScoreConfig());
        product.getImpactScoreMeta().setRealCriteria(criteria);
        someValues(tv).forEach((key, value) -> {
            Score score = new Score(key, value);
            Cardinality relativ = new Cardinality();
            relativ.setValue(3.0);
            score.setRelativ(relativ);
            product.getScores().put(key, score);
        });

        for (boolean shown : new boolean[] { false, true }) {
            try (MockedStatic<ImpactScoreConfig> rule = mockStatic(ImpactScoreConfig.class, CALLS_REAL_METHODS)) {
                rule.when(() -> ImpactScoreConfig.isCurrentMethodology(tv.getImpactScoreConfig(), product))
                        .thenReturn(shown);
                ProductDto dto = pageOfProduct(product, tv);
                ProductImpactScoreStatusDto page = dto.scores().impactScore();

                assertThat(page.methodologyVersion()).as("the version of the product").isEqualTo(2);
                assertThat(page.currentMethodologyVersion()).as("the version of the category").isEqualTo(3);
                assertThat(page.status()).isEqualTo(shown ? "RATED" : "NOT_RATED");
                assertThat(page.notRatedReason()).isEqualTo(shown ? null : "OUTDATED_METHOD");
                if (shown) {
                    assertThat(dto.scores().ecoscore().value()).as("the score alone").isEqualTo(12.0);
                    assertThat(page.position()).isEqualTo(2L);
                } else {
                    assertThat(dto.scores().ecoscore()).isNull();
                }
                assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(dto.scores())).as("shown: %s", shown)
                        .doesNotContain("\"criteria\"", "possibleMin", "possibleMax", "scaleRevision",
                                "effectiveWeight");
                assertThatThrownBy(() -> service.getImpactScoreCalculation(product.getId(), Edition.FR_FR))
                        .as("no calculation file, shown: %s", shown).isInstanceOf(ResourceNotFoundException.class);
            }
        }
    }

    @Test
    void inVersionThreeABrandCriterionCountsOnlyWithAValueAndItsShareIsItsPoints() throws Exception {
        VerticalConfig tv = realVerticals(true, "tv").getConfigById("tv");
        Map<String, Double> values = someValues(tv);
        values.remove("WARRANTY");

        Product withoutBrand = ratedInVersionThree(tv, values, Map.of());
        ProductImpactScoreStatusDto page = pageOf(withoutBrand, tv);
        assertThat(page.criteria()).as("no value for the brand: not counted, not listed")
                .extracting(ProductImpactScoreCriterionDto::criterion).doesNotContain("BRAND_RELIABILITY");
        assertThat(page.criteria().stream().mapToDouble(ProductImpactScoreCriterionDto::maxPoints).sum())
                .isCloseTo(20.0, offset(1e-9));
        assertThat(page.brandCriteria()).singleElement().satisfies(brand -> {
            assertThat(brand.status()).isEqualTo("NO_VALUE");
            assertThat(brand.effectiveWeight()).isNull();
        });
        assertThat(scoreFromFile(calculationFile(withoutBrand))).isCloseTo(withoutBrand.ecoscore().getValue(), offset(1e-9));

        values.put("BRAND_RELIABILITY", 162.0);
        Product withBrand = ratedInVersionThree(tv, values, Map.of());
        page = pageOf(withBrand, tv);
        ProductImpactScoreCriterionDto brandLine = page.criteria().stream()
                .filter(line -> "BRAND_RELIABILITY".equals(line.criterion())).findFirst().orElseThrow();
        assertThat(brandLine.type()).isEqualTo("brand");
        assertThat(brandLine.status()).isEqualTo("known");
        assertThat(brandLine.value()).isEqualTo(162.0);
        assertThat(brandLine.relativeValue()).isCloseTo(4.05, offset(1e-12));
        assertThat(page.criteria().stream().mapToDouble(ProductImpactScoreCriterionDto::points).sum())
                .isCloseTo(withBrand.ecoscore().getValue(), offset(1e-9));
        assertThat(page.realCriteriaCount()).as("out of the coverage").isEqualTo(values.size() - 1);
        // Version 2 shared the weight over the known criteria only; here the unknown warranty keeps its own
        assertThat(page.brandCriteria()).singleElement().satisfies(brand -> assertThat(brand.effectiveWeight())
                // The weights of the file are rounded to 7 decimals: their sum is 1 to that precision
                .isCloseTo(brandLine.maxPoints() / 20.0, offset(1e-12)).isCloseTo(0.05, offset(1e-7)));
        assertThat(scoreFromFile(calculationFile(withBrand))).isCloseTo(withBrand.ecoscore().getValue(), offset(1e-9));
        assertThat(service.mapProduct(withBrand, Set.of("scores"), Edition.FR_FR, false).scores().impactScore()
                .brandCriteria().getFirst().effectiveWeight()).as("a list too")
                .isEqualTo(page.brandCriteria().getFirst().effectiveWeight());
    }

    /**
     * The criterion that blocks the merge: while version 3 is off, the shipped {@code v3} block changes no character of
     * the page of a product, rated or not, and no calculation file exists.
     */
    @Test
    void dormantVersionThreeBlockChangesNoCharacterOfAProductPage() throws Exception {
        VerticalsConfigService shipped = realVerticals(false);
        VerticalsConfigService without = realVerticals(false);
        for (String id : RATED_VERTICALS) {
            VerticalConfig vertical = shipped.getConfigById(id);
            ImpactScoreConfig config = vertical.getImpactScoreConfig();
            assertThat(config.getV3()).as("%s ships a v3 block", id).isNotNull();
            assertThat(config.isV3Active()).as(id).isFalse();
            VerticalConfig bare = without.getConfigById(id);
            bare.getImpactScoreConfig().setV3(null);

            Product rated = scoredProduct(config.effectiveMethodologyVersion());
            rated.setVertical(id);
            rated.getImpactScoreMeta().setMethodologyRevision(config.getMethodologyRevision());
            config.activeCriteriasPonderation().keySet().stream().sorted().limit(3).forEach(key -> {
                Score score = new Score(key, 3.0);
                Cardinality relativ = new Cardinality();
                relativ.setValue(3.0);
                score.setRelativ(relativ);
                rated.getScores().put(key, score);
            });
            Product notRated = scoredProduct(config.effectiveMethodologyVersion());
            notRated.setVertical(id);
            notRated.getScores().remove("ECOSCORE");
            notRated.getImpactScoreMeta().setStatus("NOT_RATED");
            for (Product product : List.of(rated, notRated)) {
                String page = ProductDtoFixtures.MAPPER.writeValueAsString(pageOfProduct(product, vertical));
                assertThat(page).as("%s, page", id)
                        .isEqualTo(ProductDtoFixtures.MAPPER.writeValueAsString(pageOfProduct(product, bare)))
                        .doesNotContain("\"criteria\"", "possibleMin", "possibleMax", "scaleRevision");
                when(verticalsConfigService.getConfigById(id)).thenReturn(vertical);
                when(verticalsConfigService.getConfigByIdOrDefault(id)).thenReturn(vertical);
                assertThat(ProductDtoFixtures.MAPPER.writeValueAsString(
                        service.mapProduct(product, Set.of("scores"), Edition.FR_FR, false))).as("%s, list", id)
                        .doesNotContain("\"criteria\"", "possibleMin", "scaleRevision");
                assertThatThrownBy(() -> service.getImpactScoreCalculation(product.getId(), Edition.FR_FR))
                        .as("%s: no calculation file before version 3", id)
                        .isInstanceOf(ResourceNotFoundException.class);
            }
        }
    }
}
