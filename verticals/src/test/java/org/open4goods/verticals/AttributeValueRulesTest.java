package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.SubsetCriteria;
import org.open4goods.model.vertical.SubsetCriteriaOperator;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.model.vertical.matrix.MatrixAttribute;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * ADR 0025 &#167;10: the labels of the neutral value codes live in the {@code values} block of the catalogue, and
 * every canonical value a vertical names is one of these codes.
 */
class AttributeValueRulesTest {

	private static final String FIELD = "attributes.indexed.INSTALLATION_TYPE.value";

	private static final String CATALOGUE = """
			key: "INSTALLATION_TYPE"
			filteringType: "TEXT"
			mappings:
			  "POSE LIBRE": FREE_STANDING
			  ENCASTRABLE: BUILT_IN
			values:
			  FREE_STANDING:
			    fr: "Pose libre"
			    de: "Freistehend"
			  BUILT_IN:
			    fr: "Encastrable"
			    de: "Einbau"
			""";

	/** The labels are read from the catalogue YAML and survive the matrix compilation. */
	@Test
	void theLabelsOfTheCatalogueReachTheCompiledAttribute() throws Exception {
		AttributeConfig compiled = compile(catalogue(CATALOGUE), "FREE_STANDING", "BUILT_IN");

		assertThat(compiled.getValues()).containsOnlyKeys("FREE_STANDING", "BUILT_IN");
		assertThat(compiled.valueLabel("FREE_STANDING", "fr")).isEqualTo("Pose libre");
		assertThat(compiled.valueLabel("FREE_STANDING", "de")).isEqualTo("Freistehend");
	}

	/** D13: a missing label stays missing, it is never replaced by another language nor by the code. */
	@Test
	void aMissingLabelIsNotReplacedByAnotherLanguage() throws Exception {
		AttributeConfig compiled = compile(catalogue(CATALOGUE.replace("    de: \"Einbau\"\n", "")), "BUILT_IN");

		assertThat(compiled.valueLabel("BUILT_IN", "de")).isNull();
		assertThat(compiled.valueLabel("BUILT_IN", "en")).isNull();
		assertThat(compiled.valueLabel("BUILT_IN", "default")).isNull();
		assertThat(compiled.valueLabel("UNKNOWN", "fr")).isNull();
		assertThat(compiled.valueLabel(null, "fr")).isNull();
	}

	@Test
	void consistentCodesHaveNoViolation() throws Exception {
		VerticalConfig vertical = vertical(compile(catalogue(CATALOGUE), "FREE_STANDING", "BUILT_IN"),
				"FREE_STANDING", "BUILT_IN");

		assertThat(AttributeValueRules.violations(vertical)).isEmpty();
		assertThat(AttributeValueRules.unlabelledAttributes(vertical)).isEmpty();
	}

	@Test
	void aCodeOutsideTheFormOrWithoutGermanLabelIsRefused() throws Exception {
		String yaml = CATALOGUE.replace("  BUILT_IN:\n    fr: \"Encastrable\"\n    de: \"Einbau\"\n",
				"  BUILT_IN:\n    fr: \"Encastrable\"\n  \"POSE LIBRE\":\n    fr: \"Pose libre\"\n    de: \"Freistehend\"\n");
		VerticalConfig vertical = vertical(compile(catalogue(yaml)));

		assertThat(AttributeValueRules.violations(vertical)).containsExactlyInAnyOrder(
				"INSTALLATION_TYPE: code BUILT_IN has no de label",
				"INSTALLATION_TYPE: code 'POSE LIBRE' does not match ^[A-Z0-9_+]+$");
	}

	/** A mapping target, an admitted value or a criterion that is not a code of the catalogue is refused. */
	@Test
	void aValueNamedOutsideTheCodesIsRefused() throws Exception {
		AttributeConfig attribute = catalogue(CATALOGUE.replace("ENCASTRABLE: BUILT_IN", "ENCASTRABLE: ENCASTRABLE"));
		VerticalConfig vertical = vertical(compile(attribute, "FREE_STANDING", "INTEGRATED"), "POSE LIBRE");

		assertThat(AttributeValueRules.violations(vertical)).containsExactlyInAnyOrder(
				"INSTALLATION_TYPE: value 'ENCASTRABLE' of oven has no entry in values of attributes/INSTALLATION_TYPE.yml",
				"INSTALLATION_TYPE: value 'INTEGRATED' of oven has no entry in values of attributes/INSTALLATION_TYPE.yml",
				"INSTALLATION_TYPE: value 'POSE LIBRE' of oven has no entry in values of attributes/INSTALLATION_TYPE.yml");
	}

	/** An attribute without values whose values are named by the vertical is reported as not migrated. */
	@Test
	void anAttributeWithoutValuesButNamedValuesIsUnlabelled() throws Exception {
		AttributeConfig attribute = catalogue("""
				key: "INSTALLATION_TYPE"
				mappings:
				  FREE_STANDING: "POSE LIBRE"
				""");
		VerticalConfig vertical = vertical(compile(attribute), "POSE LIBRE");

		assertThat(AttributeValueRules.violations(vertical)).isEmpty();
		assertThat(AttributeValueRules.unlabelledAttributes(vertical)).containsExactly("INSTALLATION_TYPE");
	}

	/** The energy classes of the EU label keep their plus signs: A+++ is a code (GOU-4417). */
	@Test
	void anEnergyClassWithPlusSignsIsACode() throws Exception {
		AttributeConfig attribute = catalogue("""
				key: "CLASSE_ENERGY"
				filteringType: "TEXT"
				mappings:
				  APPP: "A+++"
				values:
				  "A+++":
				    fr: "A+++"
				    de: "A+++"
				""");

		VerticalConfig vertical = vertical(compile(attribute));
		assertThat(AttributeValueRules.violations(vertical)).isEmpty();
		assertThat(AttributeValueRules.unlabelledAttributes(vertical)).isEmpty();
	}

	/** A numeric attribute names numbers, already neutral: it needs no values block (GOU-4417). */
	@Test
	void aNumericAttributeNeedsNoValues() throws Exception {
		AttributeConfig attribute = catalogue("""
				key: "STORAGE_CAPACITY"
				filteringType: "NUMERIC"
				mappings:
				  "1000": "1024"
				""");

		VerticalConfig vertical = vertical(compile(attribute));
		assertThat(AttributeValueRules.violations(vertical)).isEmpty();
		assertThat(AttributeValueRules.unlabelledAttributes(vertical)).isEmpty();
	}

	/** A raw value mapped to the NC placeholder is rejected by the aggregation: NC is not a code. */
	@Test
	void theRejectingPlaceholderIsNotACode() throws Exception {
		AttributeConfig attribute = catalogue(CATALOGUE.replace("  ENCASTRABLE: BUILT_IN\n",
				"  ENCASTRABLE: BUILT_IN\n  \"Y\": \"NC\"\n"));

		assertThat(attribute.getMappings()).containsEntry("Y", "NC");
		assertThat(AttributeValueRules.violations(vertical(compile(attribute, "BUILT_IN")))).isEmpty();
	}

	private static AttributeConfig catalogue(String yaml) throws Exception {
		return new SerialisationService().getYamlMapper().readValue(yaml, AttributeConfig.class);
	}

	private static AttributeConfig compile(AttributeConfig catalogue, String... allowedValues) {
		MatrixAttribute attribute = new MatrixAttribute();
		attribute.setKey(catalogue.getKey());
		attribute.setAllowedValues(List.of(allowedValues));
		AttributeMatrix matrix = new AttributeMatrix();
		matrix.setVertical("oven");
		matrix.setStatus(MatrixStatus.GOVERNED);
		matrix.setAttributes(List.of(attribute));
		return new AttributeMatrixCompiler(Map.of(catalogue.getKey(), catalogue),
				new SerialisationService().getYamlMapper()).compile(matrix, null)
				.getAttributeConfigByKey(catalogue.getKey());
	}

	/** A vertical whose first subset and first sub-category filter on the given values. */
	private static VerticalConfig vertical(AttributeConfig attribute, String... criteriaValues) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("oven");
		vertical.getAttributesConfig().setConfigs(List.of(attribute));
		if (criteriaValues.length > 0) {
			VerticalSubset subset = new VerticalSubset();
			subset.setId("installation");
			subset.setCriterias(List.of(new SubsetCriteria(FIELD, SubsetCriteriaOperator.EQUALS, criteriaValues[0])));
			vertical.setSubsets(List.of(subset));
		}
		if (criteriaValues.length > 1) {
			VerticalSubCategory subCategory = new VerticalSubCategory();
			subCategory.setActivatedFilters(
					List.of(new SubsetCriteria(FIELD, SubsetCriteriaOperator.EQUALS, criteriaValues[1])));
			vertical.setSubCategories(List.of(subCategory));
		}
		return vertical;
	}
}
