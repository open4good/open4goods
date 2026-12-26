package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.Localisable;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductTexts;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.PrefixedAttrText;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
class NamesAggregationServiceTest {

	@Mock
	private BlablaService blablaService;

	private NamesAggregationService service;

	@BeforeEach
	void setUp() {
		service = new NamesAggregationService(
				LoggerFactory.getLogger(NamesAggregationService.class),
				blablaService);
	}

	@Test
	void onProduct_shouldGenerateCanonicalNames() throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildVerticalConfig();

		Product product = new Product(9L);
		product.setVertical("tv");
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Samsung");
		product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "Galaxy TV");

		service.onProduct(product, config);

		assertThat(product.getNames().getDisplayName().get("fr")).isEqualTo("Samsung Galaxy TV");
		assertThat(product.getNames().getCardName().get("fr")).isEqualTo("Samsung Galaxy TV");
		assertThat(product.getNames().getPageTitle().get("fr")).isEqualTo("Samsung Galaxy TV");
		assertThat(product.getNames().getSeoName().get("fr")).isEqualTo("Samsung Galaxy TV");
	}



	/**
	 * GOU-3006: names built from a merchant name taken as brand are regenerated once the brand is excluded, while a
	 * name built from a real brand stays frozen.
	 */
	@Test
	void onProduct_shouldRegenerateNamesStartingWithAnExcludedBrand() throws AggregationSkipException {
		VerticalConfig config = buildVerticalConfig();
		config.setBrandsExclusion(Set.of("MANOMANO FR"));

		Product stale = new Product(9L);
		stale.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "BOSCH");
		stale.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "GSR 12V");
		stale.getNames().getDisplayName().put("fr", "MANOMANO FR GSR 12V");
		stale.getNames().getPageTitle().put("fr", "ManoMano FR GSR 12V");
		Product kept = new Product(10L);
		kept.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "BOSCH");
		kept.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "GSR 12V");
		kept.getNames().getDisplayName().put("fr", "Bosch perceuse GSR 12V");

		service.onProduct(stale, config);
		service.onProduct(kept, config);

		assertThat(stale.getNames().getDisplayName().get("fr")).isEqualTo("BOSCH GSR 12V");
		assertThat(stale.getNames().getPageTitle().get("fr")).isEqualTo("BOSCH GSR 12V");
		assertThat(kept.getNames().getDisplayName().get("fr")).isEqualTo("Bosch perceuse GSR 12V");
	}

	@Test
	void startsWithExcludedBrand_matchesWholeWordsOnly() {
		Set<String> excluded = Set.of("FNAC FR");

		assertThat(NamesAggregationService.startsWithExcludedBrand("Fnac  FR 123", excluded)).isTrue();
		assertThat(NamesAggregationService.startsWithExcludedBrand("FNAC FR", excluded)).isTrue();
		assertThat(NamesAggregationService.startsWithExcludedBrand("FNAC FRIGO 123", excluded)).isFalse();
		assertThat(NamesAggregationService.startsWithExcludedBrand("Coque FNAC FR", excluded)).isFalse();
		assertThat(NamesAggregationService.startsWithExcludedBrand("FNAC FR", null)).isFalse();
	}

	private DataFragment fragmentWithName(String name) {
		DataFragment df = new DataFragment();
		df.getNames().add(name);
		return df;
	}

	@Test
	void onDataFragment_keepsOnlyTheLastFiftyNamesInOrder() throws AggregationSkipException {
		Product product = new Product(0L);
		List<String> expected = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			service.onDataFragment(fragmentWithName("name-" + i), product, null);
			if (i >= 10) {
				expected.add("name-" + i);
			}
		}
		assertThat(product.getOfferNames()).hasSize(50).containsExactlyElementsOf(expected);
	}

	/** GOU-5237: the names of a feed in the second language of its market would be read as French ones. */
	@Test
	void onDataFragment_leavesOutTheNamesOfAnotherLanguage() throws AggregationSkipException {
		Product product = new Product(0L);
		for (String language : List.of("nl", "fr")) {
			DataFragment fragment = fragmentWithName("name-" + language);
			fragment.setMarket(Market.BE);
			fragment.setLanguage(language);
			service.onDataFragment(fragment, product, null);
		}
		service.onDataFragment(fragmentWithName("name-unknown"), product, null);
		assertThat(product.getOfferNames()).containsExactly("name-fr", "name-unknown");
	}

	@Test
	void onDataFragment_reseenNameMovesToTheEnd() throws AggregationSkipException {
		Product product = new Product(0L);
		for (int i = 0; i < 50; i++) {
			service.onDataFragment(fragmentWithName("name-" + i), product, null);
		}
		service.onDataFragment(fragmentWithName("name-0"), product, null);
		service.onDataFragment(fragmentWithName("new"), product, null);
		assertThat(product.getOfferNames()).hasSize(50).contains("name-0").doesNotContain("name-1");
		assertThat(new ArrayList<>(product.getOfferNames()).get(49)).isEqualTo("new");
	}

	@Test
	void onProduct_truncatesExistingNamesAndDropsLongOnes() throws AggregationSkipException {
		Product product = new Product(0L);
		java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
		for (int i = 0; i < 1344; i++) {
			names.add("name-" + i);
		}
		names.add("x".repeat(200));
		product.setOfferNames(names);

		service.onProduct(product, null);

		assertThat(product.getOfferNames()).hasSize(50);
		assertThat(new ArrayList<>(product.getOfferNames()).get(49)).isEqualTo("name-1343");
		assertThat(new ArrayList<>(product.getOfferNames()).get(0)).isEqualTo("name-1294");
	}

	@Test
	void longestOfferName_emptyReturnsNull() {
		assertThat(new Product(1L).longestOfferName()).isNull();
	}

	private VerticalConfig buildVerticalConfig() {
		VerticalConfig config = new VerticalConfig();
		ProductI18nElements productI18nElements = new ProductI18nElements();
		productI18nElements.setPageTitle("Cuisine");


		HashMap<String, ProductI18nElements> i18n = new HashMap<>();
		i18n.put("fr", productI18nElements);
		config.setI18n(i18n);
		config.setAttributesConfig(buildAttributesConfig());
		return config;
	}

	private AttributesConfig buildAttributesConfig() {
		AttributeConfig diagonale = new AttributeConfig();
		diagonale.setKey("DIAGONALE_POUCES");
		Localisable<String, String> suffix = new Localisable<>();
		suffix.put("default", "\"");
		suffix.put("fr", "\"");
		diagonale.setSuffix(suffix);
		AttributesConfig attributesConfig = new AttributesConfig();
		attributesConfig.setConfigs(java.util.List.of(diagonale));
		return attributesConfig;
	}
	@Test
	void generateUrl_shouldIncludeGtinInUrl() throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildVerticalConfig();
		config.setId("tv");
		when(blablaService.generateBlabla(anyString(), any())).thenReturn("TV");

		Product product = new Product(123456789L);
		product.setVertical("tv");
		// Ensure GTIN is present (id is used as GTIN in Product)
		
		org.open4goods.model.attribute.ProductAttribute attr = new org.open4goods.model.attribute.ProductAttribute();
		attr.setName("DIAGONALE_POUCES");
		attr.setValue("55");
		product.getAttributes().getAll().put("DIAGONALE_POUCES", attr);
		
		// Setup URL prefix config
		PrefixedAttrText urlConfig = new PrefixedAttrText();
		urlConfig.setPrefix("TV");
		urlConfig.setAttrs(java.util.List.of("DIAGONALE_POUCES"));
		config.getI18n().get("fr").setUrl(urlConfig);

		service.onProduct(product, config);

		String generatedUrl = product.getNames().getUrl().get("fr");
		assertThat(generatedUrl).startsWith("123456789-");
		assertThat(generatedUrl).contains("tv-55");
	}

	@Test
	void onProduct_shouldComputeTemplateTitles() throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildVerticalConfig();
		config.getI18n().get("fr").setCardName("{BRAND} {MODEL}");
		config.getI18n().get("fr").setDisplayName("{BRAND}");
		config.getI18n().get("fr").setPageTitle("{BRAND} {MODEL} - {DIAGONALE_POUCES} {ATTRIBUTE_NOT_EXIST}");


		Product product = new Product(100L);
		product.setVertical("tv");
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Samsung");
		product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "Galaxy TV");
		
		org.open4goods.model.attribute.ProductAttribute attr = new org.open4goods.model.attribute.ProductAttribute();
		attr.setName("DIAGONALE_POUCES");
		attr.setValue("55");
		product.getAttributes().getAll().put("DIAGONALE_POUCES", attr);

		service.onProduct(product, config);

		assertThat(product.getNames().getCardName().get("fr")).isEqualTo("Samsung Galaxy TV");
		assertThat(product.getNames().getDisplayName().get("fr")).isEqualTo("Samsung Galaxy TV");
		assertThat(product.getNames().getPageTitle().get("fr")).isEqualTo("Samsung Galaxy TV");
	}

	@Test
	void onProduct_shouldRejectLegacyRawTemplates() throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildVerticalConfig();
		config.getI18n().get("fr").setDisplayName("[(${p.brand()})] [(${p.model()})]");


		Product product = new Product(101L);
		product.setVertical("tv");

		service.onProduct(product, config);

		assertThat(product.getNames().getDisplayName().get("fr")).isEqualTo("101");
	}
	@Test
	void onProduct_shouldLeaveLegacyTextEmbeddingUntouched()
			throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildVerticalConfig();

		Product product = new Product(8L);
		product.setVertical("vertical-id");
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Marque");
		product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "Modele");
		float[] legacyEmbedding = new float[] { 0.1f, 0.2f };
		product.setEmbedding(legacyEmbedding);
		product.setEmbeddingTextHash(123L);

		service.onProduct(product, config);

		assertThat(product.getEmbedding()).isSameAs(legacyEmbedding);
		assertThat(product.getEmbeddingTextHash()).isEqualTo(123L);
	}

	@Test
	void onProduct_shouldKeepFrozenSlugWhenNameOrAttributesChange()
			throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildSlugConfig("tv");

		Product product = new Product(8431312260509L);
		product.setVertical("tv");
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Midea");
		product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "MB55");
		product.getNames().getUrl().put("fr", "8431312260509-tv-midea-55");
		product.getNames().setUrlVertical("tv");
		product.getNames().getDisplayName().put("fr", "Ancien nom");
		putAttribute(product, "DIAGONALE_POUCES", "65");

		service.onProduct(product, config);

		assertThat(product.getNames().getUrl().get("fr")).isEqualTo("8431312260509-tv-midea-55");
		assertThat(product.getNames().getUrlVertical()).isEqualTo("tv");
		// forceNameGeneration still rewrites titles and meta
		assertThat(product.getNames().getDisplayName().get("fr")).isEqualTo("Midea MB55");
	}

	@Test
	void onProduct_shouldFreezeLegacySlugAndRecordItsVertical()
			throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildSlugConfig("tv");

		Product product = new Product(123456789L);
		product.setVertical("tv");
		product.getNames().getUrl().put("fr", "123456789-ancien-slug");
		putAttribute(product, "DIAGONALE_POUCES", "55");

		service.onProduct(product, config);

		assertThat(product.getNames().getUrl().get("fr")).isEqualTo("123456789-ancien-slug");
		assertThat(product.getNames().getUrlVertical()).isEqualTo("tv");
	}

	@Test
	void onProduct_shouldRegenerateSlugWhenVerticalChanged()
			throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildSlugConfig("tv");
		when(blablaService.generateBlabla(anyString(), any())).thenReturn("TV");

		Product product = new Product(123456789L);
		product.setVertical("tv");
		product.getNames().getUrl().put("fr", "123456789-ecran-pc-55");
		product.getNames().setUrlVertical("monitor");
		putAttribute(product, "DIAGONALE_POUCES", "55");

		service.onProduct(product, config);

		assertThat(product.getNames().getUrl().get("fr")).isEqualTo("123456789-tv-55");
		assertThat(product.getNames().getUrlVertical()).isEqualTo("tv");
	}

	@Test
	void onProduct_shouldRegenerateSlugWhenProductGainsVertical()
			throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildSlugConfig("tv");
		when(blablaService.generateBlabla(anyString(), any())).thenReturn("TV");

		Product product = new Product(123456789L);
		product.setVertical("tv");
		product.getNames().getUrl().put("fr", "123456789-nom-offre");
		product.getNames().setUrlVertical(ProductTexts.URL_WITHOUT_VERTICAL);
		putAttribute(product, "DIAGONALE_POUCES", "55");

		service.onProduct(product, config);

		assertThat(product.getNames().getUrl().get("fr")).isEqualTo("123456789-tv-55");
		assertThat(product.getNames().getUrlVertical()).isEqualTo("tv");
	}

	@Test
	void onProduct_shouldGenerateMissingSlugAndRecordVertical()
			throws AggregationSkipException, InvalidParameterException {
		VerticalConfig config = buildSlugConfig("tv");
		when(blablaService.generateBlabla(anyString(), any())).thenReturn("TV");

		Product product = new Product(123456789L);
		product.setVertical("tv");
		putAttribute(product, "DIAGONALE_POUCES", "55");

		service.onProduct(product, config);

		assertThat(product.getNames().getUrl().get("fr")).isEqualTo("123456789-tv-55");
		assertThat(product.getNames().getUrlVertical()).isEqualTo("tv");
	}

	@Test
	void onProduct_shouldKeepSlugWhenVerticalIsLostThenRestored()
			throws AggregationSkipException, InvalidParameterException {
		VerticalConfig defaultConfig = buildSlugConfig(null);
		VerticalConfig tvConfig = buildSlugConfig("tv");

		Product product = new Product(123456789L);
		product.getNames().getUrl().put("fr", "123456789-tv-55");
		product.getNames().setUrlVertical("tv");
		product.getOfferNames().add("Offre");

		service.onProduct(product, defaultConfig);

		assertThat(product.getNames().getUrl().get("fr")).isEqualTo("123456789-tv-55");
		assertThat(product.getNames().getUrlVertical()).isEqualTo("tv");

		product.setVertical("tv");
		service.onProduct(product, tvConfig);

		assertThat(product.getNames().getUrl().get("fr")).isEqualTo("123456789-tv-55");
		assertThat(product.getNames().getUrlVertical()).isEqualTo("tv");
	}

	@Test
	void onProduct_shouldRecordMissingVerticalForSlugGeneratedWithoutVertical()
			throws AggregationSkipException, InvalidParameterException {
		VerticalConfig defaultConfig = buildSlugConfig(null);

		Product product = new Product(123456789L);
		product.getOfferNames().add("Offre courte");

		service.onProduct(product, defaultConfig);

		assertThat(product.getNames().getUrl().get("fr")).isEqualTo("123456789-offre-courte");
		assertThat(product.getNames().getUrlVertical()).isEqualTo(ProductTexts.URL_WITHOUT_VERTICAL);
	}

	private VerticalConfig buildSlugConfig(String verticalId) {
		VerticalConfig config = buildVerticalConfig();
		config.setId(verticalId);
		config.setForceNameGeneration(true);
		config.getI18n().get("fr").setDisplayName("{BRAND} {MODEL} {DIAGONALE_POUCES}");
		PrefixedAttrText urlConfig = new PrefixedAttrText();
		urlConfig.setPrefix("TV");
		urlConfig.setAttrs(java.util.List.of("DIAGONALE_POUCES"));
		config.getI18n().get("fr").setUrl(urlConfig);
		return config;
	}

	private void putAttribute(Product product, String key, String value) {
		org.open4goods.model.attribute.ProductAttribute attr = new org.open4goods.model.attribute.ProductAttribute();
		attr.setName(key);
		attr.setValue(value);
		product.getAttributes().getAll().put(key, attr);
	}

}
