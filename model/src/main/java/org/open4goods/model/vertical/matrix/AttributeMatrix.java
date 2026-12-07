package org.open4goods.model.vertical.matrix;

import java.util.ArrayList;
import java.util.List;

/**
 * The governed attribute matrix of a vertical, read from {@code verticals/src/main/resources/matrices/<id>.yml}
 * (ADR 0024). It replaces {@code attributesConfig} of the vertical YAML: the loader compiles it, with the catalogue
 * {@code attributes/*.yml}, into the {@code AttributesConfig} of the vertical.
 */
public class AttributeMatrix {

	/** Id of the vertical, equal to the file name; {@code _default} for the products without vertical. */
	private String vertical;

	/** Integer, +1 on every change of the file. */
	private Integer matrixVersion;

	private MatrixStatus status;

	/** Icecat category of the vertical; replaces {@code icecatTaxonomyId} of the vertical YAML. */
	private Integer icecatCategoryId;

	/** Attribute values making an attribute a "feature" (uppercase). */
	private List<String> featuredValues = new ArrayList<>();

	/** Raw attribute names never aggregated in the product data. */
	private List<String> exclusions = new ArrayList<>();

	/** Attributes of the category, in display order. */
	private List<MatrixAttribute> attributes = new ArrayList<>();

	public String getVertical() {
		return vertical;
	}

	public void setVertical(String vertical) {
		this.vertical = vertical;
	}

	public Integer getMatrixVersion() {
		return matrixVersion;
	}

	public void setMatrixVersion(Integer matrixVersion) {
		this.matrixVersion = matrixVersion;
	}

	public MatrixStatus getStatus() {
		return status;
	}

	public void setStatus(MatrixStatus status) {
		this.status = status;
	}

	public Integer getIcecatCategoryId() {
		return icecatCategoryId;
	}

	public void setIcecatCategoryId(Integer icecatCategoryId) {
		this.icecatCategoryId = icecatCategoryId;
	}

	public List<String> getFeaturedValues() {
		return featuredValues;
	}

	public void setFeaturedValues(List<String> featuredValues) {
		this.featuredValues = featuredValues == null ? new ArrayList<>() : featuredValues;
	}

	public List<String> getExclusions() {
		return exclusions;
	}

	public void setExclusions(List<String> exclusions) {
		this.exclusions = exclusions == null ? new ArrayList<>() : exclusions;
	}

	public List<MatrixAttribute> getAttributes() {
		return attributes;
	}

	public void setAttributes(List<MatrixAttribute> attributes) {
		this.attributes = attributes == null ? new ArrayList<>() : attributes;
	}
}
