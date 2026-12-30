
package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.vertical.lifecycle.LifecycleStage;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.referential.AttributeReferentials;
import org.open4goods.model.vertical.referential.EprelFeatureReferential;
import org.open4goods.model.vertical.referential.IcecatFeatureReferential;
import org.open4goods.model.vertical.scoring.ScoreDerivationConfig;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 *
 * @author goulven
 *
 */
public class AttributeConfig {

	private static final Logger LOGGER = LoggerFactory.getLogger(AttributeConfig.class);

	/**
	 * Parser instances shared by every attribute config, by parser class name. Concurrent: the fragment worker and
	 * the completion threads ask for parsers at the same time.
	 */
	private static final Map<String,AttributeParser> parserInstances = new ConcurrentHashMap<>();


	/**
	 * The identifier for this attribute.
	 */
	private String key;



	/**
	 * The associated font awesome icon
	 */
	private String faIcon = "fa-wrench";


        /**
         * The localised units
         */
        private Localisable<String,String> unit;

        /**
         * Localised suffix appended to the raw value when displayed to end-users.
         * Designed for compact units such as symbols or abbreviations (for example the inch symbol).
         */
        private Localisable<String, String> suffix;


	/**
	 * The localised names
	 */
	private Localisable<String,String> name ;

	/**
	 * Indicates if it is numeric or terms filter. Will impact how the queries are made, and how the attribute is rendered in vertical search
	 */
	private AttributeType filteringType = AttributeType.TEXT;

	/**
	 * Unified cross-referential block linking this attribute to external taxonomies
	 * (Icecat, EPREL, ETIM, Wikidata). Mirrors the vertical-level
	 * {@link org.open4goods.model.vertical.referential.TaxonomyReferentials} block.
	 */
	private AttributeReferentials referentials = new AttributeReferentials();



        /**
         * If true, this attribute will be added as a score, mapped through the numericMapping configuration attribute and an application of the scoring (min/max) mechanism
         */
        private boolean asScore = false;

        /**
         * Localised label used when the attribute is displayed as a score title.
         */
        private Localisable<String, String> scoreTitle;

        /**
         * Localised description explaining what the score measures.
         */
        private Localisable<String, String> scoreDescription;

        /**
         * Localised text describing why this score matters to the impact calculation.
         */
        private Localisable<String, String> scoreUtility;

        /**
         * Names of the composite scores this attribute participates in.
         */
        private Set<String> participateInScores = new HashSet<>();

        /**
         * Ordered attribute keys a derived score is read from (GOU-2041). When set, the score of this attribute
         * is never read from its own value: it takes the raw value of the first source holding a parseable value,
         * without average, or combines the sources as {@link #scoreDerivation} says, normalised with this
         * attribute's own {@link #scoring}. It is computed only while this
         * attribute is weighted by the active ImpactScore matrix.
         */
        private List<String> scoreSources = new ArrayList<>();

        /**
         * How a derived score combines its {@link #scoreSources}; {@code null} for
         * {@link ScoreDerivationMethod#FIRST_AVAILABLE}. {@link ScoreDerivationMethod#SCREEN_AREA_DENSITY} divides
         * the first source by the screen area of the second, a diagonal in inches (GOU-1884).
         */
        private ScoreDerivationConfig scoreDerivation;

        /**
         * Lifecycle stages (ACV) represented by this attribute when used as a score.
         */
        private Set<LifecycleStage> participateInACV = new HashSet<>();

        /**
         * Comparison rule describing which values are preferred by users.
         */
        private AttributeComparisonRule userBetterIs;

        /**
         * Comparison rule describing which values are preferred for impact scoring.
         */
        private AttributeComparisonRule impactBetterIs;

        /**
         * Scoring configuration used when this attribute is translated into a score.
         */
        private ScoreScoringConfig scoring;

	/**
	 * The ordering that must be applied to this attributes values after aggregations. (ie rendered in search attributes selection)
	 */
	private Order attributeValuesOrdering = Order.COUNT;

	/**
	 * If true, the ordering applied to aggregations will be reversed
	 */
	private Boolean attributeValuesReverseOrder = false;

	/**
	 * The attribute name that matches this attribute definition. key is datasourcename or "all" if applies on any.
	 */
	private Map<String, Set<String>> synonyms = new HashMap<>();


	/**
	 * The parser class for custom types / datas parsing
	 */
	private AttributeParserConfig parser = new AttributeParserConfig();

	/**
	 * Reading of the attribute from the offer titles when no datasource gave it ({@code null}: never read from the
	 * titles).
	 */
	private AttributeTitleExtractionConfig titleExtraction;

	/**
	 * Derivation of a value from other attributes, merchant categories and offer titles when no datasource gave it
	 * ({@code null}: never derived).
	 */
	private AttributeValueDerivationConfig valueDerivation;

	/**
	 * Derivations of several values, in priority order, when no datasource gave the attribute (GOU-4440): each entry
	 * gives its {@code value} on its own signals, see {@link #valueDerivationEntries()}.
	 */
	private List<AttributeValueDerivationConfig> valueDerivations = new ArrayList<>();

	/**
	 * If set, text attributes will be converted to numerics using this table conversion
	 */
	private Map<String,Double> numericMapping = new HashMap<>();

	/**
	 * Catalogue only: {@link #numericMapping} of the verticals that use another scale of the same quantity, by
	 * vertical id (the A+++ to D energy classes of air conditioners). The matrix compilation applies the entry of its
	 * vertical and leaves this map empty in the compiled configuration.
	 */
	private Map<String, Map<String, Double>> numericMappingByVertical = new HashMap<>();

	/**
	 * What the matrix of the vertical admits for this attribute (ADR 0024), set by the matrix compilation;
	 * {@code null} on a catalogue entry. Not serialized: it is rebuilt from the matrix on every load.
	 */
	@JsonIgnore
	private AttributeGovernance governance;


	/**
	 * If set, fixed text mappings conversion
	 */
	private Map<String,String> mappings = new HashMap<>();

	/**
	 * Labels of the canonical values (codes) of this attribute, by code then by language (ADR 0025 &#167;10):
	 * {@code FREE_STANDING: {fr: "Pose libre", de: "Freistehend"}}. The single source of the value labels; the
	 * governed matrix lists codes only.
	 */
	private Map<String, Localisable<String, String>> values = new LinkedHashMap<>();



	/**
	 * Returns the shared instance of the defined parser, instantiated once per parser class.
	 *
	 * @return the instance of the defined parser, if set.
	 * @throws ResourceNotFoundException when no parser class is defined or the class cannot be instantiated
	 */
	@JsonIgnore
	public AttributeParser getParserInstance() throws ResourceNotFoundException{


		final String clazz = parser.getClazz();
		if (StringUtils.isEmpty(clazz)) {
			throw new ResourceNotFoundException("No parser class defined for " + getKey());
		}

		try {
			return parserInstances.computeIfAbsent(clazz, AttributeConfig::instantiateParser);
		} catch (ParserInstantiationException e) {
			throw new ResourceNotFoundException("Cannot instanciate type : " + clazz, e.getCause());
		}
	}

	/**
	 * Instantiates a parser through its no-arg constructor. Called by {@link ConcurrentHashMap#computeIfAbsent}, which
	 * does not accept checked exceptions.
	 *
	 * @param clazz the parser class name
	 * @return the new parser
	 * @throws ParserInstantiationException wrapping the reflective failure
	 */
	private static AttributeParser instantiateParser(final String clazz) {
		try {
			AttributeParser instance = (AttributeParser) Class.forName(clazz).getDeclaredConstructor().newInstance();
			LOGGER.info("{} parser has been placed in uidMap", clazz);
			return instance;
		} catch (ReflectiveOperationException e) {
			throw new ParserInstantiationException(e);
		}
	}

	/**
	 * Carries a reflective failure out of {@link #instantiateParser(String)}.
	 */
	private static final class ParserInstantiationException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private ParserInstantiationException(final ReflectiveOperationException cause) {
			super(cause);
		}
	}

	/**
	 *
	 * @param string
	 * @return
	 */
	public String applyCase(final String string) {
		if (parser.getLowerCase()) {
			return string.toLowerCase();
		}

		if (parser.getUpperCase()) {
			return string.toUpperCase();
		}
		return string;
	}

	/**
	 * Add a synomym to this attribute config
	 * @param store
	 * @param synonym
	 */
	public void addSynonym(final String store, final String synonym) {
		if (!synonyms.containsKey(store)) {
			synonyms.put(store,new HashSet<>());
		}

		synonyms.get(store).add(synonym);



	}


	/**
	 * If attributeconfig involves a rating translation, allows to get the max
	 * @return
	 * @throws ValidationException
	 * @throws NoSuchFieldException
	 */
	public Double maxRating() throws ValidationException, NoSuchFieldException {
		if (!asScore) {
			throw new ValidationException("Attribute is not configured to be translated as a rating");
		}

		if ( 0 == numericMapping.size()) {
			throw new ValidationException("Attribute is not configured to be translated as a rating, but has no numericMapping configuration");
		}

		return numericMapping.values().stream().max(Comparator.comparing(Double::valueOf)).orElseThrow();
	}


	/**
	 * If attributeconfig involves a rating translation, allows to get the min
	 * @return
	 * @throws ValidationException
	 * @throws NoSuchFieldException
	 */
	public Double minRating() throws ValidationException, NoSuchFieldException {
		if (!asScore) {
			throw new ValidationException("Attribute is not configured to be translated as a rating");
		}

		if ( 0 == numericMapping.size()) {
			throw new ValidationException("Attribute is not configured to be translated as a rating, but has no numericMapping configuration");
		}

		return numericMapping.values().stream().min(Comparator.comparing(Double::valueOf)).orElseThrow();
	}



	@Override
	public String toString() {
		return key + ":" + filteringType;
	}


	@Override
	public int hashCode() {
		return key.hashCode();
	}

	@Override
	public boolean equals(Object obj) {

		if (obj instanceof AttributeConfig) {
			String tmp = ((AttributeConfig)obj).getKey();
			if (null == tmp) {
				return tmp == key;
			}

			return key.equals(tmp);
		}

		return false;
	}




	/**
	 * Label of a canonical value in one language, without fallback to another language or to the code (D13).
	 *
	 * @param code     canonical value, as indexed
	 * @param language language code ({@code fr}, {@code de})
	 * @return the label, or {@code null} when the code or its label in that language is missing
	 */
	public String valueLabel(final String code, final String language) {
		if (code == null || language == null) {
			return null;
		}
		Localisable<String, String> labels = values.get(code);
		String label = labels == null ? null : labels.get(language);
		return StringUtils.isBlank(label) ? null : label;
	}

	public Map<String, Localisable<String, String>> getValues() {
		return values;
	}

	public void setValues(final Map<String, Localisable<String, String>> values) {
		this.values = values == null ? new LinkedHashMap<>() : values;
	}

	public String i18n( final String language) {
		return name == null ? "null:"+language : name.i18n(language);
	}

	public AttributeType getFilteringType() {
		return filteringType;
	}


	public void setFilteringType(final AttributeType type) {
		this.filteringType = type;
	}

	public String getKey() {
		return key;
	}

	public void setKey(final String key) {
		this.key = key;
	}



	/**
	 * Ordered datasource names, most trusted first. When set, replaces the default order
	 * ({@code eprel}, {@code icecat.biz}) for this attribute; a source not listed ranks after the listed ones, or at
	 * the rank of {@link org.open4goods.model.attribute.SourcableAttribute#OTHER_SOURCES} when the list has it.
	 * Compiled from the {@code sources} of the matrix of the vertical (ADR 0024), never read from the catalogue.
	 */
	private List<String> preferredSources;

	public List<String> getPreferredSources() {
		return preferredSources;
	}

	public void setPreferredSources(final List<String> preferredSources) {
		this.preferredSources = preferredSources;
	}

	/**
	 * Datasource names whose contributions are never candidates for this attribute (GOU-3830), compared ignoring
	 * case. Unlike {@link #preferredSources}, which only ranks, an excluded source neither votes nor provides a value:
	 * when it is the only contributor, the attribute stays absent. The filter applies before any election, so it holds
	 * for the generic election and for custom parsers alike.
	 */
	private List<String> excludedSources;

	/**
	 * Catalogue only: datasource names excluded in some verticals, by vertical id (GOU-5666), added to
	 * {@link #excludedSources}. The matrix compilation adds the entry of its vertical to {@link #excludedSources} and
	 * leaves this map empty in the compiled configuration.
	 */
	private Map<String, List<String>> excludedSourcesByVertical = new HashMap<>();

	public List<String> getExcludedSources() {
		return excludedSources;
	}

	public void setExcludedSources(final List<String> excludedSources) {
		this.excludedSources = excludedSources;
	}

	public Map<String, List<String>> getExcludedSourcesByVertical() {
		return excludedSourcesByVertical;
	}

	public void setExcludedSourcesByVertical(final Map<String, List<String>> excludedSourcesByVertical) {
		this.excludedSourcesByVertical = excludedSourcesByVertical == null ? new HashMap<>() : excludedSourcesByVertical;
	}

	/**
	 * @param datasource contributing datasource name, possibly {@code null}
	 * @return {@code true} when the datasource is listed in {@link #excludedSources}
	 */
	public boolean isExcludedSource(final String datasource) {
		return datasource != null && excludedSources != null
				&& excludedSources.stream().anyMatch(datasource::equalsIgnoreCase);
	}

	public Map<String, Set<String>> getSynonyms() {
		return synonyms;
	}




	public void setSynonyms(final Map<String, Set<String>> synonyms) {
		this.synonyms = synonyms;
	}



	public String getFaIcon() {
		return faIcon;
	}

	public void setFaIcon(final String faIcon) {
		this.faIcon = faIcon;
	}


	public AttributeParserConfig getParser() {
		return parser;
	}

	public void setParser(final AttributeParserConfig parser) {
		this.parser = parser;
	}

	public Order getAttributeValuesOrdering() {
		return attributeValuesOrdering;
	}

	public void setAttributeValuesOrdering(final Order order) {
		attributeValuesOrdering = order;
	}

	public Boolean getAttributeValuesReverseOrder() {
		return attributeValuesReverseOrder;
	}

	public void setAttributeValuesReverseOrder(final Boolean reverseOrder) {
		attributeValuesReverseOrder = reverseOrder;
	}



	public Map<String, Double> getNumericMapping() {
		return numericMapping;
	}



	public void setNumericMapping(final Map<String, Double> numericMapping) {
		this.numericMapping = numericMapping;
	}

	public Map<String, Map<String, Double>> getNumericMappingByVertical() {
		return numericMappingByVertical;
	}

	public void setNumericMappingByVertical(final Map<String, Map<String, Double>> numericMappingByVertical) {
		this.numericMappingByVertical = numericMappingByVertical == null ? new HashMap<>() : numericMappingByVertical;
	}

	public AttributeGovernance getGovernance() {
		return governance;
	}

	public void setGovernance(final AttributeGovernance governance) {
		this.governance = governance;
	}

        public boolean isAsScore() {
                return asScore;
        }

        public void setAsScore(boolean asRating) {
                this.asScore = asRating;
        }

        /**
         * Gets the localised score title used when rendering impact components.
         *
         * @return translated score title or {@code null} when not defined.
         */
        public Localisable<String, String> getScoreTitle() {
                return scoreTitle;
        }

        /**
         * Sets the localised score title used when rendering impact components.
         *
         * @param scoreTitle localised value to persist
         */
        public void setScoreTitle(Localisable<String, String> scoreTitle) {
                this.scoreTitle = scoreTitle;
        }

        /**
         * Gets the localised description for this score.
         *
         * @return translated description or {@code null}.
         */
        public Localisable<String, String> getScoreDescription() {
                return scoreDescription;
        }

        /**
         * Sets the localised description for this score.
         *
         * @param scoreDescription localised value to set
         */
        public void setScoreDescription(Localisable<String, String> scoreDescription) {
                this.scoreDescription = scoreDescription;
        }

        /**
         * Gets the localised utility text describing why the score matters.
         *
         * @return translated utility text or {@code null}.
         */
        public Localisable<String, String> getScoreUtility() {
                return scoreUtility;
        }

        /**
         * Sets the localised utility text describing why the score matters.
         *
         * @param scoreUtility localised value to set
         */
        public void setScoreUtility(Localisable<String, String> scoreUtility) {
                this.scoreUtility = scoreUtility;
        }

        /**
         * Names the composite scores this attribute participates in.
         *
         * @return set of parent score identifiers
         */
        public Set<String> getParticipateInScores() {
                return participateInScores;
        }

        /**
         * Sets the composite scores this attribute participates in.
         *
         * @param participateInScores list of score identifiers
         */
        public void setParticipateInScores(Set<String> participateInScores) {
                this.participateInScores = participateInScores;
        }

        /**
         * Ordered attribute keys a derived score is read from, first parseable value wins.
         *
         * @return the source attribute keys, empty for an attribute scored from its own value
         */
        public List<String> getScoreSources() {
                return scoreSources;
        }

        /**
         * Sets the ordered attribute keys a derived score is read from.
         *
         * @param scoreSources source attribute keys, {@code null} for none
         */
        public void setScoreSources(List<String> scoreSources) {
                this.scoreSources = scoreSources == null ? new ArrayList<>() : scoreSources;
        }

        /**
         * Whether the score of this attribute is derived from other attributes ({@link #getScoreSources()}).
         *
         * @return {@code true} when at least one score source is declared
         */
        @JsonIgnore
        public boolean isDerivedScore() {
                return scoreSources != null && !scoreSources.isEmpty();
        }

        /**
         * Gets how a derived score combines its sources.
         *
         * @return the derivation block, {@code null} for {@link ScoreDerivationMethod#FIRST_AVAILABLE}
         */
        public ScoreDerivationConfig getScoreDerivation() {
                return scoreDerivation;
        }

        /**
         * Sets how a derived score combines its sources.
         *
         * @param scoreDerivation the derivation block, {@code null} for {@link ScoreDerivationMethod#FIRST_AVAILABLE}
         */
        public void setScoreDerivation(ScoreDerivationConfig scoreDerivation) {
                this.scoreDerivation = scoreDerivation;
        }

        /**
         * The derivation method of a derived score.
         *
         * @return the configured method, {@link ScoreDerivationMethod#FIRST_AVAILABLE} without derivation block
         */
        @JsonIgnore
        public ScoreDerivationMethod scoreDerivationMethod() {
                return scoreDerivation == null ? ScoreDerivationMethod.FIRST_AVAILABLE : scoreDerivation.getMethod();
        }

        /**
         * Lifecycle stages covered by this attribute when it acts as a score.
         *
         * @return lifecycle stages set
         */
        public Set<LifecycleStage> getParticipateInACV() {
                return participateInACV;
        }

        /**
         * Sets the lifecycle stages covered by this attribute when it acts as a score.
         *
         * @param participateInACV lifecycle stages to assign
         */
        public void setParticipateInACV(Set<LifecycleStage> participateInACV) {
                this.participateInACV = participateInACV;
        }

        public Localisable<String, String> getName() {
                return name;
        }

	public void setName(Localisable<String, String> name) {
		this.name = name;
	}

	public AttributeTitleExtractionConfig getTitleExtraction() {
		return titleExtraction;
	}

	public void setTitleExtraction(AttributeTitleExtractionConfig titleExtraction) {
		this.titleExtraction = titleExtraction;
	}

	public AttributeValueDerivationConfig getValueDerivation() {
		return valueDerivation;
	}

	public void setValueDerivation(AttributeValueDerivationConfig valueDerivation) {
		this.valueDerivation = valueDerivation;
	}

	public List<AttributeValueDerivationConfig> getValueDerivations() {
		return valueDerivations;
	}

	public void setValueDerivations(List<AttributeValueDerivationConfig> valueDerivations) {
		this.valueDerivations = valueDerivations == null ? new ArrayList<>() : valueDerivations;
	}

	/**
	 * @return {@code valueDerivation} then {@code valueDerivations}, empty when the attribute is never derived
	 */
	@JsonIgnore
	public List<AttributeValueDerivationConfig> valueDerivationEntries() {
		List<AttributeValueDerivationConfig> entries = new ArrayList<>();
		if (valueDerivation != null) {
			entries.add(valueDerivation);
		}
		entries.addAll(valueDerivations);
		return entries;
	}

	public Map<String, String> getMappings() {
		return mappings;
	}

	public void setMappings(Map<String, String> mappings) {
		this.mappings = mappings;
	}


	/**
	 * Unified cross-referential block (Icecat / EPREL / ETIM / Wikidata).
	 *
	 * @return the referentials block, never {@code null}.
	 */
	public AttributeReferentials getReferentials() {
		return referentials;
	}

	public void setReferentials(AttributeReferentials referentials) {
		this.referentials = referentials == null ? new AttributeReferentials() : referentials;
	}

	/**
	 * Returns every Icecat feature ID linked to this attribute.
	 *
	 * @return Icecat feature IDs from {@link AttributeReferentials#getIcecat()},
	 *         never {@code null}.
	 */
	@JsonIgnore
	public Set<Integer> icecatFeatureIds() {
		Set<Integer> result = new LinkedHashSet<>();
		if (referentials != null) {
			for (IcecatFeatureReferential ref : referentials.getIcecat()) {
				if (ref != null && ref.getFeatureId() != null) {
					result.add(ref.getFeatureId());
				}
			}
		}
		return result;
	}

	/**
	 * Returns every EPREL feature name linked to this attribute.
	 *
	 * @return EPREL feature names from {@link AttributeReferentials#getEprel()},
	 *         never {@code null}.
	 */
	@JsonIgnore
	public Set<String> eprelFeatureNames() {
		Set<String> result = new LinkedHashSet<>();
		if (referentials != null) {
			for (EprelFeatureReferential ref : referentials.getEprel()) {
				if (ref != null && ref.getFeatureName() != null && !ref.getFeatureName().isBlank()) {
					result.add(ref.getFeatureName());
				}
			}
		}
		return result;
	}

        /**
         * Gets the comparison rule describing which values are preferred by users.
         *
         * @return the user preference comparison rule, defaults to {@link AttributeComparisonRule#GREATER}.
         */
        public AttributeComparisonRule getUserBetterIs() {
                return userBetterIs == null ? AttributeComparisonRule.GREATER : userBetterIs;
        }

        /**
         * Sets the comparison rule describing which values are preferred by users.
         *
         * @param userBetterIs the comparison rule to apply for user-facing comparisons.
         */
        public void setUserBetterIs(AttributeComparisonRule userBetterIs) {
                this.userBetterIs = userBetterIs;
        }

        /**
         * Gets the comparison rule describing which values are preferred for impact scoring.
         *
         * @return the impact comparison rule, defaults to {@link AttributeComparisonRule#GREATER}.
         */
        public AttributeComparisonRule getImpactBetterIs() {
                return impactBetterIs == null ? AttributeComparisonRule.GREATER : impactBetterIs;
        }

        /**
         * Sets the comparison rule describing which values are preferred for impact scoring.
         *
         * @param impactBetterIs the comparison rule to apply for impact scoring.
         */
        public void setImpactBetterIs(AttributeComparisonRule impactBetterIs) {
                this.impactBetterIs = impactBetterIs;
        }

        /**
         * Gets the scoring configuration block for this attribute.
         *
         * @return scoring configuration or {@code null} if none configured.
         */
        public ScoreScoringConfig getScoring() {
                return scoring;
        }

        /**
         * Sets the scoring configuration block for this attribute.
         *
         * @param scoring scoring configuration to use
         */
        public void setScoring(ScoreScoringConfig scoring) {
                this.scoring = scoring;
        }

        public Localisable<String, String> getUnit() {
                return unit;
        }

        public void setUnit(Localisable<String, String> unit) {
                this.unit = unit;
        }

        /**
         * Gets the suffix appended to the attribute value for display purposes.
         *
         * @return the configured suffix or {@code null} when no suffix is required
         */
        public Localisable<String, String> getSuffix() {
                return suffix;
        }

        /**
         * Sets the suffix appended to the attribute value for display purposes.
         *
         * @param suffix localised suffix to append to rendered values
         */
        public void setSuffix(Localisable<String, String> suffix) {
                this.suffix = suffix;
        }

}
