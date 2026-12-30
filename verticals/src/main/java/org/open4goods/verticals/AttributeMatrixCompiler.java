package org.open4goods.verticals;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.model.vertical.matrix.MatrixAttribute;
import org.open4goods.model.vertical.matrix.MatrixSource;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.referential.IcecatFeatureReferential;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;

import tools.jackson.databind.ObjectMapper;

/**
 * Compiles an attribute matrix and the catalogue {@code attributes/*.yml} into the {@link AttributesConfig} of a
 * vertical (ADR 0024, section 5), so that its consumers read the same configuration as before the matrices.
 * <p>
 * The featured values and exclusions of {@code matrices/_default.yml} apply before those of the vertical. Each
 * attribute is a copy of its catalogue entry, completed from the matrix:
 * <ul>
 * <li>{@code preferredSources}: the datasources of the sources, in matrix order. In a {@code governed} matrix, each
 * class keeps its own rank ({@link SourceClassResolver#rankKey}): {@code MERCHANT} ranks as
 * {@link SourcableAttribute#OTHER_SOURCES}, {@code TITLE_AI}, without datasource yet, by its notation, so {@code [MERCHANT, ICECAT, TITLE_AI]} compiles to {@code ["*", "icecat.biz", "TITLE_AI"]} and
 * the order never falls back to the default one. In a {@code legacy} matrix, the order stops at the first class
 * without a single datasource or {@code ANY}, as the former {@code preferredSources} did: the sources after it are
 * admitted but not ranked, and an order left empty is the default one;</li>
 * <li>{@code referentials.icecat}: the Icecat features of the {@code ICECAT} sources, in matrix order;</li>
 * <li>{@code numericMapping}: the catalogue scale of the vertical when {@code numericMappingByVertical} has one;</li>
 * <li>{@code excludedSources}: those of the catalogue, then those of the vertical in
 * {@code excludedSourcesByVertical};</li>
 * <li>{@code governance}: the admitted source classes and values, read by the aggregation, and the {@code scope}, read
 * for the twins of a page (ADR 0027).</li>
 * <li>{@code scoreSources} of a {@link ScoreDerivationMethod#FIRST_AVAILABLE} derived attribute: the catalogue
 * sources the matrix lists, in catalogue order, so that a vertical where a source is not legal never reads it
 * (GOU-4668: no {@code DURABILITY_INDEX} on a dishwasher). A source missing from the catalogue is kept for the
 * validation to refuse, and so is the whole list when the matrix lists none of them.</li>
 * </ul>
 */
final class AttributeMatrixCompiler {

	private final Map<String, AttributeConfig> catalog;

	private final ObjectMapper mapper;

	/**
	 * @param catalog attribute definitions of {@code attributes/*.yml}, by key
	 * @param mapper  mapper used to deep-copy the catalogue entries
	 */
	AttributeMatrixCompiler(Map<String, AttributeConfig> catalog, ObjectMapper mapper) {
		this.catalog = catalog;
		this.mapper = mapper;
	}

	/**
	 * @param matrix   a valid matrix
	 * @param defaults the matrix of the products without vertical, whose featured values and exclusions apply before
	 *                 those of {@code matrix}; {@code null} when compiling that matrix itself
	 * @return the attribute configuration of its vertical
	 * @throws IllegalStateException when a key of the matrix is missing from the catalogue
	 */
	AttributesConfig compile(AttributeMatrix matrix, AttributeMatrix defaults) {
		List<AttributeConfig> configs = new ArrayList<>();
		for (MatrixAttribute attribute : matrix.getAttributes()) {
			configs.add(compile(matrix, attribute));
		}
		Set<String> listed = configs.stream().map(AttributeConfig::getKey).collect(Collectors.toSet());
		for (AttributeConfig config : configs) {
			if (config.isDerivedScore() && config.scoreDerivationMethod() == ScoreDerivationMethod.FIRST_AVAILABLE) {
				List<String> sources = config.getScoreSources().stream()
						.filter(source -> listed.contains(source) || !catalog.containsKey(source)).toList();
				if (sources.stream().anyMatch(listed::contains)) {
					config.setScoreSources(new ArrayList<>(sources));
				}
			}
		}
		AttributesConfig attributesConfig = new AttributesConfig(configs);
		LinkedHashSet<String> featuredValues = new LinkedHashSet<>();
		LinkedHashSet<String> exclusions = new LinkedHashSet<>();
		if (defaults != null) {
			featuredValues.addAll(defaults.getFeaturedValues());
			exclusions.addAll(defaults.getExclusions());
		}
		featuredValues.addAll(matrix.getFeaturedValues());
		exclusions.addAll(matrix.getExclusions());
		attributesConfig.setFeaturedValues(featuredValues);
		attributesConfig.setExclusions(exclusions);
		return attributesConfig;
	}

	private AttributeConfig compile(AttributeMatrix matrix, MatrixAttribute attribute) {
		AttributeConfig catalogConfig = catalog.get(attribute.getKey());
		if (catalogConfig == null) {
			throw new IllegalStateException("Missing attribute definition for key " + attribute.getKey()
					+ " of matrix " + matrix.getVertical());
		}
		AttributeConfig compiled = mapper.convertValue(catalogConfig, AttributeConfig.class);

		Map<String, Double> verticalScale = compiled.getNumericMappingByVertical().get(matrix.getVertical());
		if (verticalScale != null) {
			compiled.setNumericMapping(new HashMap<>(verticalScale));
		}
		compiled.setNumericMappingByVertical(new HashMap<>());

		List<String> verticalExclusions = compiled.getExcludedSourcesByVertical().get(matrix.getVertical());
		if (verticalExclusions != null) {
			LinkedHashSet<String> excludedSources = new LinkedHashSet<>();
			if (compiled.getExcludedSources() != null) {
				excludedSources.addAll(compiled.getExcludedSources());
			}
			excludedSources.addAll(verticalExclusions);
			compiled.setExcludedSources(new ArrayList<>(excludedSources));
		}
		compiled.setExcludedSourcesByVertical(new HashMap<>());

		List<SourceClass> classes = new ArrayList<>();
		List<String> ranked = new ArrayList<>();
		List<IcecatFeatureReferential> icecatFeatures = new ArrayList<>();
		List<AttributeGovernance.DeclaredConfidence> confidences = new ArrayList<>();
		boolean governed = matrix.getStatus() == MatrixStatus.GOVERNED;
		boolean ranking = true;
		for (MatrixSource source : attribute.getSources()) {
			SourceClass sourceClass = source.sourceClass();
			if (!classes.contains(sourceClass)) {
				classes.add(sourceClass);
			}
			if (source.getConfidence() != null) {
				confidences.add(new AttributeGovernance.DeclaredConfidence(sourceClass, source.getIcecatFeatureId(),
						source.getConfidence()));
			}
			if (source.getIcecatFeatureId() != null) {
				icecatFeatures.add(new IcecatFeatureReferential(source.getIcecatFeatureId(),
						source.getIcecatFeatureName(), source.getIcecatFeatureUnit()));
			}
			String datasource = governed ? SourceClassResolver.rankKey(sourceClass)
					: SourceClassResolver.datasourceName(sourceClass);
			if (datasource == null) {
				ranking = false;
			} else if (ranking && !ranked.contains(datasource)) {
				ranked.add(datasource);
			}
		}
		compiled.setPreferredSources(ranked.isEmpty() ? null : ranked);
		compiled.getReferentials().setIcecat(icecatFeatures);
		compiled.setGovernance(new AttributeGovernance(matrix.getStatus(), classes, attribute.getType(),
				attribute.getRange(), new LinkedHashSet<>(attribute.getAllowedValues()), attribute.getUses(),
				attribute.getScoreMinConfidence(), confidences, attribute.getScope(),
				attribute.getVariantAxis()));
		return compiled;
	}
}
