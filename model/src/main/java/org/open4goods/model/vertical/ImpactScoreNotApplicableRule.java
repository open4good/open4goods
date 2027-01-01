package org.open4goods.model.vertical;

import java.util.List;

import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.product.Product;

/**
 * A criterion that does not apply to some products of a vertical ({@code v3.notApplicable}): it leaves the total of
 * their weights and their coverage, instead of counting as unknown. Example: the hourly consumption of an air
 * conditioner, not declared when the EPREL register gives the type {@code OTHER}.
 */
public class ImpactScoreNotApplicableRule {

	/** The criterion of the V3 matrix. */
	private String criterion;

	/**
	 * Name of a raw attribute of the product, as in {@code attributes.all}: upper case, without accent. A product read
	 * without {@code attributes.all} (a projected list) gives no answer.
	 */
	private String attribute;

	/** Values of the attribute for which the criterion does not apply, compared ignoring case. */
	private List<String> values = List.of();

	/**
	 * @param product the product, with its raw attributes
	 * @return {@code true} when the attribute has one of the values; {@code false} when it is missing, or when the
	 *         attributes were not loaded: the criterion is then unknown, never "not applicable"
	 */
	public boolean matches(Product product) {
		ProductAttribute raw = product.getAttributes() == null || product.getAttributes().getAll() == null ? null
				: product.getAttributes().getAll().get(attribute);
		String value = raw == null || raw.getValue() == null ? null : raw.getValue().trim();
		return value != null && values.stream().anyMatch(value::equalsIgnoreCase);
	}

	public String getCriterion() {
		return criterion;
	}

	public void setCriterion(String criterion) {
		this.criterion = criterion;
	}

	public String getAttribute() {
		return attribute;
	}

	public void setAttribute(String attribute) {
		this.attribute = attribute;
	}

	public List<String> getValues() {
		return values;
	}

	public void setValues(List<String> values) {
		this.values = values == null ? List.of() : values;
	}
}
