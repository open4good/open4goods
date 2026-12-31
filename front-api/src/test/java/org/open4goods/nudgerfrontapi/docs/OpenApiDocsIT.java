package org.open4goods.nudgerfrontapi.docs;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.open4goods.nudgerfrontapi.service.auth.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.kohsuke.github.GHRepository;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.repository.IcecatCategoryRepository;
import org.open4goods.icecat.repository.IcecatFeatureGroupRepository;
import org.open4goods.icecat.repository.IcecatFeatureRepository;
import org.open4goods.icecat.repository.IcecatSupplierRepository;
import org.open4goods.services.contribution.repository.AffiliationClickRepository;
import org.open4goods.services.contribution.repository.ContributionVoteRepository;

@SpringBootTest(properties = {"front.cache.path=${java.io.tmpdir}",
        "front.security.enabled=true",
        "front.security.shared-token=test-token"})
@AutoConfigureMockMvc

class OpenApiDocsIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private GHRepository ghRepository;

    @MockitoBean
    private BrandService brandService;


    @MockitoBean
    private IcecatFeatureRepository icecatFeatureRepository;

    @MockitoBean
    private IcecatCategoryRepository icecatCategoryRepository;

    @MockitoBean
    private IcecatFeatureGroupRepository icecatFeatureGroupRepository;

    @MockitoBean
    private IcecatSupplierRepository icecatSupplierRepository;

    @MockitoBean
    private ContributionVoteRepository contributionVoteRepository;

    @MockitoBean
    private AffiliationClickRepository affiliationClickRepository;

    private static final String SHARED_TOKEN = "test-token";

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiDocsAccessibleWithBearerToken() throws Exception {
        String token = jwtService.generateAccessToken(new UsernamePasswordAuthenticationToken("user", "N/A"));
        mockMvc.perform(get("/v3/api-docs")
                .header(AUTHORIZATION, "Bearer " + token)
                .header("X-Shared-Token", SHARED_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.paths['/products'].post.responses['400']").exists())
                .andExpect(jsonPath("$.components.securitySchemes.basicAuth").exists())
                .andExpect(jsonPath("$.paths['/brands/{slug}'].get.responses['404']").exists())
                // GOU-4660: the list of the served brands, for the sitemap and the links
                .andExpect(jsonPath("$.paths['/brands/slugs'].get.operationId").value("getBrandSlugs"))
                .andExpect(jsonPath("$.paths['/brands/slugs'].get.parameters[?(@.name == 'edition')].required")
                        .value(false))
                // ADR 0025: the edition replaces the domain language of the contract
                .andExpect(jsonPath("$.paths['/brands/slugs'].get.parameters[?(@.name == 'domainLanguage')]").isEmpty())
                .andExpect(jsonPath("$.paths['/brands/slugs'].get.responses['200'].content['application/json'].schema"
                        + ".items['$ref']").value("#/components/schemas/BrandSlugDto"))
                .andExpect(jsonPath("$.components.schemas.BrandSlugDto.properties.slug").exists())
                .andExpect(jsonPath("$.components.schemas.BrandSlugDto.properties.name").exists())
                // GOU-4661: the brand page link of the product page
                .andExpect(jsonPath("$.components.schemas.ProductIdentityDto.properties.brandSlug").exists())
                .andExpect(jsonPath("$.paths['/brands'].get.parameters[?(@.name == 'verticalId')].required")
                        .value(true))
                .andExpect(jsonPath("$.components.schemas.BrandVerticalDto.properties.score").exists())
                .andExpect(jsonPath("$.components.schemas.BrandVerticalDto.properties.manufacturing.type")
                        .value("array"))
                .andExpect(jsonPath("$.components.schemas.BrandManufacturingSiteDto.properties.country").exists())
                .andExpect(jsonPath("$.components.schemas.BrandManufacturingSiteDto.properties.lat").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.BrandManufacturingSiteDto.properties.confidence.enum.length()")
                        .value(2))
                .andExpect(jsonPath("$.components.schemas.BrandSourceDto.properties.license").exists())
                .andExpect(jsonPath("$.components.schemas.BrandVerticalDto.properties.brandValues.type")
                        .value("array"))
                .andExpect(jsonPath("$.components.schemas.BrandDto.properties.serviceBarometer.type").value("array"))
                .andExpect(jsonPath("$.components.schemas.BrandDto.properties.news.type").value("array"))
                .andExpect(jsonPath("$.components.schemas.BrandNewsDto.properties.seenAt.format").value("date-time"))
                .andExpect(jsonPath("$.components.schemas.BrandNewsDto.properties.review").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.BrandDto.properties.barometerPublisherBrand.type")
                        .value("boolean"))
                .andExpect(jsonPath("$.components.schemas.BrandServiceBarometerDto.properties.reliability.maximum")
                        .value(200))
                .andExpect(jsonPath("$.components.schemas.BrandServiceBarometerDto.properties.verticalIds.type")
                        .value("array"))
                // GOU-4437: brand part of the ImpactScore, additive
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreStatusDto.properties.brandCriteria.type[0]")
                        .value("array"))
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreBrandCriterionDto.properties.status.enum.length()")
                        .value(2))
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreBrandCriterionDto.properties.effectiveWeight")
                        .exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreConfigDto.properties.brandCriteriaEnabled.type[0]")
                        .value("boolean"))
                .andExpect(jsonPath("$.components.schemas.ImpactScoreConfigDto.properties.brandCriteriasPonderation")
                        .exists())
                // GOU-5744: reserved first places, additive
                .andExpect(jsonPath("$.components.schemas.ImpactScoreReservedPlacesDto.properties.places").exists())
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreStatusDto.properties.placement.enum[0]")
                        .value("RESERVED"))
                // GOU-4438: source, edition and weight of the brand part, on the method and the brand page, additive
                .andExpect(jsonPath("$.components.schemas.ImpactScoreConfigDto.properties.brandCriteria.type[0]")
                        .value("array"))
                .andExpect(jsonPath("$.components.schemas.BrandVerticalDto.properties.brandCriteria.type[0]")
                        .value("array"))
                .andExpect(jsonPath("$.components.schemas.ImpactScoreBrandSourceDto.properties.source.enum[0]")
                        .value("FNAC_DARTY_SERVICE_BAROMETER"))
                .andExpect(jsonPath("$.components.schemas.ImpactScoreBrandSourceDto.properties.edition").exists())
                // GOU-5104: the factual summary is an ordered list of paragraphs, which replaces the single text
                .andExpect(jsonPath("$.components.schemas.ProductFactualSummaryDto.properties.paragraphs.items.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.ProductFactualSummaryDto.properties.text").doesNotExist())
                // GOU-5126: the "Refine your choice" column of the full category configuration, additive
                .andExpect(jsonPath("$.components.schemas.VerticalConfigFullDto.properties.refineGroups.items['$ref']")
                        .value("#/components/schemas/RefineGroupDto"))
                .andExpect(jsonPath("$.components.schemas.VerticalConfigFullDto.properties.refineFilters.items.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.VerticalConfigFullDto.properties.comparisonCriteria.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.RefineGroupDto.properties.layout.enum.length()").value(2))
                .andExpect(jsonPath("$.components.schemas.RefineOptionDto.properties.subCategory").exists())
                // GOU-5127: the number of products of each choice of a category page
                .andExpect(jsonPath("$.paths['/products/counts'].post.responses['200'].content['application/json'].schema"
                        + ".additionalProperties.type").value("integer"))
                .andExpect(jsonPath("$.paths['/products/counts'].post.responses['400']").exists())
                .andExpect(jsonPath("$.components.schemas.ProductCountsRequestDto.properties.counts.maxItems").value(40))
                .andExpect(jsonPath("$.components.schemas.FilterRequestDto.properties.clauses").doesNotExist())
                // GOU-5753: the near model of a product page, additive
                .andExpect(jsonPath("$.components.schemas.ProductBaseDto.properties.nearModel").exists())
                .andExpect(jsonPath("$.components.schemas.ProductNearModelDto.properties.confidence.enum.length()").value(2))
                .andExpect(jsonPath("$.components.schemas.ProductNearModelDto.properties.difference").exists())
                .andExpect(jsonPath("$.components.schemas.ProductNearModelDifferenceDto.properties.kind.enum.length()")
                        .value(4))
                // GOU-5825: ImpactScore version 3, the frozen scale of the category, the detail of a product's score
                // and its calculation file, additive
                .andExpect(jsonPath("$.components.schemas.ImpactScoreConfigDto.properties.scaleRevision").exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreConfigDto.properties.scaleDate").exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreConfigDto.properties.lowValueRule").exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreConfigDto.properties.criteria.type[0]")
                        .value("array"))
                .andExpect(jsonPath("$.components.schemas.ImpactScoreCriterionConfigDto.properties.scaleType.enum.length()")
                        .value(2))
                .andExpect(jsonPath("$.components.schemas.ImpactScoreCriterionConfigDto.properties.reason").exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreCriterionSourceDto.properties.url").exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreGradeDto.properties.relativeValue").exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreGradeDto.properties.value").exists())
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreStatusDto.properties.criteria.type[0]")
                        .value("array"))
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreStatusDto.properties.possibleMin").exists())
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreStatusDto.properties.possibleMax").exists())
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreStatusDto.properties.scaleRevision").exists())
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreCriterionDto.properties.status.enum.length()")
                        .value(3))
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreCriterionDto.properties.points").exists())
                .andExpect(jsonPath("$.components.schemas.ProductImpactScoreCriterionDto.properties.valueLabel")
                        .exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreCalculationCriterionDto.properties.valueLabel")
                        .exists())
                .andExpect(jsonPath("$.paths['/products/{gtin}/impact-score-calculation'].get.operationId")
                        .value("impactScoreCalculation"))
                .andExpect(jsonPath("$.paths['/products/{gtin}/impact-score-calculation'].get.responses['200']"
                        + ".content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ImpactScoreCalculationDto"))
                .andExpect(jsonPath("$.paths['/products/{gtin}/impact-score-calculation'].get.responses['404']")
                        .exists())
                .andExpect(jsonPath("$.paths['/products/{gtin}/impact-score-calculation'].get"
                        + ".parameters[?(@.name == 'edition')].required").value(false))
                .andExpect(jsonPath("$.components.schemas.ImpactScoreCalculationDto.properties.formula").exists())
                .andExpect(jsonPath("$.components.schemas.ImpactScoreCalculationDto.properties.criteria.items['$ref']")
                        .value("#/components/schemas/ImpactScoreCalculationCriterionDto"))
                .andExpect(jsonPath("$.components.schemas.ImpactScoreCalculationCriterionDto.properties.lowValue")
                        .exists())
                // GOU-4498: the Metriks machine endpoint exists in this context but stays out of the frontend contract
                .andExpect(jsonPath("$.paths['/api/metriks/css']").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.MetriksResponse").doesNotExist());
    }
}
