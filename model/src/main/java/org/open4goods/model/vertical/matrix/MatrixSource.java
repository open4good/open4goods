package org.open4goods.model.vertical.matrix;

/**
 * One admitted source of a matrix attribute. The order of the sources of an attribute is their rank: the first one
 * wins a conflict.
 */
public class MatrixSource {

	/** Source class, in the matrix notation ({@code EPREL}, {@code REGISTRY:fr-indice-reparabilite}, {@code ANY}). */
	private String source;

	/** Icecat feature read for the attribute, on an {@code ICECAT} source only. */
	private Integer icecatFeatureId;

	/** English name of the Icecat feature, for the reader of the matrix. */
	private String icecatFeatureName;

	/** Unit Icecat reports for the feature, when it gives one. */
	private String icecatFeatureUnit;

	/** Confidence of the source for the attribute; required in a {@code governed} matrix. */
	private SourceConfidence confidence;

	/** The measurement or decision behind the confidence. */
	private String evidence;

	/**
	 * @return the parsed source class
	 * @throws IllegalArgumentException when {@link #getSource()} is not a known source class
	 */
	public SourceClass sourceClass() {
		return SourceClass.parse(source);
	}

	public String getSource() {
		return source;
	}

	public void setSource(String source) {
		this.source = source;
	}

	public Integer getIcecatFeatureId() {
		return icecatFeatureId;
	}

	public void setIcecatFeatureId(Integer icecatFeatureId) {
		this.icecatFeatureId = icecatFeatureId;
	}

	public String getIcecatFeatureName() {
		return icecatFeatureName;
	}

	public void setIcecatFeatureName(String icecatFeatureName) {
		this.icecatFeatureName = icecatFeatureName;
	}

	public String getIcecatFeatureUnit() {
		return icecatFeatureUnit;
	}

	public void setIcecatFeatureUnit(String icecatFeatureUnit) {
		this.icecatFeatureUnit = icecatFeatureUnit;
	}

	public SourceConfidence getConfidence() {
		return confidence;
	}

	public void setConfidence(SourceConfidence confidence) {
		this.confidence = confidence;
	}

	public String getEvidence() {
		return evidence;
	}

	public void setEvidence(String evidence) {
		this.evidence = evidence;
	}
}
