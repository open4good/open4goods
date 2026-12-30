package org.open4goods.model.vertical.matrix;

import java.util.ArrayList;
import java.util.List;

import org.open4goods.model.Localisable;

/**
 * An attribute of a category matrix: the catalogue key ({@code attributes/<KEY>.yml}) with what it means in the
 * category, its admitted values and its admitted sources (ADR 0024, section 1). A matrix attribute never overrides a
 * field of the catalogue.
 */
public class MatrixAttribute {

	/** Catalogue key, which must exist in {@code attributes/*.yml}. */
	private String key;

	/** What the attribute measures in the category, by language. */
	private Localisable<String, String> definition = new Localisable<>();

	private MatrixValueType type;

	/** Canonical unit, required for a NUMERIC attribute of a {@code governed} matrix. */
	private String unit;

	/** NUMERIC only: plausible bounds, a value outside is rejected. */
	private MatrixRange range;

	/** ENUM only: closed list of normalized values, a value outside is rejected. */
	private List<String> allowedValues = new ArrayList<>();

	private List<AttributeUse> uses = new ArrayList<>();

	/** Common to the model unless the matrix declares {@code VARIANT}. */
	private AttributeScope scope = AttributeScope.MODEL;

	/** Role among the variants of a model (ADR 0031), {@code VARIANT} scope only; {@code null} for none. */
	private VariantAxis variantAxis;

	/** Lowest source confidence a score may use; required when {@link #uses} contains SCORE. */
	private SourceConfidence scoreMinConfidence;

	/** Admitted sources, by rank. A source class not listed is rejected for the attribute. */
	private List<MatrixSource> sources = new ArrayList<>();

	public String getKey() {
		return key;
	}

	public void setKey(String key) {
		this.key = key;
	}

	public Localisable<String, String> getDefinition() {
		return definition;
	}

	public void setDefinition(Localisable<String, String> definition) {
		this.definition = definition == null ? new Localisable<>() : definition;
	}

	public MatrixValueType getType() {
		return type;
	}

	public void setType(MatrixValueType type) {
		this.type = type;
	}

	public String getUnit() {
		return unit;
	}

	public void setUnit(String unit) {
		this.unit = unit;
	}

	public MatrixRange getRange() {
		return range;
	}

	public void setRange(MatrixRange range) {
		this.range = range;
	}

	public List<String> getAllowedValues() {
		return allowedValues;
	}

	public void setAllowedValues(List<String> allowedValues) {
		this.allowedValues = allowedValues == null ? new ArrayList<>() : allowedValues;
	}

	public List<AttributeUse> getUses() {
		return uses;
	}

	public void setUses(List<AttributeUse> uses) {
		this.uses = uses == null ? new ArrayList<>() : uses;
	}

	public AttributeScope getScope() {
		return scope;
	}

	public void setScope(AttributeScope scope) {
		this.scope = scope == null ? AttributeScope.MODEL : scope;
	}

	public VariantAxis getVariantAxis() {
		return variantAxis;
	}

	public void setVariantAxis(VariantAxis variantAxis) {
		this.variantAxis = variantAxis;
	}

	public SourceConfidence getScoreMinConfidence() {
		return scoreMinConfidence;
	}

	public void setScoreMinConfidence(SourceConfidence scoreMinConfidence) {
		this.scoreMinConfidence = scoreMinConfidence;
	}

	public List<MatrixSource> getSources() {
		return sources;
	}

	public void setSources(List<MatrixSource> sources) {
		this.sources = sources == null ? new ArrayList<>() : sources;
	}
}
