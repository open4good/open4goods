package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.model.vertical.matrix.MatrixAttribute;
import org.open4goods.model.vertical.matrix.MatrixSource;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * ADR 0024: the election order compiled from the {@code sources} of a matrix ({@code preferredSources}).
 */
class AttributeMatrixCompilerTest {

	private static final SourceClassResolver RESOLVER = new SourceClassResolver(List.of());

	private final AttributeMatrixCompiler compiler = new AttributeMatrixCompiler(Map.of("WEIGHT", weight()),
			new SerialisationService().getYamlMapper());

	/** A merchant listed before Icecat outranks it: the order does not fall back to eprel, icecat.biz. */
	@Test
	void aGovernedMatrixKeepsItsOrderWhenAGroupOfDatasourcesComesFirst() {
		assertThat(preferredSources(MatrixStatus.GOVERNED, "MERCHANT", "ICECAT"))
				.containsExactly(SourcableAttribute.OTHER_SOURCES, "icecat.biz");
		assertThat(preferredSources(MatrixStatus.GOVERNED, "ICECAT", "MERCHANT", "EPREL"))
				.containsExactly("icecat.biz", SourcableAttribute.OTHER_SOURCES, "eprel");
		assertThat(preferredSources(MatrixStatus.GOVERNED, "MERCHANT"))
				.containsExactly(SourcableAttribute.OTHER_SOURCES);
	}

	/** One rank per class (GOU-3909): TITLE_AI, listed after Icecat, does not share the merchants' rank. */
	@Test
	void eachClassOfAGovernedMatrixHasItsOwnRank() {
		List<String> order = preferredSources(MatrixStatus.GOVERNED, "MERCHANT", "ICECAT", "TITLE_AI");
		assertThat(order).containsExactly(SourcableAttribute.OTHER_SOURCES, "icecat.biz", "TITLE_AI");

		int merchant = SourcableAttribute.trustedSourcePriority("amazon.fr", order);
		int icecat = SourcableAttribute.trustedSourcePriority("icecat.biz", order);
		int titleAi = SourcableAttribute.trustedSourcePriority(
				SourceClassResolver.rankKey(SourceClass.of(SourceKind.TITLE_AI)), order);
		assertThat(merchant).isLessThan(icecat);
		assertThat(titleAi).isGreaterThan(icecat);
	}

	/** A datasource without name is classed MERCHANT and takes its rank, not the last one. */
	@Test
	void aDatasourceWithoutNameTakesTheRankOfTheMerchants() {
		List<String> order = preferredSources(MatrixStatus.GOVERNED, "ICECAT", "MERCHANT", "EPREL");
		assertThat(RESOLVER.resolve(null)).isEqualTo(SourceClass.of(SourceKind.MERCHANT));
		assertThat(SourcableAttribute.trustedSourcePriority(null, order))
				.isEqualTo(SourcableAttribute.trustedSourcePriority("amazon.fr", order)).isEqualTo(1);
	}

	/** A legacy matrix compiles to the former preferredSources: ranked up to the first group, else the default. */
	@Test
	void aLegacyMatrixKeepsTheFormerOrder() {
		assertThat(preferredSources(MatrixStatus.LEGACY, "EPREL", "ICECAT", "ANY")).containsExactly("eprel",
				"icecat.biz");
		assertThat(preferredSources(MatrixStatus.LEGACY, "ICECAT", "MERCHANT", "EPREL", "ANY"))
				.containsExactly("icecat.biz");
		assertThat(preferredSources(MatrixStatus.LEGACY, "MERCHANT", "ICECAT", "ANY")).isNull();
	}

	/** GOU-5666: the sources excluded in one vertical are added to those of the catalogue, in that vertical only. */
	@Test
	void theSourcesExcludedInAVerticalAreAddedToThoseOfTheCatalogue() {
		AttributeConfig index = attribute("INDEX");
		index.setExcludedSources(List.of("icecat.biz"));
		index.setExcludedSourcesByVertical(Map.of("smartphones", List.of("Boulanger", "icecat.biz")));

		assertThat(compiled(index, "smartphones").getExcludedSources()).containsExactly("icecat.biz", "Boulanger");
		assertThat(compiled(index, "smartphones").getExcludedSourcesByVertical()).isEmpty();
		assertThat(compiled(index, "tv").getExcludedSources()).containsExactly("icecat.biz");
		assertThat(compiled(index, "tv").getExcludedSourcesByVertical()).isEmpty();
	}

	private static AttributeConfig compiled(AttributeConfig catalogueEntry, String vertical) {
		MatrixAttribute attribute = new MatrixAttribute();
		attribute.setKey(catalogueEntry.getKey());
		AttributeMatrix matrix = new AttributeMatrix();
		matrix.setVertical(vertical);
		matrix.setStatus(MatrixStatus.LEGACY);
		matrix.setAttributes(List.of(attribute));
		return new AttributeMatrixCompiler(Map.of(catalogueEntry.getKey(), catalogueEntry),
				new SerialisationService().getYamlMapper()).compile(matrix, null)
				.getAttributeConfigByKey(catalogueEntry.getKey());
	}

	/**
	 * GOU-4668: a derived attribute reads only the sources its matrix lists, so a dishwasher never reads a durability
	 * index; a source missing from the catalogue is kept for the validation to refuse.
	 */
	@Test
	void aDerivedAttributeReadsOnlyTheSourcesItsMatrixLists() {
		AttributeConfig derived = new AttributeConfig();
		derived.setKey("DERIVED");
		derived.setScoreSources(List.of("DURABILITY", "REPAIRABILITY", "TYPO"));
		AttributeMatrixCompiler catalogue = new AttributeMatrixCompiler(Map.of("DERIVED", derived,
				"DURABILITY", attribute("DURABILITY"), "REPAIRABILITY", attribute("REPAIRABILITY")),
				new SerialisationService().getYamlMapper());

		assertThat(scoreSources(catalogue, "DERIVED", "DURABILITY", "REPAIRABILITY"))
				.containsExactly("DURABILITY", "REPAIRABILITY", "TYPO");
		assertThat(scoreSources(catalogue, "DERIVED", "REPAIRABILITY")).containsExactly("REPAIRABILITY", "TYPO");
		assertThat(scoreSources(catalogue, "DERIVED")).as("none listed: left for the validation to refuse")
				.containsExactly("DURABILITY", "REPAIRABILITY", "TYPO");
		assertThat(derived.getScoreSources()).as("catalogue entry unchanged")
				.containsExactly("DURABILITY", "REPAIRABILITY", "TYPO");
	}

	private static List<String> scoreSources(AttributeMatrixCompiler catalogue, String... keys) {
		List<MatrixAttribute> attributes = new ArrayList<>();
		for (String key : keys) {
			MatrixAttribute attribute = new MatrixAttribute();
			attribute.setKey(key);
			MatrixSource source = new MatrixSource();
			source.setSource("ANY");
			attribute.setSources(List.of(source));
			attributes.add(attribute);
		}
		AttributeMatrix matrix = new AttributeMatrix();
		matrix.setVertical("dishwasher");
		matrix.setStatus(MatrixStatus.LEGACY);
		matrix.setAttributes(attributes);
		return catalogue.compile(matrix, null).getAttributeConfigByKey("DERIVED").getScoreSources();
	}

	private List<String> preferredSources(MatrixStatus status, String... sources) {
		MatrixAttribute attribute = new MatrixAttribute();
		attribute.setKey("WEIGHT");
		List<MatrixSource> matrixSources = new ArrayList<>();
		for (String sourceClass : sources) {
			MatrixSource source = new MatrixSource();
			source.setSource(sourceClass);
			matrixSources.add(source);
		}
		attribute.setSources(matrixSources);
		AttributeMatrix matrix = new AttributeMatrix();
		matrix.setVertical("laptop");
		matrix.setStatus(status);
		matrix.setAttributes(List.of(attribute));
		return compiler.compile(matrix, null).getAttributeConfigByKey("WEIGHT").getPreferredSources();
	}

	private static AttributeConfig weight() {
		return attribute("WEIGHT");
	}

	private static AttributeConfig attribute(String key) {
		AttributeConfig attribute = new AttributeConfig();
		attribute.setKey(key);
		return attribute;
	}
}
