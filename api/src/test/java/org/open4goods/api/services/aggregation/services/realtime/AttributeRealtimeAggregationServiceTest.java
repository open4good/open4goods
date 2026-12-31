package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.completion.EprelCompletionService;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.icecat.util.IcecatConstants;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributeTitleExtractionConfig;
import org.open4goods.model.vertical.AttributeValueDerivationConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.MatrixRange;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalConfig.NumericBoundsConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class AttributeRealtimeAggregationServiceTest {

        /** Verticals and attributes as shipped in the {@code verticals} module. */
        private static VerticalsConfigService realVerticals;

        private AttributeRealtimeAggregationService service;
        private VerticalConfig verticalConfig;
        private IcecatFeatureResolver icecatFeatureResolver;
        private BrandService brandService;
        private SimpleMeterRegistry meterRegistry;

        @BeforeAll
        static void loadRealVerticals() {
                realVerticals = new VerticalsConfigService(new SerialisationService(),
                                Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        }

        @BeforeEach
        void setUp() {
                Logger logger = LoggerFactory.getLogger(AttributeRealtimeAggregationServiceTest.class);
                brandService = Mockito.mock(BrandService.class);
                Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
                                .thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
                icecatFeatureResolver = Mockito.mock(IcecatFeatureResolver.class);
                meterRegistry = new SimpleMeterRegistry();
                service = new AttributeRealtimeAggregationService(brandService, logger, icecatFeatureResolver,
                                ShippedSourceClasses.RESOLVER, meterRegistry);

                verticalConfig = new VerticalConfig();
                verticalConfig.setRequiredAttributes(Set.of("required_attr"));
        }

        @Test
        void updateExcludeStatusDoesNotExcludeWhenRequiredAttributesPresent() throws Exception {
                Product product = buildBaseProduct();
                addAttribute(product, "required_attr");

                invokeUpdateExcludeStatus(product);

                assertThat(product.isExcluded()).isFalse();
                assertThat(product.getExcludedCauses()).isEmpty();
        }

        @Test
        void updateExcludeStatusFlagsMissingRequiredAttributes() throws Exception {
                Product product = buildBaseProduct();

                invokeUpdateExcludeStatus(product);

                assertThat(product.isExcluded()).isTrue();
                assertThat(product.getExcludedCauses()).containsExactly("missing_attr_required_attr");
        }

        @Test
        void handleReferentielAttributesCapturesRawGtin() throws Exception {
                Product product = new Product(123456789012L);
                DataFragment fragment = new DataFragment();
                fragment.getReferentielAttributes().put(ReferentielKey.GTIN, "0123456789012");

                Method method = AttributeRealtimeAggregationService.class.getDeclaredMethod("handleReferentielAttributes", DataFragment.class, Product.class, VerticalConfig.class);
                method.setAccessible(true);
                method.invoke(service, fragment, product, verticalConfig);

                assertThat(product.getGtinInfos().getGtinStrings()).containsExactly("0123456789012");
        }

        /**
         * GOU-1841: "Overriding GTIN from 9781609202415 to 1609202414" replaced the
         * sanitised ISBN-13 by the raw ISBN-10 of the fragment.
         */
        @Test
        void handleReferentielAttributesKeepsTheSanitisedGtin() throws Exception {
                Product product = new Product(9781609202415L);
                product.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, "9781609202415");
                DataFragment fragment = new DataFragment();
                fragment.getReferentielAttributes().put(ReferentielKey.GTIN, "1609202414");

                Method method = AttributeRealtimeAggregationService.class.getDeclaredMethod("handleReferentielAttributes", DataFragment.class, Product.class, VerticalConfig.class);
                method.setAccessible(true);
                method.invoke(service, fragment, product, verticalConfig);

                assertThat(product.gtin()).isEqualTo("9781609202415");
                assertThat(product.getGtinInfos().getGtinStrings()).containsExactly("1609202414");
        }

        @Test
        void onProductAssignsIcecatTaxonomyIdsFromResolver() throws Exception {
                Product product = buildBaseProduct();
                addAttribute(product, "COULEUR", IcecatConstants.DATASOURCE_NAME);
                Mockito.when(icecatFeatureResolver.resolveFeatureName("COULEUR")).thenReturn(Set.of(46, 46757));

                service.onProduct(product, verticalConfig);

                assertThat(product.getAttributes().getAll().get("COULEUR").getIcecatTaxonomyIds())
                                .containsExactlyInAnyOrder(46, 46757);
        }

        @Test
        void onProductDoesNotAskIcecatAboutAttributesIcecatNeverAsserted() throws Exception {
                Product product = buildBaseProduct();
                addAttribute(product, "COULEUR", EprelCompletionService.EPREL_DS_NAME);
                addAttribute(product, "LARGEUR", "some-merchant.com");

                service.onProduct(product, verticalConfig);

                assertThat(product.getAttributes().getAll().get("COULEUR").getIcecatTaxonomyIds()).isEmpty();
                assertThat(product.getAttributes().getAll().get("LARGEUR").getIcecatTaxonomyIds()).isEmpty();
                Mockito.verify(icecatFeatureResolver, Mockito.never()).resolveFeatureName(Mockito.anyString());
        }

        @Test
        void onProductClearsIcecatTaxonomyIdsLeftOnANonIcecatAttribute() throws Exception {
                Product product = buildBaseProduct();
                ProductAttribute corrupted = addAttribute(product, "COULEUR", EprelCompletionService.EPREL_DS_NAME);
                corrupted.setIcecatTaxonomyIds(new HashSet<>(Set.of(46)));

                service.onProduct(product, verticalConfig);

                assertThat(product.getAttributes().getAll().get("COULEUR").getIcecatTaxonomyIds()).isEmpty();
        }

        @Test
        void onProductStoresCanonicalBrandAcrossPartnerAliases() throws Exception {
                Product product = new Product(123L);
                product.addBrand("partner", "LG Electronics Inc.", null, null);
                product.addBrand("icecat", "LG Electronics", null, null);
                Brand lg = new Brand("LG");
                lg.setCompanyName("LG Electronics, Inc.");
                Mockito.when(brandService.resolve(Mockito.startsWith("LG"), Mockito.anyMap())).thenReturn(lg);

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isEqualTo("LG");
                assertThat(product.getAkaBrands().values()).containsOnly("LG");
        }

        @Test
        void onProductElectsTheEprelBrand_throughTheNormalBrandPath() throws Exception {
                Product product = new Product(123L);
                EprelProduct eprelProduct = new EprelProduct();
                eprelProduct.setSupplierOrTrademark("Brand");
                eprelProduct.setModelIdentifier("ModelX");
                product.setEprelDatas(eprelProduct);
                product.addBrand("first-merchant.com", "First brand", null, null);
                product.addBrand("some-merchant.com", "Other brand", null, null);

                service.onProduct(product, verticalConfig);

                // EPREL is the trusted brand evidence, and the merchant claims stay
                // recorded against the datasource that made them.
                assertThat(product.brand()).isEqualTo("BRAND");
                assertThat(product.getAkaBrands()).containsEntry("some-merchant.com", "OTHER BRAND");
        }

        @Test
        void onProductDoesNotReAssertADerivedBrand_whenEprelClaimsTheReferentielSlot() throws Exception {
                Product product = new Product(123L);
                EprelProduct eprelProduct = new EprelProduct();
                eprelProduct.setSupplierOrTrademark("Brand");
                product.setEprelDatas(eprelProduct);
                // A single merchant claim lands straight in the referentiel slot without being
                // keyed by datasource, so after election it is a derived value, not evidence.
                product.addBrand("only-merchant.com", "Other brand", null, null);

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isEqualTo("BRAND");
                // It is not re-filed as an alternate brand: it has no datasource key to be
                // filed under, and the merchant re-asserts it on its next fragment.
                assertThat(product.getAkaBrands()).isEmpty();
        }

        /**
         * GOU-3106: an EPREL record found by model label alone (a reseller registering "iPhone 15 128 GB") does not
         * name the brand, and the EPREL entry left by an earlier run is not carried over.
         */
        @Test
        void onProductIgnoresTheEprelBrand_whenTheEprelGtinDiffers() throws Exception {
                Product product = new Product(190198746078L);
                EprelProduct reseller = new EprelProduct();
                reseller.setSupplierOrTrademark("Telcos s. r. o.");
                reseller.setGtinIdentifier("8588009843207");
                product.setEprelDatas(reseller);
                product.getAkaBrands().put(EprelCompletionService.EPREL_DS_NAME, "TELCOS S. R. O.");
                product.addBrand("merchant.com", "Apple", null, null);

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isEqualTo("APPLE");
                assertThat(product.getAkaBrands()).doesNotContainKey(EprelCompletionService.EPREL_DS_NAME);
        }

        /**
         * GOU-4052 (prod, 09/12/2026): joom.com sellers offered first ("MULAN COSMETIC", "SUPERMERCHANTPL") kept the
         * brand against the manufacturer named by the other sources.
         */
        @ParameterizedTest
        @CsvSource({
                "840023259609, joom.com, MULAN COSMETIC, rueducommerce.fr, Motorola, MOTOROLA",
                "8806099028244, joom.com, SUPERMERCHANTPL, icecat.biz, Samsung, SAMSUNG",
                "8033779083778, Carrefour - marketplace, TIM, cdiscount.com, Samsung, SAMSUNG",
                "6942654906861, joom.com, DOOGEE OFFICIAL STORE, rueducommerce.fr, Doogee, DOOGEE" })
        void onProductPrefersAReviewedBrand_overASellerNameElectedFirst(long gtin, String sellerSource, String seller,
                        String otherSource, String brand, String expected) throws Exception {
                reviewedBrands("SAMSUNG", "MOTOROLA", "DOOGEE", "GOOGLE");
                Product product = new Product(gtin);
                product.addBrand(sellerSource, seller, null, null);
                product.addBrand(otherSource, brand, null, null);

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isEqualTo(expected);
                assertThat(product.akaBrands()).doesNotContain(seller);
        }

        @Test
        void onProductKeepsAReviewedBrand_whenAnotherReviewedBrandIsOffered() throws Exception {
                reviewedBrands("SAMSUNG", "MOTOROLA");
                Product product = new Product(123L);
                product.addBrand("first.com", "Samsung", null, null);
                product.addBrand("other.com", "Motorola", null, null);

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isEqualTo("SAMSUNG");
        }

        @Test
        void onProductKeepsAnUnknownBrand_whenNoReviewedBrandIsOffered() throws Exception {
                reviewedBrands("SAMSUNG");
                Product product = new Product(3701718623334L);
                product.addBrand("cdiscount.com", "MBMSERVICES13", null, null);
                product.addBrand("other.com", "Unknown maker", null, null);

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isEqualTo("MBMSERVICES13");
        }

        @Test
        void onProductElectsTheReviewedBrandOfTheFirstDatasource() throws Exception {
                reviewedBrands("SAMSUNG", "MOTOROLA");
                Product product = new Product(123L);
                product.addBrand("joom.com", "Seller", null, null);
                product.addBrand("z.com", "Motorola", null, null);
                product.addBrand("a.com", "Samsung", null, null);

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isEqualTo("SAMSUNG");
        }

        @Test
        void onProductKeepsTheEprelBrand_evenWhenTheReferentialDoesNotKnowIt() throws Exception {
                reviewedBrands("SAMSUNG");
                Product product = new Product(123L);
                EprelProduct eprelProduct = new EprelProduct();
                eprelProduct.setSupplierOrTrademark("Small maker");
                product.setEprelDatas(eprelProduct);
                product.addBrand("merchant.com", "Samsung", null, null);

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isEqualTo("SMALL MAKER");
        }

        @Test
        void onProductDoesNotWriteAnEprelBrandThatTheVerticalExcludes() throws Exception {
                Product product = new Product(123L);
                EprelProduct eprelProduct = new EprelProduct();
                eprelProduct.setSupplierOrTrademark("Excluded");
                product.setEprelDatas(eprelProduct);
                verticalConfig.setBrandsExclusion(Set.of("EXCLUDED"));

                service.onProduct(product, verticalConfig);

                assertThat(product.brand()).isNullOrEmpty();
        }

        @Test
        void onProductElectsTheEprelModel_ratherThanWritingItDirectly() throws Exception {
                Product product = new Product(123L);
                EprelProduct eprelProduct = new EprelProduct();
                eprelProduct.setModelIdentifier("model-x/2024");
                product.setEprelDatas(eprelProduct);

                service.onProduct(product, verticalConfig);

                // The raw EPREL identifier is never stored as-is: it goes through the same
                // cleaning and canonical election as any other model candidate.
                assertThat(product.model()).isNotEqualTo("model-x/2024");
                assertThat(product.model()).isEqualTo(product.model() == null ? null : product.model().toUpperCase());
        }

        /**
         * GOU-1881: the batch runs updateExcludeStatus on every product of the vertical, so a product excluded for
         * missing_eprel is re-evaluated: listed once the vertical goes V2 with eprelRequired=false and its coverage
         * reaches the threshold (GOU-2165), excluded again on return to V1.
         */
        @Test
        void updateExcludeStatusReevaluatesExcludedProductsWhenEprelRequirementChanges() throws Exception {
                Product product = buildBaseProduct();
                addAttribute(product, "required_attr");
                product.setEprelDatas(null);

                invokeUpdateExcludeStatus(product);
                assertThat(product.getExcludedCauses()).containsExactly("missing_eprel");

                AttributeConfig criterion = new AttributeConfig();
                criterion.setKey("NOISE");
                criterion.setAsScore(true);
                criterion.setFilteringType(AttributeType.NUMERIC);
                AttributesConfig attributesConfig = new AttributesConfig();
                attributesConfig.setConfigs(List.of(criterion));
                verticalConfig.setAttributesConfig(attributesConfig);
                ImpactScoreV2Config v2 = new ImpactScoreV2Config();
                v2.setEprelRequired(false);
                v2.setMinRealWeightCoverage(0.5);
                v2.setCriteriasPonderation(Map.of("NOISE", 1.0));
                verticalConfig.getImpactScoreConfig().setV2(v2);
                verticalConfig.getImpactScoreConfig().setMethodologyVersion(2);
                invokeUpdateExcludeStatus(product);
                assertThat(product.getExcludedCauses()).containsExactly("missing_eprel_low_coverage");

                product.getAttributes().getIndexed().put("NOISE", new IndexedAttribute("NOISE", "42"));
                invokeUpdateExcludeStatus(product);
                assertThat(product.isExcluded()).isFalse();
                assertThat(product.getExcludedCauses()).isEmpty();

                verticalConfig.getImpactScoreConfig().setMethodologyVersion(1);
                invokeUpdateExcludeStatus(product);
                assertThat(product.isExcluded()).isTrue();
                assertThat(product.getExcludedCauses()).containsExactly("missing_eprel");
        }

        private void reviewedBrands(String... names) {
                Set<String> reviewed = Set.of(names);
                Mockito.when(brandService.reviewedCanonicalName(Mockito.any())).thenAnswer(invocation -> {
                        String name = invocation.getArgument(0, String.class);
                        return name != null && reviewed.contains(name.toUpperCase())
                                        ? Optional.of(name.toUpperCase())
                                        : Optional.empty();
                });
        }

        private Product buildBaseProduct() {
                Product product = new Product(123L);
                product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "Brand");
                product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "ModelX");
                EprelProduct eprelProduct = new EprelProduct();
                eprelProduct.setSupplierOrTrademark("Brand");
                eprelProduct.setModelIdentifier("ModelX");
                product.setEprelDatas(eprelProduct);
                return product;
        }

        private void addAttribute(Product product, String name) {
                addAttribute(product, name, null);
        }

        /**
         * Adds a raw attribute contributed by {@code datasource}, or with no source at
         * all when {@code datasource} is {@code null}.
         */
        private ProductAttribute addAttribute(Product product, String name, String datasource) {
                ProductAttribute attribute = new ProductAttribute();
                attribute.setName(name);
                attribute.setValue("value");
                if (datasource != null) {
                        SourcedAttribute source = new SourcedAttribute();
                        source.setDataSourcename(datasource);
                        source.setName(name);
                        source.setValue("value");
                        attribute.addSourceAttribute(source);
                }
                product.getAttributes().getAll().put(name, attribute);
                return attribute;
        }

        private void invokeUpdateExcludeStatus(Product product) throws Exception {
                Method method = AttributeRealtimeAggregationService.class.getDeclaredMethod("updateExcludeStatus", Product.class, VerticalConfig.class);
                method.setAccessible(true);
                method.invoke(service, product, verticalConfig);
        }
	@Test
	void testSynonymsResolution() throws Exception {
		// Arrange
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("ENERGY_CLASS");
		attrConfig.getParser().setUpperCase(true);
		attrConfig.getParser().setDeleteTokens(java.util.List.of("CLASSE"));
		attrConfig.getParser().setNormalize(true);
		attrConfig.getParser().setTrim(true);

		ProductAttribute attr = new ProductAttribute();
		attr.setName("ENERGY_CLASS");
		
		org.open4goods.model.attribute.SourcedAttribute source1 = new org.open4goods.model.attribute.SourcedAttribute();
		source1.setDataSourcename("source1");
		source1.setValue("Classe F");
		source1.setName("ENERGY_CLASS");
		
		org.open4goods.model.attribute.SourcedAttribute source2 = new org.open4goods.model.attribute.SourcedAttribute();
		source2.setDataSourcename("source2");
		source2.setValue("F");
		source2.setName("ENERGY_CLASS");
		
		attr.addSourceAttribute(source1);
		attr.addSourceAttribute(source2);
		
		IndexedAttribute indexedAttr = new IndexedAttribute("ENERGY_CLASS", "F");

		// Act
		Method method = AttributeRealtimeAggregationService.class.getDeclaredMethod("mergeSourcesAndRefreshValue", IndexedAttribute.class, ProductAttribute.class, AttributeConfig.class, VerticalConfig.class);
		method.setAccessible(true);
		method.invoke(service, indexedAttr, attr, attrConfig, verticalConfig);

		// Assert
		assertThat(indexedAttr.hasConflicts()).isFalse();
		assertThat(indexedAttr.distinctValues()).isEqualTo(1);
		assertThat(indexedAttr.getValue()).isEqualTo("F");
		
		// Check that source attributes have cleaned values
		assertThat(attr.getSource()).anySatisfy(s -> {
			if (s.getDataSourcename().equals("source1")) {
				assertThat(s.getCleanedValue()).isEqualTo("F");
			}
		});
	}

	@Test
	void mergeSourcesKeepsATextValueThatOnlyLooksNumeric() throws Exception {
		// IdHelper.isPureDouble accepts ".", which Double.valueOf rejects: the text value is kept without a
		// numeric value instead of failing the attribute.
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("COLOR");

		ProductAttribute attr = new ProductAttribute();
		attr.setName("COLOR");
		SourcedAttribute source = new SourcedAttribute();
		source.setDataSourcename("source1");
		source.setValue(".");
		source.setName("COLOR");
		attr.addSourceAttribute(source);

		IndexedAttribute indexedAttr = new IndexedAttribute("COLOR", ".");

		Method method = AttributeRealtimeAggregationService.class.getDeclaredMethod("mergeSourcesAndRefreshValue",
				IndexedAttribute.class, ProductAttribute.class, AttributeConfig.class, VerticalConfig.class);
		method.setAccessible(true);
		method.invoke(service, indexedAttr, attr, attrConfig, verticalConfig);

		assertThat(indexedAttr.getValue()).isEqualTo(".");
		assertThat(indexedAttr.getNumericValue()).isNull();
	}


	@Test
	void testDeleteTokensWithUpperCase() throws Exception {
		// Arrange
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("DISPLAY_TECHNOLOGY");
		attrConfig.getParser().setUpperCase(true);
		attrConfig.getParser().setDeleteTokens(java.util.List.of("TV", "_LCD"));
		attrConfig.getParser().setNormalize(true);
		attrConfig.getParser().setTrim(true);

		// Act
		String result = service.parseValue("LED_LCD", attrConfig, verticalConfig);

		// Assert
		assertThat(result).isEqualTo("LED");
	}

	@Test
	void testDeleteTokensWithCaseMismatch() throws Exception {
		// Arrange
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("DISPLAY_TECHNOLOGY");
		attrConfig.getParser().setUpperCase(true);
		// Token is mixed case, but input will be uppercased. 
		// Ideally the parser should automatically handle the token casing to match the parser config.
		attrConfig.getParser().setDeleteTokens(java.util.List.of("_Lcd"));
		attrConfig.getParser().setNormalize(true);
		attrConfig.getParser().setTrim(true);

		// Act
		// Input "LED_LCD". 
		// 1. UpperCase -> "LED_LCD"
		// 2. Delete "_Lcd" -> Should delete "_LCD" if logic is robust
		String result = service.parseValue("LED_LCD", attrConfig, verticalConfig);

		// Assert
		assertThat(result).isEqualTo("LED");
	}

	@Test
	void testPowerConsumptionOffParsing() throws Exception {
		// Arrange
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("POWER_CONSUMPTION_OFF");
		attrConfig.getParser().setUpperCase(true);
		attrConfig.getParser().setDeleteTokens(java.util.List.of("W"));
		
		// Act
		String result = service.parseValue("0.5 W", attrConfig, verticalConfig);
		// Assert
		assertThat(result).isEqualTo("0.5");
	}

	/**
	 * GOU-1897 point 3: the "W" token was stripped after upper-casing, so "1,2 KW" read 1.2 W and "1 200 W" read 1 W.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"1,2 KW|1200", "1.2kW|1200", "1 200 W|1200", "1\u00a0200 W|1200", "1200 W|1200", "2,5 kW|2500",
			"0,3 W|0.3", "0, 3 W|0.3", "0.5 W|0.5", "500 mW|0.5", "1,2 kilowatts|1200", "900 Watts|900", "1500|1500",
			// GOU-2315: an energy per hour is a power
			"0,85 kWh/h|850", "0.85 KWH/H|850", "1,1 kWh/60 min|1100", "2 kWh / heure|2000", "500 Wh/h|500" })
	void powerIsConvertedToWatts(String raw, String expected) throws Exception {
		AttributeConfig attrConfig = wattAttribute();

		assertThat(service.parseValue(raw, attrConfig, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-1892: merchant formats of the French durability index all read as a plain 0-10 number.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "7,2/10|7.2", "7.2|7.2", "7,2 sur 10|7.2", "7,2 / 10|7.2", "8/10|8", "6,5 SUR 10|6.5" })
	void durabilityIndexFormatsAreParsed(String raw, String expected) throws Exception {
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("DURABILITY_INDEX");
		attrConfig.setFilteringType(AttributeType.NUMERIC);
		attrConfig.getParser().setUpperCase(true);
		attrConfig.getParser().setNormalize(true);
		attrConfig.getParser().setTrim(true);
		attrConfig.getParser().setDeleteTokens(java.util.List.of("/10", "/ 10", "SUR 10"));

		assertThat(service.parseValue(raw, attrConfig, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-2315: an energy (per cycle, per year) is not a power; it used to lose its unit and read as watts.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "0.543 kWh", "84 kWh/an", "52 kWh/100 cycles", "300 Wh" })
	void energyIsNotReadAsWatts(String raw) {
		AttributeConfig attrConfig = wattAttribute();

		assertThatThrownBy(() -> service.parseValue(raw, attrConfig, verticalConfig))
				.isInstanceOf(ValidationException.class);
	}

	private static AttributeConfig wattAttribute() {
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("OVEN_POWER");
		attrConfig.setFilteringType(AttributeType.NUMERIC);
		org.open4goods.model.Localisable<String, String> suffix = new org.open4goods.model.Localisable<>();
		suffix.put("default", "W");
		attrConfig.setSuffix(suffix);
		attrConfig.getParser().setUpperCase(true);
		attrConfig.getParser().setNormalize(true);
		attrConfig.getParser().setTrim(true);
		attrConfig.getParser().setDeleteTokens(java.util.List.of("W", "WATT", "WATTS"));
		return attrConfig;
	}

	@Test
	void onDataFragmentMovesDescriptionAttributesToDatasourceDescriptions() throws Exception {
		// Arrange
		Product product = new Product(123L);
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName("source-a");
		fragment.getAttributes().add(new Attribute("DESCRIPTION", "Long description"));
		fragment.getAttributes().add(new Attribute("required_attr", "value"));
		verticalConfig.setDescriptionAttributes(Set.of("DESCRIPTION"));

		// Act
		service.onDataFragment(fragment, product, verticalConfig);

		// Assert
		assertThat(product.getDescriptionsByDatasource())
				.containsEntry("source-a", "Long description");
		assertThat(product.getAttributes().getAll()).containsKey("required_attr");
		assertThat(product.getAttributes().getAll()).doesNotContainKey("DESCRIPTION");
	}
	@Test
	void onDataFragmentKeepsOnlyPlausibleMpns() throws Exception {
		// Values read in externalIds.mpn of 0682683991143 and 3701542105884 (GOU-3843)
		Product product = new Product(123L);
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName("source-a");
		fragment.getExternalIds().getMpn().addAll(List.of("TV LED/LCD", "65RP630 164 cm Reconditionné", "OCStore",
				"Super10count", " CA8406038 "));

		service.onDataFragment(fragment, product, verticalConfig);

		assertThat(product.getExternalIds().getMpn()).containsExactly("CA8406038");
	}

	@Test
	void onProductDropsTheStoredMpnsThatAreLabelsOrSellerNames() throws Exception {
		Product product = buildBaseProduct();
		product.getExternalIds().getMpn().addAll(List.of("Stock Electronique", "TV LED/LCD", "Arboremedia", "MD840101"));

		service.onProduct(product, verticalConfig);

		assertThat(product.getExternalIds().getMpn()).containsExactly("MD840101");
	}

	@Test
	void testColorMappingIdentity() throws Exception {
		// Arrange
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("COLOR");
		attrConfig.getParser().setUpperCase(true);
		attrConfig.getParser().setTokenMatch(java.util.List.of("NOIR", "BLANC"));
		
		// Simulate the fixed state where mappings include identity for French values
		attrConfig.getMappings().put("BLACK", "NOIR");
		attrConfig.getMappings().put("WHITE", "BLANC");
		attrConfig.getMappings().put("NOIR", "NOIR");
		attrConfig.getMappings().put("BLANC", "BLANC");
		
		// Act
		String resultNoir = service.parseValue("NOIR", attrConfig, verticalConfig);
		String resultBlanc = service.parseValue("BLANC", attrConfig, verticalConfig);

		// Assert
		assertThat(resultNoir).isEqualTo("NOIR"); 
		assertThat(resultBlanc).isEqualTo("BLANC");
	}

	@Test
	void parseValueAppliesMappingsBeforeTokenMatch() throws Exception {
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("COLOR");
		attrConfig.getParser().setUpperCase(true);
		attrConfig.getParser().setNormalize(true);
		attrConfig.getParser().setTrim(true);
		attrConfig.getParser().setTokenMatch(java.util.List.of("NOIR", "BLANC", "MULTICOLORE"));
		attrConfig.getMappings().put("BLACK", "NOIR");
		attrConfig.getMappings().put("MULTICOULEUR", "MULTICOLORE");

		assertThat(service.parseValue("Black", attrConfig, verticalConfig)).isEqualTo("NOIR");
		assertThat(service.parseValue("Multicouleur", attrConfig, verticalConfig)).isEqualTo("MULTICOLORE");
	}

	@Test
	void parseValueTreatsFalsePlaceholderAsEmpty() throws Exception {
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("DIAGONALE_POUCES");
		attrConfig.setFilteringType(AttributeType.NUMERIC);
		attrConfig.getParser().setUpperCase(true);
		attrConfig.getParser().setNormalize(true);
		attrConfig.getParser().setTrim(true);

		assertThat(service.parseValue("false", attrConfig, verticalConfig)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Donnée non spécifiée", "Données non spécifiées", "Non spécifié", "Non spécifiée", "N/A",
			"NA", "nc", "null", "FALSE" })
	void parseValueTreatsPlaceholdersAsEmpty(String raw) throws Exception {
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("COLOR");

		assertThat(service.parseValue(raw, attrConfig, verticalConfig)).isEmpty();
	}

	@Test
	void parseValueKeepsTheWarrantyOnlyPlaceholder() throws Exception {
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("COLOR");

		// "eur" is a placeholder for WarrantyParser only: sharing the common set must not bring it here.
		assertThat(service.parseValue("eur", attrConfig, verticalConfig)).isNotEmpty();
	}

	/**
	 * GOU-3834: the catalogue keys of laptop normalise the Icecat wordings to the admitted values of
	 * matrices/laptop.yml, through the shipped catalogue (attributes/*.yml), before any vertical uses them.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"RAM_UPGRADEABLE | 2x SO-DIMM | YES",
			"RAM_UPGRADEABLE | 1x SO-DIMM, Intégré | YES",
			"RAM_UPGRADEABLE | Intégré | NO",
			"RAM_TYPE | LPDDR5x-SDRAM | LPDDR5X",
			"RAM_TYPE | DDR5-SDRAM | DDR5",
			"STORAGE_TYPE | eMMC | EMMC",
			"STORAGE_TYPE | SSD | SSD",
			"EPEAT_TIER | ENERGY STAR, EPEAT Gold | GOLD",
			"CPU_BRAND | Intel | INTEL",
			"MARKET_POSITION | Business | BUSINESS",
			"TOUCHSCREEN | Y | YES",
			"DISPLAY_RESOLUTION | 1920 x 1200 pixels | 1920X1200" })
	void laptopCatalogueKeysNormaliseTheIcecatWordings(String key, String raw, String expected) throws Exception {
		VerticalConfig noVertical = realVerticals.getConfigByIdOrDefault(null);
		AttributeConfig attrConfig = realVerticals.getCatalogAttributeConfig(key);

		assertThat(service.parseValue(raw, attrConfig, noVertical)).isEqualTo(expected);
	}

	@Test
	void laptopClosedListsRejectAnUnknownValue() {
		VerticalConfig noVertical = realVerticals.getConfigByIdOrDefault(null);

		assertThatThrownBy(() -> service.parseValue("Samsung",
				realVerticals.getCatalogAttributeConfig("CPU_BRAND"), noVertical))
				.isInstanceOf(ValidationException.class);
		assertThatThrownBy(() -> service.parseValue("ENERGY STAR",
				realVerticals.getCatalogAttributeConfig("EPEAT_TIER"), noVertical))
				.isInstanceOf(ValidationException.class);
	}

	@Test
	void parseValueRejectsNullRawValueWithValidationException() {
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("COLOR");

		assertThatThrownBy(() -> service.parseValue(null, attrConfig, verticalConfig))
				.isInstanceOf(ValidationException.class)
				.hasMessageContaining("Null rawValue in attribute COLOR");
	}

	@Test
	void onProductKeepsTrustedSourceValueWhenDuplicateAttributesMapToSameIndexedKey() throws Exception {
		AttributeConfig attrConfig = new AttributeConfig();
		attrConfig.setKey("COLOR");
		attrConfig.getSynonyms().put("all", Set.of("color_a", "color_b"));
		verticalConfig.getAttributesConfig().setConfigs(java.util.List.of(attrConfig));

		Product product = buildBaseProduct();
		addSourcedAttribute(product, "color_a", "black", "eprel");
		addSourcedAttribute(product, "color_b", "white", "merchant");

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed()).containsKey("COLOR");
		assertThat(product.getAttributes().getIndexed().get("COLOR").getValue()).isEqualTo("BLACK");
		assertThat(product.getAttributes().getIndexed().get("COLOR").sourcesCount()).isEqualTo(2);
	}

	@Test
	void extractModelFromTitlesAddsBestTitleCandidateAsAlternateWhenModelAlreadyExists() {
		Product product = buildBaseProduct();
		product.getOfferNames().add("Samsung HG32EJ690WE television");

		service.extractModelFromTitles(product);

		assertThat(product.model()).isEqualTo("ModelX");
		assertThat(product.getAkaModels()).contains("HG32EJ690WE");
	}

	@Test
	void extractModelFromTitlesPromotesBestWhenModelEmpty() {
		Product product = new Product(123L);
		product.getOfferNames().add("Bosch SMV4HVX31E lave-vaisselle integrable");

		service.extractModelFromTitles(product);

		assertThat(product.model()).isEqualTo("SMV4HVX31E");
	}

	@Test
	void extractModelFromTitlesDoesNotPromoteFalsePositive() {
		Product product = new Product(123L);
		product.getOfferNames().add("Televiseur 55POUCES 144HZ");

		service.extractModelFromTitles(product);

		assertThat(product.model()).isNullOrEmpty();
	}

	@Test
	void extractModelFromTitlesAlternateIsCleanedUppercased() {
		// When a model already exists, title candidates added to akaModels must be
		// cleaned (uppercased and validated), not raw strings.
		Product product = buildBaseProduct();
		product.getOfferNames().add("Samsung HG32EJ690WE television");

		service.extractModelFromTitles(product);

		// The alternate must be the cleaned uppercased form
		assertThat(product.getAkaModels())
				.as("akaModels should contain cleaned uppercase HG32EJ690WE")
				.contains("HG32EJ690WE");
		// Canonical must not have changed
		assertThat(product.model()).isEqualTo("ModelX");
	}

	/**
	 * GOU-2276: the numeric extraction stopped at the first space, so "1 400 tr/min" read 1 for SPIN_SPEED.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "1 400 tr/min|1400", "1\u00a0400 tr/min|1400", "1\u202f400 TR/MIN|1400",
			"1\u2009400 tr/min|1400", "1400 tr/min|1400", "1 200,5|1200.5", "12 345 678|12345678", "2 088|2088",
			"7,2|7.2", "12 34|12", "1400 120|1400" })
	void numericValuesKeepSpaceGroupedThousands(String raw, String expected) throws Exception {
		AttributeConfig spinSpeed = realAttribute("washing-machine", "SPIN_SPEED");

		assertThat(service.parseValue(raw, spinSpeed, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-2276: thousands are only joined across a space of the received value. A space left behind by a removed
	 * quote mark or unit token never joins two numbers: "55\" 140 cm" must not read 55140.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "tv|DIAGONALE_POUCES|55\" 140 cm|55",
			"tv|DIAGONALE_POUCES|55\u2019\u2019 139 cm|55", "tv|DIAGONALE_POUCES|6\" 152 mm|6",
			"washing-machine|ENERGY_CONSUMPTION_100_CYCLES|52 kWh 100 cycles|52",
			"washing-machine|SPIN_SPEED|1 400 tr/min|1400" })
	void thousandsAreNotJoinedAcrossRemovedTokens(String vertical, String key, String raw, String expected)
			throws Exception {
		AttributeConfig attribute = realAttribute(vertical, key);

		assertThat(service.parseValue(raw, attribute, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-2377: a diagonal with an explicit unit is converted to inches ("165 cm" is about 65").
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "tv|165 cm|64.96", "tv|165cm|64.96", "tv|139,7 cm|55", "tv|1651 mm|65",
			"tv|65\"|65", "smartphones|6,1|6.1" })
	void diagonalWithAUnitIsConvertedToInches(String vertical, String raw, String expected) throws Exception {
		AttributeConfig diagonal = realAttribute(vertical, "DIAGONALE_POUCES");

		assertThat(service.parseValue(raw, diagonal, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-2377: a code pushed under the DIAGONALE key (Rakuten "PRD_PM255575188") or a bare number of centimetres is
	 * no diagonal: the source is rejected instead of being indexed.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "PRD_PM255575188", "255575188", "123636", "165", "0" })
	void implausibleDiagonalIsRejected(String raw) throws Exception {
		AttributeConfig diagonal = realAttribute("smartphones", "DIAGONALE_POUCES");

		assertThatThrownBy(() -> service.parseValue(raw, diagonal, verticalConfig))
				.isInstanceOf(ValidationException.class);
	}

	/**
	 * A day or a two-digit number is no year: YEAR ranged from 8 to 27 on the dishwashers (MCP audit, 28/11/2026).
	 */
	@ParameterizedTest
	@ValueSource(strings = { "8", "27", "09", "1899", "2101" })
	void implausibleYearIsRejected(String raw) throws Exception {
		AttributeConfig year = realAttribute("dishwasher", "YEAR");

		assertThatThrownBy(() -> service.parseValue(raw, year, verticalConfig))
				.isInstanceOf(ValidationException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2019", "1995", "2026" })
	void plausibleYearIsKept(String raw) throws Exception {
		AttributeConfig year = realAttribute("dishwasher", "YEAR");

		assertThat(service.parseValue(raw, year, verticalConfig)).isEqualTo(raw);
	}

	/**
	 * A colour found inside a longer value goes through the mappings too: the COLOR filter listed BLACK next to NOIR
	 * and GREY next to GRIS in every vertical (MCP audit, 29/11/2026).
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "tv|Midnight Black|BLACK", "tv|Glacier White|WHITE", "tv|Space Grey|GREY",
			"tv|Titanium Silver|SILVER", "smartphones|Cosmic Red|RED", "washing-machine|Dark Green|GREEN",
			"refrigerator|Inox Silver|SILVER", "tv|Noir/Black|BLACK", "tv|Black|BLACK", "oven|Noir mat|BLACK" })
	void colourFoundInALongerValueIsMapped(String vertical, String raw, String expected) throws Exception {
		AttributeConfig color = realAttribute(vertical, "COLOR");

		assertThat(service.parseValue(raw, color, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * The panel technology found inside a longer value is mapped as well: an "OLED EVO" is an OLED.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "OLED evo 4K|OLED", "QNED MiniLED 4K|QNED", "OLED evo|OLED", "QLED|QLED" })
	void panelTechnologyFoundInALongerValueIsMapped(String raw, String expected) throws Exception {
		AttributeConfig technology = realAttribute("tv", "DISPLAY_TECHNOLOGY");

		assertThat(service.parseValue(raw, technology, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-2998: a token only matches a whole word, bounded by the start or end of the value or by a character that is
	 * neither a letter nor a digit, on each side where the token starts or ends with a letter or a digit (A+++ needs
	 * no bound after it). The first token of the list wins, unless its occurrence lies inside the occurrence of a
	 * longer token found in the same value (A in A+++).
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "null", value = { "A+++|A+++", "A++|A++", "A+|A+", "A|A", "A+++ -10%|A+++",
			"A+++-20%|A+++", "A++/A+++|A+++", "CLASSE A++|A++", "ENERGY CLASS B|B", "ÉNERGÉTIQUE F|F", "NON CLASSÉ|null",
			"INCONNUE|null", "BA|null", "A1|null", "A+++10%|A+++", "A+++E|A+++", "A++2|A++", "A+2|A+", "XA+|null" })
	void tokenIsFoundAsAWholeWordInListOrder(String value, String expected) {
		List<String> energyClasses = List.of("A+++", "A++", "A+", "A", "B", "C", "D", "E", "F", "G");

		assertThat(AttributeRealtimeAggregationService.findToken(value, energyClasses)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "null", value = { "ORANGE OR|OR", "OR|OR", "NOIR/OR|OR", "GRIS-BLEU|GRIS",
			"MULTICOLORE|null", "CORAL|null", "IVORY|null", "SAND STORM|null", "GRISÂTRE|null", "DORÉ|null" })
	void tokenNextToALetterOrADigitIsNotAWord(String value, String expected) {
		assertThat(AttributeRealtimeAggregationService.findToken(value, List.of("OR", "GRIS", "NOIR")))
				.isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "SEMI-INTÉGRÉ|SEMI-INTÉGRÉ", "INTÉGRÉ|INTÉGRÉ", "SEMI-INTÉGRÉ / INTÉGRÉ|INTÉGRÉ",
			"INTÉGRÉ, POSE LIBRE|INTÉGRÉ", "POSE LIBRE, SEMI-INTÉGRÉ|POSE LIBRE" })
	void tokenInsideALongerTokenIsIgnored(String value, String expected) {
		List<String> installations = List.of("INTÉGRÉ", "POSE LIBRE", "SEMI-INTÉGRÉ");

		assertThat(AttributeRealtimeAggregationService.findToken(value, installations)).isEqualTo(expected);
	}

	/**
	 * GOU-2998: OR was found inside MULTICOLORE, CORAL, IVORY or "Sand storm", and RED inside MULTICOLORED, on the real
	 * COLOR configuration of every vertical.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "smartphones|Multicolore|MULTICOLOR", "tv|Multicolor|MULTICOLOR",
			"refrigerator|Multi-color|MULTICOLOR", "smartphones|Midnight Black|BLACK", "oven|Midnight Black|BLACK",
			"smartphones|Storm grey|GREY", "smartphones|Orange|ORANGE", "smartphones|Gold|GOLD", "smartphones|Doré|GOLD",
			"smartphones|Rose gold|PINK", "washing-machine|Blanc|WHITE", "dishwasher|Inox/Noir|BLACK",
			"dishwasher|Multicouleur|MULTICOLOR", "smartphones|Pantone bordeaux|RED",
			"washing-machine|Blanc avec porte noire|WHITE" })
	void colourTokenIsAWholeWord(String vertical, String raw, String expected) throws Exception {
		AttributeConfig color = realAttribute(vertical, "COLOR");

		assertThat(service.parseValue(raw, color, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-2998: the substring match also caught the feminine and adjective forms (NOIR in NOIRE, ARGENT in ARGENTÉ),
	 * which are now tokens of their own. Values seen on the product pages.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "refrigerator|Argenté|SILVER", "smartphones|Ombre argentée|SILVER",
			"oven|Noire|BLACK", "air-conditioner|BLANCHE|WHITE", "tv|Grise|GREY", "smartphones|Verte|GREEN",
			"smartphones|Bleue|BLUE", "smartphones|Violette|PURPLE", "smartphones|Dorée|GOLD" })
	void colourAdjectiveIsMapped(String vertical, String raw, String expected) throws Exception {
		AttributeConfig color = realAttribute(vertical, "COLOR");

		assertThat(service.parseValue(raw, color, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-2998: between two colours of a value, the first of the list wins, as before (NOIR comes first).
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "tv|Noir / Argent|BLACK", "tv|Black,Silver|BLACK",
			"washing-machine|Noir, Blanc|BLACK", "washing-machine|Châssis : Blanc Bandeau : Blanc Hublot : Noir|BLACK",
			"smartphones|Noir argenté|BLACK" })
	void firstListedColourWins(String vertical, String raw, String expected) throws Exception {
		AttributeConfig color = realAttribute(vertical, "COLOR");

		assertThat(service.parseValue(raw, color, verticalConfig)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "smartphones|Coral", "smartphones|Ivory", "tv|Multicolored",
			"smartphones|Sand storm", "tv|Horizon", "dishwasher|Coloris unique", "air-conditioner|Mirror" })
	void colourInsideAWordIsNotMatched(String vertical, String raw) {
		AttributeConfig color = realAttribute(vertical, "COLOR");

		assertThatThrownBy(() -> service.parseValue(raw, color, verticalConfig))
				.isInstanceOf(ValidationException.class);
	}

	/**
	 * GOU-2998: EPREL sends one flag per climate class (CLIMATECLASSN, CLIMATECLASSST...) set to "true", which the
	 * substring match read as T. A range keeps its first class in the list, its lowest one, as before.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "null", value = { "true|null", "TRUE|null", "T|T", "SN-T|SN", "N-ST|N",
			"N (Normal) - ST (Subtropical)|N", "SN (Subnormal) - T (Tropical)|SN", "SN-N-ST-T|SN", "ST-T|ST" })
	void climateClassIsReadAsAWholeWord(String raw, String expected) throws Exception {
		AttributeConfig climateClass = realAttribute("refrigerator", "CLIMATE_CLASS");

		if (expected == null) {
			assertThatThrownBy(() -> service.parseValue(raw, climateClass, verticalConfig))
					.isInstanceOf(ValidationException.class);
		} else {
			assertThat(service.parseValue(raw, climateClass, verticalConfig)).isEqualTo(expected);
		}
	}

	/**
	 * GOU-3031: the EPREL flags set to "true" are joined in the order SN, N, ST, T and read as a range, which keeps its
	 * lowest class. A datasource whose flags are all "false" gives no value.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "null", value = { "true|false|false|false|SN", "false|true|false|false|N",
			"false|false|true|false|ST", "false|false|false|true|T", "false|true|true|false|N",
			"false|false|true|true|ST", "true|true|true|true|SN", "false|false|false|false|null" })
	void onProductReadsTheEprelClimateClassFlagsAsOneRange(String sn, String n, String st, String t, String expected)
			throws Exception {
		AttributeConfig climateClass = realAttribute("refrigerator", "CLIMATE_CLASS");
		verticalConfig.getAttributesConfig().setConfigs(List.of(climateClass));
		Product product = productWithClimateFlags(EprelCompletionService.EPREL_DS_NAME, sn, n, st, t);

		service.onProduct(product, verticalConfig);

		IndexedAttribute indexed = product.getAttributes().getIndexed().get("CLIMATE_CLASS");
		if (expected == null) {
			assertThat(indexed).isNull();
		} else {
			assertThat(indexed.getValue()).isEqualTo(expected);
			assertThat(indexed.getSource()).singleElement().satisfies(source -> {
				assertThat(source.getDataSourcename()).isEqualTo(EprelCompletionService.EPREL_DS_NAME);
				assertThat(source.getCleanedValue()).isEqualTo(expected);
			});
		}
	}

	/** GOU-3031: the joined value lists every class covered, in the order SN, N, ST, T, whatever the order of the flags. */
	@Test
	void onProductJoinsTheTrueEprelFlagsInClassOrder() throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(realAttribute("refrigerator", "CLIMATE_CLASS")));
		Product product = new Product(123L);
		addSourcedAttribute(product, "CLIMATECLASST", "true", EprelCompletionService.EPREL_DS_NAME);
		addSourcedAttribute(product, "CLIMATECLASSST", "TRUE", EprelCompletionService.EPREL_DS_NAME);
		addSourcedAttribute(product, "CLIMATECLASSN", "true", EprelCompletionService.EPREL_DS_NAME);
		addSourcedAttribute(product, "CLIMATECLASSSN", "false", EprelCompletionService.EPREL_DS_NAME);

		service.onProduct(product, verticalConfig);

		IndexedAttribute indexed = product.getAttributes().getIndexed().get("CLIMATE_CLASS");
		assertThat(indexed.getSource()).extracting(SourcedAttribute::getValue).containsExactly("N-ST-T");
		assertThat(indexed.getValue()).isEqualTo("N");
		// The cleaned value of each raw flag is the class it gives, so the T left by the substring match is gone.
		assertThat(product.getAttributes().getAll().get("CLIMATECLASST").getSource())
				.extracting(SourcedAttribute::getCleanedValue).containsExactly("T");
		assertThat(product.getAttributes().getAll().get("CLIMATECLASSSN").getSource())
				.extracting(SourcedAttribute::getCleanedValue).containsExactly("");
	}

	/**
	 * GOU-3031: the EPREL flags vote once, next to the range of Icecat; with all flags "false", the Icecat value stays
	 * and no T is indexed.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "true|ST", "false|SN" })
	void onProductKeepsTheIcecatClimateClassNextToTheEprelFlags(String eprelSubtropical, String expected)
			throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(realAttribute("refrigerator", "CLIMATE_CLASS")));
		Product product = productWithClimateFlags(EprelCompletionService.EPREL_DS_NAME, "false", "false",
				eprelSubtropical, "false");
		addSourcedAttribute(product, "CLIMATE CLASS", "SN-T", "icecat.biz");

		service.onProduct(product, verticalConfig);

		IndexedAttribute indexed = product.getAttributes().getIndexed().get("CLIMATE_CLASS");
		assertThat(indexed.getValue()).isEqualTo(expected);
		assertThat(indexed.getSource()).extracting(SourcedAttribute::getDataSourcename)
				.contains("icecat.biz")
				.doesNotHaveDuplicates();
	}

	/** GOU-3031: freezers use the same attribute and its flags. */
	@Test
	void onProductReadsTheEprelClimateClassFlagsOfAFreezer() throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(realAttribute("freezer", "CLIMATE_CLASS")));
		Product product = productWithClimateFlags(EprelCompletionService.EPREL_DS_NAME, "false", "false", "true",
				"true");

		service.onProduct(product, verticalConfig);

		IndexedAttribute indexed = product.getAttributes().getIndexed().get("CLIMATE_CLASS");
		assertThat(indexed.getSource()).extracting(SourcedAttribute::getValue).containsExactly("ST-T");
		assertThat(indexed.getValue()).isEqualTo("ST");
	}

	/** GOU-3031: a "true" outside the flags, without the name of a class, is still rejected. */
	@Test
	void onProductStillRejectsATrueClimateClassOutsideTheFlags() throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(realAttribute("refrigerator", "CLIMATE_CLASS")));
		Product product = new Product(123L);
		addSourcedAttribute(product, "CLIMATECLASS", "true", EprelCompletionService.EPREL_DS_NAME);

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("CLIMATE_CLASS");
	}

	/**
	 * GOU-4461: the rakuten.com values of the 10 refrigerators still holding FROID STATIQUE / FROID VENTILÉ in prod
	 * (8422248097048 "Froid ventilé", 3701335307273 "Froid statique") give the neutral codes. Those products kept their
	 * former value because the index rejected their rewrite, not because of the mapping.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Froid ventilé|FAN_COOLED", "Froid statique|STATIC",
			"Froid brassé|FAN_ASSISTED" })
	void onProductGivesTheCoolingSystemCodeOfARakutenValue(String raw, String expected) throws Exception {
		Product product = new Product(8422248097048L);
		addSourcedAttribute(product, "TYPE(S) DE FROID", raw, "rakuten.com");

		service.onProduct(product, realVerticals.getConfigById("refrigerator"));

		assertThat(product.getAttributes().getIndexed().get("COOLING_SYSTEM").getValue()).isEqualTo(expected);
	}

	/**
	 * GOU-5017: the alternative of the product hero compares fridges of the same installation type. EPREL gives it in
	 * DESIGNTYPE and wins over the merchant wording, whichever raw attribute comes first.
	 */
	@ParameterizedTest
	@CsvSource({ "BUILT_IN", "FREE_STANDING" })
	void onProductReadsTheInstallationTypeOfARefrigeratorFromEprel(String designType) throws Exception {
		String[] eprel = { "DESIGNTYPE", designType, EprelCompletionService.EPREL_DS_NAME };
		String[] rakuten = { "TYPE DE POSE", "Pose libre", "rakuten.com" };

		for (Product product : List.of(productWithAttributesInOrder(eprel),
				productWithAttributesInOrder(eprel, rakuten), productWithAttributesInOrder(rakuten, eprel))) {
			service.onProduct(product, realVerticals.getConfigById("refrigerator"));

			assertThat(product.getAttributes().getIndexed().get("INSTALLATION_TYPE").getValue()).isEqualTo(designType);
		}
	}

	private Product productWithClimateFlags(String datasource, String sn, String n, String st, String t) {
		Product product = new Product(123L);
		addSourcedAttribute(product, "CLIMATECLASSSN", sn, datasource);
		addSourcedAttribute(product, "CLIMATECLASSN", n, datasource);
		addSourcedAttribute(product, "CLIMATECLASSST", st, datasource);
		addSourcedAttribute(product, "CLIMATECLASST", t, datasource);
		return product;
	}

	/**
	 * GOU-2998: the energy class goes through the same matching in every vertical (air conditioners override the
	 * attribute). A class written in a sentence was read as the first letter found inside a word: "Energy class B" as
	 * A (in CLASS), "Classe énergétique F" as E (in ÉNERGÉTIQUE), "Non classé" as A.
	 */
	@ParameterizedTest
	@MethodSource("energyClassCases")
	void energyClassIsReadAsAWholeWord(String vertical, String raw, String expected) throws Exception {
		AttributeConfig energyClass = realAttribute(vertical, "CLASSE_ENERGY");

		if (expected == null) {
			assertThatThrownBy(() -> service.parseValue(raw, energyClass, verticalConfig))
					.isInstanceOf(ValidationException.class);
		} else {
			assertThat(service.parseValue(raw, energyClass, verticalConfig)).isEqualTo(expected);
		}
	}

	static Stream<Arguments> energyClassCases() {
		List<String[]> cases = List.of(new String[] { "A+++", "A+++" }, new String[] { "A++", "A++" },
				new String[] { "A+", "A+" }, new String[] { "A", "A" }, new String[] { "a", "A" },
				new String[] { "G", "G" }, new String[] { "Classe A++", "A++" }, new String[] { "Classe A", "A" },
				new String[] { "A+++ -10%", "A+++" }, new String[] { "APPP", "A+++" }, new String[] { "A ++", "A++" },
				new String[] { "A-40%", "A" }, new String[] { "Classe énergétique : E", "E" },
				new String[] { "Classe énergétique F", "F" }, new String[] { "Energy class B", "B" },
				new String[] { "A+++10%", "A+++" }, new String[] { "A+++E", "A+++" }, new String[] { "A++2", "A++" },
				new String[] { "A+2", "A+" }, new String[] { "Non classé", null }, new String[] { "Inconnue", null });
		return Stream.of("air-conditioner", "dishwasher", "freezer", "oven", "refrigerator", "smartphones", "tv",
				"washing-machine", "wine-cooler")
				.flatMap(vertical -> cases.stream().map(c -> Arguments.of(vertical, c[0], c[1])));
	}

	/**
	 * GOU-2998: the smartphone repairability and drop classes have no CLASSE delete token: "Classe B" was read as A.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "EU_REPAIRABILITY_CLASS|A|A", "EU_REPAIRABILITY_CLASS|E|E",
			"EU_REPAIRABILITY_CLASS|Classe B|B", "FREE_FALL_RELIABILITY_CLASS|C|C",
			"FREE_FALL_RELIABILITY_CLASS|Classe E|E" })
	void smartphoneClassIsReadAsAWholeWord(String key, String raw, String expected) throws Exception {
		AttributeConfig attribute = realAttribute("smartphones", key);

		assertThat(service.parseValue(raw, attribute, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * GOU-2998: a token found inside a longer token is ignored: SEMI-INTÉGRÉ was indexed INTÉGRÉ, the token listed
	 * first. Between two separate tokens, the first of the list keeps the sub-category pages as they were.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "dishwasher|INSTALLATION_TYPE|Semi-intégré|SEMI_INTEGRATED",
			"dishwasher|INSTALLATION_TYPE|Intégré|FULLY_INTEGRATED", "tv|DISPLAY_TECHNOLOGY|QD-OLED|QD_OLED",
			"tv|DISPLAY_TECHNOLOGY|Neo QLED|NEO_QLED", "tv|DISPLAY_TECHNOLOGY|LED|LED",
			"tv|DISPLAY_TECHNOLOGY|QLED Mini LED|QLED", "dishwasher|INSTALLATION_TYPE|Pose libre ou encastrable|FREE_STANDING",
			"oven|OVEN_CLEANING_MODE|Pyrolyse + hydrolyse|PYROLYSIS" })
	void tokenInsideALongerOneIsIgnored(String vertical, String key, String raw, String expected) throws Exception {
		AttributeConfig attribute = realAttribute(vertical, key);

		assertThat(service.parseValue(raw, attribute, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * EPREL sends true or false, Icecat Y or N: the filter listed TRUE, N and Y, and "false" was dropped as an empty
	 * placeholder, so VOICE_AVAILABLE only listed TRUE (MCP audit, 29/11/2026).
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "AUTO_BRIGHTNESS_CONTROL_AVAILABLE|true|YES",
			"AUTO_BRIGHTNESS_CONTROL_AVAILABLE|false|NO", "AUTO_BRIGHTNESS_CONTROL_AVAILABLE|Y|YES",
			"AUTO_BRIGHTNESS_CONTROL_AVAILABLE|N|NO", "VOICE_AVAILABLE|TRUE|YES", "VOICE_AVAILABLE|FALSE|NO",
			"VOICE_AVAILABLE|yes|YES", "VOICE_AVAILABLE|no|NO", "VOICE_AVAILABLE|Oui|YES" })
	void tvBooleanIsYesOrNo(String key, String raw, String expected) throws Exception {
		AttributeConfig attribute = realAttribute("tv", key);

		assertThat(service.parseValue(raw, attribute, verticalConfig)).isEqualTo(expected);
	}

	@Test
	void onProductIndexesTheEprelFalseOfVoiceAvailable() throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(realAttribute("tv", "VOICE_AVAILABLE")));
		Product product = new Product(123L);
		addSourcedAttribute(product, "VOICEAVAILABLE", "false", EprelCompletionService.EPREL_DS_NAME);

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("VOICE_AVAILABLE").getValue()).isEqualTo("NO");
	}

	/**
	 * The cleaning and drying indices of a dishwasher are ratios to a reference dishwasher (EU 2019/2022): 92 and 95
	 * (QLK-T18), or 2 and 3 (Kitchen Move BAT-WQP4-6204), are entry errors, not another scale (MCP audit, 29/11/2026).
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "DRYINGPERFORMANCEINDEXV2|92", "DRYINGPERFORMANCEINDEXV2|2",
			"DRYINGPERFORMANCEINDEXV2|0", "DRYINGPERFORMANCEINDEXV2|0.79", "CLEANINGPERFORMANCEINDEXV2|95",
			"CLEANINGPERFORMANCEINDEXV2|3", "CLEANINGPERFORMANCEINDEXV2|1.95", "CLEANINGPERFORMANCEINDEXV2|0.5" })
	void implausibleDishwasherPerformanceIndexIsRejected(String key, String raw) throws Exception {
		AttributeConfig index = realAttribute("dishwasher", key);

		assertThatThrownBy(() -> service.parseValue(raw, index, verticalConfig))
				.isInstanceOf(ValidationException.class);
	}

	/**
	 * EPREL powerDelayStart is the power drawn in delay start mode, in W (3.99 W for the Hisense HV642A65, EPREL
	 * 2644214): it was shown as a "Départ différé" in hours.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "3.99|3.99", "3,99|3.99", "0.5 W|0.5", "500 mW|0.5" })
	void delayStartPowerIsReadInWatts(String raw, String expected) throws Exception {
		AttributeConfig delayStart = realAttribute("dishwasher", "POWERDELAYSTART");

		assertThat(delayStart.getSuffix().get("default")).isEqualTo("W");
		assertThat(delayStart.getUnit()).isNull();
		assertThat(delayStart.getName().get("fr")).isEqualTo("Consommation en départ différé");
		assertThat(service.parseValue(raw, delayStart, verticalConfig)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "DRYINGPERFORMANCEINDEXV2|0.86|0.86", "DRYINGPERFORMANCEINDEXV2|1.605|1.605",
			"DRYINGPERFORMANCEINDEXV2|1,07|1.07", "DRYINGPERFORMANCEINDEXV2|0.8|0.8",
			"CLEANINGPERFORMANCEINDEXV2|1.125|1.125", "CLEANINGPERFORMANCEINDEXV2|1.9|1.9" })
	void plausibleDishwasherPerformanceIndexIsKept(String key, String raw, String expected) throws Exception {
		AttributeConfig index = realAttribute("dishwasher", key);

		assertThat(service.parseValue(raw, index, verticalConfig)).isEqualTo(expected);
	}

	/**
	 * EPREL sends the refrigerant as free text: the air-conditioner filter listed R32 next to R-32, R290 next to R-290
	 * and R410A next to R-410A (MCP audit, 29/11/2026). One canonical name, without hyphen or space (GOU-2999).
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "R-32|R32", "r-32|R32", "R 32|R32", "' R32 '|R32", "R32|R32", "R-290|R290",
			"r290|R290", "R  290|R290", "R-410A|R410A", "r-410a|R410A", "R 410A|R410A", "R-410 A|R410A",
			"R410A|R410A" })
	void refrigerantNameIsCanonical(String raw, String expected) throws Exception {
		AttributeConfig refrigerant = realAttribute("air-conditioner", "REFRIGERANT_NAME");

		assertThat(service.parseValue(raw, refrigerant, verticalConfig)).isEqualTo(expected);
	}

	@Test
	void onProductIndexesTheEprelRefrigerantWithoutHyphen() throws Exception {
		verticalConfig.getAttributesConfig()
				.setConfigs(List.of(realAttribute("air-conditioner", "REFRIGERANT_NAME")));
		Product product = new Product(123L);
		addSourcedAttribute(product, "REFRIGERANTNAME", "R-32", EprelCompletionService.EPREL_DS_NAME);

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("REFRIGERANT_NAME").getValue()).isEqualTo("R32");
	}

	@Test
	void onProductIndexesTheSpinSpeedWithItsThousands() throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(realAttribute("washing-machine", "SPIN_SPEED")));
		Product product = new Product(123L);
		addSourcedAttribute(product, "VITESSE D'ESSORAGE", "1 400 tr/min", "some-merchant.com");

		service.onProduct(product, verticalConfig);

		IndexedAttribute spinSpeed = product.getAttributes().getIndexed().get("SPIN_SPEED");
		assertThat(spinSpeed.getValue()).isEqualTo("1400");
		assertThat(spinSpeed.getNumericValue()).isEqualTo(1400.0);
	}

	/**
	 * GOU-2315: EPREL sends the hourly consumption of an air conditioner without a unit, in kWh/h; the shipped
	 * {@code sourceUnits} reads it in watts. A unitless Icecat value of the same attribute stays in watts.
	 */
	@Test
	void onProductReadsTheUnitlessEprelHourlyConsumptionInKilowatts() throws Exception {
		verticalConfig.getAttributesConfig()
				.setConfigs(List.of(realAttribute("air-conditioner", "POWER_CONSUMPTION_TYPICAL")));
		Product eprel = new Product(123L);
		addSourcedAttribute(eprel, "coolingCharacteristics-hourlyElectricityConsumption", "1.1",
				EprelCompletionService.EPREL_DS_NAME);
		Product icecat = new Product(124L);
		addSourcedAttribute(icecat, "CONSOMMATION ELECTRIQUE TYPIQUE", "950", "icecat.biz");

		service.onProduct(eprel, verticalConfig);
		service.onProduct(icecat, verticalConfig);

		IndexedAttribute fromEprel = eprel.getAttributes().getIndexed().get("POWER_CONSUMPTION_TYPICAL");
		assertThat(fromEprel.getValue()).isEqualTo("1100");
		assertThat(fromEprel.getNumericValue()).isEqualTo(1100.0);
		assertThat(fromEprel.getSource()).extracting(SourcedAttribute::getCleanedValue).containsExactly("1100");
		assertThat(icecat.getAttributes().getIndexed().get("POWER_CONSUMPTION_TYPICAL").getValue()).isEqualTo("950");
	}

	/**
	 * GOU-2315: a source that no longer parses (an energy in kWh) does not vote with the cleaned value left by an
	 * earlier aggregation, even when its datasource ranks first.
	 */
	@Test
	void onProductDropsTheStaleCleanedValueOfASourceThatNoLongerParses() throws Exception {
		verticalConfig.getAttributesConfig()
				.setConfigs(List.of(realAttribute("air-conditioner", "POWER_CONSUMPTION_TYPICAL")));
		Product product = new Product(123L);
		addSourcedAttribute(product, "CONSOMMATION ELECTRIQUE TYPIQUE", "950 W", "icecat.biz");
		SourcedAttribute energy = new SourcedAttribute(new Attribute("CONSOMMATION ELECTRIQUE TYPIQUE", "0,5 kWh"),
				EprelCompletionService.EPREL_DS_NAME);
		energy.setCleanedValue("0.5");
		product.getAttributes().getAll().get("CONSOMMATION ELECTRIQUE TYPIQUE").addSourceAttribute(energy);

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("POWER_CONSUMPTION_TYPICAL").getValue()).isEqualTo("950");
	}

	/**
	 * GOU-2276: the empty-placeholder test ran before the mappings and its list holds "false", so the
	 * {@code "FALSE": "NON"} mapping of BATTERY_USER_REPLACEABLE (now NO) never applied and only "OUI" was indexed.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "false|NO", "true|YES" })
	void onProductMapsTheEprelBooleanOfBatteryUserReplaceable(String eprelValue, String expected) throws Exception {
		verticalConfig.getAttributesConfig()
				.setConfigs(List.of(realAttribute("smartphones", "BATTERY_USER_REPLACEABLE")));
		Product product = new Product(123L);
		addSourcedAttribute(product, "BATTERYUSERREPLACEABLE", eprelValue, EprelCompletionService.EPREL_DS_NAME);

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("BATTERY_USER_REPLACEABLE").getValue())
				.isEqualTo(expected);
	}

	/** GOU-3046: the Icecat Y/N cool door and child lock become YES/NO and no longer feed the display text. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "PORTE FROIDE|Y|COOL_DOOR|YES", "SECURITE ENFANT|N|CHILD_LOCK|NO" })
	void onProductIndexesTheIcecatBooleansOfOvenSafety(String rawName, String value, String key, String expected)
			throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(realAttribute("oven", "COOL_DOOR"),
				realAttribute("oven", "CHILD_LOCK"), realAttribute("oven", "DISPOSITIF_DE_SECURITE")));
		Product product = new Product(123L);
		addSourcedAttribute(product, rawName, value, IcecatConstants.DATASOURCE_NAME);

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get(key).getValue()).isEqualTo(expected);
		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("DISPOSITIF_DE_SECURITE");
	}

	/** GOU-3046: DISPOSITIF_DE_SECURITE is a display text; a bare boolean is not indexed. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Gifam cool door|COOL_DOOR",
			"Indicateur de chaleur résiduelle (table de cuisson)|INDICATEUR DE CHALEUR RÉSIDUELLE",
			"Verrou de porte|DOOR_LOCK", "Auto stop system|AUTO_SHUTOFF", "Y|", "NON|" })
	void parseValueGroupsTheOvenSecurityText(String raw, String expected) throws Exception {
		AttributeConfig attribute = realAttribute("oven", "DISPOSITIF_DE_SECURITE");

		assertThat(service.parseValue(raw, attribute, verticalConfig)).isEqualTo(expected == null ? "" : expected);
	}

	/**
	 * GOU-2276: with a custom parser, the value of a key fed by two raw attributes was the parse of whichever raw
	 * attribute the HashMap returned last, instead of an election over all the sources merged under the key.
	 */
	@Test
	void onProductElectsTheSameWeightWhicheverRawAttributeComesFirst() throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(realAttribute("washing-machine", "WEIGHT")));

		Product merchantFirst = productWithAttributesInOrder(
				new String[] { "POIDS", "72 kg", "some-merchant.com" },
				new String[] { "WEIGHT", "70.5 kg", IcecatConstants.DATASOURCE_NAME });
		Product icecatFirst = productWithAttributesInOrder(
				new String[] { "WEIGHT", "70.5 kg", IcecatConstants.DATASOURCE_NAME },
				new String[] { "POIDS", "72 kg", "some-merchant.com" });

		service.onProduct(merchantFirst, verticalConfig);
		service.onProduct(icecatFirst, verticalConfig);

		IndexedAttribute weightMerchantFirst = merchantFirst.getAttributes().getIndexed().get("WEIGHT");
		IndexedAttribute weightIcecatFirst = icecatFirst.getAttributes().getIndexed().get("WEIGHT");
		assertThat(weightMerchantFirst.sourcesCount()).isEqualTo(2);
		assertThat(weightIcecatFirst.sourcesCount()).isEqualTo(2);
		assertThat(weightMerchantFirst.getValue()).isEqualTo(weightIcecatFirst.getValue());
		assertThat(weightMerchantFirst.getNumericValue()).isEqualTo(weightIcecatFirst.getNumericValue());
		// Both readings are equally confident: the trusted Icecat source is offered first and wins the tie
		assertThat(weightMerchantFirst.getNumericValue()).isEqualTo(70.5);
	}

	/**
	 * GOU-2276: {@code Product.akaBrands()} returns a filtered copy, so clearing it left the stored alternate brands
	 * untouched and a brand excluded after ingestion stayed in akaBrands.
	 */
	@Test
	void onProductDropsANewlyExcludedBrandFromAkaBrands() throws Exception {
		Product product = new Product(123L);
		product.addBrand("first-merchant.com", "Brand", null, null);
		product.addBrand("old-merchant.com", "Old brand", null, null);
		product.addBrand("other-merchant.com", "Other brand", null, null);
		assertThat(product.getAkaBrands()).containsEntry("old-merchant.com", "OLD BRAND");
		verticalConfig.setBrandsExclusion(Set.of("OLD BRAND"));

		service.onProduct(product, verticalConfig);

		assertThat(product.brand()).isEqualTo("BRAND");
		assertThat(product.getAkaBrands()).containsExactly(Map.entry("other-merchant.com", "OTHER BRAND"));
	}

	/**
	 * GOU-3006: an Awin advertiser name stored as brand before GOU-2991 is dropped at re-aggregation by the default
	 * exclusions, and a brand offered by another datasource takes the referentiel slot.
	 */
	@Test
	void onProductDropsAStoredMerchantBrandExcludedByDefault() throws Exception {
		Product product = new Product(123L);
		product.addBrand("manomano.fr", "MANOMANO FR", null, null);
		product.addBrand("fnac.com", "Fnac FR", null, null);
		product.addBrand("darty.com", "Bosch", null, null);
		assertThat(product.brand()).isEqualTo("MANOMANO FR");

		service.onProduct(product, realVerticals.getConfigByIdOrDefault(null));

		assertThat(product.brand()).isEqualTo("BOSCH");
		assertThat(product.getAkaBrands()).isEmpty();
	}

	/**
	 * GOU-4051: a marketplace seller taken as brand by the first source (0840023259609, a Motorola Razr stored as
	 * MULAN COSMETIC; 0840353922273, a Google Pixel stored as SUPERMERCHANTPL) gives the slot to the maker's brand
	 * offered by another merchant.
	 */
	@Test
	void onProductDropsAStoredMarketplaceSellerBrand() throws Exception {
		VerticalConfig smartphones = realVerticals.getConfigById("smartphones");
		Product razr = new Product(840023259609L);
		razr.addBrand(null, "MULAN COSMETIC", null, null);
		razr.addBrand("rueducommerce.fr", "Motorola", null, null);
		Product pixel = new Product(840353922273L);
		pixel.addBrand(null, "SUPERMERCHANTPL", null, null);
		pixel.addBrand("e.leclerc", "Google", null, null);
		Product sellerOnly = new Product(8445648341085L);
		sellerOnly.addBrand(null, "SuperMerchantEU", null, null);
		sellerOnly.addBrand("joom.com", "TechSales", null, null);

		service.onProduct(razr, smartphones);
		service.onProduct(pixel, smartphones);
		service.onProduct(sellerOnly, realVerticals.getConfigByIdOrDefault(null));

		assertThat(razr.brand()).isEqualTo("MOTOROLA");
		assertThat(razr.getAkaBrands()).isEmpty();
		assertThat(pixel.brand()).isEqualTo("GOOGLE");
		assertThat(sellerOnly.brand()).isNullOrEmpty();
		assertThat(sellerOnly.getAkaBrands()).isEmpty();
	}

	/** GOU-3006: verticals inherit the default merchant exclusions, and a real brand is kept. */
	@Test
	void onProductKeepsARealBrandWithTheVerticalExclusions() throws Exception {
		VerticalConfig washingMachine = realVerticals.getConfigById("washing-machine");
		assertThat(washingMachine.getBrandsExclusion()).contains("MANOMANO FR", "FNAC FR", "CDISCOUNT FR");
		Product merchantOnly = new Product(1L);
		merchantOnly.addBrand(null, "CDISCOUNT FR", null, null);
		Product realBrand = new Product(2L);
		realBrand.addBrand("cdiscount.com", "Samsung", null, null);

		service.onProduct(merchantOnly, washingMachine);
		service.onProduct(realBrand, washingMachine);

		assertThat(merchantOnly.brand()).isNullOrEmpty();
		assertThat(realBrand.brand()).isEqualTo("SAMSUNG");
	}

	/** GOU-3006: exclusions are compared after the brand normalisation, whatever their case or accents. */
	@Test
	void onProductComparesExclusionsCaseAndAccentInsensitively() throws Exception {
		Product product = new Product(123L);
		product.addBrand(null, "MANOMANO FR", null, null);
		verticalConfig.setBrandsExclusion(Set.of("ManoMano  Fr", "Générique"));

		service.onProduct(product, verticalConfig);
		product.addBrand("shop.com", "generique", verticalConfig.getBrandsExclusion(), null);

		assertThat(product.brand()).isNullOrEmpty();
	}

	/**
	 * GOU-2295: three merchants vote X, one source votes Y. X wins by votes unless the attribute lists Y's source
	 * in {@code preferredSources}; without the field, eprel and icecat.biz keep their rank.
	 */
	@Test
	void onProductElectsTheValueOfAPreferredSourceOverTheVotes() throws Exception {
		Product byVotes = productWithRegulatorAndThreeMerchants();
		Product preferred = productWithRegulatorAndThreeMerchants();

		verticalConfig.getAttributesConfig().setConfigs(List.of(indexAttribute(null)));
		service.onProduct(byVotes, verticalConfig);
		verticalConfig.getAttributesConfig().setConfigs(List.of(indexAttribute(List.of("regulator"))));
		service.onProduct(preferred, verticalConfig);

		assertThat(byVotes.getAttributes().getIndexed().get("INDEX").getValue()).isEqualTo("5");
		assertThat(preferred.getAttributes().getIndexed().get("INDEX").getValue()).isEqualTo("8");
	}

	@Test
	void onProductKeepsEprelFirstWithoutPreferredSources() throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(indexAttribute(null)));
		Product product = productWithRegulatorAndThreeMerchants();
		addSourcedAttribute(product, "D", "9", EprelCompletionService.EPREL_DS_NAME);

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("INDEX").getValue()).isEqualTo("9");
	}

	/**
	 * GOU-3830: Icecat's repairability index differs from the FR registry (Rowenta 03221616093119: 9.5 against 9.8).
	 * The shipped configuration excludes icecat.biz: the registry value wins, and Icecat alone gives no value.
	 */
	@Test
	void onProductNeverTakesTheRepairabilityIndexFromIcecat() throws Exception {
		VerticalConfig dishwasher = realVerticals.getConfigById("dishwasher");
		Product both = productWithAttributesInOrder(
				new String[] { "L’INDICE DE RÉPARABILITÉ", "9.5", "icecat.biz" },
				new String[] { "REPAIRABILITY_INDEX", "9.8", "fr-indice-reparabilite" });
		Product icecatOnly = productWithAttributesInOrder(
				new String[] { "L’INDICE DE RÉPARABILITÉ", "9.5", "icecat.biz" });

		service.onProduct(both, dishwasher);
		service.onProduct(icecatOnly, dishwasher);

		IndexedAttribute elected = both.getAttributes().getIndexed().get("REPAIRABILITY_INDEX");
		assertThat(elected.getValue()).isEqualTo("9.8");
		assertThat(elected.getSource()).extracting(SourcedAttribute::getDataSourcename)
				.containsExactly("fr-indice-reparabilite");
		assertThat(icecatOnly.getAttributes().getIndexed()).doesNotContainKey("REPAIRABILITY_INDEX");
		// The raw attribute keeps the Icecat contribution: only the election ignores it.
		assertThat(icecatOnly.getAttributes().getAll()).containsKey("L’INDICE DE RÉPARABILITÉ");
	}

	/** GOU-3830: an excluded source is left out even when it shares one raw attribute with an allowed source. */
	@Test
	void onProductLeavesOutAnExcludedSourceOfASharedRawAttribute() throws Exception {
		AttributeConfig config = indexAttribute(null);
		config.setExcludedSources(List.of("ICECAT.BIZ"));
		verticalConfig.getAttributesConfig().setConfigs(List.of(config));
		Product product = new Product(123L);
		ProductAttribute attribute = new ProductAttribute();
		attribute.setName("A");
		attribute.addSourceAttribute(new SourcedAttribute(new Attribute("A", "9"), "icecat.biz"));
		attribute.addSourceAttribute(new SourcedAttribute(new Attribute("A", "7"), "shop-a.com"));
		product.getAttributes().getAll().put("A", attribute);

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("INDEX").getValue()).isEqualTo("7");
		assertThat(attribute.getSource()).hasSize(2);
	}

	/**
	 * GOU-3830: a product indexed with an Icecat value before the exclusion loses it at the next aggregation, since
	 * indexed attributes are rebuilt from the raw ones.
	 */
	@Test
	void onProductDropsAnIcecatValueIndexedBeforeTheExclusion() throws Exception {
		AttributeConfig config = indexAttribute(null);
		verticalConfig.getAttributesConfig().setConfigs(List.of(config));
		Product product = productWithAttributesInOrder(new String[] { "A", "9", "icecat.biz" });
		service.onProduct(product, verticalConfig);
		assertThat(product.getAttributes().getIndexed().get("INDEX").getValue()).isEqualTo("9");

		config.setExcludedSources(List.of("icecat.biz"));
		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("INDEX");
	}

	/** GOU-3830: without {@code excludedSources}, Icecat still contributes and wins over a lone merchant. */
	@Test
	void onProductKeepsIcecatWithoutExcludedSources() throws Exception {
		verticalConfig.getAttributesConfig().setConfigs(List.of(indexAttribute(null)));
		Product product = productWithAttributesInOrder(
				new String[] { "A", "5", "shop-a.com" },
				new String[] { "B", "9", "icecat.biz" });

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("INDEX").getValue()).isEqualTo("9");
	}

	/**
	 * ADR 0024: a source class the matrix does not list for the key neither votes nor gives a value. It is the
	 * choice of the matrix, not a rejection: nothing is counted (GOU-3908).
	 */
	@Test
	void onProductRejectsASourceClassTheMatrixDoesNotAdmit() throws Exception {
		AttributeConfig config = indexAttribute(List.of("eprel"));
		config.setGovernance(governance(List.of(SourceClass.of(SourceKind.EPREL), SourceClass.of(SourceKind.ICECAT)),
				null, null));
		verticalConfig.getAttributesConfig().setConfigs(List.of(config));
		Product product = productWithAttributesInOrder(
				new String[] { "A", "5", "shop-a.com" },
				new String[] { "B", "5", "shop-b.com" },
				new String[] { "C", "9", "icecat.biz" });
		Product merchantsOnly = productWithAttributesInOrder(new String[] { "A", "5", "shop-a.com" });

		service.onProduct(product, verticalConfig);
		service.onProduct(merchantsOnly, verticalConfig);

		IndexedAttribute elected = product.getAttributes().getIndexed().get("INDEX");
		assertThat(elected.getValue()).isEqualTo("9");
		assertThat(elected.getSource()).extracting(SourcedAttribute::getDataSourcename).containsExactly("icecat.biz");
		assertThat(merchantsOnly.getAttributes().getIndexed()).doesNotContainKey("INDEX");
		assertThat(service.rejectedValuesBySource()).isEmpty();
		assertThat(meterRegistry.find(AttributeRealtimeAggregationService.REJECTED_METRIC).counters()).isEmpty();
	}

	/** ADR 0024: a numeric value outside the range of the matrix is rejected, the other sources still vote. */
	@Test
	void onProductRejectsANumericValueOutsideTheRangeOfTheMatrix() throws Exception {
		AttributeConfig config = indexAttribute(null);
		config.setFilteringType(AttributeType.NUMERIC);
		config.setGovernance(governance(List.of(SourceClass.of(SourceKind.MERCHANT)), new MatrixRange(0.5, 6.0), null));
		verticalConfig.getAttributesConfig().setConfigs(List.of(config));
		Product product = productWithAttributesInOrder(
				new String[] { "A", "45", "shop-a.com" },
				new String[] { "B", "45", "shop-b.com" },
				new String[] { "C", "2.1", "shop-c.com" });

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("INDEX").getValue()).isEqualTo("2.1");
		assertThat(service.rejectedValuesBySource()).containsExactly(Map.entry("MERCHANT", 2L));
		assertThat(rejected("MERCHANT", "INDEX", "range")).isEqualTo(2.0);
	}

	/** ADR 0024: a value outside the allowedValues of an ENUM is rejected; alone, the attribute stays absent. */
	@Test
	void onProductRejectsAValueOutsideTheAllowedValuesOfTheMatrix() throws Exception {
		AttributeConfig config = indexAttribute(null);
		config.setGovernance(governance(List.of(SourceClass.of(SourceKind.MERCHANT)), null, Set.of("IPS", "OLED")));
		verticalConfig.getAttributesConfig().setConfigs(List.of(config));
		Product allowed = productWithAttributesInOrder(new String[] { "A", "oled", "shop-a.com" },
				new String[] { "B", "PLASMA", "shop-b.com" });
		Product outside = productWithAttributesInOrder(new String[] { "A", "PLASMA", "shop-a.com" });

		service.onProduct(allowed, verticalConfig);
		service.onProduct(outside, verticalConfig);

		assertThat(allowed.getAttributes().getIndexed().get("INDEX").getValue()).isEqualToIgnoringCase("OLED");
		assertThat(outside.getAttributes().getIndexed()).doesNotContainKey("INDEX");
		assertThat(rejected("MERCHANT", "INDEX", "allowedValues")).isEqualTo(2.0);
		assertThat(meterRegistry.find(AttributeRealtimeAggregationService.REJECTED_METRIC).counters()).hasSize(1);
	}

	/** ADR 0024: the legacy matrices end with ANY and declare no admitted values: the aggregation is unchanged. */
	@Test
	void onProductRejectsNothingWithTheLegacyMatrices() throws Exception {
		VerticalConfig tv = realVerticals.getConfigById("tv");
		assertThat(tv.getAttributesConfig().getAttributeConfigByKey("WEIGHT").getGovernance().status())
				.isEqualTo(MatrixStatus.LEGACY);
		Product product = productWithAttributesInOrder(
				new String[] { "POIDS", "12 kg", "shop-a.com" },
				new String[] { "WEIGHT", "12000 g", "icecat.biz" },
				new String[] { "COULEUR", "Noir", "rakuten.com" });

		service.onProduct(product, tv);

		assertThat(product.getAttributes().getIndexed()).containsKeys("WEIGHT", "COLOR");
		assertThat(service.rejectedValuesBySource()).isEmpty();
	}

	/**
	 * ADR 0024: a value read from the offer titles needs TITLE_RULES in the sources of the matrix, and its range.
	 * WEIGHT with sources [ICECAT, MERCHANT]: the title "15 kg" is not indexed.
	 */
	@Test
	void onProductRejectsATitleValueTheMatrixDoesNotAdmit() throws Exception {
		AttributeConfig weight = weight();
		AttributeTitleExtractionConfig titleExtraction = new AttributeTitleExtractionConfig();
		titleExtraction.setPatterns(List.of("(?<value>\\d+)\\s?kg"));
		weight.setTitleExtraction(titleExtraction);
		verticalConfig.getAttributesConfig().setConfigs(List.of(weight));
		MatrixRange range = new MatrixRange(0.5, 6.0);

		weight.setGovernance(governance(List.of(SourceClass.of(SourceKind.ICECAT), SourceClass.of(SourceKind.MERCHANT)),
				range, null));
		Product titleRulesNotListed = productWithOfferNames("Aspirateur traîneau 15 kg");
		service.onProduct(titleRulesNotListed, verticalConfig);

		weight.setGovernance(governance(List.of(SourceClass.of(SourceKind.ICECAT), SourceClass.of(SourceKind.MERCHANT),
				SourceClass.of(SourceKind.TITLE_RULES)), range, null));
		Product outsideRange = productWithOfferNames("Aspirateur traîneau 15 kg");
		Product admitted = productWithOfferNames("Aspirateur traîneau 4 kg");
		service.onProduct(outsideRange, verticalConfig);
		service.onProduct(admitted, verticalConfig);

		assertThat(titleRulesNotListed.getAttributes().getIndexed()).doesNotContainKey("WEIGHT");
		assertThat(outsideRange.getAttributes().getIndexed()).doesNotContainKey("WEIGHT");
		assertThat(admitted.getAttributes().getIndexed().get("WEIGHT").getNumericValue()).isEqualTo(4.0);
		assertThat(service.rejectedValuesBySource()).containsExactly(Map.entry("TITLE_RULES", 1L));
		assertThat(rejected("TITLE_RULES", "WEIGHT", "range")).isEqualTo(1.0);
	}

	/**
	 * GOU-3908: a governed matrix without TITLE_RULES does not even read the offer titles, so there is no rejection
	 * to count or log for each product.
	 */
	@Test
	void onProductDoesNotReadTheTitlesWhenTheMatrixDoesNotListTitleRules() throws Exception {
		AttributeConfig weight = weight();
		AttributeTitleExtractionConfig titleExtraction = new AttributeTitleExtractionConfig();
		titleExtraction.setPatterns(List.of("(?<value>\\d+)\\s?kg"));
		weight.setTitleExtraction(titleExtraction);
		weight.setGovernance(governance(List.of(SourceClass.of(SourceKind.ICECAT), SourceClass.of(SourceKind.MERCHANT)),
				new MatrixRange(0.5, 6.0), null));
		verticalConfig.getAttributesConfig().setConfigs(List.of(weight));
		AttributeRealtimeAggregationService spied = Mockito.spy(service);
		Product product = productWithOfferNames("Aspirateur traîneau 15 kg");

		spied.onProduct(product, verticalConfig);

		Mockito.verify(spied, Mockito.never()).extractFromOfferNames(Mockito.any(), Mockito.any(), Mockito.any());
		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("WEIGHT");
		assertThat(spied.rejectedValuesBySource()).isEmpty();
		assertThat(meterRegistry.find(AttributeRealtimeAggregationService.REJECTED_METRIC).counters()).isEmpty();
	}

	/** ADR 0024: a derived value (COMPUTED) outside the range of the matrix is rejected. */
	@Test
	void onProductRejectsADerivedValueOutsideTheRangeOfTheMatrix() throws Exception {
		AttributeConfig weight = weight();
		weight.setGovernance(governance(List.of(SourceClass.of(SourceKind.MERCHANT), SourceClass.of(SourceKind.COMPUTED)),
				new MatrixRange(0.5, 6.0), null));
		verticalConfig.getAttributesConfig().setConfigs(List.of(weight));

		weight.setValueDerivation(new AttributeValueDerivationConfig("12", null, null, List.of("aspirateur"), null,
				null, null, null, null, null));
		Product outsideRange = productWithCategory("Aspirateurs traîneaux");
		service.onProduct(outsideRange, verticalConfig);

		weight.setValueDerivation(new AttributeValueDerivationConfig("4", null, null, List.of("aspirateur"), null,
				null, null, null, null, null));
		Product admitted = productWithCategory("Aspirateurs traîneaux");
		service.onProduct(admitted, verticalConfig);

		assertThat(outsideRange.getAttributes().getIndexed()).doesNotContainKey("WEIGHT");
		assertThat(admitted.getAttributes().getIndexed().get("WEIGHT").getValue()).isEqualTo("4");
		assertThat(service.rejectedValuesBySource()).containsExactly(Map.entry("COMPUTED", 1L));
		assertThat(rejected("COMPUTED", "WEIGHT", "range")).isEqualTo(1.0);
		assertThat(meterRegistry.find(AttributeRealtimeAggregationService.REJECTED_METRIC)
				.tag("sourceClass", "CATEGORY").counters()).isEmpty();
	}

	/**
	 * ADR 0024: a governed matrix [MERCHANT, ICECAT] compiles to the order ["*", "icecat.biz"]: the merchant value
	 * is elected against Icecat, where the default order (eprel, icecat.biz) would elect Icecat.
	 */
	@Test
	void onProductElectsInTheOrderOfAGovernedMatrix() throws Exception {
		AttributeConfig config = indexAttribute(List.of(SourcableAttribute.OTHER_SOURCES, "icecat.biz"));
		config.setGovernance(governance(List.of(SourceClass.of(SourceKind.MERCHANT), SourceClass.of(SourceKind.ICECAT)),
				null, null));
		verticalConfig.getAttributesConfig().setConfigs(List.of(config));
		Product product = productWithAttributesInOrder(
				new String[] { "C", "9", "icecat.biz" },
				new String[] { "A", "5", "shop-a.com" });

		service.onProduct(product, verticalConfig);

		assertThat(product.getAttributes().getIndexed().get("INDEX").getValue()).isEqualTo("5");
		assertThat(service.rejectedValuesBySource()).isEmpty();
	}

	/** @return the count of {@code nudger.attributes.rejected} for these tags, 0 when never incremented */
	private double rejected(String sourceClass, String key, String reason) {
		Counter counter = meterRegistry.find(AttributeRealtimeAggregationService.REJECTED_METRIC)
				.tags("sourceClass", sourceClass, "key", key, "reason", reason).counter();
		return counter == null ? 0 : counter.count();
	}

	private static AttributeConfig weight() {
		AttributeConfig weight = new AttributeConfig();
		weight.setKey("WEIGHT");
		weight.setFilteringType(AttributeType.NUMERIC);
		return weight;
	}

	private Product productWithOfferNames(String... offerNames) {
		Product product = productWithAttributesInOrder();
		product.setOfferNames(new HashSet<>(List.of(offerNames)));
		return product;
	}

	private Product productWithCategory(String category) {
		Product product = productWithAttributesInOrder();
		product.setCategoriesByDatasources(new HashMap<>(Map.of("shop-a.com", category)));
		return product;
	}

	private static AttributeGovernance governance(List<SourceClass> sources, MatrixRange range,
			Set<String> allowedValues) {
		return new AttributeGovernance(MatrixStatus.GOVERNED, sources, null, range, allowedValues, List.of(), null);
	}

	private static AttributeConfig indexAttribute(List<String> preferredSources) {
		AttributeConfig config = new AttributeConfig();
		config.setKey("INDEX");
		config.setSynonyms(Map.of("all", Set.of("A", "B", "C", "D")));
		config.setPreferredSources(preferredSources);
		return config;
	}

	private Product productWithRegulatorAndThreeMerchants() {
		return productWithAttributesInOrder(
				new String[] { "A", "5", "shop-a.com" },
				new String[] { "B", "5", "shop-b.com" },
				new String[] { "C", "5", "shop-c.com" },
				new String[] { "D", "8", "regulator" });
	}

	/**
	 * Builds a product whose raw attributes are visited in the given order, each one being
	 * {@code {name, value, datasource}}.
	 */
	private Product productWithAttributesInOrder(String[]... attributes) {
		Product product = new Product(123L);
		product.getAttributes().setAll(new LinkedHashMap<>());
		for (String[] attribute : attributes) {
			addSourcedAttribute(product, attribute[0], attribute[1], attribute[2]);
		}
		return product;
	}

	/**
	 * GOU-2707: Rakuten's weight class "+ de 100 kg" was indexed as a 100 kg washing machine. A weight class is
	 * not a weight, and nothing is indexed.
	 */
	@Test
	void onProductDoesNotIndexAWeightClass() throws Exception {
		VerticalConfig washingMachine = realVerticals.getConfigById("washing-machine");
		Product product = new Product(123L);
		addSourcedAttribute(product, "POIDS", "+ de 100 kg", "rakuten.com");

		service.onProduct(product, washingMachine);

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("WEIGHT");
	}

	/**
	 * GOU-2707: a weight outside the plausible range of the vertical (8 kg, the capacity of a washing machine) does
	 * not vote; the plausible source is indexed.
	 */
	@Test
	void onProductIgnoresAWeightOutsideTheVerticalBounds() throws Exception {
		VerticalConfig washingMachine = realVerticals.getConfigById("washing-machine");
		Product product = new Product(123L);
		addSourcedAttribute(product, "WEIGHT", "8 kg", "icecat.biz");
		ProductAttribute poids = new ProductAttribute();
		poids.setName("POIDS");
		poids.addSourceAttribute(new SourcedAttribute(new Attribute("POIDS", "68 kg"), "some-merchant.com"));
		product.getAttributes().getAll().put("POIDS", poids);

		service.onProduct(product, washingMachine);

		IndexedAttribute weight = product.getAttributes().getIndexed().get("WEIGHT");
		assertThat(weight.getValue()).isEqualTo("68");
		assertThat(weight.getNumericValue()).isEqualTo(68.0);
	}

	/**
	 * GOU-2707: when every source is outside the plausible range, the attribute is not indexed, so neither the
	 * product page nor the ImpactScore uses it.
	 */
	@Test
	void onProductDoesNotIndexAnImplausibleWeight() throws Exception {
		VerticalConfig washingMachine = realVerticals.getConfigById("washing-machine");
		Product product = new Product(123L);
		addSourcedAttribute(product, "POIDS", "8 kg", "some-merchant.com");

		service.onProduct(product, washingMachine);

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("WEIGHT");
	}

	/**
	 * GOU-3095: the EPREL energy efficiency index of dishwashers and washing machines is indexed, as is the EEI of
	 * the washing cycle of washer-dryers ({@code ENERGYEFFICIENCYINDEXWASH}); the wash-and-dry cycle EEI is not.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "dishwasher|ENERGYEFFICIENCYINDEX|31.9", "washing-machine|ENERGYEFFICIENCYINDEX|51.5",
			"washing-machine|ENERGYEFFICIENCYINDEXWASH|38.9" })
	void onProductIndexesTheEprelEnergyEfficiencyIndex(String verticalId, String rawName, String value) throws Exception {
		Product product = new Product(123L);
		addSourcedAttribute(product, rawName, value, "eprel");
		addSourcedAttribute(product, "ENERGYEFFICIENCYINDEXWASHANDDRY", "60.0", "eprel");

		service.onProduct(product, realVerticals.getConfigById(verticalId));

		IndexedAttribute eei = product.getAttributes().getIndexed().get("ENERGY_EFFICIENCY_INDEX");
		assertThat(eei).as("ENERGY_EFFICIENCY_INDEX of %s", verticalId).isNotNull();
		assertThat(eei.getNumericValue()).isEqualTo(Double.parseDouble(value));
	}

	/**
	 * GOU-2707: the bounds of the vertical apply to an attribute without a dedicated parser, and take precedence
	 * over the {@code parser.minValue} / {@code parser.maxValue} of the attribute.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "45|45", "15|", "130|" })
	void onProductAppliesTheVerticalBoundsOfANumericAttribute(String raw, String expected) throws Exception {
		AttributeConfig noise = new AttributeConfig();
		noise.setKey("NOISE_LEVEL");
		noise.setFilteringType(AttributeType.NUMERIC);
		noise.setSynonyms(Map.of("all", Set.of("NIVEAU SONORE")));
		noise.getParser().setMaxValue(200.0);
		verticalConfig.getAttributesConfig().setConfigs(List.of(noise));
		verticalConfig.getParsers().getBounds().put("NOISE_LEVEL", new NumericBoundsConfig(20.0, 90.0));
		Product product = new Product(123L);
		addSourcedAttribute(product, "NIVEAU SONORE", raw, "some-merchant.com");

		service.onProduct(product, verticalConfig);

		IndexedAttribute indexed = product.getAttributes().getIndexed().get("NOISE_LEVEL");
		assertThat(indexed == null ? null : indexed.getValue()).isEqualTo(expected);
	}

	/**
	 * GOU-4589, GOU-4622: EPREL lists the conventional and the fan-forced consumption of an oven cavity, and an indexed
	 * attribute keeps one source per datasource, the first one read: the same record was indexed at 0.52 kWh for
	 * HOTPOINT HAO3 K78PSU1Z B and 0.73 for INDESIT IO 278P X (EPREL 2298100 and 2336187). The raw modes are no longer
	 * read; the consumption the EPREL completion keeps ({@code ovenEnergyConsumptionCycle}) is indexed, whatever the order.
	 */
	@Test
	void onProductIndexesTheKeptOvenConsumptionWhateverTheOrderOfTheEprelFields() throws Exception {
		for (boolean fanForcedFirst : new boolean[] { true, false }) {
			Product product = new Product(123L);
			product.getAttributes().setAll(new LinkedHashMap<>());
			if (fanForcedFirst) {
				addSourcedAttribute(product, "CAVITIES[0]-ENERGYCONSUMPTIONCYCLEFANFORCED", "0.73", "eprel");
			}
			addSourcedAttribute(product, "CAVITIES[0]-ENERGYCONSUMPTIONCYCLE", "0.52", "eprel");
			if (!fanForcedFirst) {
				addSourcedAttribute(product, "CAVITIES[0]-ENERGYCONSUMPTIONCYCLEFANFORCED", "0.73", "eprel");
			}
			addSourcedAttribute(product, "ovenEnergyConsumptionCycle", "0.52", "eprel");

			service.onProduct(product, realVerticals.getConfigById("oven"));

			IndexedAttribute consumption = product.getAttributes().getIndexed().get("OVEN_ENERGY_CONSUMPTION_CYCLE");
			assertThat(consumption.getNumericValue()).as("fan-forced first: %s", fanForcedFirst).isEqualTo(0.52);
			assertThat(consumption.getSource()).extracting(SourcedAttribute::getName)
					.containsExactly("ovenEnergyConsumptionCycle");
		}
	}

	/**
	 * GOU-4622: without the kept consumption (an inconsistent declaration, such as the 0.01 kWh of NIKKEI SN554WE), the
	 * raw EPREL modes give none.
	 */
	@Test
	void onProductDoesNotIndexTheRawEprelModesOfAnOvenCavity() throws Exception {
		Product product = new Product(123L);
		addSourcedAttribute(product, "CAVITIES[0]-ENERGYCONSUMPTIONCYCLE", "0.71", "eprel");
		addSourcedAttribute(product, "CAVITIES[0]-ENERGYCONSUMPTIONCYCLEFANFORCED", "0.01", "eprel");

		service.onProduct(product, realVerticals.getConfigById("oven"));

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("OVEN_ENERGY_CONSUMPTION_CYCLE");
	}

	/**
	 * GOU-4589: the plausible range of the vertical stays a second guard: an oven keeps a gas cavity consumption of 2.0
	 * to 2.4 kWh and a plausible electric one, never 0.01 nor the 5.65 MJ of a gas cavity read as kWh.
	 */
	@ParameterizedTest
	@CsvSource({ "0.44,0.44", "0.52,0.52", "1.3,1.3", "2.42,2.42", "0.01,", "5.65," })
	void onProductKeepsAPlausibleOvenCycleConsumption(String raw, Double expected) throws Exception {
		Product product = new Product(123L);
		addSourcedAttribute(product, "ovenEnergyConsumptionCycle", raw, "eprel");

		service.onProduct(product, realVerticals.getConfigById("oven"));

		IndexedAttribute consumption = product.getAttributes().getIndexed().get("OVEN_ENERGY_CONSUMPTION_CYCLE");
		assertThat(consumption == null ? null : consumption.getNumericValue()).isEqualTo(expected);
	}

	/**
	 * GOU-4589: the 0.8 efficiency index of a class B oven (ORBEGOZO HO 985) is not an index of Regulation 65/2014.
	 */
	@Test
	void onProductDoesNotIndexAnImplausibleOvenEfficiencyIndex() throws Exception {
		Product product = new Product(123L);
		addSourcedAttribute(product, "CAVITIES[0]-ENERGYEFFICIENCYINDEX", "0.8", "eprel");

		service.onProduct(product, realVerticals.getConfigById("oven"));

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("OVEN_ENERGY_EFFICIENCY_INDEX");
	}

	/**
	 * GOU-5385: a value the ImpactScore batch guard reported as impossible is no longer indexed, a value at the limit of
	 * the plausible range is, like the real extremes: the index 18.2 of the best machine and the 2.9 L of a mini
	 * dishwasher. GOU-5390: above 100 L, the water of a washing machine is the one of a wash and dry cycle.
	 */
	@ParameterizedTest(name = "{0} {1}: {3} -> {4}")
	@CsvSource(delimiter = '|', value = {
			"tv|POWER_CONSUMPTION_OFF|CONSOMMATION ELECTRIQUE (ARRET)|20|",
			"tv|POWER_CONSUMPTION_OFF|CONSOMMATION ELECTRIQUE (ARRET)|3|3",
			"tv|POWER_CONSUMPTION_OFF|CONSOMMATION ELECTRIQUE (ARRET)|3.1|",
			"tv|POWER_CONSUMPTION_OFF|CONSOMMATION ELECTRIQUE (ARRET)|0|0",
			// GOU-5744: 15 years stretched the scale of all the televisions, the next declared value is 11
			"tv|MINGUARANTEEDSUPPORTYEARS|MINGUARANTEEDSUPPORTYEARS|15|", // Continental Edison 3701542105884
			"tv|MINGUARANTEEDSUPPORTYEARS|MINGUARANTEEDSUPPORTYEARS|13|",
			"tv|MINGUARANTEEDSUPPORTYEARS|MINGUARANTEEDSUPPORTYEARS|12|12",
			"tv|MINGUARANTEEDSUPPORTYEARS|MINGUARANTEEDSUPPORTYEARS|11|11",
			"washing-machine|POWER_CONSUMPTION_OFF|POWEROFFMODE|72|", // Gorenje 3838782628047
			"washing-machine|POWER_CONSUMPTION_OFF|POWEROFFMODE|3|3",
			"washing-machine|POWER_CONSUMPTION_OFF|POWEROFFMODE|3.1|",
			"washing-machine|WATER_CONSUMPTION|WATERCONS|1|", // Beko 8690842372339
			"washing-machine|WATER_CONSUMPTION|WATERCONS|15|15",
			"washing-machine|WATER_CONSUMPTION|WATERCONS|80|80",
			"washing-machine|WATER_CONSUMPTION|WATERCONS|100|100",
			"washing-machine|WATER_CONSUMPTION|WATERCONS|101|",
			"washing-machine|WATER_CONSUMPTION|WATERCONS|140|",
			"washing-machine|WATER_CONSUMPTION|CONSOMMATION D'EAU PAR CYCLE|180|", // LG F174V92WRH, wash and dry
			"washing-machine|ENERGY_EFFICIENCY_INDEX|ENERGYEFFICIENCYINDEX|9|", // Cecotec 8435484024693
			"washing-machine|ENERGY_EFFICIENCY_INDEX|ENERGYEFFICIENCYINDEX|15|15",
			"washing-machine|ENERGY_EFFICIENCY_INDEX|ENERGYEFFICIENCYINDEX|18.2|18.2", // Samsung WF90H09C4S
			"washing-machine|ENERGY_EFFICIENCY_INDEX|ENERGYEFFICIENCYINDEX|150|150",
			"washing-machine|ENERGY_EFFICIENCY_INDEX|ENERGYEFFICIENCYINDEX|151|",
			// GOU-5611: information, not a criterion
			"washing-machine|ENERGY_CONSUMPTION_100_CYCLES|ENERGYCONSPER100CYCLE|0.49|", // kWh of a single cycle
			"washing-machine|ENERGY_CONSUMPTION_100_CYCLES|ENERGYCONSPER100CYCLE|17|17", // Samsung WF90H09C4S
			"washing-machine|ENERGY_CONSUMPTION_100_CYCLES|ENERGYCONSPER100CYCLE|101|101", // LG F71P12IX, 17 kg
			"washing-machine|ENERGY_CONSUMPTION_100_CYCLES|ENERGYCONSPER100CYCLE|103|", // tumble dryer
			"washing-machine|ENERGY_CONSUMPTION_100_CYCLES|CONSOMMATION D'ENERGIE POUR 100 CYCLES|377|", // wash and dry
			"dishwasher|ENERGY_CONSUMPTION_100_CYCLES|ENERGYCONSPER100CYCLE|103|103", // bound of washing machines only
			"dishwasher|WATER_CONSUMPTION|WATERCONS|1.9|", // Cecotec EU01_112754
			"dishwasher|WATER_CONSUMPTION|WATERCONS|2.5|2.5",
			"dishwasher|WATER_CONSUMPTION|WATERCONS|2.9|2.9", // DAAN TECH Bob
			"dishwasher|WATER_CONSUMPTION|WATERCONS|25|25",
			"dishwasher|WATER_CONSUMPTION|WATERCONS|26|" })
	void onProductKeepsOnlyThePlausibleValuesOfAnImpactScoreCriterion(String vertical, String key, String rawName,
			String raw, Double expected) throws Exception {
		Product product = new Product(123L);
		addSourcedAttribute(product, rawName, raw, "eprel");

		service.onProduct(product, realVerticals.getConfigById(vertical));

		IndexedAttribute indexed = product.getAttributes().getIndexed().get(key);
		assertThat(indexed == null ? null : indexed.getNumericValue()).isEqualTo(expected);
	}

	/**
	 * GOU-5758: the standby of Icecat (feature 2036) is not an off-mode power, in any vertical nor without vertical,
	 * whatever the order of the raw attributes. It is found by its feature id before its label, and a merchant gives the
	 * label alone. It does not feed POWER_CONSUMPTION_STANDBY either. The off mode of Icecat (feature 2034) and of EPREL
	 * stay, and so does the raw standby.
	 */
	@ParameterizedTest(name = "EPREL off {0}, Icecat off {1}, Icecat standby {2}, merchant standby {3} -> {4}")
	@CsvSource({
			", , 0.5, ,", // Haier H65M92FUX without EPREL
			"0, , 0.5, , 0", // Haier H65M92FUX
			", 0.3, 0.5, , 0.3",
			", 0.3, , , 0.3",
			", , , 0.5 W," }) // 123comparer.fr
	void onProductDoesNotReadTheIcecatStandbyAsAnOffModePower(String eprelOff, String icecatOff, String icecatStandby,
			String merchantStandby, Double expected) throws Exception {
		List<VerticalConfig> verticals = new ArrayList<>(realVerticals.getConfigsWithoutDefault());
		verticals.add(realVerticals.getDefaultConfig());
		List<String[]> attributes = new ArrayList<>();
		attributes.add(new String[] { "POWEROFFMODE", eprelOff, "eprel", null });
		attributes.add(new String[] { "CONSOMMATION ELECTRIQUE (ARRET)", icecatOff, "icecat.biz", "2034" });
		attributes.add(new String[] { "CONSOMMATION D'ENERGIE (MODE VEILLE)", icecatStandby, "icecat.biz", "2036" });
		attributes.add(new String[] { "CONSOMMATION D'ENERGIE (MODE VEILLE)", merchantStandby, "123comparer.fr", null });
		attributes.removeIf(attribute -> attribute[1] == null);
		int read = 0;
		for (VerticalConfig vertical : verticals) {
			if (vertical.getAttributesConfig().getAttributeConfigByKey("POWER_CONSUMPTION_OFF") == null) {
				continue;
			}
			read++;
			for (List<String[]> ordered : List.of(attributes, attributes.reversed())) {
				Product product = productWithAttributesInOrder(ordered.toArray(String[][]::new));
				for (String[] attribute : attributes) {
					if (attribute[3] != null) {
						product.getAttributes().getAll().get(attribute[0]).getSource()
								.forEach(source -> source.setIcecatTaxonomyId(Integer.valueOf(attribute[3])));
					}
				}
				// What the previous batch had stored goes away with this aggregation
				product.getAttributes().getIndexed().put("POWER_CONSUMPTION_OFF",
						new IndexedAttribute("POWER_CONSUMPTION_OFF", "0.5"));

				service.onProduct(product, vertical);

				Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
				IndexedAttribute off = indexed.get("POWER_CONSUMPTION_OFF");
				assertThat(off == null ? null : off.getNumericValue()).as(vertical.getId()).isEqualTo(expected);
				assertThat(indexed).as(vertical.getId()).doesNotContainKeys("POWER_CONSUMPTION_STANDBY",
						"USAGE_COST_YEAR");
				assertThat(product.getAttributes().getAll()).as(vertical.getId()).hasSize(attributes.size());
			}
		}
		assertThat(read).as("verticals read").isGreaterThanOrEqualTo(10);
	}

	/**
	 * GOU-5744: in the TV vertical, a networked standby below or equal to the standby is not provided, whatever the
	 * order of the raw attributes. The standby and the raw attribute stay.
	 */
	@ParameterizedTest(name = "{0}: networked {1} W, standby {2} W -> {3}")
	@CsvSource({
			"tv, 0, 0.5,", // Continental Edison 3701542105884
			"tv, 0.5, 2,", // Hisense 85E7S
			"tv, 0.3, 0.3,", // Smart Tech 24HN01V3CA, sold as not connected
			"tv, 0.6, 0.5, 0.6",
			"tv, 2, 0.5, 2",
			"tv, 0, 0,",
			"tv, 0, , 0" }) // no standby to compare with
	void onProductLeavesOutANetworkedStandbyNotAboveTheStandby(String vertical, String networked, String standby,
			Double expected) throws Exception {
		for (boolean networkedFirst : new boolean[] { true, false }) {
			Product product = new Product(123L);
			product.getAttributes().setAll(new LinkedHashMap<>());
			if (networkedFirst) {
				addSourcedAttribute(product, "POWERSTANDBYNETWORKED", networked, "eprel");
			}
			if (standby != null) {
				addSourcedAttribute(product, "POWERSTANDBY", standby, "eprel");
			}
			if (!networkedFirst) {
				addSourcedAttribute(product, "POWERSTANDBYNETWORKED", networked, "eprel");
			}

			service.onProduct(product, realVerticals.getConfigById(vertical));

			Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
			IndexedAttribute kept = indexed.get("POWER_CONSUMPTION_STANDBY_NETWORKD");
			assertThat(kept == null ? null : kept.getNumericValue()).as("networked first: %s", networkedFirst)
					.isEqualTo(expected);
			assertThat(indexed.containsKey("POWER_CONSUMPTION_STANDBY")).isEqualTo(standby != null);
			assertThat(product.getAttributes().getAll()).containsKey("POWERSTANDBYNETWORKED");
		}
	}

	/**
	 * GOU-5390: the water of a washer-dryer is the EPREL one of the washing cycle, not the merchant one, plausible or
	 * not, nor the EPREL one of the wash and dry cycle, whatever the order they are read in. A washing machine keeps
	 * its {@code WATERCONS}.
	 */
	@ParameterizedTest(name = "{0} {1}, merchant {2} -> {1}")
	@CsvSource(delimiter = '|', value = {
			"WATERCONSUMPTIONWASH|44|115", // Candy 8059019005980, merchant value of the wash and dry cycle
			"WATERCONSUMPTIONWASH|68|90", // both plausible: only the order of the sources decides
			"WATERCONS|45|49" }) // washingmachines2019
	void onProductReadsTheWashOnlyWaterOfEprelBeforeTheMerchantOne(String eprelName, String wash, String merchant)
			throws Exception {
		for (boolean eprelFirst : new boolean[] { true, false }) {
			Product product = new Product(123L);
			product.getAttributes().setAll(new LinkedHashMap<>());
			if (eprelFirst) {
				addSourcedAttribute(product, eprelName, wash, "eprel");
			}
			addSourcedAttribute(product, "CONSOMMATION D'EAU PAR CYCLE", merchant, "darty.com");
			if (!eprelFirst) {
				addSourcedAttribute(product, eprelName, wash, "eprel");
			}
			if ("WATERCONSUMPTIONWASH".equals(eprelName)) {
				addSourcedAttribute(product, "WATERCONSUMPTIONWASHANDDRY", "95", "eprel");
			}

			service.onProduct(product, realVerticals.getConfigById("washing-machine"));

			assertThat(product.getAttributes().getIndexed().get("WATER_CONSUMPTION").getNumericValue())
					.as("EPREL read first: %s", eprelFirst).isEqualTo(Double.valueOf(wash));
		}
	}

	/**
	 * GOU-5611: the kWh per 100 cycles of a washer-dryer is the EPREL one of the washing cycle, not the one of another
	 * source, plausible or not, nor the EPREL one of the wash and dry cycle, whatever the order they are read in.
	 */
	@ParameterizedTest(name = "{0} {1} -> 49")
	@CsvSource({ "icecat.biz, 377", "darty.com, 60" }) // Samsung WD90T984ASE, then a plausible value
	void onProductReadsTheWashOnlyEnergyOfEprelBeforeTheOtherSources(String otherSource, String other)
			throws Exception {
		for (boolean eprelFirst : new boolean[] { true, false }) {
			Product product = new Product(123L);
			product.getAttributes().setAll(new LinkedHashMap<>());
			if (eprelFirst) {
				addSourcedAttribute(product, "ENERGYCONSUMPTION100WASH", "49", "eprel");
			}
			addSourcedAttribute(product, "CONSOMMATION D'ENERGIE POUR 100 CYCLES", other, otherSource);
			addSourcedAttribute(product, "ENERGYCONSUMPTION100WASHANDDRY", "95", "eprel");
			if (!eprelFirst) {
				addSourcedAttribute(product, "ENERGYCONSUMPTION100WASH", "49", "eprel");
			}

			service.onProduct(product, realVerticals.getConfigById("washing-machine"));

			assertThat(product.getAttributes().getIndexed().get("ENERGY_CONSUMPTION_100_CYCLES").getNumericValue())
					.as("EPREL read first: %s", eprelFirst).isEqualTo(49.0);
		}
	}

	/**
	 * GOU-5385: the impossible value of EPREL, first source of the matrix, gives way to the plausible value of another
	 * source, whatever the order they are read in.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"tv|POWER_CONSUMPTION_OFF|POWEROFFMODE|110|CONSOMMATION ELECTRIQUE (ARRET)|0.5",
			"washing-machine|POWER_CONSUMPTION_OFF|POWEROFFMODE|72|CONSOMMATION ELECTRIQUE (ARRET)|0.5",
			"washing-machine|WATER_CONSUMPTION|WATERCONS|1|CONSOMMATION D'EAU PAR CYCLE|49",
			"washing-machine|ENERGY_EFFICIENCY_INDEX|ENERGYEFFICIENCYINDEX|9|INDICE D'EFFICACITE ENERGETIQUE|51",
			"dishwasher|WATER_CONSUMPTION|WATERCONS|1.9|CONSOMMATION D'EAU PAR CYCLE|9.5" })
	void onProductReplacesAnImpossibleValueWithThePlausibleOneOfAnotherSource(String vertical, String key,
			String eprelName, String impossible, String otherName, double plausible) throws Exception {
		for (boolean eprelFirst : new boolean[] { true, false }) {
			Product product = new Product(123L);
			product.getAttributes().setAll(new LinkedHashMap<>());
			if (eprelFirst) {
				addSourcedAttribute(product, eprelName, impossible, "eprel");
			}
			addSourcedAttribute(product, otherName, String.valueOf(plausible), "some-merchant.com");
			if (!eprelFirst) {
				addSourcedAttribute(product, eprelName, impossible, "eprel");
			}

			service.onProduct(product, realVerticals.getConfigById(vertical));

			assertThat(product.getAttributes().getIndexed().get(key).getNumericValue()).as("EPREL first: %s", eprelFirst)
					.isEqualTo(plausible);
		}
	}

	/**
	 * GOU-5122: in the TV vertical, an EPREL warranty of 5 years or more equal to the support, software update or
	 * spare part duration of EPREL is left out, whatever the order of the raw attributes. Everything else is kept.
	 */
	@ParameterizedTest(name = "{0}: {1} years, support {2}/{3}/{4}, merchant {5} -> {6}")
	@CsvSource(nullValues = "-", value = {
			"Haier H65M92FUX,                    8,  8, 8, 7, -,      -",
			"Continental Edison CELED65SV2QL25B6, 8, 7, 8, 7, -,      -",
			"Panasonic TB-65W60AEZ,              7,  7, 8, 7, 2 ans,  2",
			"equal to the spare parts only,      8,  7, 7, 8, -,      -",
			"at the threshold,                   5,  5, 5, 5, -,      -",
			"typed in months,                    96, 8, 7, 7, -,      -",
			"other durations,                    8,  7, 7, 7, -,      8",
			"other durations and merchant,       8,  7, 7, 7, 2 ans,  8",
			"below the threshold,                2,  2, 2, 2, -,      2",
			"just below the threshold,           4,  4, 4, 4, -,      4",
			"no duration,                        8,  -, -, -, -,      8",
			"long merchant warranty,             2,  7, 8, 7, 5 ans,  5",
			"merchant equal to the support,      2,  8, 8, 8, 8 ans,  8" })
	void onProductLeavesOutATvEprelWarrantyEqualToASupportDuration(String label, String warranty, String support,
			String updates, String parts, String merchant, String expected) throws Exception {
		List<String[]> attributes = eprelDurations(warranty, support, updates, parts, merchant);
		for (List<String[]> ordered : List.of(attributes, attributes.reversed())) {
			Product product = productWithAttributesInOrder(ordered.toArray(String[][]::new));

			service.onProduct(product, realVerticals.getConfigById("tv"));

			IndexedAttribute indexed = product.getAttributes().getIndexed().get("WARRANTY");
			assertThat(indexed == null ? null : indexed.getValue()).as(label).isEqualTo(expected);
			// the raw EPREL declaration stays
			assertThat(product.getAttributes().getAll().get("MINGUARANTEEDGUARANTEE").getSource()).hasSize(1);
		}
	}

	/** GOU-5122: the rule is off without the key: a 5-year smartphone warranty (60 months) equal to the support is kept. */
	@Test
	void onProductKeepsASmartphoneEprelWarrantyEqualToTheSupport() throws Exception {
		Product product = productWithAttributesInOrder(
				eprelDurations("60", "5", "5", "5", null).toArray(String[][]::new));

		service.onProduct(product, realVerticals.getConfigById("smartphones"));

		assertThat(product.getAttributes().getIndexed().get("WARRANTY").getValue()).isEqualTo("5");
	}

	/** GOU-5122: a TV already indexed with the 8-year EPREL warranty loses it at the next aggregation. */
	@Test
	void onProductDropsAnIndexedTvWarrantyEqualToTheSupport() throws Exception {
		VerticalConfig tv = realVerticals.getConfigById("tv");
		Product product = productWithAttributesInOrder(
				eprelDurations("8", null, null, null, null).toArray(String[][]::new));
		service.onProduct(product, tv);
		assertThat(product.getAttributes().getIndexed().get("WARRANTY").getValue()).isEqualTo("8");

		addSourcedAttribute(product, "MINGUARANTEEDSUPPORTYEARS", "8", "eprel");
		service.onProduct(product, tv);

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("WARRANTY");
	}

	/**
	 * GOU-5747: the Icecat "Période de garantie" is read in every vertical, but only fills a missing warranty: EPREL
	 * and the merchants keep theirs, even when Icecat gives more. Above 5 years, it is the warranty of one part (10 on
	 * the motor of a Beko washing machine) and is left out. Same result whatever the order of the raw attributes.
	 */
	@ParameterizedTest(name = "{0}: {1}, EPREL {2}, support {3}, merchant {4}, Icecat {5} -> {6}")
	@CsvSource(nullValues = "-", value = {
			"Haier H65M92FUX without EPREL,      tv,              -,  -, -,     2,  2",
			"Haier H65M92FUX EPREL left out,     tv,              8,  8, -,     2,  2",
			"EPREL kept when Icecat is longer,   tv,              1,  -, -,     2,  1",
			"EPREL kept when Icecat is shorter,  tv,              3,  -, -,     2,  3",
			"LG OLED 5-year panel,               tv,              2,  -, -,     5,  2",
			"merchant kept,                      tv,              -,  -, 2 ans, 5,  2",
			"refrigerator,                       refrigerator,    -,  -, -,     2,  2",
			"freezer,                            freezer,         -,  -, -,     2,  2",
			"dishwasher,                         dishwasher,      -,  -, -,     2,  2",
			"washing machine,                    washing-machine, -,  -, -,     2,  2",
			"at the limit,                       washing-machine, -,  -, -,     5,  5",
			"Beko motor warranty,                washing-machine, -,  -, -,     10, -",
			"Beko motor warranty and merchant,   washing-machine, -,  -, 2 ans, 10, 2",
			"smartphone EPREL in months,         smartphones,     24, -, -,     3,  2" })
	void onProductReadsTheIcecatWarrantyOnlyWhenNoOtherSourceGivesOne(String label, String vertical, String eprel,
			String support, String merchant, String icecat, String expected) throws Exception {
		List<String[]> attributes = new ArrayList<>(eprelDurations(eprel, support, support, support, merchant));
		attributes.add(new String[] { "PERIODE DE GARANTIE", icecat, "icecat.biz" });
		for (List<String[]> ordered : List.of(attributes, attributes.reversed())) {
			Product product = productWithAttributesInOrder(ordered.toArray(String[][]::new));

			service.onProduct(product, realVerticals.getConfigById(vertical));

			IndexedAttribute indexed = product.getAttributes().getIndexed().get("WARRANTY");
			assertThat(indexed == null ? null : indexed.getValue()).as(label).isEqualTo(expected);
		}
	}

	/**
	 * GOU-5744 with GOU-5747: the TV rules on the networked standby and on the support, and the Icecat warranty, apply
	 * together without changing each other. The support left out (15 years) gives back no EPREL warranty: the one equal
	 * to the software updates (8) stays out, and Icecat fills the gap. Same result whatever the order.
	 */
	@Test
	void onProductAppliesTheTvRulesAndTheIcecatWarrantyTogether() throws Exception {
		List<String[]> attributes = new ArrayList<>(eprelDurations("8", "15", "8", "8", null));
		attributes.add(new String[] { "PERIODE DE GARANTIE", "2", "icecat.biz" });
		attributes.add(new String[] { "POWERSTANDBYNETWORKED", "0", "eprel" });
		attributes.add(new String[] { "POWERSTANDBY", "0.5", "eprel" });
		for (List<String[]> ordered : List.of(attributes, attributes.reversed())) {
			Product product = productWithAttributesInOrder(ordered.toArray(String[][]::new));

			service.onProduct(product, realVerticals.getConfigById("tv"));

			Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
			assertThat(indexed).doesNotContainKeys("POWER_CONSUMPTION_STANDBY_NETWORKD", "MINGUARANTEEDSUPPORTYEARS");
			assertThat(indexed.get("WARRANTY").getValue()).isEqualTo("2");
			assertThat(indexed.get("POWER_CONSUMPTION_STANDBY").getNumericValue()).isEqualTo(0.5);
			assertThat(indexed.get("MINAVAILABILITYSOFTWAREUPDATESYEARS").getNumericValue()).isEqualTo(8);
		}
	}

	/**
	 * ADR 0028, section 6 (GOU-5535): EPREL, then the brand site, then Icecat, then the merchants, whichever order the raw
	 * attributes come in; on the weight, whose parser elects by itself, and on two generic values. The key of the brand
	 * is not one of the synonyms of NOISE_LEVEL and PLACE_SETTINGS.
	 */
	@ParameterizedTest(name = "{0}")
	@CsvSource({ "WEIGHT, POIDS, kg", "NOISE_LEVEL, NIVEAU SONORE, dB", "PLACE_SETTINGS, NOMBRE DE COUVERTS, ''" })
	void onProductRanksABrandValueBetweenEprelAndIcecat(String key, String merchantName, String unit) throws Exception {
		String[][] ranked = { { "eprel", "41" }, { "manufacturer", "42" }, { "icecat.biz", "43" }, { "darty.com", "44" } };
		for (int best = 0; best < ranked.length; best++) {
			for (boolean reversed : new boolean[] { false, true }) {
				Product product = new Product(123L);
				List<String[]> values = new java.util.ArrayList<>(List.of(ranked).subList(best, ranked.length));
				if (reversed) {
					java.util.Collections.reverse(values);
				}
				for (String[] value : values) {
					String name = "manufacturer".equals(value[0]) ? key : merchantName;
					ProductAttribute raw = product.getAttributes().getAll().computeIfAbsent(name, ignored -> {
						ProductAttribute attribute = new ProductAttribute();
						attribute.setName(name);
						return attribute;
					});
					raw.addSourceAttribute(new SourcedAttribute(new Attribute(name, value[1] + " " + unit), value[0]));
				}

				service.onProduct(product, realVerticals.getConfigById("dishwasher"));

				IndexedAttribute indexed = product.getAttributes().getIndexed().get(key);
				assertThat(indexed.getValue()).as("%s from %s, reversed %s", key, ranked[best][0], reversed)
						.isEqualTo(ranked[best][1]);
				assertThat(indexed.getProvenance().datasource()).isEqualTo(ranked[best][0]);
			}
		}
	}

	/**
	 * GOU-5666: in smartphones, an EPREL warranty whose raw value is below 12 is left out, whatever the order of the
	 * raw attributes: the field is in months, and 6 may be months or years. The other verticals still read it.
	 */
	@ParameterizedTest(name = "{0}: EPREL {1}, merchant {2} -> {3}")
	@CsvSource(nullValues = "-", value = {
			"smartphones,     3,       -,     -",
			"smartphones,     5,       -,     -",
			"smartphones,     6,       -,     -",
			"smartphones,     11.5,    -,     -",
			"smartphones,     12,      -,     1",
			"smartphones,     24,      -,     2",
			"smartphones,     6,       2 ans, 2",
			"smartphones,     24,      5 ans, 2",
			"smartphones,     2 years, -,     2",
			"smartphones,     -,       2 ans, 2",
			"washing-machine, 6,       -,     6",
			"tv,              6,       -,     6" })
	void onProductLeavesOutALowSmartphoneEprelWarranty(String vertical, String warranty, String merchant,
			String expected) throws Exception {
		List<String[]> attributes = eprelDurations(warranty, null, null, null, merchant);
		for (List<String[]> ordered : List.of(attributes, attributes.reversed())) {
			Product product = productWithAttributesInOrder(ordered.toArray(String[][]::new));

			service.onProduct(product, realVerticals.getConfigById(vertical));

			IndexedAttribute indexed = product.getAttributes().getIndexed().get("WARRANTY");
			assertThat(indexed == null ? null : indexed.getValue()).isEqualTo(expected);
			// the raw declarations stay
			assertThat(product.getAttributes().getAll()).hasSize(attributes.size());
		}
	}

	/**
	 * ADR 0028 (GOU-5535): under a raw name that a merchant uses too, a brand value that no longer passes the bounds
	 * leaves the merchant value in place, and an unreadable merchant value leaves the brand one.
	 */
	@Test
	void aBrandValueAndAMerchantValueOfTheSameNameDoNotDropEachOther() throws Exception {
		String[][] cases = { { "99 L", "9.5 L", "9.5" }, { "8.5 L", "voir notice", "8.5" } };
		for (String[] values : cases) {
			Product product = new Product(123L);
			ProductAttribute raw = new ProductAttribute();
			raw.setName("WATERCONS");
			raw.addSourceAttribute(new SourcedAttribute(new Attribute("WATERCONS", values[0]), "manufacturer"));
			raw.addSourceAttribute(new SourcedAttribute(new Attribute("WATERCONS", values[1]), "darty.com"));
			product.getAttributes().getAll().put("WATERCONS", raw);

			service.onProduct(product, realVerticals.getConfigById("dishwasher"));

			assertThat(product.getAttributes().getIndexed().get("WATER_CONSUMPTION").getValue()).isEqualTo(values[2]);
		}
	}

	/**
	 * GOU-5666: Boulanger gives the packaged weight of a smartphone. It is left out there, whatever the order of the raw
	 * attributes, and still read in the other verticals.
	 */
	@ParameterizedTest(name = "{0}: Boulanger {1}, Icecat {2} -> {3}")
	@CsvSource(nullValues = "-", value = {
			"smartphones, 0.38 kg, -,     -",
			"smartphones, 0.38 kg, 190 g, 0.19",
			"oven,        38 kg,   -,     38" })
	void onProductLeavesOutTheBoulangerWeightOfASmartphone(String vertical, String boulanger, String icecat,
			Double expected) throws Exception {
		List<String[]> attributes = Stream.of(new String[] { "POIDS", boulanger, "Boulanger" },
				new String[] { "WEIGHT", icecat, "icecat.biz" }).filter(attribute -> attribute[1] != null).toList();
		for (List<String[]> ordered : List.of(attributes, attributes.reversed())) {
			Product product = productWithAttributesInOrder(ordered.toArray(String[][]::new));

			service.onProduct(product, realVerticals.getConfigById(vertical));

			IndexedAttribute indexed = product.getAttributes().getIndexed().get("WEIGHT");
			assertThat(indexed == null ? null : indexed.getNumericValue()).isEqualTo(expected);
			assertThat(product.getAttributes().getAll()).containsKey("POIDS");
		}
	}

	/** Raw attributes as EPREL and Fnac give them in production; a {@code null} value gives no attribute. */
	private static List<String[]> eprelDurations(String warranty, String support, String updates, String parts,
			String merchant) {
		return Stream.of(
				new String[] { "MINGUARANTEEDGUARANTEE", warranty, "eprel" },
				new String[] { "MINGUARANTEEDSUPPORTYEARS", support, "eprel" },
				new String[] { "MINAVAILABILITYSOFTWAREUPDATESYEARS", updates, "eprel" },
				new String[] { "MINAVAILABILITYSPAREPARTSYEARS", parts, "eprel" },
				new String[] { "WARRANTY", merchant, "fnac.com" })
				.filter(attribute -> attribute[1] != null).toList();
	}

	/**
	 * Returns the attribute configuration shipped for a vertical, with its real synonyms, parser and mappings.
	 */
	private static AttributeConfig realAttribute(String verticalId, String key) {
		VerticalConfig vertical = realVerticals.getConfigById(verticalId);
		AttributeConfig attribute = vertical.getAttributesConfig().getAttributeConfigByKey(key);
		assertThat(attribute).as("%s in %s", key, verticalId).isNotNull();
		return attribute;
	}

	private void addSourcedAttribute(Product product, String name, String value, String datasourceName) {
		ProductAttribute attribute = new ProductAttribute();
		attribute.setName(name);
		attribute.addSourceAttribute(new org.open4goods.model.attribute.SourcedAttribute(new Attribute(name, value), datasourceName));
		product.getAttributes().getAll().put(name, attribute);
	}
}
