package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.TwinAttribute;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * GOU-1881: exclusion rules, with the EPREL filter configurable per vertical (V2 only). GOU-2165: without EPREL, a
 * product enters only when its coverage reaches the V2 threshold; EPREL categories excluded per vertical, in V1 too
 * (GOU-3490).
 */
class ExclusionRulesTest {

	/** V2 matrix of the tests: {@link #HEAVY} 0.6, {@link #LIGHT} 0.4, threshold 0.6. */
	private static final String HEAVY = "HEAVY";
	private static final String LIGHT = "LIGHT";
	private static final double THRESHOLD = 0.6;

	private static VerticalConfig vertical(int methodologyVersion, Boolean eprelRequired) {
		return vertical(methodologyVersion, eprelRequired, List.of());
	}

	private static VerticalConfig vertical(int methodologyVersion, Boolean eprelRequired, List<String> excludedCategories) {
		VerticalConfig config = new VerticalConfig();
		config.setRequiredAttributes(Set.of("required_attr"));
		AttributesConfig attributesConfig = new AttributesConfig();
		attributesConfig.setConfigs(List.of(criterion(HEAVY), criterion(LIGHT)));
		config.setAttributesConfig(attributesConfig);
		config.getImpactScoreConfig().setCriteriasPonderation(Map.of(HEAVY, 0.5, LIGHT, 0.5));
		ImpactScoreV2Config v2 = new ImpactScoreV2Config();
		v2.setEprelRequired(eprelRequired);
		v2.setCriteriasPonderation(Map.of(HEAVY, 0.6, LIGHT, 0.4));
		v2.setMinRealWeightCoverage(THRESHOLD);
		v2.setExcludedEprelCategories(excludedCategories);
		config.getImpactScoreConfig().setV2(v2);
		config.getImpactScoreConfig().setMethodologyVersion(methodologyVersion);
		return config;
	}

	private static AttributeConfig criterion(String key) {
		AttributeConfig attribute = new AttributeConfig();
		attribute.setKey(key);
		attribute.setAsScore(true);
		attribute.setFilteringType(AttributeType.NUMERIC);
		return attribute;
	}

	/** A product with brand, model, EPREL and required attribute as asked, and the {@link #HEAVY} criterion. */
	private static Product product(boolean brand, boolean model, boolean eprel, boolean attr) {
		return with(bare(brand, model, eprel, attr), HEAVY, "10");
	}

	private static Product bare(boolean brand, boolean model, boolean eprel, boolean attr) {
		Product product = new Product(1L);
		if (brand) {
			product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "Brand");
		}
		if (model) {
			product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "ModelX");
		}
		if (eprel) {
			product.setEprelDatas(new EprelProduct());
		}
		if (attr) {
			ProductAttribute attribute = new ProductAttribute();
			attribute.setName("required_attr");
			attribute.setValue("v");
			product.getAttributes().getAll().put("required_attr", attribute);
		}
		return product;
	}

	private static Product with(Product product, String key, String value) {
		product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value));
		return product;
	}

	private static Product withCategory(String category) {
		Product product = product(true, true, true, true);
		product.getEprelDatas().setEprelCategories(category == null ? null : List.of(category));
		return product;
	}

	@Test
	void v2WithEprelNotRequiredKeepsProductWithoutEprel() {
		ExclusionRules.Result r = ExclusionRules.evaluate(product(true, true, false, true), vertical(2, false));
		assertThat(r.excluded()).isFalse();
		assertThat(r.excludedCauses()).isEmpty();
	}

	@Test
	void v2WithEprelRequiredExcludesProductWithoutEprel() {
		ExclusionRules.Result r = ExclusionRules.evaluate(product(true, true, false, true), vertical(2, true));
		assertThat(r.excluded()).isTrue();
		assertThat(r.excludedCauses()).containsExactly("missing_eprel");
	}

	/** GOU-5506: the value of a twin fills no gap for the rules; the same value on the page itself does. */
	@Test
	void theValueOfATwinChangesNoExclusionCause() {
		Product page = bare(true, true, false, true);
		ProductModelGroup joined = new ProductModelGroup();
		joined.setTwinAttributes(Map.of(HEAVY, new TwinAttribute("2", "10", 10.0, null)));
		page.setModelGroup(joined);

		assertThat(ExclusionRules.evaluate(page, vertical(2, false)))
				.isEqualTo(ExclusionRules.evaluate(bare(true, true, false, true), vertical(2, false)))
				.extracting(ExclusionRules.Result::excludedCauses).isEqualTo(Set.of("missing_eprel_low_coverage"));
		assertThat(ExclusionRules.evaluate(with(page, HEAVY, "10"), vertical(2, false)).excluded()).isFalse();
	}

	@Test
	void v1IgnoresEprelRequiredFalse() {
		ExclusionRules.Result r = ExclusionRules.evaluate(product(true, true, false, true), vertical(1, false));
		assertThat(r.excludedCauses()).containsExactly("missing_eprel");
	}

	@Test
	void brandModelAndAttributeStayRequiredWhenEprelIsNotRequired() {
		ExclusionRules.Result r = ExclusionRules.evaluate(product(false, false, false, false), vertical(2, false));
		assertThat(r.excluded()).isTrue();
		assertThat(r.excludedCauses()).containsExactly("missing_brand", "missing_model", "missing_attr_required_attr");
	}

	@Test
	void missingBrandAloneExcludesWhenEprelIsNotRequired() {
		assertThat(ExclusionRules.evaluate(product(false, true, false, true), vertical(2, false)).excludedCauses())
				.containsExactly("missing_brand");
	}

	@Test
	void missingModelAloneExcludesWhenEprelIsRequired() {
		assertThat(ExclusionRules.evaluate(product(true, false, true, true), vertical(2, true)).excludedCauses())
				.containsExactly("missing_model");
	}

	@Test
	void allCausesWhenEverythingIsMissingAndEprelRequired() {
		assertThat(ExclusionRules.evaluate(product(false, false, false, false), vertical(2, true)).excludedCauses())
				.containsExactly("missing_brand", "missing_model", "missing_eprel", "missing_attr_required_attr");
	}

	@Test
	void completeProductIsNotExcluded() {
		assertThat(ExclusionRules.evaluate(product(true, true, true, true), vertical(1, null)).excluded()).isFalse();
	}

	@Test
	void productWithoutVerticalUsesDefaultConfigurationAndKeepsEprelFilter() {
		ExclusionRules.Result r = ExclusionRules.evaluate(product(true, true, false, true), null);
		assertThat(r.excluded()).isTrue();
		assertThat(r.excludedCauses()).containsExactly("missing_eprel");
		assertThat(ExclusionRules.evaluate(product(true, true, false, true), new VerticalConfig()).excludedCauses())
				.containsExactly("missing_eprel");
	}

	@Test
	void v2WithoutEprelBelowTheThresholdIsExcluded() {
		ExclusionRules.Result r = ExclusionRules.evaluate(with(bare(true, true, false, true), LIGHT, "3"),
				vertical(2, false));
		assertThat(r.excluded()).isTrue();
		assertThat(r.excludedCauses()).containsExactly("missing_eprel_low_coverage");
	}

	@Test
	void v2WithoutEprelNorCriterionIsExcluded() {
		assertThat(ExclusionRules.evaluate(bare(true, true, false, true), vertical(2, false)).excludedCauses())
				.containsExactly("missing_eprel_low_coverage");
	}

	@Test
	void v2WithoutEprelThresholdIsInclusive() {
		// HEAVY alone: C = 0.6, exactly the threshold
		assertThat(ExclusionRules.evaluate(product(true, true, false, true), vertical(2, false)).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(with(product(true, true, false, true), LIGHT, "3"), vertical(2, false))
				.excluded()).isFalse();
	}

	@Test
	void v2WithoutEprelCountsOnlyReadableValues() {
		Product unreadable = with(bare(true, true, false, true), HEAVY, "n/a");
		assertThat(ExclusionRules.evaluate(with(unreadable, LIGHT, "3"), vertical(2, false)).excludedCauses())
				.containsExactly("missing_eprel_low_coverage");
	}

	@Test
	void productWithEprelIsNotConcernedByTheCoverageRule() {
		assertThat(ExclusionRules.evaluate(bare(true, true, true, true), vertical(2, false)).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(bare(true, true, true, true), vertical(2, true)).excluded()).isFalse();
	}

	@Test
	void v1KeepsTheEprelFilterWhateverTheCoverage() {
		Product rated = with(product(true, true, false, true), LIGHT, "3");
		assertThat(ExclusionRules.evaluate(rated, vertical(1, false)).excludedCauses()).containsExactly("missing_eprel");
		assertThat(ExclusionRules.evaluate(bare(true, true, false, true), vertical(1, false)).excludedCauses())
				.containsExactly("missing_eprel");
	}

	@Test
	void v2ExcludesTheConfiguredEprelCategoriesIgnoringCase() {
		VerticalConfig tv = vertical(2, true, List.of("MONITOR", "professional_display", "SIGNAGE"));
		assertThat(ExclusionRules.evaluate(withCategory("MONITOR"), tv).excludedCauses())
				.containsExactly("eprel_category_MONITOR");
		assertThat(ExclusionRules.evaluate(withCategory("PROFESSIONAL_DISPLAY"), tv).excludedCauses())
				.containsExactly("eprel_category_PROFESSIONAL_DISPLAY");
		assertThat(ExclusionRules.evaluate(withCategory("signage"), tv).excludedCauses())
				.containsExactly("eprel_category_SIGNAGE");
	}

	@Test
	void v2KeepsTelevisionsOtherAndBlankEprelCategories() {
		VerticalConfig tv = vertical(2, true, List.of("MONITOR", "PROFESSIONAL_DISPLAY", "SIGNAGE"));
		assertThat(ExclusionRules.evaluate(withCategory("TELEVISION"), tv).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(withCategory("OTHER"), tv).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(withCategory(null), tv).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(withCategory(" "), tv).excluded()).isFalse();
	}

	/** GOU-3536: OTHER, excluded by the tv vertical, removes the professional displays EPREL does not file apart. */
	@Test
	void configuredOtherCategoryIsExcludedInV1AndV2() {
		List<String> excluded = List.of("MONITOR", "PROFESSIONAL_DISPLAY", "SIGNAGE", "OTHER");
		for (VerticalConfig tv : List.of(vertical(1, null, excluded), vertical(2, true, excluded))) {
			assertThat(ExclusionRules.evaluate(withCategory("OTHER"), tv).excludedCauses())
					.containsExactly("eprel_category_OTHER");
			assertThat(ExclusionRules.evaluate(withCategory("TELEVISION"), tv).excluded()).isFalse();
			assertThat(ExclusionRules.evaluate(withCategory(""), tv).excluded()).as("blank category kept").isFalse();
		}
	}

	/** GOU-5916: the phones and the tablets have no EPREL category, their device type stands in for it. */
	@Test
	void theDeviceTypeStandsInForABlankEprelCategory() {
		VerticalConfig tablet = vertical(2, true, List.of("SMARTPHONE"));
		assertThat(ExclusionRules.evaluate(withDeviceType(null, "smartphone"), tablet).excludedCauses())
				.containsExactly("eprel_category_SMARTPHONE");
		assertThat(ExclusionRules.evaluate(withDeviceType(null, "TABLET"), tablet).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(withDeviceType("TABLET", "SMARTPHONE"), tablet).excluded())
				.as("the category wins").isFalse();
	}

	private static Product withDeviceType(String category, String deviceType) {
		Product product = withCategory(category);
		product.getEprelDatas().getCategorySpecificAttributes().put("deviceType", deviceType);
		return product;
	}

	/** GOU-3490: the EPREL categories are a scope rule of the vertical, applied in V1 too. */
	@Test
	void v1ExcludesTheConfiguredEprelCategories() {
		VerticalConfig tv = vertical(1, null, List.of("MONITOR", "PROFESSIONAL_DISPLAY", "SIGNAGE"));
		assertThat(ExclusionRules.evaluate(withCategory("MONITOR"), tv).excludedCauses())
				.containsExactly("eprel_category_MONITOR");
		assertThat(ExclusionRules.evaluate(withCategory("signage"), tv).excludedCauses())
				.containsExactly("eprel_category_SIGNAGE");
	}

	@Test
	void v1KeepsTelevisions() {
		VerticalConfig tv = vertical(1, null, List.of("MONITOR", "PROFESSIONAL_DISPLAY", "SIGNAGE"));
		assertThat(ExclusionRules.evaluate(withCategory("TELEVISION"), tv).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(withCategory(null), tv).excluded()).isFalse();
	}

	/** GOU-4202: a vertical without EPREL label nor criterion (laptop) keeps a product with brand and model. */
	@Test
	void verticalDeclaringEprelNotRequiredKeepsProductWithoutEprelNorCriterion() {
		VerticalConfig laptop = new VerticalConfig();
		laptop.setEprelRequired(false);

		ExclusionRules.Result r = ExclusionRules.evaluate(bare(true, true, false, false), laptop);
		assertThat(r.excluded()).isFalse();
		assertThat(r.excludedCauses()).isEmpty();

		laptop.setImpactScoreConfig(null);
		assertThat(ExclusionRules.evaluate(bare(true, true, false, false), laptop).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(bare(false, true, false, false), laptop).excludedCauses())
				.containsExactly("missing_brand");
	}

	/** GOU-4202: without the key, nothing changes, with or without ImpactScore configuration. */
	@Test
	void verticalWithoutTheKeyKeepsTheEprelFilter() {
		VerticalConfig unrated = new VerticalConfig();
		assertThat(ExclusionRules.evaluate(bare(true, true, false, false), unrated).excludedCauses())
				.containsExactly("missing_eprel");
		unrated.setImpactScoreConfig(null);
		assertThat(ExclusionRules.evaluate(bare(true, true, false, false), unrated).excludedCauses())
				.containsExactly("missing_eprel");
		assertThat(ExclusionRules.evaluate(product(true, true, false, true), vertical(1, null)).excludedCauses())
				.containsExactly("missing_eprel");
		assertThat(ExclusionRules.evaluate(product(true, true, false, true), vertical(2, true)).excludedCauses())
				.containsExactly("missing_eprel");
	}

	/** GOU-4202: the key of the vertical wins over the ImpactScore one; the coverage rule still applies. */
	@Test
	void verticalKeyWinsOverTheImpactScoreOne() {
		VerticalConfig rated = vertical(1, null);
		rated.setEprelRequired(false);
		assertThat(ExclusionRules.evaluate(product(true, true, false, true), rated).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(bare(true, true, false, true), rated).excludedCauses())
				.containsExactly("missing_eprel_low_coverage");

		VerticalConfig required = vertical(2, false);
		required.setEprelRequired(true);
		assertThat(ExclusionRules.evaluate(product(true, true, false, true), required).excludedCauses())
				.containsExactly("missing_eprel");
	}

	/** GOU-4532: without the flag, or with {@code true}, the coverage rule applies as before. */
	@Test
	void coverageRuleAppliesWithoutTheFlagOrWithTrue() {
		VerticalConfig absent = vertical(2, false);
		assertThat(absent.getLowCoverageExclusion()).isNull();
		assertThat(ExclusionRules.evaluate(bare(true, true, false, true), absent).excludedCauses())
				.containsExactly("missing_eprel_low_coverage");

		VerticalConfig kept = vertical(2, false);
		kept.setLowCoverageExclusion(true);
		assertThat(ExclusionRules.evaluate(bare(true, true, false, true), kept).excludedCauses())
				.containsExactly("missing_eprel_low_coverage");
		assertThat(ExclusionRules.evaluate(product(true, true, false, true), kept).excluded()).isFalse();
	}

	/**
	 * GOU-4532: {@code lowCoverageExclusion: false} lifts missing_eprel_low_coverage only; brand, model and required
	 * attributes stay required.
	 */
	@Test
	void flagFalseLiftsOnlyTheCoverageRule() {
		VerticalConfig lifted = vertical(2, false);
		lifted.setLowCoverageExclusion(false);

		assertThat(ExclusionRules.evaluate(bare(true, true, false, true), lifted).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(with(bare(true, true, false, true), HEAVY, "n/a"), lifted).excluded())
				.isFalse();
		assertThat(ExclusionRules.evaluate(bare(false, false, false, false), lifted).excludedCauses())
				.containsExactly("missing_brand", "missing_model", "missing_attr_required_attr");

		VerticalConfig laptop = vertical(1, null);
		laptop.setEprelRequired(false);
		laptop.setLowCoverageExclusion(false);
		assertThat(ExclusionRules.evaluate(bare(true, true, false, true), laptop).excluded()).isFalse();
		assertThat(ExclusionRules.evaluate(bare(true, false, false, true), laptop).excludedCauses())
				.containsExactly("missing_model");
	}

	/** GOU-4532: the flag never lifts the EPREL filter itself, nor the excluded EPREL categories. */
	@Test
	void flagFalseKeepsTheEprelFilterAndTheExcludedCategories() {
		VerticalConfig required = vertical(2, true, List.of("OTHER"));
		required.setLowCoverageExclusion(false);
		assertThat(ExclusionRules.evaluate(bare(true, true, false, true), required).excludedCauses())
				.containsExactly("missing_eprel");
		assertThat(ExclusionRules.evaluate(withCategory("OTHER"), required).excludedCauses())
				.containsExactly("eprel_category_OTHER");
	}
}
